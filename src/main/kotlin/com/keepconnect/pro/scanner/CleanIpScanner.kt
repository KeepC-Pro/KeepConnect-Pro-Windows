package com.keepconnect.pro.scanner

import com.keepconnect.pro.platform.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import kotlin.math.abs

data class CleanIpResult(
    val ip: String,
    val port: Int,
    val provider: String,
    val colo: String,
    val avgRttMs: Long,
    val jitterMs: Long,
    val lossPercent: Int
)

object CleanIpScanner {
    private val cancelFlag = AtomicBoolean(false)
    private val rng = SecureRandom()

    val PROVIDERS: Map<String, Pair<String, List<String>>> = linkedMapOf(
        "Cloudflare" to ("speed.cloudflare.com" to listOf(
            "104.16.0.0/13", "104.24.0.0/14", "162.159.128.0/18", "172.64.0.0/13",
            "188.114.96.0/22", "198.41.128.0/17", "141.101.64.0/18"
        )),
        "Fastly" to ("fastly.jsdelivr.net" to listOf(
            "151.101.0.0/16", "199.232.0.0/16", "146.75.0.0/17"
        )),
        "GCore" to ("gcore.com" to listOf(
            "92.223.64.0/18", "199.247.0.0/18", "5.188.0.0/18"
        )),
        "Akamai" to ("www.akamai.com" to listOf(
            "23.32.0.0/16", "23.62.0.0/16", "104.64.0.0/14"
        ))
    )

    fun cancel() {
        cancelFlag.set(true)
    }

    suspend fun scanCleanIps(
        providerName: String = "Cloudflare",
        customCidrOrIps: String = "",
        port: Int = 443,
        candidateCount: Int = 64,
        maxRttMs: Long = 650L,
        onProgress: (done: Int, total: Int, foundCount: Int) -> Unit
    ): List<CleanIpResult> = withContext(Dispatchers.IO) {
        cancelFlag.set(false)
        val (sniHost, defaultCidrs) = PROVIDERS[providerName] ?: PROVIDERS["Cloudflare"]!!
        val ips = generateCandidateIps(customCidrOrIps, defaultCidrs, candidateCount.coerceIn(16, 200))
        AppLogger.info("CleanIP", "Scanning ${ips.size} $providerName IPs on port $port...")

        val results = mutableListOf<CleanIpResult>()
        val lock = Any()
        var completed = 0

        coroutineScope {
            val sem = Semaphore(20)
            ips.map { ip ->
                async(Dispatchers.IO) {
                    sem.withPermit {
                        if (cancelFlag.get()) return@withPermit
                        val probed = probeCleanIp(ip, port, providerName, sniHost, maxRttMs)
                        synchronized(lock) {
                            completed++
                            if (probed != null) results.add(probed)
                            onProgress(completed, ips.size, results.size)
                        }
                    }
                }
            }.awaitAll()
        }

        val sorted = results.sortedWith(compareBy<CleanIpResult> { it.lossPercent }.thenBy { it.avgRttMs })
        AppLogger.success("CleanIP", "Scan finished: ${sorted.size} clean IPs found (fastest: ${sorted.firstOrNull()?.avgRttMs ?: -1}ms)")
        sorted
    }

