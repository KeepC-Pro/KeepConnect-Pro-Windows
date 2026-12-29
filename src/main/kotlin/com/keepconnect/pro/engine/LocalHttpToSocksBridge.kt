package com.keepconnect.pro.engine

import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

object TrafficMeter {
    private val totalUp = AtomicLong(0L)
    private val totalDown = AtomicLong(0L)

    fun recordUpload(bytes: Long) {
        if (bytes > 0) totalUp.addAndGet(bytes)
    }

    fun recordDownload(bytes: Long) {
        if (bytes > 0) totalDown.addAndGet(bytes)
    }

    fun snapshot(): Pair<Long, Long> = totalUp.get() to totalDown.get()

    fun reset() {
        totalUp.set(0L)
        totalDown.set(0L)
    }

    fun relayWithMeter(
        input: InputStream,
        output: OutputStream,
        isUpload: Boolean,
        onCloseBoth: () -> Unit
    ) {
        val buf = ByteArray(32 * 1024)
        try {
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                output.write(buf, 0, n)
                output.flush()
                if (isUpload) recordUpload(n.toLong()) else recordDownload(n.toLong())
            }
        } catch (_: Throwable) {
        } finally {
            onCloseBoth()
        }
    }

    /**
     * Proper full-duplex TCP proxy relay with graceful half-close (`shutdownOutput()`).
     * Never aborts the download response if the client closes its write side early (common in HTTP/1.1, curl, Android, iOS).
     */
    fun relayBidirectional(
        client: Socket,
        clientInput: InputStream,
        upstream: Socket,
        upstreamInput: InputStream,
        exec: ExecutorService
    ) {
        val remaining = java.util.concurrent.atomic.AtomicInteger(2)
        val finishOne: (Socket, Boolean) -> Unit = { targetToShutdown, hardError ->
            if (hardError) {
                runCatching { client.close() }
                runCatching { upstream.close() }
            } else {
                runCatching {
                    if (!targetToShutdown.isClosed && !targetToShutdown.isOutputShutdown) {
                        targetToShutdown.shutdownOutput()
                    }
                }
                if (remaining.decrementAndGet() <= 0) {
                    runCatching { client.close() }
                    runCatching { upstream.close() }
                }
            }
        }

        val pipe = { input: InputStream, output: OutputStream, isUpload: Boolean, dstSock: Socket ->
            val buf = ByteArray(32 * 1024)
            var errored = false
            try {
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    output.write(buf, 0, n)
                    output.flush()
                    if (isUpload) recordUpload(n.toLong()) else recordDownload(n.toLong())
                }
            } catch (_: Throwable) {
                errored = true
            } finally {
                finishOne(dstSock, errored)
            }
        }

        val clientOut = client.getOutputStream()
        val upstreamOut = upstream.getOutputStream()
        exec.submit {
            pipe(clientInput, upstreamOut, true, upstream)
        }
        pipe(upstreamInput, clientOut, false, client)
    }
}

/**
 * High-speed local HTTP/HTTPS CONNECT proxy bridge that forwards all connections
 * into an active local SOCKS5 port (with remote DNS resolution ATYP 0x03).
 * Ensures Windows System Proxy (WinINet / Chrome / Edge / Apps) works with EVERY engine.
 */
