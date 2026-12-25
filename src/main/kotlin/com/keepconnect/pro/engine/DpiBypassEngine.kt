package com.keepconnect.pro.engine

import com.keepconnect.pro.parser.ParsedConfig
import com.keepconnect.pro.platform.AppLogger
import com.keepconnect.pro.scanner.DnsCleanResolver
import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

/**
 * Built-in Zero-Binary Serverless Anti-DPI Local Proxy (SOCKS5 + HTTP Bridge).
 * Bypasses DNS poisoning via encrypted DoH and splits outbound TLS 1.3 ClientHello
 * across randomized micro-fragments so ISP DPI boxes cannot block SNI.
 */
object DpiBypassEngine {
    private val running = AtomicBoolean(false)
    private var socksServer: ServerSocket? = null
    private var httpBridge: LocalHttpToSocksBridge? = null
    private var pool: ExecutorService? = null

    @Volatile
    private var fragMinLen = 10
    @Volatile
    private var fragMaxLen = 20
    @Volatile
    private var delayMinMs = 8
    @Volatile
    private var delayMaxMs = 18

    val isRunning: Boolean get() = running.get()

    fun start(
        cfg: ParsedConfig,
        socksPort: Int,
        httpPort: Int,
        allowLan: Boolean
    ): Boolean {
        stop()
        val (lMin, lMax) = parseRange(cfg.path.ifBlank { "10-20" }, 10, 20)
        val (dMin, dMax) = parseRange(cfg.serviceName.ifBlank { "8-18" }, 8, 18)
        fragMinLen = lMin
        fragMaxLen = lMax
        delayMinMs = dMin
        delayMaxMs = dMax

        val bindHost = if (allowLan) "0.0.0.0" else "127.0.0.1"
        return try {
            val srv = ServerSocket()
            srv.reuseAddress = true
            srv.bind(InetSocketAddress(InetAddress.getByName(bindHost), socksPort))
            socksServer = srv
            running.set(true)

            val exec = Executors.newCachedThreadPool { r ->
                Thread(r, "KpcDpiBypassWorker").apply { isDaemon = true }
            }
            pool = exec
            exec.submit {
                while (running.get()) {
                    val client = try {
                        srv.accept()
                    } catch (_: Throwable) {
                        break
                    }
                    exec.submit { handleSocksClient(client, exec) }
                }
            }

            val bridge = LocalHttpToSocksBridge(
                listenHost = bindHost,
                httpListenPort = httpPort,
                targetSocksHost = "127.0.0.1",
                targetSocksPort = socksPort
            )
            if (!bridge.start()) {
                AppLogger.warn("AntiDPI", "HTTP bridge port $httpPort busy, continuing with SOCKS5:$socksPort")
            } else {
                httpBridge = bridge
            }
            AppLogger.success("AntiDPI", "Serverless Anti-DPI Fragment Engine started (len=$lMin-$lMax, delay=${dMin}-${dMax}ms)")
            true
        } catch (e: Throwable) {
            AppLogger.error("AntiDPI", "Failed starting Anti-DPI engine: ${e.message}")
            stop()
            false
        }
    }

    fun stop() {
        running.set(false)
        runCatching { httpBridge?.stop() }
        httpBridge = null
        runCatching { socksServer?.close() }
        socksServer = null
        runCatching { pool?.shutdownNow() }
        pool = null
    }

