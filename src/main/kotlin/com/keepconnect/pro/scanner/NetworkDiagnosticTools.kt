package com.keepconnect.pro.scanner

import com.keepconnect.pro.engine.TunnelOrchestrator
import com.keepconnect.pro.platform.AppLogger
import com.keepconnect.pro.platform.WindowsSystemIntegration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

data class PortScanItem(val port: Int, val open: Boolean, val rttMs: Long, val service: String)

data class TlsDeepInspectResult(
    val host: String,
    val port: Int,
    val success: Boolean,
    val rttMs: Long,
    val protocol: String = "",
    val cipherSuite: String = "",
    val alpn: String = "",
    val subject: String = "",
    val issuer: String = "",
    val sha256Pin: String = "",
    val error: String = ""
)

data class DnsBenchmarkItem(
    val name: String,
    val address: String,
    val rttMs: Long,
    val poisoned: Boolean,
    val status: String
)

data class PrivacyAuditResult(
    val directIp: String,
    val directLocation: String,
    val tunnelIp: String,
    val tunnelLocation: String,
    val isIpMasked: Boolean,
    val localDnsPoisoned: Boolean,
    val poisonedTestResult: String,
    val privacyScore: Int
)

data class WhoisGeoResult(
    val query: String,
    val success: Boolean,
    val ip: String = "",
    val country: String = "",
    val regionCity: String = "",
    val isp: String = "",
    val asn: String = "",
    val org: String = "",
    val timezone: String = "",
    val coordinates: String = "",
    val reversePtr: String = "",
    val error: String = ""
)

object NetworkDiagnosticTools {

    private val COMMON_PORTS = listOf(
        22 to "SSH",
        53 to "DNS",
        80 to "HTTP",
        443 to "HTTPS / Reality",
        8080 to "HTTP-Alt",
        2053 to "CF-TLS",
        2083 to "CF-TLS",
        2087 to "CF-TLS",
        2096 to "CF-TLS",
        8443 to "HTTPS-Alt",
        1194 to "OpenVPN",
        51820 to "WireGuard"
    )

    suspend fun scanCommonPorts(host: String): List<PortScanItem> = withContext(Dispatchers.IO) {
        val target = DnsCleanResolver.resolveCleanIpv4(host.trim())
        if (target.isBlank()) return@withContext emptyList()
        coroutineScope {
            COMMON_PORTS.map { (port, svc) ->
                async(Dispatchers.IO) {
                    val ms = PingAndSpeedTester.tcpProbe(target, port, 1800)
                    PortScanItem(port, ms > 0, ms.toLong(), svc)
                }
            }.awaitAll()
        }
    }

    suspend fun inspectTls(host: String, port: Int = 443, sniOverride: String = ""): TlsDeepInspectResult = withContext(Dispatchers.IO) {
        val cleanHost = host.trim()
        val sni = sniOverride.trim().ifBlank { cleanHost }
        val ip = DnsCleanResolver.resolveCleanIpv4(cleanHost)
        var raw: Socket? = null
        var ssl: SSLSocket? = null
        try {
            val t0 = System.nanoTime()
            raw = Socket()
            raw.tcpNoDelay = true
            raw.soTimeout = 4500
            raw.connect(InetSocketAddress(ip, port), 4500)

            val ctx = SSLContext.getInstance("TLS")
            ctx.init(null, null, null)
            ssl = ctx.socketFactory.createSocket(raw, sni, port, true) as SSLSocket
            ssl.sslParameters = ssl.sslParameters.apply {
                serverNames = listOf(SNIHostName(sni))
                applicationProtocols = arrayOf("h2", "http/1.1")
            }
            ssl.startHandshake()
            val rtt = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)
            val sess = ssl.session
            val cert = sess.peerCertificates.firstOrNull() as? X509Certificate
            val pin = cert?.publicKey?.encoded?.let { pub ->
                "sha256/" + Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(pub))
            }.orEmpty()