class LocalHttpToSocksBridge(
    private val listenHost: String = "127.0.0.1",
    private val httpListenPort: Int,
    private val targetSocksHost: String = "127.0.0.1",
    private val targetSocksPort: Int
) {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var pool: ExecutorService? = null

    fun start(): Boolean {
        stop()
        return try {
            val srv = ServerSocket()
            srv.reuseAddress = true
            srv.bind(InetSocketAddress(InetAddress.getByName(listenHost), httpListenPort))
            serverSocket = srv
            running.set(true)
            val exec = Executors.newCachedThreadPool { r ->
                Thread(r, "KpcHttpSocksBridge").apply { isDaemon = true }
            }
            pool = exec
            exec.submit {
                while (running.get()) {
                    val client = try {
                        srv.accept()
                    } catch (_: Throwable) {
                        break
                    }
                    exec.submit { handleClient(client, exec) }
                }
            }
            true
        } catch (_: Throwable) {
            stop()
            false
        }
    }

    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
        runCatching { pool?.shutdownNow() }
        pool = null
    }

    private fun handleClient(client: Socket, exec: ExecutorService) {
        proxyHttpClientViaSocks5(
            client = client,
            clientInput = client.getInputStream(),
            targetSocksHost = targetSocksHost,
            targetSocksPort = targetSocksPort,
            exec = exec
        )
    }

    companion object {
        /**
         * Handles a single HTTP / HTTPS `CONNECT` proxy client connection and forwards it into
         * a SOCKS5 upstream (with remote DNS resolution ATYP 0x03) using graceful TCP half-close.
         */
        fun proxyHttpClientViaSocks5(
            client: Socket,
            clientInput: InputStream,
            targetSocksHost: String,
            targetSocksPort: Int,
            exec: ExecutorService
        ) {
            var socks: Socket? = null
            try {
                client.tcpNoDelay = true
                client.soTimeout = 30_000
                val cOut = client.getOutputStream()

                val headerBytes = readHttpHeader(clientInput) ?: run {
                    client.close()
                    return
                }
                val headerText = String(headerBytes, Charsets.ISO_8859_1)
                val firstLine = headerText.lineSequence().firstOrNull()?.trim().orEmpty()
                val parts = firstLine.split(" ")
                if (parts.size < 2) {
                    client.close()
                    return
                }
                val method = parts[0].uppercase()
                val targetRaw = parts[1]

                val destHost: String
                val destPort: Int
                var rewrittenPlainHttpRequest: ByteArray? = null

                if (method == "CONNECT") {
                    destHost = targetRaw.substringBeforeLast(":").trim().removeSurrounding("[", "]")
                    destPort = targetRaw.substringAfterLast(":", "443").toIntOrNull() ?: 443
                } else {
                    val uri = runCatching { URI(targetRaw) }.getOrNull()
                    val hostHeader = headerText.lineSequence()
                        .firstOrNull { it.startsWith("Host:", ignoreCase = true) }
                        ?.substringAfter(":")?.trim().orEmpty()
                    destHost = (uri?.host ?: hostHeader.substringBefore(":")).trim().removeSurrounding("[", "]")
                    destPort = uri?.port?.takeIf { it > 0 }
                        ?: hostHeader.substringAfter(":", "80").toIntOrNull()
                        ?: 80
                    val relPath = buildString {
                        append(uri?.rawPath?.takeIf { it.isNotEmpty() } ?: "/")
                        val q = uri?.rawQuery
                        if (!q.isNullOrEmpty()) append("?").append(q)
                    }
                    val restLines = headerText.split("\r\n").drop(1)
                        .filterNot { it.startsWith("Proxy-Connection:", ignoreCase = true) }
                        .joinToString("\r\n")
                    rewrittenPlainHttpRequest = "$method $relPath ${parts.getOrElse(2) { "HTTP/1.1" }}\r\n$restLines".toByteArray(Charsets.ISO_8859_1)
                }

                if (destHost.isBlank()) {
                    client.close()
                    return
                }

                socks = connectViaSocks5(targetSocksHost, targetSocksPort, destHost, destPort)
                if (socks == null) {
                    cOut.write("HTTP/1.1 502 Bad Gateway\r\nConnection: close\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
                    cOut.flush()
                    client.close()
                    return
                }

                client.soTimeout = 180_000
                socks.soTimeout = 180_000

                if (method == "CONNECT") {
                    cOut.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
                    cOut.flush()
                } else if (rewrittenPlainHttpRequest != null) {
                    socks.getOutputStream().write(rewrittenPlainHttpRequest)
                    socks.getOutputStream().flush()
                    TrafficMeter.recordUpload(rewrittenPlainHttpRequest.size.toLong())
                }

                TrafficMeter.relayBidirectional(
                    client = client,
                    clientInput = clientInput,
                    upstream = socks,
                    upstreamInput = socks.getInputStream(),
                    exec = exec
                )
            } catch (_: Throwable) {
                runCatching { client.close() }
                runCatching { socks?.close() }
            }
        }
        fun readHttpHeader(input: InputStream, maxBytes: Int = 16384): ByteArray? {
            val buf = java.io.ByteArrayOutputStream()
            var state = 0
            while (buf.size() < maxBytes) {
                val b = input.read()
                if (b < 0) return if (buf.size() > 0) buf.toByteArray() else null
                buf.write(b)
                state = when {
                    b == '\r'.code && (state == 0 || state == 2) -> state + 1
                    b == '\n'.code && (state == 1 || state == 3) -> state + 1
                    else -> 0
                }
                if (state == 4) return buf.toByteArray()
            }
            return null
        }

        fun connectViaSocks5(socksHost: String, socksPort: Int, targetHost: String, targetPort: Int, timeoutMs: Int = 12_000): Socket? {
            val s = Socket()
            return try {
                s.tcpNoDelay = true
                s.soTimeout = timeoutMs
                s.connect(InetSocketAddress(socksHost, socksPort), timeoutMs)
                val sin = s.getInputStream()
                val sout = s.getOutputStream()

                // Greeting: VER=5, NMETHODS=1, NOAUTH=0
                sout.write(byteArrayOf(0x05, 0x01, 0x00))
                sout.flush()
                if (sin.read() != 0x05 || sin.read() != 0x00) {
                    s.close()
                    return null
                }

                val hostBytes = targetHost.toByteArray(Charsets.UTF_8)
                val req = ByteArray(4 + 1 + hostBytes.size + 2)
                req[0] = 0x05
                req[1] = 0x01 // CONNECT
                req[2] = 0x00
                req[3] = 0x03 // DOMAINNAME
                req[4] = hostBytes.size.toByte()
                System.arraycopy(hostBytes, 0, req, 5, hostBytes.size)
                val pIdx = 5 + hostBytes.size
                req[pIdx] = ((targetPort shr 8) and 0xFF).toByte()
                req[pIdx + 1] = (targetPort and 0xFF).toByte()
                sout.write(req)
                sout.flush()

                val ver = sin.read()
                val rep = sin.read()
                sin.read() // RSV
                val atyp = sin.read()
                if (ver != 0x05 || rep != 0x00) {
                    s.close()
                    return null
                }
                val skipBytes = when (atyp) {
                    0x01 -> 4 + 2
                    0x04 -> 16 + 2
                    0x03 -> (sin.read() and 0xFF) + 2
                    else -> 6
                }
                var rem = skipBytes
                while (rem > 0) {
                    val r = sin.read(ByteArray(rem))
                    if (r <= 0) break
                    rem -= r
                }
                s
            } catch (_: Throwable) {
                runCatching { s.close() }
                null
            }
        }
    }
}
