package com.keepconnect.pro.engine

import com.keepconnect.pro.model.AppLanguage
import com.keepconnect.pro.model.ServerNode
import com.keepconnect.pro.model.SubscriptionSource
import com.keepconnect.pro.parser.ConfigParser
import com.keepconnect.pro.platform.AppLogger
import com.keepconnect.pro.platform.DesktopPrefs
import com.keepconnect.pro.platform.GeoAndQrUtils
import com.keepconnect.pro.scanner.DnsCleanResolver
import com.keepconnect.pro.scanner.FreeConfigFinder
import com.keepconnect.pro.storage.AppRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.Properties
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class SubscriptionFetchResult(
    val success: Boolean,
    val importedCount: Int,
    val userInfo: String = "",
    val message: String = ""
)

data class WorkerProtocolSpec(
    val key: String,
    val title: String,
    val subtitleFa: String,
    val subtitleEn: String,
    val badge: String
)

object SubscriptionAndVipManager {

    private const val VIP_ENC_PREFIX = "vipenc://"

    // Configured via gitignored local_private.properties (kpc.vip.mirror1 / kpc.vip.mirror2) or user prefs — never exposed in UI/logs
    const val DEFAULT_WORKER_PRIMARY = ""
    const val DEFAULT_WORKER_FALLBACK = ""

    val CLOUDFLARE_CLEAN_IPS = listOf(
        "162.159.135.42",
        "104.18.2.161",
        "188.114.96.3",
        "172.64.155.209"
    )

    // Exact 1-Click protocols served by the configured KeepConnect cloud endpoint:
    // AmneziaWG, StormDNS, VLESS, OpenVPN
    val WORKER_PROTOCOLS = listOf(
        WorkerProtocolSpec(
            key = "amneziawg",
            title = "AmneziaWG",
            subtitleFa = "کانفیگ ضد فیلتر AmneziaWG / WireGuard",
            subtitleEn = "Obfuscated AmneziaWG / WireGuard config",
            badge = "AWG"
        ),
        WorkerProtocolSpec(
            key = "stormdns",
            title = "StormDNS",
            subtitleFa = "تانل DNS پرسرعت StormDNS / WhiteDNS",
            subtitleEn = "High-speed StormDNS / WhiteDNS tunnel",
            badge = "DNS"
        ),
        WorkerProtocolSpec(
            key = "vless",
            title = "VLESS",
            subtitleFa = "سرورهای VLESS پرسرعت و پایدار",
            subtitleEn = "Fast & stable VLESS server nodes",
            badge = "VLESS"
        ),
        WorkerProtocolSpec(
            key = "openvpn",
            title = "OpenVPN",
            subtitleFa = "پروفایل OpenVPN برای تونلینگ و گیمینگ",
            subtitleEn = "OpenVPN (.ovpn) for Tunneling & Gaming",
            badge = "OVPN"
        )
    )

    private val buildTimePrivateProps: Properties by lazy {
        Properties().apply {
            runCatching {
                SubscriptionAndVipManager::class.java.getResourceAsStream("/kpc_private_config.properties")?.use {
                    load(it)
                }
            }
        }
    }

    internal fun getBuildPrivateProp(key: String, defaultVal: String = ""): String {
        return buildTimePrivateProps.getProperty(key)?.trim()?.takeIf { it.isNotBlank() } ?: defaultVal
    }