            TlsDeepInspectResult(
                host = "$cleanHost ($ip)",
                port = port,
                success = true,
                rttMs = rtt,
                protocol = sess.protocol.orEmpty(),
                cipherSuite = sess.cipherSuite.orEmpty(),
                alpn = runCatching { ssl.applicationProtocol.orEmpty() }.getOrDefault(""),
                subject = cert?.subjectX500Principal?.name.orEmpty(),
                issuer = cert?.issuerX500Principal?.name.orEmpty(),
                sha256Pin = pin
            )
        } catch (e: Throwable) {
            TlsDeepInspectResult(cleanHost, port, false, -1L, error = e.message ?: "TLS Error")
        } finally {
            runCatching { ssl?.close() }
            runCatching { raw?.close() }
        }
    }

    suspend fun benchmarkDnsResolvers(): List<DnsBenchmarkItem> = withContext(Dispatchers.IO) {
        val resolvers = listOf(
            "Cloudflare DoH" to "1.1.1.1",
            "Cloudflare Secondary" to "1.0.0.1",
            "Google DNS" to "8.8.8.8",
            "Quad9 Secure" to "9.9.9.9",
            "AdGuard DNS" to "94.140.14.14",
            "Mullvad DNS" to "194.242.2.2",
            "Shecan (Iran)" to "178.22.122.100",
            "Electro (Iran)" to "78.157.42.100",
            "Radar Game (Iran)" to "10.202.10.10"
        )
        coroutineScope {
            resolvers.map { (name, ip) ->
                async(Dispatchers.IO) {
                    val ms443 = PingAndSpeedTester.tcpProbe(ip, 443, 1800)
                    val ms53 = if (ms443 <= 0) PingAndSpeedTester.tcpProbe(ip, 53, 1800) else ms443
                    val best = if (ms443 > 0) ms443 else ms53
                    DnsBenchmarkItem(
                        name = name,
                        address = ip,
                        rttMs = best.toLong(),
                        poisoned = false,
                        status = if (best > 0) "${best}ms (Reachable)" else "Timeout"
                    )
                }
            }.awaitAll().sortedBy { if (it.rttMs > 0) it.rttMs else Long.MAX_VALUE }
        }
    }

    suspend fun runPrivacyAndLeakAudit(activeSocksPort: Int): PrivacyAuditResult = withContext(Dispatchers.IO) {
        val poisonedIp = DnsCleanResolver.resolveSystemIp("youtube.com").orEmpty()
        val isPoisoned = DnsCleanResolver.isPoisonedOrPrivateIp(poisonedIp)

        val direct = fetchIpGeo(useSocksPort = 0)
        val tun = if (activeSocksPort in 1024..65535) fetchIpGeo(useSocksPort = activeSocksPort) else null

        val masked = tun != null && tun.first.isNotBlank() && tun.first != direct?.first
        var score = 40
        if (masked) score += 45
        if (!isPoisoned) score += 15
        PrivacyAuditResult(
            directIp = direct?.first ?: "Unavailable",
            directLocation = direct?.second ?: "-",
            tunnelIp = tun?.first ?: if (activeSocksPort > 0) "Probe Failed" else "Tunnel Disconnected",
            tunnelLocation = tun?.second ?: "-",
            isIpMasked = masked,
            localDnsPoisoned = isPoisoned,
            poisonedTestResult = if (isPoisoned) "Poisoned ($poisonedIp)" else "Clean ($poisonedIp)",
            privacyScore = score.coerceIn(0, 100)
        )
    }

    suspend fun lookupWhoisGeo(query: String, activeSocksPort: Int = 0): WhoisGeoResult = withContext(Dispatchers.IO) {
        val clean = query.trim().removePrefix("https://").removePrefix("http://").substringBefore("/")
        if (clean.isBlank()) return@withContext WhoisGeoResult(query, false, error = "Empty query")
        val targetIp = DnsCleanResolver.resolveCleanIpv4(clean)
        val jsonStr = DnsCleanResolver.fetchUrlSmart("https://ipwho.is/$targetIp", activeSocksPort, 8000)
            ?: return@withContext WhoisGeoResult(clean, false, error = "Could not query GeoIP/RDAP endpoint")
        try {
            val obj = JSONObject(jsonStr)
            if (!obj.optBoolean("success", true)) {
                return@withContext WhoisGeoResult(clean, false, error = obj.optString("message", "Lookup failed"))
            }
            val conn = obj.optJSONObject("connection")
            val ptr = runCatching { InetAddress.getByName(targetIp).canonicalHostName }.getOrDefault("")
            WhoisGeoResult(
                query = clean,
                success = true,
                ip = obj.optString("ip", targetIp),
                country = "${obj.optString("country", "")} (${obj.optString("country_code", "")})",
                regionCity = "${obj.optString("region", "")}, ${obj.optString("city", "")}".trim(',', ' '),
                isp = conn?.optString("isp", "").orEmpty(),
                asn = conn?.optInt("asn", 0)?.takeIf { it > 0 }?.let { "AS$it" }.orEmpty(),
                org = conn?.optString("org", "").orEmpty(),
                timezone = obj.optJSONObject("timezone")?.optString("id", "").orEmpty(),
                coordinates = "${obj.optDouble("latitude", 0.0)}, ${obj.optDouble("longitude", 0.0)}",
                reversePtr = ptr
            )
        } catch (e: Throwable) {
            WhoisGeoResult(clean, false, error = e.message ?: "Parse error")
        }
    }

    private fun fetchIpGeo(useSocksPort: Int): Pair<String, String>? {
        return try {
            val client = OkHttpClient.Builder()
                .apply {
                    if (useSocksPort in 1024..65535) {
                        proxy(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", useSocksPort)))
                    }
                }
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .build()
            val req = Request.Builder().url("https://ipwho.is/").build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val o = JSONObject(resp.body?.string().orEmpty())
                val ip = o.optString("ip", "")
                val loc = "${o.optString("country_code", "")} • ${o.optString("city", "")}".trim(' ', '•')
                if (ip.isNotBlank()) ip to loc else null
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Interactive KeepTerminal command runner for power users.
     */
    suspend fun executeTerminalCommand(rawCmd: String): String = withContext(Dispatchers.IO) {
        val cmd = rawCmd.trim()
        if (cmd.isEmpty()) return@withContext ""
        val parts = cmd.split(Regex("\\s+"))
        val verb = parts[0].lowercase()
        val arg = parts.getOrNull(1).orEmpty()

        when (verb) {
            "help", "?" -> """
                KeepConnect Pro Desktop Terminal Commands:
                  status          - Show live tunnel, proxy, and admin status
                  ping <host>     - TCP ping to host:443 (or host:port)
                  doh <domain>    - Resolve clean IPv4 via encrypted DoH
                  whois <ip/host> - Deep GeoIP & ASN lookup
                  proxy           - Show current Windows System Proxy registry state
                  flushdns        - Flush Windows DNS resolver cache
                  lan             - Show detected Wi-Fi / Ethernet LAN IPv4 addresses
                  clear           - Clear log history
            """.trimIndent()

            "status" -> {
                val st = TunnelOrchestrator.liveState.value
                """
                Status      : ${st.status}
                Engine      : ${st.activeEngineName}
                Mode        : ${st.activeMode}
                Server      : ${st.activeServer?.name ?: "None"}
                Local Ports : SOCKS5 127.0.0.1:${st.localSocksPort} | HTTP 127.0.0.1:${st.localHttpPort}
                Exit IP     : ${st.exitIp.ifBlank { "-" }} (${st.exitLocation.ifBlank { "-" }})
                Win Proxy   : ${WindowsSystemIntegration.readCurrentSystemProxySummary()}
                Admin Rights: ${if (WindowsSystemIntegration.isRunningAsAdmin()) "YES (TUN Ready)" else "NO (Standard User)"}
                """.trimIndent()
            }

            "proxy" -> "Windows System Proxy: ${WindowsSystemIntegration.readCurrentSystemProxySummary()}"

            "flushdns" -> {
                val ok = WindowsSystemIntegration.flushWindowsDnsCache()
                if (ok) "Windows DNS cache flushed successfully." else "Could not flush DNS cache."
            }

            "lan" -> {
                val ips = WindowsSystemIntegration.detectLanIpv4Addresses()
                if (ips.isEmpty()) "No active LAN IPv4 adapters found."
                else "Detected LAN IPv4 addresses:\n" + ips.joinToString("\n") { "  • $it" }
            }

            "doh" -> {
                if (arg.isBlank()) "Usage: doh <domain>"
                else {
                    val sys = DnsCleanResolver.resolveSystemIp(arg) ?: "none"
                    val doh = DnsCleanResolver.resolveDohIpv4(arg) ?: "failed"
                    val poisoned = DnsCleanResolver.isPoisonedOrPrivateIp(sys)
                    "Domain: $arg\n  System DNS : $sys ${if (poisoned) "[POISONED!]" else "[OK]"}\n  Clean DoH  : $doh"
                }
            }

            "ping" -> {
                if (arg.isBlank()) "Usage: ping <host[:port]>"
                else {
                    val host = arg.substringBefore(":")
                    val port = arg.substringAfter(":", "443").toIntOrNull() ?: 443
                    val ip = DnsCleanResolver.resolveCleanIpv4(host)
                    val ms = PingAndSpeedTester.tcpProbe(ip, port, 3000)
                    if (ms > 0) "TCP $host ($ip:$port) -> ${ms}ms" else "TCP $host ($ip:$port) -> TIMEOUT"
                }
            }

            "whois" -> {
                if (arg.isBlank()) "Usage: whois <ip-or-domain>"
                else {
                    val port = if (TunnelOrchestrator.isConnected) TunnelOrchestrator.liveState.value.localSocksPort else 0
                    val w = lookupWhoisGeo(arg, port)
                    if (!w.success) "Whois error: ${w.error}"
                    else "IP: ${w.ip} | Country: ${w.country} | City: ${w.regionCity} | ISP: ${w.isp} | ASN: ${w.asn}"
                }
            }

            "clear" -> {
                AppLogger.clear()
                "Logs cleared."
            }

            else -> "Unknown command '$verb'. Type 'help' to see available commands."
        }
    }
}
