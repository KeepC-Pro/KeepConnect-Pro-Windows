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
import java.security.cert.X509Certificate
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

data class SniRealityResult(
    val domain: String,
    val resolvedIp: String,
    val dnsPoisoned: Boolean,
    val handshakeOk: Boolean,
    val rttMs: Long,
    val tlsVersion: String,
    val alpn: String,
    val certCn: String,
    val isIdealReality: Boolean,
    val score: Int,
    val verdict: String
)

object SniRealityScanner {
    private val cancelFlag = AtomicBoolean(false)

    val PRESETS: Map<String, List<String>> = linkedMapOf(
        "Reality Top" to listOf(
            "www.microsoft.com", "www.apple.com", "www.samsung.com", "www.nvidia.com",
            "www.intel.com", "www.amd.com", "www.cisco.com", "www.oracle.com",
            "www.adobe.com", "www.dell.com", "aws.amazon.com", "azure.microsoft.com",
            "www.ibm.com", "www.sony.com", "www.asus.com", "www.vmware.com"
        ),
        "CDN & Dev" to listOf(
            "www.cloudflare.com", "cdn.jsdelivr.net", "fastly.jsdelivr.net", "cdnjs.cloudflare.com",
            "www.speedtest.net", "dl.google.com", "fonts.googleapis.com", "www.bing.com",
            "www.wikipedia.org", "www.debian.org", "ubuntu.com", "pypi.org"
        ),
        "Iran Domestic" to listOf(
            "www.digikala.com", "www.aparat.com", "www.varzesh3.com", "snapp.ir",
            "divar.ir", "torob.com", "shaparak.ir", "shatel.ir", "asiatech.ir", "sanjesh.org"
        )
    )

    fun cancel() {
        cancelFlag.set(true)
    }

    suspend fun scanDomains(
        presetName: String = "Reality Top",
        customDomainsRaw: String = "",
        port: Int = 443,
        onProgress: (done: Int, total: Int) -> Unit
    ): List<SniRealityResult> = withContext(Dispatchers.IO) {
        cancelFlag.set(false)
        val custom = customDomainsRaw.split(",", "\n", ";", " ")
            .map { it.trim().removePrefix("https://").removePrefix("http://").substringBefore("/") }
            .filter { it.contains(".") }
        val domains = if (custom.isNotEmpty()) custom.distinct() else (PRESETS[presetName] ?: PRESETS["Reality Top"]!!)

        AppLogger.info("SNIScan", "Scanning ${domains.size} domains for TLS 1.3 + H2 Reality suitability...")
        val out = mutableListOf<SniRealityResult>()
        val lock = Any()
        var done = 0

        coroutineScope {
            val sem = Semaphore(10)
            domains.map { dom ->
                async(Dispatchers.IO) {
                    sem.withPermit {
                        if (cancelFlag.get()) return@withPermit
                        val res = probeSniDomain(dom, port)
                        synchronized(lock) {
                            done++
                            out.add(res)
                            onProgress(done, domains.size)
                        }
                    }
                }
            }.awaitAll()
        }

        val sorted = out.sortedWith(compareByDescending<SniRealityResult> { it.score }.thenBy { it.rttMs })
        AppLogger.success("SNIScan", "Completed: ${sorted.count { it.isIdealReality }} ideal Reality SNIs found")
        sorted
    }

    private fun probeSniDomain(domain: String, port: Int): SniRealityResult {
        val sysIp = DnsCleanResolver.resolveSystemIp(domain).orEmpty()
        val poisoned = DnsCleanResolver.isPoisonedOrPrivateIp(sysIp)
        val targetIp = if (poisoned) DnsCleanResolver.resolveDohIpv4(domain).orEmpty() else sysIp

        if (targetIp.isBlank()) {
            return SniRealityResult(domain, "Unresolved", poisoned, false, -1L, "-", "-", "-", false, 0, "DNS Failed")
        }

        var raw: Socket? = null
        var ssl: SSLSocket? = null
        return try {
            val t0 = System.nanoTime()
            raw = Socket()
            raw.tcpNoDelay = true
            raw.soTimeout = 2800
            raw.connect(InetSocketAddress(targetIp, port), 2800)

            val ctx = SSLContext.getInstance("TLS")
            ctx.init(null, null, null)
            ssl = ctx.socketFactory.createSocket(raw, domain, port, true) as SSLSocket
            ssl.sslParameters = ssl.sslParameters.apply {
                serverNames = listOf(SNIHostName(domain))
                applicationProtocols = arrayOf("h2", "http/1.1")
            }
            ssl.soTimeout = 2800
            ssl.startHandshake()
            val rtt = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)

            val tlsVer = ssl.session.protocol.orEmpty()
            val alpn = runCatching { ssl.applicationProtocol.orEmpty() }.getOrDefault("")
            val cert = ssl.session.peerCertificates.firstOrNull() as? X509Certificate
            val subjectCn = cert?.subjectX500Principal?.name
                ?.substringAfter("CN=", "")?.substringBefore(",")?.trim().orEmpty()

            val isTls13 = tlsVer.equals("TLSv1.3", ignoreCase = true)
            val isH2 = alpn.equals("h2", ignoreCase = true)
            val ideal = isTls13 && isH2 && !poisoned
            val score = buildScore(isTls13, isH2, poisoned, rtt)
            val verdict = when {
                ideal -> "IDEAL REALITY (TLS 1.3 + H2)"
                isTls13 -> "GOOD (TLS 1.3)"
                else -> "LEGACY ($tlsVer)"
            }
            SniRealityResult(domain, targetIp, poisoned, true, rtt, tlsVer, alpn.ifBlank { "http/1.1" }, subjectCn, ideal, score, verdict)
        } catch (e: Throwable) {
            val msg = e.message.orEmpty().lowercase()
            val verdict = if (msg.contains("reset") || msg.contains("eof")) "DPI Reset" else "Handshake Failed"
            SniRealityResult(domain, targetIp, poisoned, false, -1L, "-", "-", "-", false, 5, verdict)
        } finally {
            runCatching { ssl?.close() }
            runCatching { raw?.close() }
        }
    }

    private fun buildScore(tls13: Boolean, h2: Boolean, poisoned: Boolean, rtt: Long): Int {
        var s = 45
        if (tls13) s += 30
        if (h2) s += 15
        if (!poisoned) s += 10
        if (rtt > 500) s -= 15 else if (rtt > 250) s -= 5
        return s.coerceIn(0, 100)
    }
}
