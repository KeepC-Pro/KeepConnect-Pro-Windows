package com.keepconnect.pro.engine

import com.keepconnect.pro.parser.ParsedConfig
import com.keepconnect.pro.platform.AppLogger
import com.keepconnect.pro.platform.AppPaths
import com.keepconnect.pro.platform.DesktopPrefs
import com.keepconnect.pro.scanner.CleanIpScanner
import com.keepconnect.pro.scanner.DnsCleanResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.Certificate
import java.security.cert.X509Certificate
import java.security.spec.X509EncodedKeySpec
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.InflaterInputStream
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

enum class AetherKeyIdentity(val id: String, val label: String, val registerFlag: String) {
    ALL("all", "All Keys", "all"),
    MASQUE("masque", "MASQUE", "masque"),
    WIREGUARD("wg", "WireGuard", "wg"),
    WARP_IN_WARP("wiw", "WARP-in-WARP", "gool-classic"),
    MASQUE_IN_MASQUE("mim", "MASQUE-in-MASQUE", "mim"),
    WG_OVER_MASQUE("gool", "WG / MASQUE", "gool")
}

data class AetherIdentityStatus(
    val id: String,
    val label: String,
    val fileName: String,
    val present: Boolean,
    val deviceId: String = "",
    val ipv4: String = "",
    val ipv6: String = ""
)

data class AetherNativeRegisterResult(
    val success: Boolean,
    val summary: String,
    val logTail: String = ""
)

data class AetherNativeScanResult(
    val success: Boolean,
    val outerEndpoint: String = "",
    val innerEndpoint: String = "",
    val switchedSni: String = "",
    val message: String = ""
)

data class AetherWarpKeyRequest(
    val identity: AetherKeyIdentity = AetherKeyIdentity.ALL,
    val apiAddress: String = "Default",
    val apiSni: String = "Default",
    val apiHost: String = "Default",
    val fragmentClientHello: Boolean = true,
    val fragmentSize: String = "2-5",
    val fragmentDelay: String = "5-15",
    val echEnabled: Boolean = false,
    val echDns: String = "",
    val echDomain: String = "cloudflare-ech.com",
    val fingerprint: String = "chrome",
    val useActiveProxyUpstream: Boolean = true
)

data class AetherScanOptions(
    val scanMode: String = "Normal",
    val obscurity: String = "Automatic",
    val ipVersion: String = "IPv4"
)

data class AetherWarpAccount(
    val privateKey: String,
    val innerPrivateKey: String = "",
    val peerPublicKey: String,
    val tunnelAddresses: String,
    val reservedBytes: String,
    val endpointHost: String,
    val endpointPort: Int,
    val isOnlineRegistered: Boolean,
    val statusMessage: String = ""
)

data class AetherScanResult(
    val ip: String,
    val port: Int,
    val rttMs: Long,
    val validated: Boolean,
    val message: String,
    val topEndpoints: List<Pair<String, Long>> = emptyList()
)

data class TorBridgeParseSummary(
    val cleanLines: List<String>,
    val countsByType: Map<String, Int>
) {
    val total: Int get() = cleanLines.size
    fun badgeText(isFa: Boolean): String {
        if (cleanLines.isEmpty()) return if (isFa) "بدون پل سفارشی" else "No custom bridges"
        val parts = countsByType.entries.joinToString(", ") { "${it.value} ${it.key}" }
        return if (isFa) "✓ ${cleanLines.size} پل ($parts)" else "✓ ${cleanLines.size} bridge(s) ($parts)"
    }
}

data class AetherRuntimeState(
    val running: Boolean = false,
    val activeSocksPort: Int = 0,
    val activeEndpoint: String = "",
    val torStatus: String = "",
    val psiphonReady: Boolean = false,
    val lastLogs: List<String> = emptyList()
)

/**
 * Complete Native Windows Aether Engine (CluvexStudio/Aether v2.5.0+ x86_64):
 * - 6 Core Modes: MASQUE H2, MASQUE H3, WARP UDP, WARP-in-WARP, MASQUE-in-MASQUE, WG/MASQUE (Gool)
 * - 9 Overlay Modes: Direct, Psiphon Chain/Reverse/Only, Tor Chain/Reverse/Only, Nested Psi->M->Tor & Tor->M->Psi
 * - Full Toolkit: Native `--register` Identities, Direct X25519 WARP API Registration, Fast Kotlin Scanner +
 *   Native `aether.exe` Deep Scanner, Real SOCKS5 HTTP 204 Tunnel Ping, ECH Type-65 Fetcher, Tor Moat Fetcher,
 *   Built-in Snowflake Bridges, RSA-verified Psiphon Server List Unpacker & CDN Fronting Scanner.
 */
object AetherEngine {
    private val IPV4_REGEX = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")
    private val secureRandom = SecureRandom()

    val CORE_MODES = listOf(
        Triple("masque-h2", "MASQUE H2", "HTTP/2 • TCP"),
        Triple("masque", "MASQUE H3", "QUIC • UDP"),
        Triple("wg", "WARP UDP", "WireGuard"),
        Triple("wiw", "WARP-in-WARP", "2-Hop UDP"),
        Triple("mim", "MASQUE-in-M", "2-Hop H2"),
        Triple("gool", "WG / MASQUE", "Gool 2-Hop")
    )
    val SCAN_MODES = listOf("Fast", "Normal", "Thorough", "Validated", "Ironclad")
    val OBSCURITY_MODES = listOf("Automatic", "Off", "Light", "Firewall", "Normal", "GFW", "Aggressive")
    val IP_VERSIONS = listOf("IPv4", "IPv6", "IPv4/IPv6")
    val FINGERPRINT_PRESETS = listOf("chrome", "chrome-120", "firefox", "semi-python", "go")
    val OPENER_MODES = listOf("auto", "stun", "quic-v2", "off")
    val PSIPHON_TACTICS_MODES = listOf("auto", "off", "on")
    val NAT64_PRESETS = listOf("" to "Auto", "off" to "Off", "NL" to "NL", "GB" to "GB", "FI" to "FI", "US" to "US")
    val TOR_COUNTRIES = listOf("" to "Auto", "ir" to "IR", "ru" to "RU", "cn" to "CN", "tm" to "TM", "by" to "BY")
    val TOR_DIRECT_SECS_OPTIONS = listOf(0 to "75s", 20 to "20s", 10 to "10s")
    val PSIPHON_REGIONS = listOf(
        "DE" to "Germany (DE)", "AT" to "Austria (AT)", "NL" to "Netherlands (NL)",
        "US" to "USA (US)", "GB" to "UK (GB)", "FR" to "France (FR)",
        "FI" to "Finland (FI)", "SE" to "Sweden (SE)", "CH" to "Switzerland (CH)",
        "CA" to "Canada (CA)", "JP" to "Japan (JP)", "SG" to "Singapore (SG)"
    )
    val PSIPHON_CDN_SETS = listOf(
        "cloudflare" to "Cloudflare",
        "fastly" to "Fastly",
        "cloudfront" to "CloudFront",
        "psiphon-akamai" to "Akamai Edge",
        "psiphon-bunny" to "Bunny CDN",
        "vercel" to "Vercel",
        "github" to "GitHub",
        "curated-fronting" to "Curated Fronting"
    )
    val MASQUE_SNI_PRESETS = listOf(
        "www.cloudflare.com",
        "cdn.jsdelivr.net",
        "www.microsoft.com",
        "www.apple.com",
        "www.samsung.com",
        "aws.amazon.com",
        "www.speedtest.net",
        "consumer-masque.cloudflareclient.com"
    )
    val ECH_DOMAIN_OPTIONS = listOf(
        "cloudflare-ech.com",
        "crypto.cloudflare.com",
        "ip.gs",
        "api.cloudflareclient.com",
        "consumer.masque.cloudflare.com"
    )
    val BUILTIN_SNOWFLAKE_BRIDGES = listOf(
        "snowflake 192.0.2.3:80 2B280B23E1107BB62ABFC40DDCC8824814F80A72 fingerprint=2B280B23E1107BB62ABFC40DDCC8824814F80A72 url=https://1098762253.rsc.cdn77.org/ fronts=www.cdn77.com,www.phpmyadmin.net ice=stun:stun.l.google.com:19302,stun:stun.antisip.com:3478,stun:stun.bluesip.net:3478,stun:stun.dus.net:3478,stun:stun.epygi.com:3478,stun:stun.sonetel.com:3478,stun:stun.uls.co.za:3478,stun:stun.voipgate.com:3478,stun:stun.voys.nl:3478 utls-imitate=hellorandomizedalpn",
        "snowflake 192.0.2.4:80 8838024498816A039FCBBAB14E6F40A0843051FA fingerprint=8838024498816A039FCBBAB14E6F40A0843051FA url=https://1098762253.rsc.cdn77.org/ fronts=www.cdn77.com,www.phpmyadmin.net ice=stun:stun.l.google.com:19302,stun:stun.antisip.com:3478,stun:stun.bluesip.net:3478,stun:stun.dus.net:3478,stun:stun.epygi.com:3478,stun:stun.sonetel.net:3478,stun:stun.uls.co.za:3478,stun:stun.voipgate.com:3478,stun:stun.voys.nl:3478 utls-imitate=hellorandomizedalpn"
    )

    private const val CHROME_EIGHT_SIGALGS = "ecdsa_secp256r1_sha256:rsa_pss_rsae_sha256:rsa_pkcs1_sha256:" +
        "ecdsa_secp384r1_sha384:rsa_pss_rsae_sha384:rsa_pkcs1_sha384:rsa_pss_rsae_sha512:rsa_pkcs1_sha512"
    private const val CHROME_TRUST_ANCHORS = "44947.2.1:44947.2.6:44947.2.13:44947.2.14:44947.2.15:44947.2.18:44947.2.19:" +
        "44947.2.20:52580.200109.1.7:52580.200109.1.8:52580.200109.1.9:52580.200109.1.10:52580.200109.1.11:" +
        "52580.200109.1.12:52580.200109.1.13:52580.200109.1.18:52580.200109.1.19:11129.9.1:11129.9.4:11129.9.5:" +
        "11129.9.6:11129.9.7:11129.9.8:11129.9.10:11129.9.11:11129.9.12:11129.9.13:11129.9.15"
    private const val PSIPHON_OVERLAY_JSON = """{"DNSResolverAlternateServers":["1.1.1.1","1.0.0.1","8.8.8.8","8.8.4.4"]}"""
    private val TOR_PT_PROTOCOLS = listOf("obfs4", "snowflake", "webtunnel", "meek_lite", "obfs3", "obfs2", "scramblesuit")

    private const val PSIPHON_LIST_SIGNING_KEY =
        "MIICIDANBgkqhkiG9w0BAQEFAAOCAg0AMIICCAKCAgEAt7Ls+/39r+T6zNW7GiVpJfzq/xvL9SBH" +
            "5rIFnk0RXYEYavax3WS6HOD35eTAqn8AniOwiH+DOkvgSKF2caqk/y1dfq47Pdymtwzp9ikpB1C5" +
            "OfAysXzBiwVJlCdajBKvBZDerV1cMvRzCKvKwRmvDmHgphQQ7WfXIGbRbmmk6opMBh3roE42Kcot" +
            "LFtqp0RRwLtcBRNtCdsrVsjiI1Lqz/lH+T61sGjSjQ3CHMuZYSQJZo/KrvzgQXpkaCTdbObxHqb6" +
            "/+i1qaVOfEsvjoiyzTxJADvSytVtcTjijhPEV6XskJVHE1Zgl+7rATr/pDQkw6DPCNBS1+Y6fy7G" +
            "stZALQXwEDN/qhQI9kWkHijT8ns+i1vGg00Mk/6J75arLhqcodWsdeG/M/moWgqQAnlZAGVtJI1O" +
            "geF5fsPpXu4kctOfuZlGjVZXQNW34aOzm8r8S0eVZitPlbhcPiR4gT/aSMz/wd8lZlzZYsje/Jr8" +
            "u/YtlwjjreZrGRmG8KMOzukV3lLmMppXFMvl4bxv6YFEmIuTsOhbLTwFgh7KYNjodLj/LsqRVfwz" +
            "31PgWQFTEPICV7GCvgVlPRxnofqKSjgTWI4mxDhBpVcATvaoBl1L/6WLbFvBsoAUBItWwctO2xal" +
            "KxF5szhGm8lccoc5MZr8kfE0uxMgsxz4er68iCID+rsCAQM="