    private fun probeCleanIp(
        ip: String,
        port: Int,
        provider: String,
        sniHost: String,
        maxRttMs: Long
    ): CleanIpResult? {
        val rounds = 2
        val rtts = mutableListOf<Long>()
        var colo = ""

        for (r in 0 until rounds) {
            if (cancelFlag.get()) return null
            var raw: Socket? = null
            var ssl: SSLSocket? = null
            try {
                val t0 = System.nanoTime()
                raw = Socket()
                raw.tcpNoDelay = true
                raw.soTimeout = maxRttMs.toInt().coerceAtLeast(800)
                raw.connect(InetSocketAddress(ip, port), maxRttMs.toInt().coerceAtLeast(800))

                val ctx = SSLContext.getInstance("TLS")
                ctx.init(null, null, null)
                ssl = ctx.socketFactory.createSocket(raw, sniHost, port, true) as SSLSocket
                ssl.sslParameters = ssl.sslParameters.apply {
                    serverNames = listOf(SNIHostName(sniHost))
                }
                ssl.soTimeout = maxRttMs.toInt().coerceAtLeast(800)
                ssl.startHandshake()

                // Send lightweight HTTPing trace/HEAD on round 0 to verify real HTTPing & capture CF Colo
                if (r == 0) {
                    val req = "GET /cdn-cgi/trace HTTP/1.1\r\nHost: $sniHost\r\nConnection: close\r\n\r\n"
                    ssl.outputStream.write(req.toByteArray(Charsets.ISO_8859_1))
                    ssl.outputStream.flush()
                    val buf = ByteArray(1024)
                    val n = ssl.inputStream.read(buf)
                    if (n > 0) {
                        val txt = String(buf, 0, n, Charsets.ISO_8859_1)
                        val m = Regex("""colo=([A-Z]{3})""").find(txt)
                        if (m != null) colo = m.groupValues[1]
                    }
                }
                val rtt = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)
                if (rtt <= maxRttMs) {
                    rtts.add(rtt)
                }
            } catch (_: Throwable) {
            } finally {
                runCatching { ssl?.close() }
                runCatching { raw?.close() }
            }
        }

        if (rtts.isEmpty()) return null
        val avg = rtts.average().toLong()
        val jitter = if (rtts.size >= 2) abs(rtts[0] - rtts[1]) else 0L
        val loss = (((rounds - rtts.size) * 100) / rounds)
        return CleanIpResult(
            ip = ip,
            port = port,
            provider = provider,
            colo = colo.ifBlank { "EDGE" },
            avgRttMs = avg,
            jitterMs = jitter,
            lossPercent = loss
        )
    }

    private fun generateCandidateIps(customRaw: String, defaultCidrs: List<String>, count: Int): List<String> {
        val out = LinkedHashSet<String>()
        val customEntries = customRaw.split(",", "\n", ";", " ")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val cidrPool = mutableListOf<String>()
        for (entry in customEntries) {
            if (entry.contains("/")) {
                cidrPool.add(entry)
            } else if (entry.matches(Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+$"))) {
                out.add(entry)
            }
        }
        val activeCidrs = if (cidrPool.isNotEmpty()) cidrPool else defaultCidrs
        if (customEntries.isNotEmpty() && cidrPool.isEmpty() && out.isNotEmpty()) {
            return out.toList()
        }

        var guard = 0
        while (out.size < count && guard < count * 8) {
            guard++
            val cidr = activeCidrs[rng.nextInt(activeCidrs.size)]
            sampleRandomIpFromCidr(cidr)?.let { out.add(it) }
        }
        return out.toList()
    }

    fun sampleIpsFromCidr(cidr: String, count: Int): List<String> {
        val out = LinkedHashSet<String>()
        var guard = 0
        while (out.size < count && guard < count * 6) {
            guard++
            sampleRandomIpFromCidr(cidr)?.let { out.add(it) }
        }
        return out.toList()
    }

    private fun sampleRandomIpFromCidr(cidr: String): String? {
        return try {
            val baseStr = cidr.substringBefore("/")
            val prefix = cidr.substringAfter("/", "24").toInt().coerceIn(8, 30)
            val octets = baseStr.split(".").map { it.toInt() }
            if (octets.size != 4) return null
            val baseInt = ((octets[0] and 0xFF) shl 24) or
                ((octets[1] and 0xFF) shl 16) or
                ((octets[2] and 0xFF) shl 8) or
                (octets[3] and 0xFF)
            val hostBits = 32 - prefix
            val mask = if (prefix == 0) 0 else (-1 shl hostBits)
            val maxHosts = (1 shl hostBits.coerceAtMost(24)) - 2
            val randOffset = if (maxHosts > 1) rng.nextInt(maxHosts) + 1 else 1
            val ipInt = (baseInt and mask) or (randOffset and mask.inv())
            "${(ipInt ushr 24) and 0xFF}.${(ipInt ushr 16) and 0xFF}.${(ipInt ushr 8) and 0xFF}.${ipInt and 0xFF}"
        } catch (_: Throwable) {
            null
        }
    }
}
