package com.keepconnect.pro.scanner

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.FilterOutputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

object DnsCleanResolver {

    private data class CachedDns(val ip: String, val expiresAtMs: Long)

    private val cache = ConcurrentHashMap<String, CachedDns>()
    private const val CACHE_TTL_MS = 10 * 60 * 1000L

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    fun isPoisonedOrPrivateIp(ip: String): Boolean {
        val t = ip.trim()
        if (t.isEmpty()) return true
        return t.startsWith("10.10.") ||
            t.startsWith("127.") ||
            t.startsWith("0.") ||
            t == "::1" ||
            t == "0.0.0.0"
    }

    fun resolveSystemIp(domain: String): String? {
        val clean = domain.trim().removeSurrounding("[", "]")
        if (clean.isEmpty()) return null
        if (clean.matches(Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+$")) || clean.contains(":")) return clean
        return try {
            val addrs = InetAddress.getAllByName(clean)
            addrs.firstOrNull { it is Inet4Address && !isPoisonedOrPrivateIp(it.hostAddress.orEmpty()) }
                ?.hostAddress
                ?: addrs.firstOrNull()?.hostAddress
        } catch (_: Throwable) {
            null
        }
    }

    fun resolveCleanIpv4(domain: String): String {
        val clean = domain.trim().removeSurrounding("[", "]")
        if (clean.isEmpty()) return ""
        if (clean.matches(Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+$")) || clean.contains(":")) return clean

        val now = System.currentTimeMillis()
        cache[clean.lowercase()]?.let { hit ->
            if (hit.expiresAtMs > now && !isPoisonedOrPrivateIp(hit.ip)) {
                return hit.ip
            }
        }

        resolveDohIpv4(clean)?.let { ip ->
            if (!isPoisonedOrPrivateIp(ip)) {
                cache[clean.lowercase()] = CachedDns(ip, now + CACHE_TTL_MS)
                return ip
            }
        }

        resolveSystemIp(clean)?.let { sys ->
            if (!isPoisonedOrPrivateIp(sys)) {
                cache[clean.lowercase()] = CachedDns(sys, now + CACHE_TTL_MS)
                return sys
            }
        }
        return clean
    }

    fun resolveDohIpv4(domain: String): String? {
        val clean = domain.trim().removeSurrounding("[", "]")
        val endpoints = listOf(
            "https://1.1.1.1/dns-query?name=$clean&type=A",
            "https://1.0.0.1/dns-query?name=$clean&type=A",
            "https://8.8.8.8/resolve?name=$clean&type=A",
            "https://9.9.9.9:5053/dns-query?name=$clean&type=A"
        )
        for (url in endpoints) {
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("Accept", "application/dns-json")
                    .header("User-Agent", "KeepConnectPro-Windows/1.2")
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val body = resp.body?.string().orEmpty()
                    val json = JSONObject(body)
                    val answers = json.optJSONArray("Answer") ?: return@use
                    for (i in 0 until answers.length()) {
                        val ans = answers.optJSONObject(i) ?: continue
                        if (ans.optInt("type") == 1) {
                            val data = ans.optString("data", "").trim()
                            if (data.matches(Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+$")) && !isPoisonedOrPrivateIp(data)) {
                                return data
                            }
                        }
                    }
                }
            } catch (_: Throwable) {
            }
        }
        return null
    }

    private class FragmentedOutputStream(
        out: OutputStream,
        private val chunkBytes: Int = 5,
        private val delayMs: Long = 6L
    ) : FilterOutputStream(out) {
        private var remaining = 480

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (remaining > 0 && len > 0) {
                var cursor = off
                val end = off + len
                while (cursor < end) {
                    val step = if (remaining > 0) (end - cursor).coerceAtMost(chunkBytes) else (end - cursor)
                    out.write(b, cursor, step)
                    out.flush()
                    cursor += step
                    if (remaining > 0) {
                        remaining = (remaining - step).coerceAtLeast(0)
                        if (cursor < end && delayMs > 0) {
                            runCatching { Thread.sleep(delayMs) }
                        }
                    }
                }
            } else {
                out.write(b, off, len)
            }
        }
    }

    /**
     * Fetches an HTTPS URL using optional active SOCKS5 proxy first, falling back to
     * Clean DoH IP + TLS ClientHello fragmentation when direct access is filtered by DPI.
     */
    fun fetchUrlSmart(
        urlStr: String,
        activeSocksPort: Int = 0,
        timeoutMs: Int = 9000,
        extraHeaders: Map<String, String> = emptyMap()
    ): String? {
        // 1. Try via active local SOCKS5 tunnel if running
        if (activeSocksPort in 1024..65535) {
            runCatching {
                val client = OkHttpClient.Builder()
                    .proxy(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", activeSocksPort)))
                    .connectTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
                    .readTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
                    .followRedirects(true)
                    .build()
                val rb = Request.Builder().url(urlStr)
                    .header("User-Agent", "KeepConnectPro-Windows/1.2")
                extraHeaders.forEach { (k, v) -> rb.header(k, v) }
                client.newCall(rb.build()).execute().use { resp ->
                    if (resp.isSuccessful) {
                        return resp.body?.string()
                    }
                }
            }
        }

        // 2. Try direct OkHttp
        runCatching {
            val client = OkHttpClient.Builder()
                .connectTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
                .readTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
                .followRedirects(true)
                .build()
            val rb = Request.Builder().url(urlStr)
                .header("User-Agent", "KeepConnectPro-Windows/1.2")
            extraHeaders.forEach { (k, v) -> rb.header(k, v) }
            client.newCall(rb.build()).execute().use { resp ->
                if (resp.isSuccessful) {
                    return resp.body?.string()
                }
            }
        }

        // 3. Fallback: Clean DoH IP + TLS ClientHello Fragmentation
        return fetchHttpsFragmentedDirect(urlStr, timeoutMs, extraHeaders)
    }

    fun fetchHttpsFragmentedDirect(
        urlStr: String,
        timeoutMs: Int = 9000,
        extraHeaders: Map<String, String> = emptyMap(),
        fallbackIps: List<String> = emptyList()
    ): String? {
        val url = runCatching { URL(urlStr) }.getOrNull() ?: return null
        if (!url.protocol.equals("https", true)) return null
        val host = url.host
        val port = if (url.port > 0) url.port else 443
        val pathAndQuery = (url.path.ifBlank { "/" }) + (url.query?.let { "?$it" }.orEmpty())

        val candidateIps = buildList {
            resolveDohIpv4(host)?.let { add(it) }
            addAll(fallbackIps)
        }.distinct()

        for (targetIp in candidateIps) {
            var rawSocket: Socket? = null
            var sslSocket: SSLSocket? = null
            try {
                rawSocket = Socket()
                rawSocket.tcpNoDelay = true
                rawSocket.soTimeout = timeoutMs
                rawSocket.connect(InetSocketAddress(targetIp, port), timeoutMs)

                val fragSocket = object : Socket() {
                    override fun getInputStream() = rawSocket.getInputStream()
                    override fun getOutputStream() = FragmentedOutputStream(rawSocket.getOutputStream(), 5, 5L)
                    override fun isConnected() = rawSocket.isConnected
                    override fun isClosed() = rawSocket.isClosed
                    override fun close() = rawSocket.close()
                }

                val sslCtx = SSLContext.getInstance("TLS")
                sslCtx.init(null, null, null)
                sslSocket = sslCtx.socketFactory.createSocket(fragSocket, host, port, true) as SSLSocket
                sslSocket.sslParameters = sslSocket.sslParameters.apply {
                    serverNames = listOf(SNIHostName(host))
                }
                sslSocket.soTimeout = timeoutMs
                sslSocket.startHandshake()

                val reqBuilder = StringBuilder()
                reqBuilder.append("GET $pathAndQuery HTTP/1.1\r\n")
                reqBuilder.append("Host: $host\r\n")
                reqBuilder.append("User-Agent: KeepConnectPro-Windows/1.2\r\n")
                reqBuilder.append("Accept: */*\r\n")
                reqBuilder.append("Connection: close\r\n")
                extraHeaders.forEach { (k, v) -> reqBuilder.append("$k: $v\r\n") }
                reqBuilder.append("\r\n")

                sslSocket.outputStream.write(reqBuilder.toString().toByteArray(Charsets.UTF_8))
                sslSocket.outputStream.flush()

                val rawResp = sslSocket.inputStream.readBytes()
                val headerEnd = findCrlfCrlf(rawResp)
                if (headerEnd > 0) {
                    val headerStr = String(rawResp, 0, headerEnd, Charsets.ISO_8859_1)
                    val statusCode = headerStr.lineSequence().firstOrNull()
                        ?.split(" ")?.getOrNull(1)?.toIntOrNull() ?: 0
                    if (statusCode in 200..299) {
                        val bodyBytes = rawResp.copyOfRange(headerEnd + 4, rawResp.size)
                        return if (headerStr.lowercase().contains("transfer-encoding: chunked")) {
                            decodeChunked(bodyBytes)
                        } else {
                            String(bodyBytes, Charsets.UTF_8)
                        }
                    }
                }
            } catch (_: Throwable) {
            } finally {
                runCatching { sslSocket?.close() }
                runCatching { rawSocket?.close() }
            }
        }
        return null
    }

    private fun findCrlfCrlf(bytes: ByteArray): Int {
        for (i in 0 until bytes.size - 3) {
            if (bytes[i] == 13.toByte() && bytes[i + 1] == 10.toByte() &&
                bytes[i + 2] == 13.toByte() && bytes[i + 3] == 10.toByte()
            ) {
                return i
            }
        }
        return -1
    }

    private fun decodeChunked(body: ByteArray): String {
        val out = ByteArrayOutputStream()
        var pos = 0
        while (pos < body.size) {
            var lineEnd = -1
            for (i in pos until body.size - 1) {
                if (body[i] == 13.toByte() && body[i + 1] == 10.toByte()) {
                    lineEnd = i
                    break
                }
            }
            if (lineEnd < 0) break
            val sizeHex = String(body, pos, lineEnd - pos, Charsets.ISO_8859_1).substringBefore(";").trim()
            val chunkLen = sizeHex.toIntOrNull(16) ?: break
            if (chunkLen == 0) break
            val start = lineEnd + 2
            val available = (body.size - start).coerceAtLeast(0)
            val take = chunkLen.coerceAtMost(available)
            out.write(body, start, take)
            pos = start + take + 2
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }
}