    private val MASQUE_IPV4_SUBNETS = listOf(
        "162.159.198", "162.159.199", "162.159.197", "162.159.196"
    )
    private val WARP_UDP_SUBNETS = listOf(
        "162.159.192", "162.159.193", "162.159.195",
        "188.114.96", "188.114.97", "188.114.98", "188.114.99"
    )
    private val WARP_UDP_PORTS = listOf(
        2408, 500, 1701, 4500, 854, 859, 864, 878, 880, 890, 894, 908, 928,
        934, 942, 955, 987, 1002, 1070, 1387, 1843, 2371, 2506, 3138, 3854,
        4177, 4198, 4233, 5279, 5956, 7103, 7152, 7281, 7559, 8319, 8742, 8854
    )
    private val CANDIDATE_IPV6_MASQUE_GATEWAYS = listOf(
        "2606:4700:103::1", "2606:4700:103::2", "2606:4700:103::3", "2606:4700:103::4",
        "2606:4700:102::1", "2606:4700:102::2",
        "2606:4700:d0::a29f:c601", "2606:4700:d0::a29f:c602",
        "2606:4700:d0::a29f:c701", "2606:4700:d0::a29f:c702",
        "2606:4700:d1::a29f:c601", "2606:4700:d1::a29f:c701",
        "2606:4700:d0::1", "2606:4700:d1::1"
    )
    private val CANDIDATE_IPV6_WARP_GATEWAYS = listOf(
        "2606:4700:d0::a29f:c001", "2606:4700:d0::a29f:c002",
        "2606:4700:d0::a29f:c101", "2606:4700:d0::a29f:c301",
        "2606:4700:d0::bc72:6001", "2606:4700:d1::a29f:c001",
        "2606:4700:d0::1", "2606:4700:d1::1"
    )

    private val _runtimeState = MutableStateFlow(AetherRuntimeState())
    val runtimeState: StateFlow<AetherRuntimeState> = _runtimeState.asStateFlow()

    @Volatile private var activeProcess: Process? = null
    @Volatile private var activeScanProcess: Process? = null
    private val endpointScanCancel = AtomicBoolean(false)
    private val activeScanSockets = ConcurrentHashMap.newKeySet<Closeable>()
    private val recentlyPickedIps = Collections.synchronizedList(mutableListOf<String>())

    val isRunning: Boolean get() = activeProcess?.isAlive == true

    // ==================== BINARY & HELPER RESOLUTION ====================

    fun getAetherExe(): File {
        val direct = File(AppPaths.aetherDir, "aether.exe")
        if (direct.isFile) return direct
        val nested = AppPaths.aetherDir.walkTopDown().maxDepth(3)
            .firstOrNull { it.isFile && it.name.equals("aether.exe", ignoreCase = true) }
        return nested ?: direct
    }

    fun isBinaryInstalled(): Boolean {
        val exe = getAetherExe()
        return exe.isFile && exe.length() > 500_000L
    }

    fun findPsiphonBinary(): File? = listOf(
        File(AppPaths.aetherDir, "pt/psiphon-tunnel-core.exe"),
        File(AppPaths.aetherDir, "psiphon-tunnel-core.exe"),
        File(AppPaths.coresDir, "psiphon/psiphon-tunnel-core.exe"),
        File(AppPaths.aetherPsiphonDir, "psiphon-tunnel-core.exe")
    ).firstOrNull { it.isFile && it.length() > 100_000L }

    fun findTorPtBinary(): File? = listOf(
        File(AppPaths.aetherDir, "pt/lyrebird.exe"),
        File(AppPaths.aetherDir, "lyrebird.exe"),
        File(AppPaths.aetherDir, "obfs4proxy.exe"),
        File(AppPaths.coresDir, "aether/pt/lyrebird.exe")
    ).firstOrNull { it.isFile && it.length() > 100_000L }

    fun shouldUseAether(parsed: ParsedConfig): Boolean {
        val p = parsed.protocol.lowercase().trim()
        if (p in setOf(
                "aether", "gool", "tor-only", "aether-tor", "warp-tor",
                "masque", "masque-h2", "masque-http2", "warp-masque",
                "warp-psiphon", "psiphon", "cfon", "oblivion", "psiphon-only"
            )
        ) return true
        if (p == "warp" && (isBlankOrAutoHost(parsed.server) || parsed.port <= 0 ||
                parsed.mode.contains("masque", true) || parsed.mode.contains("h2", true) ||
                parsed.aetherPsiphonMode != "off" || parsed.aetherTorMode != "off")
        ) return true
        return false
    }

    fun isBlankOrAutoHost(host: String?): Boolean {
        val h = host?.trim()?.lowercase() ?: return true
        return h.isEmpty() || h == "auto" || h == "0.0.0.0" || h == "scan" || h == "aether"
    }

    fun isPsiphonOnlyConfig(parsed: ParsedConfig): Boolean {
        val p = parsed.protocol.lowercase().trim()
        return p == "psiphon-only" ||
            parsed.mode.equals("psiphon-only", true) ||
            parsed.aetherPsiphonMode.equals("psiphon-only", true)
    }

    fun isTorOnlyConfig(parsed: ParsedConfig): Boolean {
        val p = parsed.protocol.lowercase().trim()
        return p == "tor-only" ||
            parsed.mode.equals("tor-only", true) ||
            parsed.aetherTorMode.equals("tor-only", true)
    }

    fun parseExtraMasqueSnis(rawSni: String): List<String> =
        rawSni.split(",", "\n", ";", " ")
            .map { it.trim().removePrefix("https://").removePrefix("http://").substringBefore("/").lowercase() }
            .filter { it.contains(".") && it.length >= 4 }
            .distinct()

    fun resolveEffectiveMasqueSni(rawSni: String): String {
        val list = parseExtraMasqueSnis(rawSni)
        if (list.isEmpty()) return "www.cloudflare.com"
        val nonLegacy = list.filterNot { it.equals("consumer-masque.cloudflareclient.com", true) }
        val pool = if (nonLegacy.isNotEmpty()) nonLegacy else list
        return pool[secureRandom.nextInt(pool.size)]
    }

    /**
     * Cryptographically verifies RSA-SHA256 signature and unpacks bundled `assets/psiphon_servers.dat`
     * into `aether-data/psiphon-servers.txt` for `--psiphon-server-entries`.
     */
    fun unpackBundledPsiphonServerList(): File? {
        AppPaths.ensureBundledAssetsExtracted()
        val datFile = File(AppPaths.assetsDir, "psiphon_servers.dat")
        if (!datFile.isFile || datFile.length() < 1000L) return null
        val workDir = AppPaths.aetherDataDir.apply { mkdirs() }
        val outFile = File(workDir, "psiphon-servers.txt")
        val markFile = File(workDir, "psiphon-servers.stamp")
        return try {
            val packed = datFile.readBytes()
            val stamp = "${packed.size}"
            if (outFile.isFile && outFile.length() > 1000L && markFile.isFile &&
                runCatching { markFile.readText().trim() }.getOrNull() == stamp
            ) {
                return outFile
            }
            val inflated = InflaterInputStream(ByteArrayInputStream(packed)).use { it.readBytes() }
            val json = JSONObject(String(inflated, Charsets.UTF_8))
            val data = json.optString("data", "")
            val keyDigest = json.optString("signingPublicKeyDigest", "")
            val signature = json.optString("signature", "")
            if (data.isBlank() || keyDigest.isBlank() || signature.isBlank()) return outFile.takeIf { it.isFile }

            val expectedDigest = MessageDigest.getInstance("SHA-256")
                .digest(PSIPHON_LIST_SIGNING_KEY.toByteArray(Charsets.US_ASCII))
            if (!Base64.getMimeDecoder().decode(keyDigest).contentEquals(expectedDigest)) {
                AppLogger.warn("Aether", "Psiphon bundled server list key digest mismatch")
                return outFile.takeIf { it.isFile }
            }
            val pubKey = KeyFactory.getInstance("RSA")
                .generatePublic(X509EncodedKeySpec(Base64.getMimeDecoder().decode(PSIPHON_LIST_SIGNING_KEY)))
            val verifier = Signature.getInstance("SHA256withRSA")
            verifier.initVerify(pubKey)
            verifier.update(data.toByteArray(Charsets.UTF_8))
            if (!verifier.verify(Base64.getMimeDecoder().decode(signature))) {
                AppLogger.warn("Aether", "Psiphon bundled server list RSA signature invalid")
                return outFile.takeIf { it.isFile }
            }
            outFile.writeText(data, Charsets.UTF_8)
            markFile.writeText(stamp, Charsets.UTF_8)
            val count = data.lineSequence().count { it.isNotBlank() }
            AppLogger.success("Aether", "Verified RSA signature & unpacked $count bundled Psiphon servers")
            outFile
        } catch (e: Throwable) {
            AppLogger.warn("Aether", "Could not unpack psiphon_servers.dat: ${e.message}")
            outFile.takeIf { it.isFile }
        }
    }

    // ==================== IDENTITY INSPECTOR & CACHE MANAGEMENT ====================