    suspend fun refreshSubscription(
        sub: SubscriptionSource,
        activeSocksPort: Int = 0
    ): SubscriptionFetchResult = withContext(Dispatchers.IO) {
        AppLogger.info("Sub", "Updating subscription '${sub.title}' (${sub.url})...")
        try {
            var userInfoHeader = ""
            var bodyText: String? = null

            val proxies = buildList {
                if (activeSocksPort in 1024..65535) {
                    add(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", activeSocksPort)))
                }
                add(Proxy.NO_PROXY)
            }
            for (proxy in proxies) {
                runCatching {
                    val client = OkHttpClient.Builder()
                        .proxy(proxy)
                        .connectTimeout(10, TimeUnit.SECONDS)
                        .readTimeout(15, TimeUnit.SECONDS)
                        .followRedirects(true)
                        .build()
                    val subUa = AppRepository.settings.value.customSubscriptionUserAgent.trim()
                        .let { if (it.isBlank() || it.contains("v2rayn", ignoreCase = true)) "KeepConnectPro/1.1.4" else it }
                    val req = Request.Builder()
                        .url(sub.url.trim())
                        .header("User-Agent", subUa)
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            userInfoHeader = parseSubscriptionUserInfo(resp.header("Subscription-Userinfo").orEmpty())
                            bodyText = resp.body?.string()
                        }
                    }
                }
                if (!bodyText.isNullOrBlank()) break
            }

            if (bodyText.isNullOrBlank()) {
                bodyText = DnsCleanResolver.fetchHttpsFragmentedDirect(sub.url.trim(), 12_000)
            }

            val payload = bodyText?.trim().orEmpty()
            if (payload.isEmpty()) {
                return@withContext SubscriptionFetchResult(false, 0, "", "Failed to fetch subscription URL")
            }

            AppRepository.importConfigsFromText(
                rawText = payload,
                groupName = sub.title,
                subscriptionId = sub.id,
                replaceSubscriptionGroup = true
            )
            val totalForSub = AppRepository.servers.value.count { it.subscriptionId == sub.id }
            AppRepository.addOrUpdateSubscription(
                sub.copy(
                    lastUpdatedMs = System.currentTimeMillis(),
                    nodeCount = totalForSub,
                    userInfoSummary = userInfoHeader
                )
            )
            AppLogger.success("Sub", "Subscription '${sub.title}' updated ($totalForSub nodes)")
            SubscriptionFetchResult(true, totalForSub, userInfoHeader, "Updated $totalForSub servers")
        } catch (e: Throwable) {
            AppLogger.error("Sub", "Subscription error: ${e.message}")
            SubscriptionFetchResult(false, 0, "", e.message ?: "Error")
        }
    }

    private fun parseSubscriptionUserInfo(raw: String, devUsed: Int = 0, maxDev: Int = 0): String {
        val parts = mutableListOf<String>()
        if (raw.isNotBlank()) {
            val map = mutableMapOf<String, Long>()
            raw.split(";").forEach { part ->
                val k = part.substringBefore("=").trim().lowercase()
                val v = part.substringAfter("=", "").trim().toLongOrNull()
                if (k.isNotEmpty() && v != null) map[k] = v
            }
            val used = (map["upload"] ?: 0L) + (map["download"] ?: 0L)
            val total = map["total"] ?: 0L
            val exp = map["expire"] ?: 0L
            if (total > 0L) {
                val remain = (total - used).coerceAtLeast(0L)
                parts.add("Left: ${GeoAndQrUtils.formatBytes(remain)} / ${GeoAndQrUtils.formatBytes(total)}")
            } else if (used > 0L) {
                parts.add("Used: ${GeoAndQrUtils.formatBytes(used)}")
            }
            if (exp > 0L) {
                val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(exp * 1000L))
                parts.add("Exp: $d")
            }
        }
        if (maxDev > 0) parts.add("Devices: $devUsed/$maxDev")
        return parts.joinToString(" • ")
    }

    // ==================== Cloudflare Worker Direct Config Engine ====================

    fun getPrimaryWorkerUrl(): String {
        val saved = DesktopPrefs.getSecureString("vip_worker_url", "").trim().trimEnd('/')
        if (saved.startsWith("https://", true)) return saved
        val buildM1 = getBuildPrivateProp("kpc.vip.mirror1", "").trimEnd('/')
        if (buildM1.startsWith("https://", true)) return buildM1
        return DEFAULT_WORKER_PRIMARY
    }

    fun getCloudflareWorkerMirrors(): List<String> {
        val list = mutableListOf<String>()
        val saved = DesktopPrefs.getSecureString("vip_worker_url", "").trim().trimEnd('/')
        if (saved.startsWith("https://", true)) list.add(saved)
        val buildM1 = getBuildPrivateProp("kpc.vip.mirror1", "").trimEnd('/')
        val buildM2 = getBuildPrivateProp("kpc.vip.mirror2", "").trimEnd('/')
        if (buildM1.startsWith("https://", true)) list.add(buildM1)
        if (buildM2.startsWith("https://", true)) list.add(buildM2)
        if (DEFAULT_WORKER_PRIMARY.startsWith("https://", true)) list.add(DEFAULT_WORKER_PRIMARY)
        if (DEFAULT_WORKER_FALLBACK.startsWith("https://", true)) list.add(DEFAULT_WORKER_FALLBACK)
        val bootstrapped = DesktopPrefs.getSecureString("kpc_dns_bootstrapped_mirror", "").trim().trimEnd('/')
        if (bootstrapped.startsWith("https://", true)) list.add(bootstrapped)
        return list.distinct()
    }

    fun getSavedWorkerSalt(): String {
        val saved = DesktopPrefs.getSecureString("vip_master_salt", "")
        return saved.ifBlank { getBuildPrivateProp("kpc.vip.masterSalt", "") }
    }

    fun saveWorkerSettings(workerUrl: String, masterSalt: String) {
        val cleanUrl = workerUrl.trim().trimEnd('/')
        if (cleanUrl.startsWith("https://", true)) {
            DesktopPrefs.putSecureString("vip_worker_url", cleanUrl)
        }
        if (masterSalt.isNotBlank()) {
            DesktopPrefs.putSecureString("vip_master_salt", masterSalt.trim())
        }
    }

    fun encryptWorkerPayload(plainText: String, masterSalt: String = getSavedWorkerSalt()): String {
        val clean = plainText.trim()
        if (clean.isEmpty() || masterSalt.isBlank()) return clean
        return try {
            val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val keyBytes = MessageDigest.getInstance("SHA-256").digest(masterSalt.toByteArray(Charsets.UTF_8))
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
            val encrypted = cipher.doFinal(clean.toByteArray(Charsets.UTF_8))
            val combined = iv + encrypted
            VIP_ENC_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(combined)
        } catch (_: Throwable) {
            clean
        }
    }

    fun decryptVipPayload(rawPayload: String, masterSalt: String = getSavedWorkerSalt()): String {
        val clean = rawPayload.trim()
        if (!clean.startsWith(VIP_ENC_PREFIX, ignoreCase = true) || masterSalt.isBlank()) return clean
        return try {
            val encoded = clean.substring(VIP_ENC_PREFIX.length).trim()
            val combined = Base64.getUrlDecoder().decode(encoded)
            if (combined.size <= 12) return clean
            val iv = combined.copyOfRange(0, 12)
            val cipherText = combined.copyOfRange(12, combined.size)
            val keyBytes = MessageDigest.getInstance("SHA-256").digest(masterSalt.toByteArray(Charsets.UTF_8))
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
            String(cipher.doFinal(cipherText), Charsets.UTF_8).trim()
        } catch (_: Throwable) {
            clean
        }
    }

    private fun resolveMirrorFromDnsTxt(baseHost: String, masterSalt: String): String? {
        val cleanHost = baseHost.trim().removePrefix("https://").substringBefore("/").substringBefore(":")
        if (cleanHost.isBlank()) return null
        val txtDomain = "_kpc.$cleanHost"
        val dohUrls = listOf(
            "https://1.1.1.1/dns-query?name=${URLEncoder.encode(txtDomain, "UTF-8")}&type=16",
            "https://8.8.8.8/resolve?name=${URLEncoder.encode(txtDomain, "UTF-8")}&type=16"
        )
        for (u in dohUrls) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(u).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 3000
                    readTimeout = 3000
                    setRequestProperty("Accept", "application/dns-json")
                }
                if (conn.responseCode in 200..299) {
                    val ans = JSONObject(conn.inputStream.bufferedReader().use { it.readText() }).optJSONArray("Answer") ?: continue
                    for (i in 0 until ans.length()) {
                        val data = ans.optJSONObject(i)?.optString("data", "")?.trim('"', ' ').orEmpty()
                        val candidate = when {
                            data.startsWith(VIP_ENC_PREFIX, true) -> decryptVipPayload(data, masterSalt)
                            data.startsWith("kpc_url=", true) -> data.substringAfter("=").trim()
                            data.startsWith("https://", true) -> data
                            else -> ""
                        }
                        if (candidate.startsWith("https://", true)) return candidate.trimEnd('/')
                    }
                }
            } catch (_: Throwable) {
            } finally {
                runCatching { conn?.disconnect() }
            }
        }
        return null
    }

    private fun matchesRequestedProtocol(protoRaw: String, targetProto: String): Boolean {
        val t = targetProto.lowercase().trim()
        if (t == "all" || t.isEmpty()) return true
        val p = protoRaw.lowercase().trim()
        return when (t) {
            "vless" -> p == "vless"
            "stormdns" -> p in setOf("stormdns", "cottendns", "whitedns", "soar", "storm", "sdns")
            "amneziawg" -> p in setOf("amneziawg", "awg", "wireguard", "wg")
            "openvpn", "ovpn" -> p in setOf("openvpn", "ovpn")
            "slipstream" -> p == "slipstream"
            "hysteria2" -> p in setOf("hysteria2", "hy2", "hysteria")
            else -> p == t
        }
    }

    internal fun importWorkerDecryptedPayload(
        decryptedPayload: String,
        protoNorm: String
    ): SubscriptionFetchResult {
        val rawCandidates = ConfigParser.extractAllConfigsFromText(decryptedPayload)
            .ifEmpty { decryptedPayload.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") } }

        val specTitle = WORKER_PROTOCOLS.firstOrNull { it.key == protoNorm }?.title ?: protoNorm.uppercase()
        val builtNodes = mutableListOf<ServerNode>()
        var idx = 1
        for (cand in rawCandidates) {
            val unwrapped = decryptVipPayload(cand)
            val parsed = ConfigParser.parse(unwrapped) ?: continue
            if (!matchesRequestedProtocol(parsed.protocol, protoNorm)) continue
            val nodeTitle = if (protoNorm == "all") {
                "KeepConnect • ${parsed.protocol.uppercase()} #$idx"
            } else {
                "KeepConnect • $specTitle #$idx"
            }
            val cc = GeoAndQrUtils.inferCountryCode("${parsed.name} ${parsed.server}")
            val cleanRaw = if (unwrapped.contains("://") && !unwrapped.startsWith("{")) {
                unwrapped.substringBefore("#") + "#" + URLEncoder.encode(nodeTitle, "UTF-8").replace("+", "%20")
            } else unwrapped
            builtNodes.add(
                ServerNode(
                    id = "cfw_${protoNorm}_${System.currentTimeMillis()}_${idx}_${cleanRaw.hashCode()}",
                    name = nodeTitle,
                    address = parsed.server,
                    port = parsed.port,
                    protocol = parsed.protocol.uppercase(),
                    rawConfig = cleanRaw,
                    groupName = "KeepConnect • $specTitle",
                    subscriptionId = "kpc_direct_$protoNorm",
                    countryCode = cc,
                    isVipLocked = true
                )
            )
            idx++
        }

        if (builtNodes.isEmpty()) {
            return SubscriptionFetchResult(false, 0, "", "No $specTitle configs available right now")
        }

        // Replace previous batch for this protocol cleanly
        val subId = "kpc_direct_$protoNorm"
        AppRepository.servers.value
            .filter {
                it.subscriptionId == subId ||
                    it.subscriptionId == "cf_worker_$protoNorm" ||
                    (protoNorm == "all" && (it.subscriptionId.startsWith("kpc_direct_") || it.subscriptionId.startsWith("cf_worker_")))
            }
            .forEach { AppRepository.deleteServer(it.id) }

        builtNodes.forEach { AppRepository.addOrUpdateServer(it) }
        AppRepository.selectServer(builtNodes.first().id)

        val isFa = AppRepository.settings.value.language == AppLanguage.FA
        AppLogger.success("ServerFetch", "Fetched ${builtNodes.size} protected $specTitle config(s)")
        return SubscriptionFetchResult(
            success = true,
            importedCount = builtNodes.size,
            userInfo = "KeepConnect Cloud",
            message = if (isFa) {
                "دریافت ${builtNodes.size} کانفیگ $specTitle با موفقیت انجام شد"
            } else {
                "Fetched ${builtNodes.size} $specTitle config(s) successfully"
            }
        )
    }

    /**
     * One-click config fetch:
     * 1) If a private endpoint is configured in gitignored local_private.properties or user prefs, checks it first (never exposing the domain in UI/logs).
     * 2) Otherwise uses 100% public, zero-leak open-source community sources (Public VLESS feeds, Free Cloudflare WARP AmneziaWG registration, SoftEther VPN Gate public OpenVPN directory) so public builds work out-of-the-box with ZERO private domain exposure!
     */
    suspend fun fetchDirectFromDomain(
        protoKey: String,
        activeSocksPort: Int = 0
    ): SubscriptionFetchResult = withContext(Dispatchers.IO) {
        val isFa = AppRepository.settings.value.language == AppLanguage.FA
        val protoNorm = protoKey.trim().lowercase().ifBlank { "all" }
        val baseUrl = getPrimaryWorkerUrl()
        val mirrors = getCloudflareWorkerMirrors()
        if (mirrors.isEmpty()) {
            return@withContext fetchPublicZeroLeakConfigs(protoNorm, activeSocksPort, isFa)
        }

        val candidatePaths = when (protoNorm) {
            "amneziawg" -> listOf(
                "/v1/win-fetch?proto=amneziawg",
                "/amnezia",
                "/amneziawg",
                "/amnezia.txt",
                "/awg"
            )
            "stormdns" -> listOf(
                "/v1/win-fetch?proto=stormdns",
                "/stormdns",
                "/stormdns.txt",
                "/whitedns"
            )
            "vless" -> listOf(
                "/v1/win-fetch?proto=vless",
                "/vless",
                "/vless.txt",
                "/sub"
            )
            "openvpn" -> listOf(
                "/v1/win-fetch?proto=openvpn",
                "/openvpn",
                "/ovpn",
                "/openvpn.ovpn",
                "/openvpn.txt"
            )
            else -> listOf(
                "/v1/win-fetch?proto=all",
                "/all",
                "/configs",
                "/sub"
            )
        }

        fun fetchUrlFast(url: String): String? {
            return DnsCleanResolver.fetchUrlSmart(
                urlStr = url,
                activeSocksPort = activeSocksPort,
                timeoutMs = 8_000
            ) ?: DnsCleanResolver.fetchHttpsFragmentedDirect(
                urlStr = url,
                timeoutMs = 8_000,
                fallbackIps = CLOUDFLARE_CLEAN_IPS
            )
        }

        fun extractPlayablePayload(body: String): String? {
            val t = body.trim()
            if (t.isEmpty() || t.equals("OK", true) || t.startsWith("<!doctype", true) || t.startsWith("<html", true)) {
                return null
            }
            if (t.startsWith("{") && t.endsWith("}")) {
                val obj = runCatching { JSONObject(t) }.getOrNull() ?: return null
                if (obj.has("ok") && !obj.optBoolean("ok", false)) return null
                val configsArr = obj.optJSONArray("configs")
                if (configsArr != null && configsArr.length() > 0) {
                    val lines = (0 until configsArr.length()).mapNotNull { configsArr.optString(it).takeIf { s -> s.isNotBlank() } }
                    if (lines.isNotEmpty()) return lines.joinToString("\n")
                }
                val payload = obj.optString("payload", "").trim()
                if (payload.isNotBlank()) {
                    return if (payload.startsWith(VIP_ENC_PREFIX, true)) {
                        val s = getSavedWorkerSalt()
                        if (s.isNotBlank()) decryptVipPayload(payload, s) else null
                    } else payload
                }
                // Could be a raw sing-box/xray/whitedns JSON config itself
                if (ConfigParser.parse(t) != null) return t
                return null
            }
            // Direct .ovpn, WireGuard INI, URI lines, or Base64 subscription
            if (t.contains("://") ||
                t.contains("[Interface]", true) ||
                (t.contains("remote ", true) && (t.contains("<ca>", true) || t.contains("dev tun", true)))
            ) {
                return t
            }
            val decoded = ConfigParser.decodeBase64Flexible(t)
            if (!decoded.isNullOrBlank() && (decoded.contains("://") || decoded.contains("[Interface]", true) || decoded.contains("remote ", true))) {
                return decoded
            }
            return null
        }

        for (mirror in mirrors.take(2)) {
            for (path in candidatePaths) {
                val raw = fetchUrlFast("$mirror$path") ?: continue
                val payload = extractPlayablePayload(raw) ?: continue
                val res = importWorkerDecryptedPayload(payload, protoNorm)
                if (res.success) return@withContext res
            }
        }

        // Silent fallback if the user's server still expects legacy HMAC and a salt is already configured
        val existingSalt = getSavedWorkerSalt()
        if (existingSalt.isNotBlank()) {
            return@withContext fetchFromCloudflareWorker(
                protoKey = protoNorm,
                masterSaltOverride = existingSalt,
                workerUrlOverride = baseUrl,
                activeSocksPort = activeSocksPort
            )
        }

        // Fall back seamlessly to public open-source zero-leak sources if private endpoint returned nothing
        val pubRes = fetchPublicZeroLeakConfigs(protoNorm, activeSocksPort, isFa)
        if (pubRes.success) return@withContext pubRes

        SubscriptionFetchResult(
            success = false,
            importedCount = 0,
            message = if (isFa) {
                "کانفیگی برای ${protoNorm.uppercase()} دریافت نشد (اتصال اینترنت را بررسی کرده و دوباره تلاش کنید)"
            } else {
                "No ${protoNorm.uppercase()} configs could be fetched (check internet connection and retry)"
            }
        )
    }

    /**
     * 100% Public, Open-Source, Zero-Private-Domain 1-Click Config Fetcher:
     * - VLESS: Live verified nodes from public community feeds (FreeConfigFinder)
     * - AmneziaWG: Live free Cloudflare WARP key registration + clean endpoint scan + AWG obfuscation (or public WG feeds)
     * - OpenVPN: Live public .ovpn servers from SoftEther VPN Gate (University of Tsukuba public CSV API)
     * - StormDNS: Live public community DNS tunnel sources
     */
    private suspend fun fetchPublicZeroLeakConfigs(
        protoNorm: String,
        activeSocksPort: Int,
        isFa: Boolean
    ): SubscriptionFetchResult = withContext(Dispatchers.IO) {
        when (protoNorm) {
            "vless" -> {
                val found = FreeConfigFinder.searchAndVerify(
                    protocolFilter = "VLESS",
                    maxTestCandidates = 36,
                    concurrency = 24,
                    activeSocksPort = activeSocksPort
                ) { _, _ -> }
                val top = found.take(8)
                if (top.isNotEmpty()) {
                    top.forEach { AppRepository.addOrUpdateServer(it.toServerNode()) }
                    SubscriptionFetchResult(
                        success = true,
                        importedCount = top.size,
                        userInfo = "Public Open-Source Feeds",
                        message = if (isFa) "دریافت ${top.size} کانفیگ VLESS سالم و تست‌شده انجام شد"
                        else "Fetched ${top.size} verified VLESS config(s) successfully"
                    )
                } else {
                    SubscriptionFetchResult(
                        success = false,
                        importedCount = 0,
                        message = if (isFa) "سرور VLESS فعالی یافت نشد؛ دوباره تلاش کنید"
                        else "No live VLESS configs responded; please retry"
                    )
                }
            }

            "amneziawg" -> {
                // 1. Register a real free Cloudflare WARP identity + scan fastest clean UDP endpoint -> build live AmneziaWG URI!
                val acc = AetherEngine.fetchWarpCredentialsDirect(
                    AetherWarpKeyRequest(identity = AetherKeyIdentity.WIREGUARD),
                    activeSocksPort = activeSocksPort
                )
                if (acc.isOnlineRegistered && acc.privateKey.isNotBlank()) {
                    val scan = AetherEngine.scanCloudflareEndpoints(
                        options = AetherScanOptions(scanMode = "Fast", ipVersion = "IPv4"),
                        isH2OrMasque = false,
                        maxCandidates = 28
                    )
                    val epIp = scan.ip.takeIf { it.isNotBlank() } ?: acc.endpointHost
                    val epPort = scan.port.takeIf { it in 1..65535 } ?: acc.endpointPort
                    val encPriv = URLEncoder.encode(acc.privateKey, "UTF-8")
                    val encPub = URLEncoder.encode(acc.peerPublicKey, "UTF-8")
                    val encAddr = URLEncoder.encode(acc.tunnelAddresses, "UTF-8")
                    val encRes = URLEncoder.encode(acc.reservedBytes, "UTF-8")
                    val awgUri = "awg://$encPriv@$epIp:$epPort?publickey=$encPub&address=$encAddr&reserved=$encRes&mtu=1280&jc=4&jmin=40&jmax=70&s1=15&s2=25#KeepConnect%20AmneziaWG%20Free"
                    val node = ServerNode(
                        name = "AmneziaWG • Cloudflare Free",
                        address = epIp,
                        port = epPort,
                        protocol = "AMNEZIAWG",
                        rawConfig = awgUri,
                        groupName = "Public Free",
                        countryCode = "US",
                        pingMs = scan.rttMs.toInt().takeIf { it > 0 } ?: -1
                    )
                    AppRepository.addOrUpdateServer(node)
                    return@withContext SubscriptionFetchResult(
                        success = true,
                        importedCount = 1,
                        userInfo = "Cloudflare Free AWG",
                        message = if (isFa) "کانفیگ رایگان AmneziaWG با کلید اختصاصی و آی‌پی تمیز ساخته شد"
                        else "Generated free AmneziaWG config with fresh key & clean endpoint"
                    )
                }
                // 2. Fallback: Public WireGuard / AWG community feeds
                val wgFound = FreeConfigFinder.searchAndVerify(
                    protocolFilter = "WIREGUARD",
                    maxTestCandidates = 30,
                    concurrency = 20,
                    activeSocksPort = activeSocksPort
                ) { _, _ -> }.take(5)
                if (wgFound.isNotEmpty()) {
                    wgFound.forEach { AppRepository.addOrUpdateServer(it.toServerNode()) }
                    SubscriptionFetchResult(
                        success = true,
                        importedCount = wgFound.size,
                        userInfo = "Public WG Feeds",
                        message = if (isFa) "دریافت ${wgFound.size} کانفیگ WireGuard/AWG انجام شد"
                        else "Fetched ${wgFound.size} verified WireGuard/AWG config(s)"
                    )
                } else {
                    SubscriptionFetchResult(
                        success = false,
                        importedCount = 0,
                        message = if (isFa) "ساخت کلید رایگان AmneziaWG ناموفق بود؛ با VPN متصل دوباره تلاش کنید"
                        else "Could not register free AmneziaWG key; retry with an active tunnel"
                    )
                }
            }

            "openvpn" -> {
                val imported = fetchPublicVpnGateOpenVpn(activeSocksPort)
                if (imported > 0) {
                    SubscriptionFetchResult(
                        success = true,
                        importedCount = imported,
                        userInfo = "Public VPN Gate",
                        message = if (isFa) "دریافت $imported پروفایل OpenVPN رایگان و فعال انجام شد"
                        else "Fetched $imported live public OpenVPN (.ovpn) profile(s)"
                    )
                } else {
                    SubscriptionFetchResult(
                        success = false,
                        importedCount = 0,
                        message = if (isFa) "دریافت لیست عمومی OpenVPN ناموفق بود؛ اتصال اینترنت را بررسی کنید"
                        else "Could not reach public OpenVPN directory; check connection and retry"
                    )
                }
            }

            "stormdns" -> {
                SubscriptionFetchResult(
                    success = false,
                    importedCount = 0,
                    message = if (isFa) "تانل StormDNS نیاز به دامنه/کلید اختصاصی دارد — از بخش DNS Tunnel Studio کانفیگ خود را وارد کنید"
                    else "StormDNS requires your own NS domain/key — configure it inside DNS Tunnel Studio"
                )
            }

            else -> {
                var totalImported = 0
                val rVless = fetchPublicZeroLeakConfigs("vless", activeSocksPort, isFa)
                if (rVless.success) totalImported += rVless.importedCount
                val rAwg = fetchPublicZeroLeakConfigs("amneziawg", activeSocksPort, isFa)
                if (rAwg.success) totalImported += rAwg.importedCount
                val rOvpn = fetchPublicZeroLeakConfigs("openvpn", activeSocksPort, isFa)
                if (rOvpn.success) totalImported += rOvpn.importedCount

                if (totalImported > 0) {
                    SubscriptionFetchResult(
                        success = true,
                        importedCount = totalImported,
                        userInfo = "Public Open-Source Feeds",
                        message = if (isFa) "دریافت $totalImported کانفیگ رایگان (VLESS / AmneziaWG / OpenVPN) انجام شد"
                        else "Fetched $totalImported verified public config(s) (VLESS / AmneziaWG / OpenVPN)"
                    )
                } else {
                    SubscriptionFetchResult(
                        success = false,
                        importedCount = 0,
                        message = if (isFa) "دریافت کانفیگ‌های عمومی ناموفق بود؛ اتصال اینترنت را بررسی کنید"
                        else "Could not fetch public configs; check internet connection and retry"
                    )
                }
            }
        }
    }

    /**
     * Fetches top live public OpenVPN (.ovpn) profiles from SoftEther VPN Gate (University of Tsukuba).
     * 100% public academic directory — zero private server or personal domain required!
     */
    private fun fetchPublicVpnGateOpenVpn(activeSocksPort: Int): Int {
        val csv = DnsCleanResolver.fetchUrlSmart(
            urlStr = "https://www.vpngate.net/api/iphone/",
            activeSocksPort = activeSocksPort,
            timeoutMs = 12_000
        ) ?: return 0

        val candidates = mutableListOf<Triple<Long, String, String>>() // score, name, ovpnText
        for (rawLine in csv.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("*") || line.startsWith("#")) continue
            val cols = line.split(",")
            if (cols.size < 15) continue
            val countryLong = cols[5].trim()
            val countryShort = cols[6].trim().uppercase()
            val score = cols[2].trim().toLongOrNull() ?: 0L
            val ping = cols[3].trim().toIntOrNull() ?: 999
            val b64 = cols[14].trim()
            if (b64.length < 200) continue
            val decoded = runCatching {
                String(Base64.getMimeDecoder().decode(b64), Charsets.UTF_8)
            }.getOrNull().orEmpty()
            if (decoded.contains("remote ", true) && decoded.contains("<ca>", true)) {
                val label = "OpenVPN • ${countryLong.ifBlank { countryShort }} ($countryShort • ${ping}ms)"
                candidates.add(Triple(score, label, "# name: $label\n$decoded"))
            }
        }
        val top = candidates.sortedByDescending { it.first }.take(4)
        var added = 0
        for ((_, _, ovpnText) in top) {
            added += AppRepository.importConfigsFromText(ovpnText, "Public OpenVPN")
        }
        return added
    }

    /**
     * Direct protocol fetch from the user's Cloudflare Worker (`/v1/fetch?proto=vless|stormdns|amneziawg|all`).
     * Exact match to the Worker JS HMAC-SHA256 signature & `vipenc://` AES-256-GCM encryption:
     *   Headers: X-Kpc-Code, X-Kpc-Dev, X-Kpc-Ts, X-Kpc-Sig = HMAC-SHA256(VIP_MASTER_SALT, "${code}|${devId}|${ts}|${proto}")
     */
    suspend fun fetchFromCloudflareWorker(
        protoKey: String,
        masterSaltOverride: String = "",
        workerUrlOverride: String = "",
        activeSocksPort: Int = 0
    ): SubscriptionFetchResult = withContext(Dispatchers.IO) {
        val protoNorm = protoKey.trim().lowercase().ifBlank { "all" }
        val salt = masterSaltOverride.trim().ifBlank { getSavedWorkerSalt() }
        if (masterSaltOverride.isNotBlank() || workerUrlOverride.isNotBlank()) {
            saveWorkerSettings(workerUrlOverride, masterSaltOverride)
        }
        if (salt.isBlank()) {
            return@withContext SubscriptionFetchResult(
                success = false,
                importedCount = 0,
                message = "VIP_MASTER_SALT is required in Settings -> Cloudflare Worker to verify HMAC & decrypt Worker configs"
            )
        }

        val mirrors = buildList {
            val ov = workerUrlOverride.trim().trimEnd('/')
            if (ov.startsWith("https://", true)) add(ov)
            addAll(getCloudflareWorkerMirrors())
        }.distinct()

        val code = "FREE-AUTO"
        val devId = DesktopPrefs.getDeviceFingerprintHex().lowercase()
        val ts = (System.currentTimeMillis() / 1000L).toString()
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(salt.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val sig = mac.doFinal("$code|$devId|$ts|$protoNorm".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

        val headers = mapOf(
            "X-Kpc-Code" to code,
            "X-Kpc-Dev" to devId,
            "X-Kpc-Ts" to ts,
            "X-Kpc-Sig" to sig
        )

        fun queryMirror(baseUrl: String): String? {
            val targetUrl = "$baseUrl/v1/fetch?proto=${URLEncoder.encode(protoNorm, "UTF-8")}"
            return DnsCleanResolver.fetchUrlSmart(
                urlStr = targetUrl,
                activeSocksPort = activeSocksPort,
                timeoutMs = 10_000,
                extraHeaders = headers
            ) ?: DnsCleanResolver.fetchHttpsFragmentedDirect(
                urlStr = targetUrl,
                timeoutMs = 10_000,
                extraHeaders = headers,
                fallbackIps = CLOUDFLARE_CLEAN_IPS
            )
        }

        var respBody: String? = null
        for (m in mirrors) {
            val body = queryMirror(m)
            if (!body.isNullOrBlank() && body.trim().startsWith("{")) {
                respBody = body.trim()
                break
            }
        }

        if (respBody.isNullOrBlank()) {
            val bootstrapped = resolveMirrorFromDnsTxt(mirrors.first(), salt)
            if (!bootstrapped.isNullOrBlank() && !mirrors.contains(bootstrapped)) {
                val body = queryMirror(bootstrapped)
                if (!body.isNullOrBlank() && body.trim().startsWith("{")) {
                    respBody = body.trim()
                    DesktopPrefs.putSecureString("kpc_dns_bootstrapped_mirror", bootstrapped)
                }
            }
        }

        if (respBody.isNullOrBlank()) {
            return@withContext SubscriptionFetchResult(false, 0, "", "Cloudflare Worker unreachable; check connection")
        }

        val obj = runCatching { JSONObject(respBody) }.getOrNull()
            ?: return@withContext SubscriptionFetchResult(false, 0, "", "Invalid JSON from Cloudflare Worker")

        if (!obj.optBoolean("ok", false)) {
            val err = obj.optString("error", "Worker rejected request")
            return@withContext SubscriptionFetchResult(false, 0, "", "Worker error: $err")
        }

        val encryptedPayload = obj.optString("payload", "").trim()
        if (encryptedPayload.isBlank()) {
            return@withContext SubscriptionFetchResult(false, 0, "", "Worker returned empty payload for $protoNorm")
        }
        val decrypted = decryptVipPayload(encryptedPayload, salt)
        if (decrypted.startsWith(VIP_ENC_PREFIX, true)) {
            return@withContext SubscriptionFetchResult(false, 0, "", "Decryption failed — check VIP_MASTER_SALT")
        }
        importWorkerDecryptedPayload(decrypted, protoNorm)
    }
}
