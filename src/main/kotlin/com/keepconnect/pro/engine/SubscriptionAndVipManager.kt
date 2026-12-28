package com.keepconnect.pro.engine

import com.keepconnect.pro.model.ServerNode
import com.keepconnect.pro.model.SubscriptionSource
import com.keepconnect.pro.parser.ConfigParser
import com.keepconnect.pro.platform.AppLogger
import com.keepconnect.pro.platform.DesktopPrefs
import com.keepconnect.pro.platform.GeoAndQrUtils
import com.keepconnect.pro.scanner.DnsCleanResolver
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

    // Default Cloudflare Worker mirrors configured by the user
    const val DEFAULT_WORKER_PRIMARY = "https://kpc115.justwellplay.com"
    const val DEFAULT_WORKER_FALLBACK = "https://keepc.navidrabiei21905.workers.dev"

    val CLOUDFLARE_CLEAN_IPS = listOf(
        "162.159.135.42",
        "104.18.2.161",
        "188.114.96.3",
        "172.64.155.209"
    )

    // Exact 1-Click protocols served behind https://kpc115.justwellplay.com:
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
        list.add(DEFAULT_WORKER_PRIMARY)
        list.add(DEFAULT_WORKER_FALLBACK)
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

        AppLogger.success("ServerFetch", "Fetched ${builtNodes.size} protected $specTitle config(s)")
        return SubscriptionFetchResult(
            success = true,
            importedCount = builtNodes.size,
            userInfo = "KeepConnect Cloud",
            message = "دریافت ${builtNodes.size} کانفیگ $specTitle با موفقیت انجام شد"
        )
    }

    /**
     * One-click direct config fetch from https://kpc115.justwellplay.com (NO VIP / NO Salt required).
     * Automatically checks both direct protocol paths (/amnezia, /stormdns, /vless, /openvpn, etc.)
     * and clean /v1/fetch?proto=<proto> JSON or raw/Base64/ovpn payloads.
     */
    suspend fun fetchDirectFromDomain(
        protoKey: String,
        activeSocksPort: Int = 0
    ): SubscriptionFetchResult = withContext(Dispatchers.IO) {
        val protoNorm = protoKey.trim().lowercase().ifBlank { "all" }
        val baseUrl = getPrimaryWorkerUrl()
        val mirrors = getCloudflareWorkerMirrors()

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

        SubscriptionFetchResult(
            success = false,
            importedCount = 0,
            message = "کانفیگی برای ${protoNorm.uppercase()} در $baseUrl یافت نشد (لطفاً کد جدید Worker یا فایل کانفیگ مسیر /$protoNorm را روی دامنه قرار دهید)"
        )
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