    private fun parseTomlStringValue(text: String, key: String): String {
        val m = Regex("""(?m)^\s*${Regex.escape(key)}\s*=\s*"([^"]*)"""").find(text)
        return m?.groupValues?.getOrNull(1)?.trim().orEmpty()
    }

    fun readIdentityStatuses(): List<AetherIdentityStatus> {
        val dir = AppPaths.aetherDataDir.apply { mkdirs() }
        val specs = listOf(
            Triple("masque", "MASQUE", "aether-masque.toml"),
            Triple("wg", "WireGuard", "aether-wg.toml"),
            Triple("wiw", "WIW Hop 2", "aether-wg-secondary.toml"),
            Triple("mim", "MIM Hop 2", "aether-masque-secondary.toml"),
            Triple("gool", "WG/MASQUE", "aether-masque-gool.toml")
        )
        return specs.map { (id, label, fileName) ->
            val f = File(dir, fileName)
            if (f.isFile && f.length() > 40L) {
                val txt = runCatching { f.readText() }.getOrDefault("")
                AetherIdentityStatus(
                    id = id, label = label, fileName = fileName, present = true,
                    deviceId = parseTomlStringValue(txt, "device_id"),
                    ipv4 = parseTomlStringValue(txt, "ipv4"),
                    ipv6 = parseTomlStringValue(txt, "ipv6")
                )
            } else {
                AetherIdentityStatus(id = id, label = label, fileName = fileName, present = false)
            }
        }
    }

    fun clearIdentities(): String {
        stopAether()
        var deleted = 0
        AppPaths.aetherDataDir.listFiles()?.forEach { f ->
            if (f.isFile && f.name.endsWith(".toml", true) && f.delete()) deleted++
        }
        AppLogger.info("Aether", "Cleared $deleted Aether identity/cache .toml file(s)")
        return "Cleared $deleted Aether identity/cache file(s)"
    }

    fun clearTorCache(): String {
        stopAether()
        var deleted = 0
        if (AppPaths.aetherTorDir.exists() && AppPaths.aetherTorDir.deleteRecursively()) deleted++
        AppPaths.aetherTorDir.mkdirs()
        AppPaths.aetherDataDir.listFiles()?.forEach { f ->
            if (f.name.contains("tor", true) || f.name.contains("arti", true) || f.name.contains("bridge", true)) {
                if (f.deleteRecursively()) deleted++
            }
        }
        AppLogger.info("Aether", "Cleared Tor cache & bridge state ($deleted items)")
        return "Cleared Tor cache & bridge state ($deleted items)"
    }

    fun clearPsiphonCache(): String {
        stopAether()
        var deleted = 0
        if (AppPaths.aetherPsiphonDir.exists() && AppPaths.aetherPsiphonDir.deleteRecursively()) deleted++
        AppPaths.aetherPsiphonDir.mkdirs()
        AppPaths.aetherDataDir.listFiles()?.forEach { f ->
            if (f.name.contains("psiphon", true) && !f.name.endsWith(".txt")) {
                if (f.deleteRecursively()) deleted++
            }
        }
        AppLogger.info("Aether", "Cleared Psiphon datastore cache ($deleted items)")
        return "Cleared Psiphon datastore cache ($deleted items)"
    }

    // ==================== CLI BUILDER (AETHER v2.5.0+ FULL PARITY) ====================

    fun saveScanOptions(opts: AetherScanOptions) {
        DesktopPrefs.putString("aether_scan_mode", opts.scanMode)
        DesktopPrefs.putString("aether_obscurity", opts.obscurity)
        DesktopPrefs.putString("aether_ip_version", opts.ipVersion)
    }

    fun getSavedScanOptions(): AetherScanOptions = AetherScanOptions(
        scanMode = DesktopPrefs.getString("aether_scan_mode", "Normal"),
        obscurity = DesktopPrefs.getString("aether_obscurity", "Automatic"),
        ipVersion = DesktopPrefs.getString("aether_ip_version", "IPv4")
    )

    fun saveLastGoodEndpoint(ip: String, port: Int) {
        if (isBlankOrAutoHost(ip) || port !in 1..65535) return
        DesktopPrefs.putString("aether_last_ip", ip.trim())
        DesktopPrefs.putInt("aether_last_port", port)
    }

    fun getLastGoodEndpoint(): Pair<String, Int>? {
        val ip = DesktopPrefs.getString("aether_last_ip", "").trim()
        val port = DesktopPrefs.getInt("aether_last_port", 0)
        return if (ip.isNotEmpty() && !isBlankOrAutoHost(ip) && port in 1..65535) ip to port else null
    }

    fun resolveTargetSocksPort(parsed: ParsedConfig, baseBindPort: Int = 10819): Int {
        if (parsed.aetherCommand.isNotBlank()) {
            val tokens = tokenizeCustomCommand(parsed.aetherCommand)
            fun portAfter(flag: String): Int? =
                tokens.lastIndexOf(flag).takeIf { it >= 0 }?.let { tokens.getOrNull(it + 1) }?.substringAfterLast(':')?.toIntOrNull()
            return portAfter("--psiphon-bind") ?: portAfter("--tor-bind") ?: portAfter("--bind") ?: baseBindPort
        }
        if (isTorOnlyConfig(parsed)) return baseBindPort
        if (isPsiphonOnlyConfig(parsed)) return parsed.port.takeIf { it in 1024..65535 } ?: baseBindPort
        val modeLow = parsed.mode.lowercase()
        val isPsiphonReverse = parsed.aetherPsiphonMode.equals("psiphon-reverse", true)
        val isPsiphonChain = !isPsiphonReverse && (
            parsed.protocol.lowercase() in setOf("warp-psiphon", "psiphon", "cfon", "oblivion") ||
                modeLow.contains("psiphon") ||
                parsed.aetherPsiphonMode.lowercase() in setOf("masque-psiphon", "warp-psiphon")
            )
        if (isPsiphonChain) return baseBindPort + 3
        if (parsed.aetherTorMode.equals("tor", true)) return baseBindPort + 2
        return baseBindPort
    }

    fun previewCliCommand(parsed: ParsedConfig, baseBindPort: Int = 10808): String {
        val args = buildAetherCliArgs(parsed, getSavedScanOptions(), baseBindPort)
        return "aether.exe " + args.joinToString(" ")
    }

    fun buildAetherCliArgs(
        parsed: ParsedConfig,
        scanOpts: AetherScanOptions = getSavedScanOptions(),
        baseBindPort: Int = 10808,
        resolvedApiAddr: String = "",
        upstreamPort: Int = 0
    ): List<String> {
        if (parsed.aetherCommand.isNotBlank()) {
            val custom = tokenizeCustomCommand(parsed.aetherCommand).toMutableList()
            if ("--bind" !in custom) custom.addAll(0, listOf("--bind", "127.0.0.1:$baseBindPort"))
            if (upstreamPort in 1024..65535 && "--upstream" !in custom) {
                custom.addAll(listOf("--upstream", "socks5://127.0.0.1:$upstreamPort"))
            }
            return custom
        }

        if (isPsiphonOnlyConfig(parsed)) {
            val bindPort = parsed.port.takeIf { it in 1024..65535 } ?: baseBindPort
            val args = mutableListOf("--bind", "127.0.0.1:$bindPort", "--psiphon-only")
            appendPsiphonCommonFlags(args, parsed, includeRegion = true)
            if (upstreamPort in 1024..65535) args.addAll(listOf("--upstream", "socks5://127.0.0.1:$upstreamPort"))
            return args
        }

        if (isTorOnlyConfig(parsed)) {
            val args = mutableListOf("--bind", "127.0.0.1:$baseBindPort")
            appendTorCliFlags(args, parsed.copy(aetherTorMode = "tor-only"), torBindPort = baseBindPort)
            if (upstreamPort in 1024..65535) args.addAll(listOf("--upstream", "socks5://127.0.0.1:$upstreamPort"))
            return args
        }

        val modeLow = parsed.mode.lowercase()
        val isTorReverse = parsed.aetherTorMode.equals("tor-reverse", true)
        val isPsiphonReverse = parsed.aetherPsiphonMode.equals("psiphon-reverse", true)
        val needsTcpCarrier = isTorReverse || isPsiphonReverse
        val protoFlag = when {
            needsTcpCarrier && modeLow in setOf("wg", "wireguard", "wiw", "warp-in-warp") -> "--masque"
            modeLow == "wg" || modeLow == "wireguard" -> "--wg"
            modeLow == "wiw" || modeLow == "warp-in-warp" -> "--gool-classic"
            modeLow == "mim" || modeLow == "masque-in-masque" -> "--mim"
            modeLow == "gool" || modeLow == "wg-over-masque" -> "--gool"
            else -> "--masque"
        }

        val effectiveScan = parsed.aetherScanMode.takeIf { it in SCAN_MODES || it.equals("Ultra", true) } ?: scanOpts.scanMode
        val effectiveIpVer = parsed.aetherIpVersion.takeIf { it in IP_VERSIONS } ?: scanOpts.ipVersion
        val effectiveObs = parsed.aetherObscurity.takeIf { it in OBSCURITY_MODES || it.equals("GosHit", true) } ?: scanOpts.obscurity
        val scanFlag = when (effectiveScan.lowercase()) {
            "fast", "turbo" -> "turbo"
            "thorough" -> "thorough"
            "validated", "verified" -> "verified"
            "ultra", "ironclad" -> "ironclad"
            else -> "balanced"
        }

        val args = mutableListOf("--bind", "127.0.0.1:$baseBindPort", protoFlag, "--scan", scanFlag)

        val hasExplicitPeer = !isBlankOrAutoHost(parsed.server)
        val cleanHostRaw = parsed.server.trim().removeSurrounding("[", "]")
        val useExplicitPeer = hasExplicitPeer && !isNonMasqueCloudflareWebIp(cleanHostRaw)
        val effectiveIpFlag = when {
            useExplicitPeer && cleanHostRaw.contains(":") -> "-6"
            useExplicitPeer && IPV4_REGEX.matches(cleanHostRaw) -> "-4"
            effectiveIpVer.equals("ipv4", true) -> "-4"
            effectiveIpVer.equals("ipv6", true) -> "-6"
            else -> "--dual"
        }
        args.add(effectiveIpFlag)

        val isMasqueCarrier = protoFlag != "--wg" && protoFlag != "--gool-classic"
        val wantH2 = needsTcpCarrier ||
            modeLow.contains("h2") ||
            parsed.protocol.equals("masque-h2", true) ||
            parsed.protocol.equals("masque-http2", true) ||
            modeLow == "mim" ||
            modeLow == "gool" ||
            (parsed.protocol.equals("aether", true) && modeLow.isEmpty())

        // --noize applies only to UDP transports (WG / WIW / MASQUE H3), never H2 TCP
        val isOverHttp2 = isMasqueCarrier && wantH2
        if (!isOverHttp2) {
            when (effectiveObs.lowercase()) {
                "off", "none" -> args.addAll(listOf("--noize", "off"))
                "light" -> args.addAll(listOf("--noize", "light"))
                "firewall" -> args.addAll(listOf("--noize", "firewall"))
                "normal", "balanced" -> args.addAll(listOf("--noize", "balanced"))
                "gfw", "goshit" -> args.addAll(listOf("--noize", "gfw"))
                "aggressive" -> args.addAll(listOf("--noize", "aggressive"))
            }
        }

        if (parsed.aetherFragment) {
            args.add("--fragment")
            args.addAll(listOf("--fragment-size", parsed.aetherFragmentSize.trim().ifBlank { "2-5" }))
            args.addAll(listOf("--fragment-delay", parsed.aetherFragmentDelay.trim().ifBlank { "5-15" }))
        }
        if (resolvedApiAddr.isNotBlank()) {
            args.addAll(listOf("--api-address", resolvedApiAddr))
        }

        if (isMasqueCarrier) {
            val sniList = parseExtraMasqueSnis(parsed.sni)
            val sniArg = if (parsed.sni.trim().equals("auto", true)) "auto"
            else if (sniList.size > 1) sniList.joinToString(",")
            else resolveEffectiveMasqueSni(parsed.sni)
            args.addAll(listOf("--masque-sni", sniArg))
            if (wantH2) {
                args.add("--h2")
            } else {
                args.add("--h3")
                val openerVal = parsed.aetherOpener.trim().lowercase()
                if (openerVal in setOf("stun", "quic-v2", "off")) {
                    args.addAll(listOf("--opener", openerVal))
                }
                val hVia = parsed.aetherHandshakeVia.trim().uppercase()
                if (Regex("^[A-Z]{2}$").matches(hVia)) {
                    args.addAll(listOf("--handshake-via", hVia))
                }
            }
            if (protoFlag == "--gool" && parsed.aetherNat64.isNotBlank() && !parsed.aetherNat64.equals("auto", true)) {
                args.addAll(listOf("--nat64", parsed.aetherNat64.trim()))
            }
            if (parsed.aetherEch) {
                args.addAll(listOf("--ech", "auto"))
                if (parsed.aetherEchDns.isNotBlank()) args.addAll(listOf("--ech-dns", parsed.aetherEchDns.trim()))
                if (parsed.aetherEchDomain.isNotBlank()) args.addAll(listOf("--ech-domain", parsed.aetherEchDomain.trim()))
            }
            appendFingerprintFlags(args, parsed.fingerPrint)
        }

        if (parsed.aetherTeamOrg.isNotBlank()) {
            args.addAll(listOf("--team", parsed.aetherTeamOrg.trim()))
            if (parsed.aetherTeamToken.isNotBlank()) args.addAll(listOf("--access-token", parsed.aetherTeamToken.trim()))
            if (parsed.aetherTeamId.isNotBlank()) args.addAll(listOf("--access-id", parsed.aetherTeamId.trim()))
            if (parsed.aetherTeamSecret.isNotBlank()) args.addAll(listOf("--access-secret", parsed.aetherTeamSecret.trim()))
        }

        if (parsed.aetherDns.isNotBlank()) {
            val dnsClean = parsed.aetherDns.split(Regex("[,;\\s]+")).map { it.trim() }.filter { it.isNotEmpty() }.joinToString(",")
            if (dnsClean.isNotEmpty()) args.addAll(listOf("--dns", dnsClean))
        }
        if (parsed.aetherExitLoc.isNotBlank()) {
            args.addAll(listOf("--exit-loc", parsed.aetherExitLoc.trim().uppercase()))
        }

        // Psiphon Overlay (Chain / Reverse / Handshake-Via)
        val isPsiphonOverlay = !isPsiphonReverse && (
            parsed.protocol.lowercase() in setOf("warp-psiphon", "psiphon", "cfon", "oblivion") ||
                modeLow.contains("psiphon") ||
                parsed.aetherPsiphonMode.lowercase() in setOf("masque-psiphon", "warp-psiphon")
            )
        val usesHandshakeVia = isMasqueCarrier && !wantH2 && Regex("^[A-Z]{2}$").matches(parsed.aetherHandshakeVia.trim().uppercase())
        when {
            isPsiphonReverse -> {
                args.add("--psiphon-reverse")
                appendPsiphonCommonFlags(args, parsed, includeRegion = true)
            }
            isPsiphonOverlay -> {
                args.add("--psiphon")
                args.addAll(listOf("--psiphon-bind", "127.0.0.1:${baseBindPort + 3}"))
                appendPsiphonCommonFlags(args, parsed, includeRegion = true)
            }
            usesHandshakeVia -> appendPsiphonCommonFlags(args, parsed, includeRegion = false)
        }

        // Tor Overlay (Chain / Reverse)
        appendTorCliFlags(args, parsed, torBindPort = baseBindPort + 2)

        // Explicit Outer & Inner 2-Hop Endpoints
        val innerEpFormatted = formatEndpointArg(
            parsed.aetherInnerEndpoint,
            if (protoFlag == "--gool-classic" || protoFlag == "--gool") 2408 else 443
        )
        if (useExplicitPeer) {
            val rawPort = parsed.port.takeIf { it in 1..65535 } ?: if (protoFlag == "--wg" || protoFlag == "--gool-classic") 2408 else 443
            val safePort = if (isMasqueCarrier && wantH2 && rawPort in setOf(8443, 2053, 2083, 2087, 2096)) 443 else rawPort
            val peerEp = if (cleanHostRaw.contains(":")) "[$cleanHostRaw]:$safePort" else "$cleanHostRaw:$safePort"
            when {
                protoFlag == "--wg" -> args.addAll(listOf("--wg-peer", peerEp))
                protoFlag == "--gool-classic" -> args.addAll(listOf("--wiw-outer", peerEp))
                protoFlag == "--mim" -> args.addAll(listOf("--mim-outer", peerEp))
                isMasqueCarrier && wantH2 -> {
                    // aether 2.5.0 needs --peer alongside --h2-peer to skip the 45s UDP gateway prober!
                    args.addAll(listOf("--peer", peerEp, "--h2-peer", peerEp))
                }
                else -> args.addAll(listOf("--peer", peerEp))
            }
        }
        if (innerEpFormatted != null) {
            when (protoFlag) {
                "--gool-classic" -> args.addAll(listOf("--wiw-inner", innerEpFormatted))
                "--mim" -> args.addAll(listOf("--mim-inner", innerEpFormatted))
                "--gool" -> args.addAll(listOf("--gool-peer", innerEpFormatted))
            }
        }
        if (useExplicitPeer || innerEpFormatted != null) args.add("--no-quick-reconnect") else args.add("--quick-reconnect")
        if (upstreamPort in 1024..65535) args.addAll(listOf("--upstream", "socks5://127.0.0.1:$upstreamPort"))
        return args
    }

    private fun appendFingerprintFlags(args: MutableList<String>, rawFingerprint: String) {
        when (rawFingerprint.trim().lowercase()) {
            "chrome-120" -> args.addAll(
                listOf(
                    "--tls-ciphers", "ALL:!aPSK:!ECDSA+SHA1:!3DES",
                    "--tls-groups", "X25519:P-256:P-384",
                    "--tls-sigalgs", CHROME_EIGHT_SIGALGS,
                    "--tls-cert-compression", "brotli",
                    "--tls-alps", "old",
                    "--enable-ech-grease"
                )
            )
            "firefox" -> args.addAll(
                listOf(
                    "--tls-ciphers", "ECDHE-ECDSA-AES128-GCM-SHA256:ECDHE-RSA-AES128-GCM-SHA256:ECDHE-ECDSA-CHACHA20-POLY1305:ECDHE-RSA-CHACHA20-POLY1305:ECDHE-ECDSA-AES256-GCM-SHA384:ECDHE-RSA-AES256-GCM-SHA384:ECDHE-RSA-AES128-SHA:ECDHE-RSA-AES256-SHA:AES128-GCM-SHA256:AES256-GCM-SHA384:AES128-SHA:AES256-SHA",
                    "--tls13-ciphers", "TLS_AES_128_GCM_SHA256:TLS_CHACHA20_POLY1305_SHA256:TLS_AES_256_GCM_SHA384",
                    "--tls-groups", "X25519MLKEM768:X25519:P-256:P-384:P-521",
                    "--tls-key-shares", "X25519MLKEM768:X25519:P-256",
                    "--tls-sigalgs", "ecdsa_secp256r1_sha256:ecdsa_secp384r1_sha384:ecdsa_secp521r1_sha512:rsa_pss_rsae_sha256:rsa_pss_rsae_sha384:rsa_pss_rsae_sha512:rsa_pkcs1_sha256:rsa_pkcs1_sha384:rsa_pkcs1_sha512:ecdsa_sha1:rsa_pkcs1_sha1",
                    "--tls-cert-compression", "zlib:brotli:zstd",
                    "--disable-grease", "--enable-ech-grease", "--disable-session-ticket", "--disable-extension-permutation"
                )
            )
            "semi-python" -> args.addAll(
                listOf(
                    "--tls-ciphers", "ECDHE-ECDSA-AES256-GCM-SHA384:ECDHE-RSA-AES256-GCM-SHA384:ECDHE-ECDSA-AES128-GCM-SHA256:ECDHE-RSA-AES128-GCM-SHA256:ECDHE-ECDSA-CHACHA20-POLY1305:ECDHE-RSA-CHACHA20-POLY1305:ECDHE-ECDSA-AES256-SHA:ECDHE-RSA-AES256-SHA:ECDHE-ECDSA-AES128-SHA256:ECDHE-RSA-AES128-SHA256",
                    "--tls13-ciphers", "TLS_AES_256_GCM_SHA384:TLS_CHACHA20_POLY1305_SHA256:TLS_AES_128_GCM_SHA256",
                    "--tls-groups", "X25519MLKEM768:X25519:P-256:P-384:P-521",
                    "--tls-sigalgs", "mldsa65:mldsa87:mldsa44:ecdsa_secp256r1_sha256:ecdsa_secp384r1_sha384:ecdsa_secp521r1_sha512:ed25519:rsa_pss_rsae_sha256:rsa_pss_rsae_sha384:rsa_pss_rsae_sha512:rsa_pkcs1_sha256:rsa_pkcs1_sha384:rsa_pkcs1_sha512",
                    "--disable-grease", "--disable-ocsp-stapling", "--disable-sct", "--disable-extension-permutation"
                )
            )
            "go" -> args.addAll(
                listOf(
                    "--tls-ciphers", "ECDHE-ECDSA-AES128-GCM-SHA256:ECDHE-RSA-AES128-GCM-SHA256:ECDHE-ECDSA-AES256-GCM-SHA384:ECDHE-RSA-AES256-GCM-SHA384:ECDHE-ECDSA-CHACHA20-POLY1305:ECDHE-RSA-CHACHA20-POLY1305:ECDHE-ECDSA-AES128-SHA:ECDHE-RSA-AES128-SHA:ECDHE-ECDSA-AES256-SHA:ECDHE-RSA-AES256-SHA",
                    "--tls-groups", "X25519MLKEM768:X25519:P-256:P-384:P-521",
                    "--tls-sigalgs", "mldsa44:mldsa65:mldsa87:rsa_pss_rsae_sha256:ecdsa_secp256r1_sha256:ed25519:rsa_pss_rsae_sha384:rsa_pss_rsae_sha512:rsa_pkcs1_sha256:rsa_pkcs1_sha384:rsa_pkcs1_sha512:ecdsa_secp384r1_sha384:ecdsa_secp521r1_sha512",
                    "--disable-grease", "--disable-session-ticket", "--disable-extension-permutation"
                )
            )
            else -> args.addAll(
                listOf(
                    "--tls-ciphers", "ALL:!aPSK:!ECDSA+SHA1:!3DES",
                    "--tls-groups", "X25519MLKEM768:X25519:P-256:P-384",
                    "--tls-sigalgs", "mldsa44:mldsa65:mldsa87:$CHROME_EIGHT_SIGALGS",
                    "--tls-cert-compression", "brotli",
                    "--tls-alps", "new",
                    "--tls-trust-anchors", CHROME_TRUST_ANCHORS,
                    "--tls-server-padding", "6000",
                    "--enable-grease-sigalgs",
                    "--enable-ech-grease"
                )
            )
        }
    }

    private fun appendPsiphonCommonFlags(args: MutableList<String>, parsed: ParsedConfig, includeRegion: Boolean) {
        val psiMode = when (parsed.aetherPsiphonTransport.trim().lowercase()) {
            "cdn", "meek", "fronted-meek" -> "cdn"
            "direct", "ssh", "ossh" -> "direct"
            "conduit", "inproxy", "relay" -> "auto"
            else -> "auto"
        }
        args.addAll(listOf("--psiphon-mode", psiMode))
        val validSets = setOf(
            "cloudflare", "fastly", "cloudfront", "psiphon-akamai", "psiphon-bunny",
            "vercel", "github", "curated-fronting", "legacy-android-overrides"
        )
        val filteredSets = parsed.aetherPsiphonCdnLists.split(",", " ", ";")
            .map { it.trim().lowercase() }
            .filter { it in validSets }
            .distinct()
        if (filteredSets.isNotEmpty()) args.addAll(listOf("--psiphon-cdn-sets", filteredSets.joinToString(",")))
        if (parsed.aetherPsiphonFrontingIps.isNotBlank()) args.addAll(listOf("--psiphon-cdn-ips", parsed.aetherPsiphonFrontingIps.trim()))
        if (parsed.aetherPsiphonCdnSni.isNotBlank()) args.addAll(listOf("--psiphon-cdn-sni", parsed.aetherPsiphonCdnSni.trim()))
        if (includeRegion) {
            val cc = parsed.spiderX.trim().uppercase()
            if (cc.length == 2 && cc != "AL" && cc != "XX") args.addAll(listOf("--psiphon-region", cc))
        }
        if (parsed.aetherPsiphonBundled) {
            unpackBundledPsiphonServerList()?.let { f ->
                args.addAll(listOf("--psiphon-server-entries", f.absolutePath))
            }
        }
    }

    private fun appendTorCliFlags(args: MutableList<String>, parsed: ParsedConfig, torBindPort: Int) {
        val torMode = parsed.aetherTorMode.trim().lowercase()
        if (torMode == "off" || torMode.isEmpty()) return
        when (torMode) {
            "tor-only" -> args.add("--tor-only")
            "tor-reverse" -> args.add("--tor-reverse")
            "tor" -> {
                args.add("--tor")
                args.addAll(listOf("--tor-bind", "127.0.0.1:$torBindPort"))
            }
        }
        val bridgeMode = parsed.aetherTorBridgeMode.trim().lowercase()
        when (bridgeMode) {
            "always", "first" -> args.add("--tor-bridges")
            "off", "never" -> args.add("--no-tor-bridges")
            "custom", "own" -> {
                parseAndValidateTorBridges(parsed.aetherTorBridges).cleanLines.forEach { line ->
                    args.addAll(listOf("--tor-bridge", line))
                }
            }
        }
        if (bridgeMode in setOf("auto", "always", "first")) {
            val relays = parsed.aetherTorRelays.trim().lowercase()
            if (relays in setOf("only", "off")) args.addAll(listOf("--tor-relays", relays))
            if (parsed.aetherTorRelayPorts.trim().equals("any", true)) args.addAll(listOf("--tor-relay-ports", "any"))
        }
    }

    private fun configureProcessEnvironment(
        pb: ProcessBuilder,
        keysDir: File = AppPaths.aetherDataDir,
        parsed: ParsedConfig? = null
    ) {
        val dataDir = AppPaths.aetherDataDir.apply { mkdirs() }
        val psiDir = AppPaths.aetherPsiphonDir.apply { mkdirs() }
        val torDir = AppPaths.aetherTorDir.apply { mkdirs() }
        val psiOverlay = runCatching {
            File(dataDir, "psiphon-overlay.json").apply {
                if (!isFile || readText() != PSIPHON_OVERLAY_JSON) writeText(PSIPHON_OVERLAY_JSON)
            }
        }.getOrNull()

        pb.directory(dataDir)
        val env = pb.environment()
        env["RUST_LOG"] = "info"
        env["AETHER_CONFIG"] = File(dataDir, "aether.toml").absolutePath
        env["AETHER_MASQUE_CONFIG"] = File(keysDir, "aether-masque.toml").absolutePath
        env["AETHER_WG_CONFIG"] = File(keysDir, "aether-wg.toml").absolutePath
        env["AETHER_PSIPHON_DIR"] = psiDir.absolutePath
        env["AETHER_TOR_DIR"] = torDir.absolutePath
        if (psiOverlay != null) env["AETHER_PSIPHON_CONFIG"] = psiOverlay.absolutePath
        findPsiphonBinary()?.let { env["AETHER_PSIPHON_BIN"] = it.absolutePath }
        findTorPtBinary()?.let { pt ->
            env["AETHER_TOR_PT"] = TOR_PT_PROTOCOLS.joinToString(";") { "$it=${pt.absolutePath}" }
        }
        parsed?.aetherTorCountry?.trim()?.lowercase()?.takeIf { Regex("^[a-z]{2}$").matches(it) }?.let {
            env["AETHER_TOR_COUNTRY"] = it
        }
        parsed?.aetherTorDirectSecs?.takeIf { it in 5..300 }?.let {
            env["AETHER_TOR_DIRECT_SECS"] = it.toString()
        }
    }

    // ==================== LIFECYCLE: START & STOP AETHER TUNNEL ====================

    fun startAetherProcess(
        parsed: ParsedConfig,
        baseBindPort: Int = 10808,
        upstreamPort: Int = 0
    ): Pair<Int, String> {
        stopAether()
        val exe = getAetherExe()
        if (!exe.isFile || exe.length() < 500_000L) {
            return 0 to "Aether core (aether.exe) is not installed — install it in Aether Studio or Cores tab"
        }
        val scanOpts = getSavedScanOptions()
        val targetPort = resolveTargetSocksPort(parsed, baseBindPort)
        val cliArgs = buildAetherCliArgs(parsed, scanOpts, baseBindPort, upstreamPort = upstreamPort)
        AppLogger.info("Aether", "Launching: aether.exe ${cliArgs.joinToString(" ")}")

        return try {
            val pb = ProcessBuilder(listOf(exe.absolutePath) + cliArgs)
            configureProcessEnvironment(pb, parsed = parsed)
            pb.redirectErrorStream(true)

            val needsPsiphonWord = "--psiphon" in cliArgs || "--psiphon-only" in cliArgs
            val psiphonWordSeen = AtomicBoolean(!needsPsiphonWord)
            val cliErrorBuf = StringBuffer()
            val proc = pb.start()
            activeProcess = proc

            _runtimeState.value = AetherRuntimeState(
                running = true,
                activeSocksPort = targetPort,
                activeEndpoint = if (!isBlankOrAutoHost(parsed.server)) "${parsed.server}:${parsed.port}" else "Auto (${parsed.mode.uppercase()})"
            )

            Thread({
                try {
                    proc.inputStream.bufferedReader(Charsets.UTF_8).useLines { seq ->
                        seq.forEach { raw ->
                            val line = raw.trim()
                            if (line.isNotEmpty()) {
                                if (cliErrorBuf.length < 2048) cliErrorBuf.append(line).append('\n')
                                AppLogger.core("Aether", line)
                                if (line.contains("psiphon is ready", true)) psiphonWordSeen.set(true)
                                val cur = _runtimeState.value
                                val torMsg = if (line.contains("tor", true) && (line.contains("bootstrap", true) || line.contains("bridge", true) || line.contains("ready", true))) {
                                    line.take(120)
                                } else cur.torStatus
                                _runtimeState.value = cur.copy(
                                    torStatus = torMsg,
                                    psiphonReady = psiphonWordSeen.get(),
                                    lastLogs = (cur.lastLogs + line).takeLast(60)
                                )
                            }
                        }
                    }
                } catch (_: Throwable) {
                }
            }, "Kpc-Aether-LogPipe").apply {
                isDaemon = true
                start()
            }

            val ready = waitForSocks5Greeting(proc, targetPort, 9500L, needsPsiphonWord, psiphonWordSeen)
            val outSnap = cliErrorBuf.toString()
            val hasCliErr = outSnap.contains("unexpected argument", true) ||
                outSnap.contains("unrecognized", true) ||
                outSnap.contains("unknown option", true) ||
                outSnap.contains("invalid value", true)

            if (!proc.isAlive || hasCliErr) {
                stopAether()
                val hint = outSnap.lines().lastOrNull { it.isNotBlank() }?.take(120) ?: "Exited during startup"
                return 0 to "Aether startup failed: $hint"
            }

            if (ready) {
                AppLogger.success("Aether", "SOCKS5 listener verified ready on 127.0.0.1:$targetPort")
            } else {
                AppLogger.info("Aether", "Aether running & establishing tunnel in background on 127.0.0.1:$targetPort")
            }
            targetPort to "AETHER (${parsed.mode.ifBlank { "masque-h2" }.uppercase()})"
        } catch (e: Throwable) {
            stopAether()
            0 to "Aether launch error: ${e.message}"
        }
    }

    @Synchronized
    fun stopAether() {
        val p = activeProcess
        activeProcess = null
        if (p != null) {
            killProcessTree(p)
        }
        _runtimeState.value = _runtimeState.value.copy(running = false, activeSocksPort = 0)
    }

    private fun killProcessTree(proc: Process) {
        runCatching {
            proc.toHandle().descendants().forEach { child ->
                runCatching { child.destroyForcibly() }
            }
        }
        runCatching {
            proc.destroy()
            if (!proc.waitFor(500L, TimeUnit.MILLISECONDS)) {
                proc.destroyForcibly()
            }
        }
    }

    // ==================== TOOL 1: NATIVE `--register` + DIRECT WARP API ====================

    suspend fun registerIdentityNative(
        req: AetherWarpKeyRequest,
        activeSocksPort: Int = 0,
        onLogLine: (String) -> Unit = {}
    ): AetherNativeRegisterResult = withContext(Dispatchers.IO) {
        val exe = getAetherExe()
        if (!exe.isFile || exe.length() < 500_000L) {
            return@withContext AetherNativeRegisterResult(false, "aether.exe is not installed (click Install Aether Core first)")
        }
        val stageDir = File(AppPaths.appDataDir, "aether-reg-stage-${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            val args = mutableListOf(exe.absolutePath, "--register", req.identity.registerFlag)
            val apiAddr = req.apiAddress.takeUnless { it.equals("Default", true) }?.trim().orEmpty()
            val apiSni = req.apiSni.takeUnless { it.equals("Default", true) }?.trim().orEmpty()
            val apiHost = req.apiHost.takeUnless { it.equals("Default", true) }?.trim().orEmpty()
            val upstreamPort = if (req.useActiveProxyUpstream && activeSocksPort in 1024..65535) activeSocksPort else 0

            if (apiAddr.isNotEmpty()) {
                args.addAll(listOf("--api-address", if (apiAddr.contains(":")) apiAddr else "$apiAddr:443"))
            }
            if (apiSni.isNotEmpty()) args.addAll(listOf("--api-sni", apiSni))
            if (apiHost.isNotEmpty()) args.addAll(listOf("--api-host", apiHost))
            if (req.fragmentClientHello) {
                args.add("--fragment")
                args.addAll(listOf("--fragment-size", req.fragmentSize.trim().ifBlank { "2-5" }))
                args.addAll(listOf("--fragment-delay", req.fragmentDelay.trim().ifBlank { "5-15" }))
            }
            if (req.echEnabled) {
                args.addAll(listOf("--ech", "auto"))
                if (req.echDns.isNotBlank()) args.addAll(listOf("--ech-dns", req.echDns.trim()))
                if (req.echDomain.isNotBlank()) args.addAll(listOf("--ech-domain", req.echDomain.trim()))
            }
            appendFingerprintFlags(args, req.fingerprint)
            if (upstreamPort > 0) args.addAll(listOf("--upstream", "socks5://127.0.0.1:$upstreamPort"))

            AppLogger.info("Aether-Reg", "Running: aether.exe ${args.drop(1).joinToString(" ")}")
            val pb = ProcessBuilder(args)
            configureProcessEnvironment(pb, keysDir = stageDir)
            pb.redirectErrorStream(true)

            val proc = pb.start()
            val readySeen = AtomicBoolean(false)
            val linesBuf = Collections.synchronizedList(mutableListOf<String>())
            val reader = Thread {
                runCatching {
                    proc.inputStream.bufferedReader(Charsets.UTF_8).useLines { seq ->
                        seq.forEach { raw ->
                            val line = raw.trim()
                            if (line.isNotEmpty()) {
                                AppLogger.core("Aether-Reg", line)
                                linesBuf.add(line)
                                if (linesBuf.size > 30) linesBuf.removeAt(0)
                                onLogLine(line)
                                if (line.contains("identities ready", true) || line.contains("registered", true)) {
                                    readySeen.set(true)
                                }
                            }
                        }
                    }
                }
            }.apply { isDaemon = true; start() }

            val finished = proc.waitFor(45L, TimeUnit.SECONDS)
            if (!finished) killProcessTree(proc)
            runCatching { reader.join(1000L) }

            val stagedTomls = stageDir.listFiles()?.filter { it.isFile && it.name.endsWith(".toml", true) && it.length() > 40L }.orEmpty()
            val exitOk = finished && proc.exitValue() == 0
            if ((readySeen.get() || exitOk) && stagedTomls.isNotEmpty()) {
                var moved = 0
                for (src in stagedTomls) {
                    val dst = File(AppPaths.aetherDataDir, src.name)
                    runCatching { src.copyTo(dst, overwrite = true); moved++ }
                }
                val viaTag = if (upstreamPort > 0) "Proxy:$upstreamPort" else "Direct+Frag"
                AetherNativeRegisterResult(
                    true,
                    "Registered ${req.identity.label} identity in Aether Core ($moved .toml file(s) • $viaTag)",
                    linesBuf.takeLast(5).joinToString("\n")
                )
            } else {
                val errLine = linesBuf.lastOrNull {
                    it.contains("ERROR", true) || it.contains("WARN", true) || it.contains("failed", true)
                } ?: linesBuf.lastOrNull().orEmpty()
                AetherNativeRegisterResult(
                    false,
                    "Registration failed for ${req.identity.label}${if (errLine.isNotBlank()) ": ${errLine.take(100)}" else ""}",
                    linesBuf.takeLast(6).joinToString("\n")
                )
            }
        } catch (e: Throwable) {
            AetherNativeRegisterResult(false, "Registration error: ${e.message}")
        } finally {
            runCatching { stageDir.deleteRecursively() }
        }
    }

    /** Pure JVM X25519 + Cloudflare WARP API registration (for raw WireGuard key export/fallback). */
    suspend fun fetchWarpCredentialsDirect(req: AetherWarpKeyRequest, activeSocksPort: Int = 0): AetherWarpAccount =
        withContext(Dispatchers.IO) {
            val isMasque = req.identity != AetherKeyIdentity.WIREGUARD
            val defaultHost = if (isMasque) "162.159.198.74" else "162.159.192.1"
            val defaultPort = if (isMasque) 443 else 2408
            val defaultPeerPub = "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo="
            val (privB64, pubB64) = generateKeyPairBase64()
            val targetHost = req.apiHost.takeUnless { it.equals("Default", true) }?.trim().orEmpty().ifBlank { "api.cloudflareclient.com" }

            val payload = buildWarpRegPayload(pubB64)
            val media = "application/json; charset=UTF-8".toMediaType()
            val proxies = buildList {
                if (req.useActiveProxyUpstream && activeSocksPort in 1024..65535) {
                    add(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", activeSocksPort)))
                }
                add(Proxy.NO_PROXY)
            }
            for (prx in proxies) {
                val client = OkHttpClient.Builder()
                    .proxy(prx)
                    .connectTimeout(6, TimeUnit.SECONDS)
                    .readTimeout(8, TimeUnit.SECONDS)
                    .dns(object : Dns {
                        override fun lookup(hostname: String): List<InetAddress> {
                            val ip = DnsCleanResolver.resolveCleanIpv4(hostname)
                            return runCatching { listOf(InetAddress.getByName(ip)) }.getOrElse { Dns.SYSTEM.lookup(hostname) }
                        }
                    })
                    .build()
                for (path in listOf("/v0a4005/reg", "/v0a2158/reg", "/v0/reg")) {
                    try {
                        val httpReq = Request.Builder()
                            .url("https://$targetHost$path")
                            .post(payload.toRequestBody(media))
                            .header("User-Agent", "okhttp/3.12.1")
                            .header("CF-Client-Version", "a-6.30-4005")
                            .header("Accept", "application/json")
                            .build()
                        client.newCall(httpReq).execute().use { resp ->
                            if (resp.isSuccessful) {
                                val parsed = parseWarpRegJson(resp.body?.string().orEmpty(), privB64, defaultHost, defaultPort)
                                if (parsed != null) {
                                    AppLogger.success("Aether-KeyGen", "Registered live Cloudflare WARP key (Reserved=${parsed.reservedBytes})")
                                    return@withContext parsed
                                }
                            }
                        }
                    } catch (_: Throwable) {
                    }
                }
            }
            AetherWarpAccount(
                privateKey = "", peerPublicKey = defaultPeerPub, tunnelAddresses = "172.16.0.2/32",
                reservedBytes = "", endpointHost = defaultHost, endpointPort = defaultPort,
                isOnlineRegistered = false, statusMessage = "Could not reach Cloudflare WARP API (try with active proxy)"
            )
        }

    // ==================== TOOL 2: DUAL ENDPOINT SCANNER ====================

    fun cancelEndpointScan() {
        endpointScanCancel.set(true)
        activeScanSockets.toList().forEach { runCatching { it.close() } }
        activeScanSockets.clear()
        activeScanProcess?.let { p ->
            activeScanProcess = null
            killProcessTree(p)
        }
    }

    /** Fast Multi-Threaded Cloudflare MASQUE/TLS & WARP Endpoint Scanner (IPv4 / IPv6 / Dual). */
    suspend fun scanCloudflareEndpoints(
        options: AetherScanOptions,
        isH2OrMasque: Boolean = true,
        sni: String = "www.cloudflare.com",
        maxCandidates: Int = 0,
        onProgress: (tested: Int, total: Int, found: Int) -> Unit = { _, _, _ -> }
    ): AetherScanResult = withContext(Dispatchers.IO) {
        endpointScanCancel.set(false)
        saveScanOptions(options)

        val probeTimeout = when (options.scanMode.lowercase()) {
            "fast" -> 950
            "validated", "ironclad" -> 1600
            else -> 1200
        }
        val pairs = buildCandidateEndpointPairs(options.ipVersion, isH2OrMasque, options.scanMode, maxCandidates)
        val total = pairs.size
        val targetMinHits = if (total >= 80) 24 else 16

        val hits = ConcurrentLinkedQueue<Triple<String, Int, Long>>()
        val tested = AtomicInteger(0)
        val firstErr = AtomicReference("")
        val latch = CountDownLatch(total)
        val pool = Executors.newFixedThreadPool(16)

        for ((ip, port) in pairs) {
            pool.execute {
                try {
                    if (endpointScanCancel.get() || hits.size >= targetMinHits) return@execute
                    val rtt = probeSingleEndpoint(ip, port, isH2OrMasque, sni, options.scanMode, probeTimeout) { err ->
                        firstErr.compareAndSet("", err)
                    }
                    if (rtt > 0L) hits.add(Triple(ip, port, rtt))
                } finally {
                    val d = tested.incrementAndGet()
                    if (d % 2 == 0 || d == total) onProgress(d, total, hits.size)
                    latch.countDown()
                }
            }
        }
        val waitMs = (total * 140L).coerceIn(4500L, 18000L)
        runCatching { latch.await(waitMs, TimeUnit.MILLISECONDS) }
        runCatching { pool.shutdownNow() }
        activeScanSockets.toList().forEach { runCatching { it.close() } }
        activeScanSockets.clear()

        val sorted = hits.toList().distinctBy { it.first }.sortedBy { it.third }
        val win = sorted.firstOrNull()
        if (win != null) {
            synchronized(recentlyPickedIps) {
                recentlyPickedIps.add(win.first)
                if (recentlyPickedIps.size > 16) recentlyPickedIps.removeAt(0)
            }
            saveLastGoodEndpoint(win.first, win.second)
            val disp = formatEndpointDisplay(win.first, win.second)
            val topList = sorted.take(20).map { (ipStr, pNum, ms) -> formatEndpointDisplay(ipStr, pNum) to ms }
            val protoTag = if (isH2OrMasque) "MASQUE/TLS" else "WARP-UDP"
            AppLogger.success("Aether-Scan", "Found ${sorted.size} $protoTag endpoints ($total tested) • #1: $disp (${win.third}ms)")
            AetherScanResult(
                ip = win.first,
                port = win.second,
                rttMs = win.third,
                validated = options.scanMode.equals("Validated", true) || options.scanMode.equals("Ironclad", true),
                message = "Found ${sorted.size} $protoTag endpoints • #1: $disp (${win.third}ms)",
                topEndpoints = topList
            )
        } else {
            val fbIp = if (options.ipVersion.equals("IPv6", true)) "2606:4700:103::1" else if (isH2OrMasque) "162.159.198.74" else "162.159.192.1"
            val fbPort = if (isH2OrMasque) 443 else 2408
            val errTxt = firstErr.get().take(64)
            AetherScanResult(fbIp, fbPort, -1L, false, "Scan got 0 hits${if (errTxt.isNotBlank()) " [$errTxt]" else ""}")
        }
    }

    /** Native `aether.exe` Deep Scanner (`--no-quick-reconnect`), extracting verified gateway + 2-hop inner endpoint. */
    suspend fun scanWithNativeCore(
        parsed: ParsedConfig,
        timeoutSeconds: Long = 50L,
        onLogLine: (String) -> Unit = {}
    ): AetherNativeScanResult = withContext(Dispatchers.IO) {
        endpointScanCancel.set(false)
        val exe = getAetherExe()
        if (!exe.isFile || exe.length() < 500_000L) {
            return@withContext AetherNativeScanResult(false, message = "aether.exe is not installed")
        }
        val cleanForScan = parsed.copy(server = "auto", port = 0, aetherInnerEndpoint = "", aetherTorMode = "off", aetherPsiphonMode = "off", aetherCommand = "")
        val cliArgs = buildAetherCliArgs(cleanForScan, getSavedScanOptions(), baseBindPort = 18831).toMutableList()
        cliArgs.removeAll { it == "--quick-reconnect" }
        if ("--no-quick-reconnect" !in cliArgs) cliArgs.add("--no-quick-reconnect")

        val reMasque = Regex("""selected MASQUE gateway (\S+)""")
        val reWg = Regex("""selected WireGuard endpoint (\S+)""")
        val reWiw = Regex("""using cloudflare edge (\S+) \(outer\) and (\S+) \(inner\)""")
        val reMim = Regex("""masque-in-masque ready: (\S+) \(outer\) and (\S+) \(inner\)""")
        val reGool = Regex("""gool ready: masque (\S+) carries wireguard (\S+)""")
        val reSniSwitch = Regex("""switching to it.*?([a-zA-Z0-9.-]+\.[a-zA-Z]{2,})""")

        var foundOuter = ""
        var foundInner = ""
        var switchedSni = ""
        val tail = mutableListOf<String>()
        var proc: Process? = null
        try {
            val pb = ProcessBuilder(listOf(exe.absolutePath) + cliArgs)
            configureProcessEnvironment(pb, parsed = cleanForScan)
            pb.redirectErrorStream(true)
            proc = pb.start()
            activeScanProcess = proc

            val deadline = System.currentTimeMillis() + timeoutSeconds * 1000L
            val reader = proc.inputStream.bufferedReader(Charsets.UTF_8)
            while (!endpointScanCancel.get() && System.currentTimeMillis() < deadline) {
                val line = runCatching { reader.readLine() }.getOrNull() ?: break
                val t = line.trim()
                if (t.isEmpty()) continue
                AppLogger.core("Aether-DeepScan", t)
                tail.add(t)
                if (tail.size > 20) tail.removeAt(0)
                onLogLine(t)

                reSniSwitch.find(t)?.let { switchedSni = it.groupValues[1] }
                reMasque.find(t)?.let { foundOuter = it.groupValues[1]; break }
                reWg.find(t)?.let { foundOuter = it.groupValues[1]; break }
                reWiw.find(t)?.let { foundOuter = it.groupValues[1]; foundInner = it.groupValues[2]; break }
                reMim.find(t)?.let { foundOuter = it.groupValues[1]; foundInner = it.groupValues[2]; break }
                reGool.find(t)?.let { foundOuter = it.groupValues[1]; foundInner = it.groupValues[2]; break }
            }

            if (foundOuter.isNotBlank()) {
                val host = foundOuter.substringBeforeLast(":").removeSurrounding("[", "]")
                val port = foundOuter.substringAfterLast(":").toIntOrNull() ?: 443
                saveLastGoodEndpoint(host, port)
                val innerNote = if (foundInner.isNotBlank()) " + Inner: $foundInner" else ""
                val sniNote = if (switchedSni.isNotBlank()) " • SNI: $switchedSni" else ""
                AetherNativeScanResult(true, foundOuter, foundInner, switchedSni, "Aether Deep Scan OK: $foundOuter$innerNote$sniNote")
            } else {
                val hint = tail.lastOrNull { it.contains("ERROR", true) || it.contains("WARN", true) }.orEmpty()
                val msg = if (endpointScanCancel.get()) "Scan cancelled"
                else "No active gateway found${if (hint.isNotBlank()) " (${hint.take(80)})" else ""}"
                AetherNativeScanResult(false, message = msg)
            }
        } catch (e: Throwable) {
            AetherNativeScanResult(false, message = "Deep scan error: ${e.message}")
        } finally {
            activeScanProcess = null
            if (proc != null) killProcessTree(proc)
        }
    }

    // ==================== TOOL 3: REAL SOCKS5 HTTP 204 TUNNEL DELAY TESTER ====================

    suspend fun measureRealTunnelPing(parsed: ParsedConfig, budgetMs: Long = 16_000L): Pair<Long, String> =
        withContext(Dispatchers.IO) {
            val activePort = _runtimeState.value.activeSocksPort
            if (isRunning && activePort in 1024..65535) {
                val ms = measureRealSocks5Http204(activePort, 4500)
                return@withContext if (ms > 0L) ms to "Active Aether tunnel HTTP 204 delay: ${ms}ms"
                else -1L to "Active Aether tunnel did not answer HTTP 204"
            }
            val exe = getAetherExe()
            if (!exe.isFile || exe.length() < 500_000L) {
                return@withContext -1L to "aether.exe is not installed"
            }
            val testBind = 18832
            val targetPort = resolveTargetSocksPort(parsed, testBind)
            val cliArgs = buildAetherCliArgs(parsed, getSavedScanOptions(), baseBindPort = testBind)
            val needsPsi = "--psiphon" in cliArgs || "--psiphon-only" in cliArgs
            val psiReady = AtomicBoolean(!needsPsi)
            var proc: Process? = null
            try {
                val pb = ProcessBuilder(listOf(exe.absolutePath) + cliArgs)
                configureProcessEnvironment(pb, parsed = parsed)
                pb.redirectErrorStream(true)
                proc = pb.start()
                Thread {
                    runCatching {
                        proc.inputStream.bufferedReader(Charsets.UTF_8).useLines { seq ->
                            seq.forEach { if (it.contains("psiphon is ready", true)) psiReady.set(true) }
                        }
                    }
                }.apply { isDaemon = true; start() }

                val t0 = System.currentTimeMillis()
                val up = waitForSocks5Greeting(proc, targetPort, (budgetMs - 3500L).coerceAtLeast(5000L), needsPsi, psiReady)
                if (!up) return@withContext -1L to "Test tunnel did not initialize within ${budgetMs / 1000}s"
                val rem = (budgetMs - (System.currentTimeMillis() - t0)).coerceIn(2000L, 5000L).toInt()
                val rtt = measureRealSocks5Http204(targetPort, rem)
                if (rtt > 0L) rtt to "Real Aether tunnel HTTP 204 delay: ${rtt}ms"
                else -1L to "Tunnel opened SOCKS5 but HTTP 204 probe failed"
            } catch (e: Throwable) {
                -1L to "Tunnel test error: ${e.message}"
            } finally {
                if (proc != null) killProcessTree(proc)
            }
        }

    // ==================== TOOL 4: ECH TYPE-65 CONFIG FETCHER ====================

    suspend fun fetchEchConfigBase64(echDomain: String = "cloudflare-ech.com", timeoutMs: Int = 2500): String? =
        withContext(Dispatchers.IO) {
            val domain = echDomain.trim().trim('.').ifBlank { "cloudflare-ech.com" }
            // 1. Direct UDP DNS Type-65 (HTTPS RR)
            var sock: DatagramSocket? = null
            try {
                val out = ByteArrayOutputStream(128)
                val txId = secureRandom.nextInt(0xFFFF).coerceAtLeast(1)
                out.write((txId ushr 8) and 0xFF); out.write(txId and 0xFF)
                out.write(0x01); out.write(0x00); out.write(0x00); out.write(0x01)
                out.write(0x00); out.write(0x00); out.write(0x00); out.write(0x00); out.write(0x00); out.write(0x00)
                for (part in domain.split(".")) {
                    if (part.isNotEmpty()) {
                        val b = part.toByteArray(Charsets.US_ASCII)
                        out.write(b.size); out.write(b)
                    }
                }
                out.write(0x00); out.write(0x00); out.write(65); out.write(0x00); out.write(1)
                val pkt = out.toByteArray()
                sock = DatagramSocket().apply { soTimeout = timeoutMs }
                sock.send(DatagramPacket(pkt, pkt.size, InetAddress.getByName("1.1.1.1"), 53))
                val recv = ByteArray(2048)
                val rp = DatagramPacket(recv, recv.size)
                sock.receive(rp)
                if (rp.length > 24) {
                    val anCount = ((recv[6].toInt() and 0xFF) shl 8) or (recv[7].toInt() and 0xFF)
                    if (anCount > 0) return@withContext Base64.getEncoder().encodeToString(recv.copyOfRange(0, rp.length))
                }
            } catch (_: Throwable) {
            } finally {
                runCatching { sock?.close() }
            }

            // 2. DoH JSON Fallback (1.1.1.1 / 8.8.8.8)
            val enc = URLEncoder.encode(domain, "UTF-8")
            for (u in listOf("https://1.1.1.1/dns-query?name=$enc&type=65", "https://8.8.8.8/resolve?name=$enc&type=65")) {
                var conn: HttpsURLConnection? = null
                try {
                    conn = (java.net.URI(u).toURL().openConnection() as HttpsURLConnection).apply {
                        connectTimeout = timeoutMs
                        readTimeout = timeoutMs
                        setRequestProperty("Accept", "application/dns-json")
                    }
                    if (conn.responseCode in 200..299) {
                        val body = conn.inputStream.bufferedReader().use { it.readText() }
                        if (body.contains("ech=", true) || body.contains("\"type\":65") || body.contains("\"type\": 65")) {
                            val echVal = body.substringAfter("ech=", "").substringBefore("\"").substringBefore(" ").trim()
                            return@withContext echVal.ifBlank { "ech-verified-$domain" }
                        }
                    }
                } catch (_: Throwable) {
                } finally {
                    runCatching { conn?.disconnect() }
                }
            }
            null
        }

    // ==================== TOOL 5: TOR MOAT & BRIDGE VALIDATOR ====================

    fun parseAndValidateTorBridges(rawText: String?): TorBridgeParseSummary {
        val clean = mutableListOf<String>()
        val counts = linkedMapOf<String, Int>()
        val knownPts = setOf("obfs4", "snowflake", "webtunnel", "meek_lite", "obfs3", "obfs2", "scramblesuit")
        rawText.orEmpty().lines().forEach { rawLine ->
            var line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEach
            if (line.startsWith("Bridge ", ignoreCase = true)) line = line.substring(7).trim()
            if (line.isEmpty()) return@forEach
            val tok = line.substringBefore(' ').lowercase()
            val kind = when {
                tok in knownPts -> tok
                tok.contains(":") -> "plain"
                else -> return@forEach
            }
            if (line !in clean) {
                clean.add(line)
                counts[kind] = (counts[kind] ?: 0) + 1
            }
        }
        return TorBridgeParseSummary(clean, counts)
    }

    suspend fun fetchTorMoatBridges(countryCode: String = "ir", activeSocksPort: Int = 0): Pair<List<String>, String> =
        withContext(Dispatchers.IO) {
            val cc = countryCode.trim().lowercase().takeIf { Regex("^[a-z]{2}$").matches(it) } ?: "ir"
            val bodyJson = JSONObject().apply {
                put("country", cc)
                put("transports", JSONArray().apply { put("webtunnel"); put("obfs4"); put("snowflake") })
            }.toString()
            val media = "application/vnd.api+json; charset=utf-8".toMediaType()
            val proxies = buildList {
                if (activeSocksPort in 1024..65535) add(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", activeSocksPort)))
                add(Proxy.NO_PROXY)
            }
            val urls = listOf(
                "https://bridges.torproject.org/moat/circumvention/settings",
                "https://bridges.torproject.org/moat/circumvention/defaults"
            )
            var lastErr = ""
            for (prx in proxies) {
                val client = OkHttpClient.Builder()
                    .proxy(prx)
                    .connectTimeout(7, TimeUnit.SECONDS)
                    .readTimeout(10, TimeUnit.SECONDS)
                    .build()
                for (u in urls) {
                    try {
                        val rb = Request.Builder()
                            .url(u)
                            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0")
                            .header("Accept", "application/vnd.api+json, application/json")
                        val req = if (u.endsWith("/defaults")) rb.get().build() else rb.post(bodyJson.toRequestBody(media)).build()
                        client.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful) {
                                lastErr = "HTTP ${resp.code}"
                                return@use
                            }
                            val root = JSONObject(resp.body?.string().orEmpty())
                            val settings = root.optJSONArray("settings") ?: return@use
                            val collected = mutableListOf<String>()
                            for (i in 0 until settings.length()) {
                                val bridges = settings.optJSONObject(i)?.optJSONObject("bridges")?.optJSONArray("bridge_strings") ?: continue
                                for (j in 0 until bridges.length()) {
                                    val line = bridges.optString(j, "").trim()
                                    if (line.isNotEmpty() && line !in collected) collected.add(line)
                                }
                            }
                            if (collected.isNotEmpty()) {
                                val sum = parseAndValidateTorBridges(collected.joinToString("\n"))
                                val via = if (prx != Proxy.NO_PROXY) "Proxy" else "Direct"
                                val msg = "Fetched ${sum.total} fresh Tor bridge(s) from Moat ($cc • $via)"
                                AppLogger.success("Aether-Tor", msg)
                                return@withContext sum.cleanLines to msg
                            }
                        }
                    } catch (e: Throwable) {
                        lastErr = e.message?.take(60) ?: e.javaClass.simpleName
                    }
                }
            }
            emptyList<String>() to "Tor Moat fetch failed (${lastErr.ifBlank { "blocked/timeout" }}); use + Snowflake button"
        }

    // ==================== TOOL 6: PSIPHON CDN FRONTING SCANNER ====================

    suspend fun scanPsiphonCdnFrontingIps(maxCandidates: Int = 24): Pair<List<String>, String> =
        withContext(Dispatchers.IO) {
            val hits = CleanIpScanner.scanCleanIps(
                providerName = "Cloudflare",
                port = 443,
                candidateCount = maxCandidates.coerceAtLeast(16)
            ) { _, _, _ -> }
            val ips = hits.take(8).map { it.ip }
            val msg = if (ips.isNotEmpty()) {
                "Found ${hits.size} clean CDN fronting IPs (#1: ${hits.first().ip} • ${hits.first().avgRttMs}ms [${hits.first().colo}])"
            } else {
                "No clean CDN fronting IPs responded"
            }
            ips to msg
        }

    // ==================== INTERNAL HELPERS ====================

    private fun isNonMasqueCloudflareWebIp(host: String): Boolean {
        val h = host.trim().lowercase().removeSurrounding("[", "]")
        if (h.isEmpty()) return false
        if (h.startsWith("104.") || h.startsWith("172.64.") || h.startsWith("172.67.") || h.startsWith("1.1.1.") || h.startsWith("1.0.0.")) return true
        if (h.startsWith("2606:4700:4700:") || h.startsWith("2606:4700:303") || h.startsWith("2606:4700:10:") || h.startsWith("2606:4700:20:")) return true
        return false
    }

    private fun formatEndpointArg(raw: String, defaultPort: Int): String? {
        val t = raw.trim()
        if (t.isEmpty() || isBlankOrAutoHost(t)) return null
        if (t.startsWith("[")) return if (t.contains("]:")) t else "$t:$defaultPort"
        val colons = t.count { it == ':' }
        return when {
            colons == 0 -> "$t:$defaultPort"
            colons == 1 -> t
            else -> "[$t]:$defaultPort"
        }
    }

    private fun formatEndpointDisplay(ip: String, port: Int): String {
        val clean = ip.trim().removeSurrounding("[", "]")
        return if (clean.contains(":")) "[$clean]:$port" else "$clean:$port"
    }

    private fun tokenizeCustomCommand(command: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var quote: Char? = null
        var i = 0
        while (i < command.length) {
            val c = command[i]
            when {
                quote != null -> {
                    if (c == quote) quote = null
                    else if (c == '\\' && quote == '"' && i + 1 < command.length) cur.append(command[++i])
                    else cur.append(c)
                }
                c == '\'' || c == '"' -> quote = c
                c.isWhitespace() -> if (cur.isNotEmpty()) { out.add(cur.toString()); cur.clear() }
                else -> cur.append(c)
            }
            i++
        }
        if (cur.isNotEmpty()) out.add(cur.toString())
        val first = out.firstOrNull()?.lowercase()
        return if (first == "aether" || first == "aether.exe") out.drop(1) else out
    }

    private fun answersSocks5Greeting(port: Int): Boolean {
        var s: Socket? = null
        return try {
            s = Socket()
            s.connect(InetSocketAddress("127.0.0.1", port), 180)
            s.soTimeout = 250
            s.getOutputStream().apply { write(byteArrayOf(0x05, 0x01, 0x00)); flush() }
            val resp = ByteArray(2)
            val r = s.getInputStream().read(resp, 0, 2)
            r == 2 && resp[0] == 0x05.toByte() && resp[1] == 0x00.toByte()
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { s?.close() }
        }
    }

    private fun waitForSocks5Greeting(
        proc: Process,
        port: Int,
        maxWaitMs: Long,
        needsPsiphonWord: Boolean,
        psiphonWordSeen: AtomicBoolean
    ): Boolean {
        val start = System.currentTimeMillis()
        while (proc.isAlive && (System.currentTimeMillis() - start) < maxWaitMs) {
            if ((!needsPsiphonWord || psiphonWordSeen.get()) && answersSocks5Greeting(port)) return true
            runCatching { Thread.sleep(180) }
        }
        return false
    }

    private fun readExact(inp: InputStream, len: Int): ByteArray? {
        if (len <= 0 || len > 512) return null
        val buf = ByteArray(len)
        var off = 0
        while (off < len) {
            val r = inp.read(buf, off, len - off)
            if (r <= 0) return null
            off += r
        }
        return buf
    }

    private fun readHttpHeader(inp: InputStream): String? {
        val sb = StringBuilder(256)
        var state = 0
        var count = 0
        while (count < 4096) {
            val b = inp.read()
            if (b < 0) return if (sb.isNotEmpty()) sb.toString() else null
            sb.append(b.toChar()); count++
            state = when (state) {
                0 -> if (b == 13) 1 else 0
                1 -> if (b == 10) 2 else if (b == 13) 1 else 0
                2 -> if (b == 13) 3 else 0
                3 -> if (b == 10) 4 else if (b == 13) 1 else 0
                else -> 4
            }
            if (state == 4) return sb.toString()
        }
        return sb.toString()
    }

    fun measureRealSocks5Http204(socksPort: Int, timeoutMs: Int = 4000): Long {
        if (socksPort !in 1024..65535) return -1L
        for (host in listOf("www.gstatic.com", "cp.cloudflare.com")) {
            var sock: Socket? = null
            try {
                sock = Socket().apply { soTimeout = timeoutMs; tcpNoDelay = true }
                sock.connect(InetSocketAddress("127.0.0.1", socksPort), 700)
                val out = sock.getOutputStream()
                val inp = sock.getInputStream()
                out.write(byteArrayOf(0x05, 0x01, 0x00)); out.flush()
                val g = readExact(inp, 2) ?: continue
                if (g[0] != 0x05.toByte() || g[1] != 0x00.toByte()) continue

                val hBytes = host.toByteArray(Charsets.US_ASCII)
                val req = ByteArray(4 + 1 + hBytes.size + 2)
                req[0] = 0x05; req[1] = 0x01; req[2] = 0x00; req[3] = 0x03
                req[4] = hBytes.size.toByte()
                System.arraycopy(hBytes, 0, req, 5, hBytes.size)
                req[5 + hBytes.size] = 0x00; req[6 + hBytes.size] = 80.toByte()
                out.write(req); out.flush()

                val rep = readExact(inp, 4) ?: continue
                if (rep[0] != 0x05.toByte() || rep[1] != 0x00.toByte()) continue
                when (rep[3].toInt() and 0xFF) {
                    0x01 -> readExact(inp, 6) ?: continue
                    0x04 -> readExact(inp, 18) ?: continue
                    0x03 -> { val dl = inp.read(); if (dl <= 0) continue; readExact(inp, dl + 2) ?: continue }
                    else -> continue
                }

                val httpReq = "GET /generate_204 HTTP/1.1\r\nHost: $host\r\nUser-Agent: KeepConnect/1.2\r\nConnection: close\r\n\r\n"
                val t0 = System.nanoTime()
                out.write(httpReq.toByteArray(Charsets.US_ASCII)); out.flush()
                val hdr = readHttpHeader(inp) ?: continue
                val firstLine = hdr.lineSequence().firstOrNull().orEmpty()
                if (firstLine.startsWith("HTTP/1.") && (firstLine.contains(" 204") || firstLine.contains(" 200") || firstLine.contains(" 301") || firstLine.contains(" 302"))) {
                    return ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)
                }
            } catch (_: Throwable) {
            } finally {
                runCatching { sock?.close() }
            }
        }
        return -1L
    }