    private fun handleSocksClient(client: Socket, exec: ExecutorService) {
        var remote: Socket? = null
        try {
            client.tcpNoDelay = true
            client.soTimeout = 15_000
            val cin = DataInputStream(client.getInputStream())
            val cout = client.getOutputStream()

            val ver = cin.readUnsignedByte()
            if (ver != 0x05) {
                client.close()
                return
            }
            val nMethods = cin.readUnsignedByte()
            val methods = ByteArray(nMethods)
            cin.readFully(methods)
            cout.write(byteArrayOf(0x05, 0x00))
            cout.flush()

            val reqVer = cin.readUnsignedByte()
            val cmd = cin.readUnsignedByte()
            cin.readUnsignedByte() // RSV
            val atyp = cin.readUnsignedByte()
            if (reqVer != 0x05 || cmd != 0x01) {
                cout.write(byteArrayOf(0x05, 0x07, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
                cout.flush()
                client.close()
                return
            }

            val targetHost = when (atyp) {
                0x01 -> {
                    val ip = ByteArray(4)
                    cin.readFully(ip)
                    InetAddress.getByAddress(ip).hostAddress
                }
                0x03 -> {
                    val len = cin.readUnsignedByte()
                    val dom = ByteArray(len)
                    cin.readFully(dom)
                    String(dom, Charsets.UTF_8)
                }
                0x04 -> {
                    val ip6 = ByteArray(16)
                    cin.readFully(ip6)
                    InetAddress.getByAddress(ip6).hostAddress
                }
                else -> {
                    client.close()
                    return
                }
            }
            val targetPort = cin.readUnsignedShort()
            val cleanIp = DnsCleanResolver.resolveCleanIpv4(targetHost)

            remote = Socket()
            remote.tcpNoDelay = true
            remote.connect(InetSocketAddress(cleanIp, targetPort), 10_000)

            // Reply SOCKS5 success
            cout.write(byteArrayOf(0x05, 0x00, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
            cout.flush()

            client.soTimeout = 0
            remote.soTimeout = 0

            val rSock = remote
            val closeBoth = {
                runCatching { client.close() }
                runCatching { rSock.close() }
                Unit
            }

            exec.submit {
                relayOutboundWithTlsFragment(cin, rSock.getOutputStream(), closeBoth)
            }
            TrafficMeter.relayWithMeter(rSock.getInputStream(), cout, isUpload = false, onCloseBoth = closeBoth)
        } catch (_: Throwable) {
            runCatching { client.close() }
            runCatching { remote?.close() }
        }
    }

    private fun relayOutboundWithTlsFragment(
        clientIn: InputStream,
        remoteOut: OutputStream,
        onClose: () -> Unit
    ) {
        val buf = ByteArray(32 * 1024)
        var firstPacket = true
        try {
            while (true) {
                val n = clientIn.read(buf)
                if (n <= 0) break
                if (firstPacket) {
                    firstPacket = false
                    // Check TLS Record Handshake (0x16 0x03)
                    if (n >= 6 && buf[0] == 0x16.toByte() && buf[1] == 0x03.toByte()) {
                        var offset = 0
                        while (offset < n) {
                            val chunk = Random.nextInt(fragMinLen, fragMaxLen + 1).coerceAtMost(n - offset)
                            remoteOut.write(buf, offset, chunk)
                            remoteOut.flush()
                            offset += chunk
                            if (offset < n) {
                                val sleepMs = Random.nextInt(delayMinMs, delayMaxMs + 1).toLong()
                                if (sleepMs > 0) runCatching { Thread.sleep(sleepMs) }
                            }
                        }
                        TrafficMeter.recordUpload(n.toLong())
                        continue
                    }
                }
                remoteOut.write(buf, 0, n)
                remoteOut.flush()
                TrafficMeter.recordUpload(n.toLong())
            }
        } catch (_: Throwable) {
        } finally {
            onClose()
        }
    }

    private fun parseRange(raw: String, defMin: Int, defMax: Int): Pair<Int, Int> {
        val clean = raw.trim().removePrefix("/")
        if (clean.contains("-")) {
            val a = clean.substringBefore("-").trim().toIntOrNull() ?: defMin
            val b = clean.substringAfter("-").trim().toIntOrNull() ?: defMax
            val low = a.coerceIn(1, 250)
            val high = b.coerceAtLeast(low).coerceIn(low, 500)
            return low to high
        }
        val single = clean.toIntOrNull()?.coerceIn(1, 250) ?: return (defMin to defMax)
        return single to single
    }
}