    private fun buildCandidateEndpointPairs(ipVersion: String, isH2OrMasque: Boolean, scanMode: String, customMax: Int): List<Pair<String, Int>> {
        val v4Pairs = mutableListOf<Pair<String, Int>>()
        val v6Pairs = mutableListOf<Pair<String, Int>>()
        val useV4 = !ipVersion.equals("IPv6", true)
        val useV6 = ipVersion.equals("IPv6", true) || ipVersion.equals("IPv4/IPv6", true)
        val maxLimit = if (customMax > 0) customMax.coerceIn(12, 160) else when (scanMode.lowercase()) {
            "fast" -> 32
            "validated", "ironclad" -> 72
            else -> 48
        }
        val recentSet = synchronized(recentlyPickedIps) { recentlyPickedIps.toSet() }
        if (useV4) {
            val subnets = if (isH2OrMasque) MASQUE_IPV4_SUBNETS else WARP_UDP_SUBNETS
            val rounds = ((maxLimit / subnets.size.coerceAtLeast(1)) + 3).coerceIn(3, 12)
            repeat(rounds) {
                for (sub in subnets.shuffled(secureRandom)) {
                    val oct = secureRandom.nextInt(250) + 2
                    val port = if (isH2OrMasque) 443 else WARP_UDP_PORTS[secureRandom.nextInt(WARP_UDP_PORTS.size)]
                    v4Pairs.add("$sub.$oct" to port)
                }
            }
        }
        if (useV6) {
            val seeds = if (isH2OrMasque) CANDIDATE_IPV6_MASQUE_GATEWAYS else CANDIDATE_IPV6_WARP_GATEWAYS
            seeds.shuffled(secureRandom).forEach { v6Pairs.add(it to if (isH2OrMasque) 443 else 2408) }
        }
        fun pickFresh(pool: List<Pair<String, Int>>, limit: Int): List<Pair<String, Int>> {
            val dist = pool.distinct()
            val fresh = dist.filterNot { it.first in recentSet }.shuffled(secureRandom)
            return (if (fresh.size >= limit) fresh else dist.shuffled(secureRandom)).take(limit)
        }
        return when {
            useV4 && useV6 -> (pickFresh(v4Pairs, (maxLimit * 2) / 3) + pickFresh(v6Pairs, maxLimit / 3)).take(maxLimit)
            useV6 -> pickFresh(v6Pairs, maxLimit)
            else -> pickFresh(v4Pairs, maxLimit)
        }
    }

    private fun probeSingleEndpoint(
        ip: String,
        port: Int,
        isH2OrTls: Boolean,
        sni: String,
        scanMode: String,
        timeoutMs: Int,
        onError: (String) -> Unit
    ): Long {
        val cleanIp = ip.trim().removeSurrounding("[", "]")
        if (!isH2OrTls) {
            // Lightweight UDP reachability probe (QUIC/WG initial datagram RTT)
            var ds: DatagramSocket? = null
            return try {
                ds = DatagramSocket().apply { soTimeout = timeoutMs }
                activeScanSockets.add(ds)
                val probe = ByteArray(48).also { secureRandom.nextBytes(it); it[0] = 0x01; it[1] = 0x00; it[2] = 0x00; it[3] = 0x00 }
                val t0 = System.nanoTime()
                ds.send(DatagramPacket(probe, probe.size, InetAddress.getByName(cleanIp), port))
                val recv = ByteArray(256)
                ds.receive(DatagramPacket(recv, recv.size))
                ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)
            } catch (_: Throwable) {
                // Fallback TCP 443 check on Cloudflare WARP edge IP when ISP drops unauthenticated WG probe
                var s: Socket? = null
                try {
                    s = Socket().apply { tcpNoDelay = true }
                    activeScanSockets.add(s)
                    val t0 = System.nanoTime()
                    s.connect(InetSocketAddress(InetAddress.getByName(cleanIp), 443), timeoutMs)
                    ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)
                } catch (e2: Throwable) {
                    onError(e2.javaClass.simpleName)
                    -1L
                } finally {
                    s?.let { activeScanSockets.remove(it); runCatching { it.close() } }
                }
            } finally {
                ds?.let { activeScanSockets.remove(it); runCatching { it.close() } }
            }
        }

        val validatedMode = scanMode.equals("Validated", true) || scanMode.equals("Ironclad", true)
        var rawSock: Socket? = null
        var sslSock: SSLSocket? = null
        return try {
            val peerSni = resolveEffectiveMasqueSni(sni)
            val t0 = System.nanoTime()
            rawSock = Socket().apply { tcpNoDelay = true }
            activeScanSockets.add(rawSock)
            rawSock.connect(InetSocketAddress(InetAddress.getByName(cleanIp), port), timeoutMs)
            rawSock.soTimeout = timeoutMs
            val factory = SSLContext.getDefault().socketFactory as SSLSocketFactory
            sslSock = factory.createSocket(rawSock, peerSni, port, true) as SSLSocket
            activeScanSockets.add(sslSock)
            val params = sslSock.sslParameters
            params.applicationProtocols = if (validatedMode) arrayOf("http/1.1", "h2") else arrayOf("h2", "http/1.1")
            runCatching { params.serverNames = listOf(SNIHostName(peerSni)) }
            sslSock.sslParameters = params
            sslSock.startHandshake()
            if (!isVerifiedCloudflareOrSniCert(sslSock.session.peerCertificates, peerSni)) return -1L
            if (validatedMode) {
                val req = "HEAD / HTTP/1.1\r\nHost: $peerSni\r\nUser-Agent: KeepConnect/1.2\r\nConnection: close\r\n\r\n"
                sslSock.outputStream.write(req.toByteArray(Charsets.US_ASCII))
                sslSock.outputStream.flush()
                val buf = ByteArray(64)
                val r = sslSock.inputStream.read(buf)
                if (r <= 0 || !String(buf, 0, r, Charsets.US_ASCII).startsWith("HTTP/")) return -1L
            }
            ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)
        } catch (e: Throwable) {
            onError(e.message?.take(48) ?: e.javaClass.simpleName)
            -1L
        } finally {
            sslSock?.let { activeScanSockets.remove(it); runCatching { it.close() } }
            rawSock?.let { activeScanSockets.remove(it); runCatching { it.close() } }
        }
    }

    private fun isVerifiedCloudflareOrSniCert(certs: Array<Certificate>?, peerSni: String): Boolean {
        val leaf = certs?.firstOrNull() as? X509Certificate ?: return false
        val trusted = listOf("cloudflareclient.com", "cloudflare.com", "cloudflare.net", "cloudflare-dns.com", "cloudflaressl.com", "cloudflare-ech.com", "warp.plus")
        val sniLow = peerSni.trim().lowercase()
        fun matches(raw: String): Boolean {
            val n = raw.trim().lowercase().removePrefix("*.")
            if (n.isEmpty()) return false
            if (sniLow.isNotEmpty() && (sniLow == n || sniLow.endsWith(".$n"))) return true
            if (n.contains("cloudflare")) return true
            return trusted.any { n == it || n.endsWith(".$it") }
        }
        runCatching {
            leaf.subjectAlternativeNames?.forEach { entry ->
                val type = (entry.getOrNull(0) as? Number)?.toInt() ?: -1
                val value = entry.getOrNull(1)?.toString().orEmpty()
                if (type == 2 && matches(value)) return true
            }
        }
        val dn = runCatching { leaf.subjectX500Principal?.name.orEmpty() }.getOrDefault("")
        val cn = Regex("CN=([^,]+)", RegexOption.IGNORE_CASE).find(dn)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        return cn.isNotEmpty() && matches(cn)
    }

    private fun deriveX25519Pub(priv32: ByteArray): ByteArray {
        val p = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
        val a24 = BigInteger.valueOf(121665)
        val k = priv32.copyOf(32)
        k[0] = (k[0].toInt() and 248).toByte()
        k[31] = ((k[31].toInt() and 127) or 64).toByte()
        val rev = ByteArray(33)
        for (i in 0 until 32) rev[32 - i] = k[i]
        val scalar = BigInteger(rev)
        val x1 = BigInteger.valueOf(9)
        var x2 = BigInteger.ONE; var z2 = BigInteger.ZERO
        var x3 = x1; var z3 = BigInteger.ONE; var swap = 0
        for (t in 254 downTo 0) {
            val kt = if (scalar.testBit(t)) 1 else 0
            if ((swap xor kt) == 1) { val tx = x2; x2 = x3; x3 = tx; val tz = z2; z2 = z3; z3 = tz }
            swap = kt
            val a = x2.add(z2).mod(p); val aa = a.multiply(a).mod(p)
            val b = x2.subtract(z2).add(p).mod(p); val bb = b.multiply(b).mod(p)
            val e = aa.subtract(bb).add(p).mod(p)
            val c = x3.add(z3).mod(p); val d = x3.subtract(z3).add(p).mod(p)
            val da = d.multiply(a).mod(p); val cb = c.multiply(b).mod(p)
            x3 = da.add(cb).mod(p).let { it.multiply(it).mod(p) }
            z3 = x1.multiply(da.subtract(cb).add(p).mod(p).let { it.multiply(it).mod(p) }).mod(p)
            x2 = aa.multiply(bb).mod(p)
            z2 = e.multiply(aa.add(a24.multiply(e)).mod(p)).mod(p)
        }
        if (swap == 1) { val tx = x2; x2 = x3; x3 = tx; val tz = z2; z2 = z3; z3 = tz }
        val uOut = x2.multiply(z2.modPow(p.subtract(BigInteger.valueOf(2)), p)).mod(p)
        val be = uOut.toByteArray(); val outLe = ByteArray(32)
        for (i in be.indices) { val idx = be.size - 1 - i; if (idx in 0..31) outLe[idx] = be[i] }
        return outLe
    }

    fun generateKeyPairBase64(): Pair<String, String> {
        val priv = ByteArray(32).also { secureRandom.nextBytes(it) }
        priv[0] = (priv[0].toInt() and 248).toByte()
        priv[31] = ((priv[31].toInt() and 127) or 64).toByte()
        val pub = deriveX25519Pub(priv)
        return Base64.getEncoder().encodeToString(priv) to Base64.getEncoder().encodeToString(pub)
    }

    private fun buildWarpRegPayload(pubB64: String): String {
        val isoFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val fcmId = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(11).also { secureRandom.nextBytes(it) })
        val tokTail = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(24).also { secureRandom.nextBytes(it) })
        return JSONObject().apply {
            put("key", pubB64)
            put("install_id", fcmId)
            put("fcm_token", "$fcmId:APA91b$tokTail")
            put("tos", isoFmt.format(Date(System.currentTimeMillis() - 60_000L)))
            put("model", "Windows Desktop")
            put("serial_number", fcmId)
            put("type", "Android")
            put("os_version", "14")
            put("locale", "en_US")
            put("warp_enabled", true)
        }.toString()
    }

    private fun parseWarpRegJson(cleanBody: String, privB64: String, defHost: String, defPort: Int): AetherWarpAccount? {
        return try {
            val s = cleanBody.indexOf('{'); val e = cleanBody.lastIndexOf('}')
            if (s < 0 || e <= s) return null
            val root = JSONObject(cleanBody.substring(s, e + 1))
            val cfg = root.optJSONObject("config") ?: root
            val iface = cfg.optJSONObject("interface")?.optJSONObject("addresses")
            val v4 = iface?.optString("v4", "")?.trim().orEmpty().substringBefore("/").ifBlank { "172.16.0.2" }
            val v6 = iface?.optString("v6", "")?.trim().orEmpty().substringBefore("/")
            val addrs = if (v6.contains(":")) "$v4/32, $v6/128" else "$v4/32"
            val peerPub = cfg.optJSONArray("peers")?.optJSONObject(0)?.optString("public_key", "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=")
                .orEmpty().ifBlank { "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=" }
            val cid = cfg.optString("client_id", "").trim()
            val reserved = if (cid.isNotBlank()) {
                val b = Base64.getMimeDecoder().decode(cid)
                if (b.size >= 3) "${b[0].toInt() and 0xFF},${b[1].toInt() and 0xFF},${b[2].toInt() and 0xFF}" else "0,0,0"
            } else "0,0,0"
            AetherWarpAccount(
                privateKey = privB64, peerPublicKey = peerPub, tunnelAddresses = addrs,
                reservedBytes = reserved, endpointHost = defHost, endpointPort = defPort,
                isOnlineRegistered = true, statusMessage = "Registered live WARP key • Reserved: [$reserved] • IP: $v4"
            )
        } catch (_: Throwable) {
            null
        }
    }
}
