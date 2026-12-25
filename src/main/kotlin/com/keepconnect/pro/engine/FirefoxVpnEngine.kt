package com.keepconnect.pro.engine

import com.keepconnect.pro.parser.ParsedConfig
import com.keepconnect.pro.platform.AppLogger
import com.keepconnect.pro.platform.DesktopPrefs
import com.keepconnect.pro.platform.GeoAndQrUtils
import com.keepconnect.pro.scanner.DnsCleanResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread

data class FxAccountRecord(
    val id: String,
    val email: String,
    val accessToken: String,
    val refreshToken: String,
    val accessExpiresAtSec: Long,
    val proxyPassJwt: String = "",
    val proxyPassExpSec: Long = 0L,
    val quotaLimitBytes: Long = FirefoxVpnEngine.DEFAULT_FREE_QUOTA_BYTES,
    val quotaRemainingBytes: Long = FirefoxVpnEngine.DEFAULT_FREE_QUOTA_BYTES,
    val quotaResetAt: String = "",
    val authMethod: String = "browser",
    val localUsedSinceSyncBytes: Long = 0L
) {
    val effectiveRemainingBytes: Long
        get() = if (quotaRemainingBytes >= 0L) (quotaRemainingBytes - localUsedSinceSyncBytes.coerceAtLeast(0L)).coerceAtLeast(0L) else -1L
    val effectiveUsedBytes: Long
        get() = if (quotaLimitBytes > 0L && effectiveRemainingBytes >= 0L) (quotaLimitBytes - effectiveRemainingBytes).coerceAtLeast(0L) else localUsedSinceSyncBytes
}

data class FxServerNode(
    val countryCode: String,
    val countryName: String,
    val cityName: String,
    val host: String,
    val port: Int = 2499,
    val isRecommended: Boolean = false,
    val pingMs: Int = -1,
    val cityCode: String = ""
) {
    val flag: String
        get() = if (isRecommended || countryCode.equals("REC", true)) "\uD83C\uDF10" else GeoAndQrUtils.countryCodeToFlag(countryCode)

    val displayTitle: String
        get() {
            if (isRecommended) return "Recommended (Auto Edge)"
            val country = countryName.trim().ifBlank { countryCode }
            val city = cityName.trim()
            return if (city.isNotEmpty() && !city.equals(country, true)) "$country • $city" else country
        }
}

data class FxAuthStepResult(
    val success: Boolean,
    val needs2Fa: Boolean = false,
    val needsEmailLink: Boolean = false,
    val sessionToken: String = "",
    val uid: String = "",
    val message: String = ""
)

data class FxVpnSettings(
    val transport: String = "h2",
    val tlsFragmentMode: String = "off",
    val pinnedEdgeIp: String = "",
    val useActiveVpnForApi: Boolean = true,
    val customApiProxy: String = "",
    val autoRotateAccounts: Boolean = true
)

data class FxRuntimeState(
    val running: Boolean = false,
    val activeEdgeHost: String = "",
    val localSocksPort: Int = 0,
    val accounts: List<FxAccountRecord> = emptyList(),
    val activeAccountId: String = "",
    val servers: List<FxServerNode> = emptyList(),
    val settings: FxVpnSettings = FxVpnSettings(),
    val lastError: String = ""
)

/**
 * Full Native JVM Windows Firefox VPN Engine (Mozilla Free IP Protection • Fastly Edge):
 * - Zero external binaries: RFC 7540 multiplexed HTTP/2 CONNECT pool (x2, 8MB window) + HTTP/1.1 CONNECT fallback
 * - TLS ClientHello Fragmenter (off / first-byte / sni) + Clean Fastly IP Pinning
 * - Authentic GlobalSign E46/R46/R6 + DigiCert G2 + ISRG X1 PKIX trust verification
 * - Mozilla FxA PKCE Browser OAuth + Email/Password PBKDF2/HKDF + 2FA + Refresh Token import
 * - Fastly HTTP 406 Anti-Bot PoW Solver + Guardian JWT auto-renewal + 50GB monthly quota tracking
 * - Live Mozilla Remote Settings server list (`vpn-serverlist`)
 */
object FirefoxVpnEngine {
    const val DEFAULT_FREE_QUOTA_BYTES = 50L * 1024L * 1024L * 1024L
    const val OAUTH_CLIENT_ID = "a2270f727f45f648"
    const val LEGACY_CLIENT_ID = "5882386c6d801776"
    const val OAUTH_REDIRECT_URI = "https://accounts.firefox.com/oauth/success/$OAUTH_CLIENT_ID"
    const val OAUTH_SCOPE = "profile https://identity.mozilla.com/apps/vpn"

    private const val FXA_PRIMARY = "https://api.accounts.firefox.com/v1"
    private const val FXA_SIBLING = "https://oauth.accounts.firefox.com/v1"
    private const val GUARDIAN_BASE = "https://vpn.mozilla.org"
    private const val REMOTE_SETTINGS_URL =
        "https://firefox.settings.services.mozilla.com/v1/buckets/main/collections/vpn-serverlist/records"
    private const val UA_FXA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:158.0) Gecko/20100101 Firefox/158.0"
    private const val UA_GUARDIAN = "MozillaVPN/2.35.0 (sys:win; iap:true)"
    private const val UA_SOLVER = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    private const val KEY_ACCOUNTS = "fx_accounts_vault_v1"
    private const val KEY_ACTIVE_ACC = "fx_active_account_id"
    private const val KEY_SERVERS_CACHE = "fx_servers_cache_json"
    private const val KEY_SETTINGS = "fx_settings_json"
    private const val H2_POOL_SIZE = 2

    private val FASTLY_FALLBACK_EDGE_IPS = listOf("23.235.42.11", "23.235.42.8", "23.235.42.10")

    private val POP_CITY_MAP = mapOf(
        "LIME" to "Milan", "MUC" to "Munich", "FRA" to "Frankfurt", "LFPB" to "Paris", "CDG" to "Paris",
        "EGLC" to "London", "LHR" to "London", "EHRD" to "Rotterdam", "AMS" to "Amsterdam",
        "ESSB" to "Stockholm", "ARN" to "Stockholm", "HEL" to "Helsinki", "RJTF" to "Tokyo",
        "NRT" to "Tokyo", "YSBK" to "Sydney", "SYD" to "Sydney", "ICN" to "Seoul",
        "SBSP" to "São Paulo", "LETO" to "Madrid", "VIE" to "Vienna", "BRU" to "Brussels",
        "CPH" to "Copenhagen", "OSL" to "Oslo", "DUB" to "Dublin", "LIS" to "Lisbon",
        "WSAT" to "Singapore", "SIN" to "Singapore", "ZRH" to "Zurich", "YYZ" to "Toronto", "YUL" to "Montreal"
    )

    val FALLBACK_SERVERS = listOf(
        FxServerNode("REC", "Recommended", "Fastest Edge", "p.m1.fastly-masque.net", 2499, isRecommended = true, cityCode = "AUTO"),
        FxServerNode("DE", "Germany", "Munich", "muc139.m1.fastly-masque.net", 2499, cityCode = "MUC"),
        FxServerNode("NL", "Netherlands", "Rotterdam", "ehrd229.m1.fastly-masque.net", 2499, cityCode = "EHRD"),
        FxServerNode("FR", "France", "Paris", "lfpb115.m1.fastly-masque.net", 2499, cityCode = "LFPB"),
        FxServerNode("GB", "United Kingdom", "London", "eglc860.m1.fastly-masque.net", 2499, cityCode = "EGLC"),
        FxServerNode("SE", "Sweden", "Stockholm", "essb127.m1.fastly-masque.net", 2499, cityCode = "ESSB"),
        FxServerNode("US", "United States", "Anycast", "us.m1.fastly-masque.net", 2499, cityCode = "US"),
        FxServerNode("CA", "Canada", "Anycast", "ca.m1.fastly-masque.net", 2499, cityCode = "CA"),
        FxServerNode("JP", "Japan", "Tokyo", "rjtf770.m1.fastly-masque.net", 2499, cityCode = "RJTF"),
        FxServerNode("SG", "Singapore", "Singapore", "wsat188.m1.fastly-masque.net", 2499, cityCode = "WSAT")
    )

    private val secureRandom = SecureRandom()
    private val sharedCookies = ConcurrentHashMap<String, MutableList<Cookie>>()
    private val dnsIpCache = ConcurrentHashMap<String, Pair<String, Long>>()
    private val fastlySolveLock = Any()
    private val accountsBacking = CopyOnWriteArrayList<FxAccountRecord>()
    private val serversBacking = CopyOnWriteArrayList<FxServerNode>()
    @Volatile private var activeAccountIdBacking: String = ""
    @Volatile private var settingsBacking: FxVpnSettings = FxVpnSettings()

    private val runSeq = AtomicLong(0L)
    private val runningFlag = AtomicBoolean(false)
    private val activeWorkerCount = AtomicInteger(0)
    private val activeClientSockets = ConcurrentHashMap.newKeySet<Socket>()
    private val h2Pool = arrayOfNulls<H2ConnectSession>(H2_POOL_SIZE)
    private val h2SlotLocks = Array(H2_POOL_SIZE) { Any() }
    private val h2RrCounter = AtomicInteger(0)
    private val workerExecutor = Executors.newCachedThreadPool { r -> Thread(r, "Kpc-FxWorker").apply { isDaemon = true } }

    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var httpBridge: LocalHttpToSocksBridge? = null
    @Volatile private var renewalThread: Thread? = null
    @Volatile private var currentBearerJwt: String = ""
    @Volatile private var currentEdgeHost: String = ""
    @Volatile private var currentEdgePort: Int = 2499
    @Volatile private var currentTransport: String = "h2"
    @Volatile private var currentPinnedIp: String = ""
    @Volatile private var currentTlsFrag: String = "off"
    @Volatile var lastError: String = ""
        private set

    private val _state = MutableStateFlow(FxRuntimeState())
    val state: StateFlow<FxRuntimeState> = _state.asStateFlow()

    val isRunning: Boolean get() = runningFlag.get()

    init {
        loadFromPrefs()
    }

    private fun emitState() {
        _state.value = FxRuntimeState(
            running = runningFlag.get(),
            activeEdgeHost = if (runningFlag.get()) currentEdgeHost else "",
            localSocksPort = serverSocket?.localPort ?: 0,
            accounts = accountsBacking.toList(),
            activeAccountId = activeAccountIdBacking,
            servers = serversBacking.toList(),
            settings = settingsBacking,
            lastError = lastError
        )
    }

    private fun loadFromPrefs() {
        runCatching {
            val sRaw = DesktopPrefs.getString(KEY_SETTINGS, "")
            if (sRaw.isNotBlank()) {
                val j = JSONObject(sRaw)
                settingsBacking = FxVpnSettings(
                    transport = j.optString("transport", "h2").ifBlank { "h2" },
                    tlsFragmentMode = j.optString("tlsFrag", "off").ifBlank { "off" },
                    pinnedEdgeIp = j.optString("pinnedIp", "").trim(),
                    useActiveVpnForApi = j.optBoolean("useVpnApi", true),
                    customApiProxy = j.optString("apiProxy", "").trim(),
                    autoRotateAccounts = j.optBoolean("autoRotate", true)
                )
            }
        }
        runCatching {
            val rawAcc = DesktopPrefs.getSecureString(KEY_ACCOUNTS, "[]")
            val arr = JSONArray(rawAcc)
            val list = mutableListOf<FxAccountRecord>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id", "").trim()
                if (id.isEmpty()) continue
                val lim = o.optLong("quotaLimitBytes", DEFAULT_FREE_QUOTA_BYTES).takeIf { it > 0 } ?: DEFAULT_FREE_QUOTA_BYTES
                val rem = o.optLong("quotaRemainingBytes", lim)
                list.add(
                    FxAccountRecord(
                        id = id,
                        email = o.optString("email", "Mozilla Account"),
                        accessToken = o.optString("accessToken", ""),
                        refreshToken = o.optString("refreshToken", ""),
                        accessExpiresAtSec = o.optLong("accessExpiresAtSec", 0L),
                        proxyPassJwt = o.optString("proxyPassJwt", ""),
                        proxyPassExpSec = o.optLong("proxyPassExpSec", 0L),
                        quotaLimitBytes = lim,
                        quotaRemainingBytes = rem,
                        quotaResetAt = o.optString("quotaResetAt", ""),
                        authMethod = o.optString("authMethod", "browser"),
                        localUsedSinceSyncBytes = o.optLong("localUsedSinceSyncBytes", 0L).coerceAtLeast(0L)
                    )
                )
            }
            accountsBacking.clear()
            accountsBacking.addAll(list)
            val savedActive = DesktopPrefs.getString(KEY_ACTIVE_ACC, "")
            activeAccountIdBacking = if (list.any { it.id == savedActive }) savedActive else list.firstOrNull()?.id.orEmpty()
        }
        runCatching {
            val rawSrv = DesktopPrefs.getString(KEY_SERVERS_CACHE, "")
            val parsed = if (rawSrv.isNotBlank()) parseServerListJson(rawSrv) else emptyList()
            serversBacking.clear()
            serversBacking.addAll(if (parsed.isNotEmpty()) parsed else FALLBACK_SERVERS)
        }
        if (serversBacking.isEmpty()) serversBacking.addAll(FALLBACK_SERVERS)
        emitState()
    }

    private fun persistAccounts() {
        val arr = JSONArray()
        for (a in accountsBacking) {
            arr.put(JSONObject().apply {
                put("id", a.id)
                put("email", a.email)
                put("accessToken", a.accessToken)
                put("refreshToken", a.refreshToken)
                put("accessExpiresAtSec", a.accessExpiresAtSec)
                put("proxyPassJwt", a.proxyPassJwt)
                put("proxyPassExpSec", a.proxyPassExpSec)
                put("quotaLimitBytes", a.quotaLimitBytes)
                put("quotaRemainingBytes", a.quotaRemainingBytes)
                put("quotaResetAt", a.quotaResetAt)
                put("authMethod", a.authMethod)
                put("localUsedSinceSyncBytes", a.localUsedSinceSyncBytes)
            })
        }
        DesktopPrefs.putSecureString(KEY_ACCOUNTS, arr.toString())
        DesktopPrefs.putString(KEY_ACTIVE_ACC, activeAccountIdBacking)
        emitState()
    }

    fun getSettings(): FxVpnSettings = settingsBacking

    fun updateSettings(transform: (FxVpnSettings) -> FxVpnSettings) {
        val next = transform(settingsBacking)
        settingsBacking = next
        val j = JSONObject().apply {
            put("transport", next.transport)
            put("tlsFrag", next.tlsFragmentMode)
            put("pinnedIp", next.pinnedEdgeIp.trim())
            put("useVpnApi", next.useActiveVpnForApi)
            put("apiProxy", next.customApiProxy.trim())
            put("autoRotate", next.autoRotateAccounts)
        }
        DesktopPrefs.putString(KEY_SETTINGS, j.toString())
        currentPinnedIp = next.pinnedEdgeIp.trim()
        currentTlsFrag = next.tlsFragmentMode
        currentTransport = next.transport
        emitState()
    }

    fun getActiveAccount(): FxAccountRecord? =
        accountsBacking.firstOrNull { it.id == activeAccountIdBacking } ?: accountsBacking.firstOrNull()

    fun setActiveAccount(accountId: String) {
        if (accountsBacking.any { it.id == accountId }) {
            activeAccountIdBacking = accountId
            persistAccounts()
        }
    }

    fun removeAccount(accountId: String) {
        accountsBacking.removeAll { it.id == accountId }
        if (activeAccountIdBacking == accountId) activeAccountIdBacking = accountsBacking.firstOrNull()?.id.orEmpty()
        persistAccounts()
    }

    private fun upsertAccount(acc: FxAccountRecord) {
        val idx = accountsBacking.indexOfFirst { it.id == acc.id || (acc.email.contains("@") && it.email.equals(acc.email, true)) }
        if (idx >= 0) {
            val keepId = accountsBacking[idx].id
            accountsBacking[idx] = acc.copy(id = keepId)
            activeAccountIdBacking = keepId
        } else {
            accountsBacking.add(0, acc)
            activeAccountIdBacking = acc.id
        }
        persistAccounts()
    }

    // ==================== PKCE BROWSER OAUTH & DIRECT FXA LOGIN ====================

    data class PkceOAuthSession(val authUrl: String, val state: String, val codeVerifier: String)

    fun createBrowserOAuthSession(): PkceOAuthSession {
        val verifierBytes = ByteArray(32).also { secureRandom.nextBytes(it) }
        val verifier = Base64.getUrlEncoder().withoutPadding().encodeToString(verifierBytes)
        val challengeHash = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(challengeHash)
        val state = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(16).also { secureRandom.nextBytes(it) })
        val url = "https://accounts.firefox.com/authorization" +
            "?client_id=$OAUTH_CLIENT_ID" +
            "&redirect_uri=${URLEncoder.encode(OAUTH_REDIRECT_URI, "UTF-8")}" +
            "&scope=${URLEncoder.encode(OAUTH_SCOPE, "UTF-8")}" +
            "&response_type=code" +
            "&access_type=offline" +
            "&state=$state" +
            "&code_challenge=$challenge" +
            "&code_challenge_method=S256"
        return PkceOAuthSession(url, state, verifier)
    }

    fun extractOAuthCodeFromRedirectInput(input: String): String {
        val t = input.trim()
        if (t.contains("code=")) {
            return t.substringAfter("code=").substringBefore("&").substringBefore("#").trim()
        }
        return t
    }

    private fun buildControlClient(timeoutSec: Long = 10L): OkHttpClient {
        val settings = settingsBacking
        val cookieJar = object : CookieJar {
            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                val list = sharedCookies.getOrPut(url.host.lowercase()) { mutableListOf() }
                synchronized(list) {
                    for (c in cookies) { list.removeAll { it.name == c.name }; list.add(c) }
                }
            }
            override fun loadForRequest(url: HttpUrl): List<Cookie> {
                val out = mutableListOf<Cookie>()
                val h = url.host.lowercase()
                for ((dom, list) in sharedCookies.entries) {
                    if (h == dom || h.endsWith(".$dom") || (dom.endsWith("firefox.com") && h.endsWith("firefox.com"))) {
                        synchronized(list) { out.addAll(list) }
                    }
                }
                return out
            }
        }
        val b = OkHttpClient.Builder()
            .connectTimeout(timeoutSec, TimeUnit.SECONDS)
            .readTimeout(timeoutSec + 4L, TimeUnit.SECONDS)
            .cookieJar(cookieJar)
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    val ip = DnsCleanResolver.resolveCleanIpv4(hostname)
                    return runCatching { listOf(InetAddress.getByName(ip)) }.getOrElse { Dns.SYSTEM.lookup(hostname) }
                }
            })

        val customPrx = parseProxySpec(settings.customApiProxy)
        val activeSocks = if (settings.useActiveVpnForApi && TunnelOrchestrator.isConnected && !runningFlag.get()) {
            TunnelOrchestrator.liveState.value.localSocksPort.takeIf { it in 1024..65535 } ?: 0
        } else 0

        if (customPrx != null) b.proxy(customPrx)
        else if (activeSocks > 0) b.proxy(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", activeSocks)))
        return b.build()
    }

    private fun parseProxySpec(spec: String): Proxy? {
        val t = spec.trim()
        if (t.isEmpty()) return null
        return runCatching {
            val u = URI(if (t.contains("://")) t else "socks5://$t")
            val host = u.host?.takeIf { it.isNotBlank() } ?: return null
            val isSocks = u.scheme?.startsWith("socks", true) == true
            val port = if (u.port > 0) u.port else if (isSocks) 1080 else 8080
            Proxy(if (isSocks) Proxy.Type.SOCKS else Proxy.Type.HTTP, InetSocketAddress(host, port))
        }.getOrNull()
    }

    private fun solveFastlyChallenge(client: OkHttpClient, originUrl: String): Boolean {
        synchronized(fastlySolveLock) {
            return try {
                val u = URI(originUrl)
                val baseOrigin = "${u.scheme}://${u.host}"
                val origins = buildList {
                    add(baseOrigin)
                    if (u.host.equals("api.accounts.firefox.com", true)) add("https://accounts.firefox.com")
                }
                for (origin in origins) {
                    val html = client.newCall(
                        Request.Builder().url("$origin/").header("User-Agent", UA_SOLVER).header("Accept", "text/html,*/*").build()
                    ).execute().use { it.body?.string().orEmpty() }
                    val sm = Regex("""["']([^"']*/_fs-ch-[^"']*/script\.js[^"']*)["']""").find(html)
                        ?: Regex("""["']([^"']*?/script\.js\?reload=true)["']""").find(html)
                        ?: continue
                    val sp = sm.groupValues[1]
                    val sUrl = if (sp.startsWith("http", true)) sp else "$origin$sp"
                    val sBody = client.newCall(
                        Request.Builder().url(sUrl).header("User-Agent", UA_SOLVER).header("Referer", "$origin/").build()
                    ).execute().use { it.body?.string().orEmpty() }
                    val initM = Regex("""init\(\s*(\[[\s\S]*?\])\s*,\s*"([^"]+)"\s*,\s*"([^"]+)"\s*\)""").findAll(sBody).lastOrNull()
                        ?: continue
                    val challenges = JSONArray(initM.groupValues[1])
                    val token = initM.groupValues[2]
                    val prefix = initM.groupValues[3].trimEnd('/')
                    val answers = JSONArray()
                    val alpha = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
                    val md = MessageDigest.getInstance("SHA-256")
                    for (i in 0 until challenges.length()) {
                        val cObj = challenges.optJSONObject(i) ?: continue
                        when (cObj.optString("type", "").lowercase()) {
                            "pow" -> {
                                val baseStr = cObj.optString("base", cObj.optString("challenge", ""))
                                val target = cObj.optString("hash", cObj.optString("target", "")).lowercase()
                                var solved = ""
                                outer@ for (a in alpha) {
                                    for (b in alpha) {
                                        val h = md.digest("$baseStr$a$b".toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
                                        if (h == target || (target.isNotEmpty() && h.startsWith(target))) { solved = "$a$b"; break@outer }
                                    }
                                }
                                answers.put(JSONObject().apply { put("type", "pow"); put("answer", solved) })
                            }
                            "pat" -> answers.put(JSONObject().apply { put("type", "pat"); put("answer", "") })
                            "clientmetrics" -> answers.put(JSONObject().apply {
                                put("type", "clientmetrics")
                                put("answer", JSONObject().apply {
                                    put("webdriver", false); put("platform", "Win32"); put("languages", JSONArray().put("en-US"))
                                })
                            })
                        }
                    }
                    val postUrl = if (prefix.startsWith("http", true)) "$prefix/fst-post-back" else "$origin$prefix/fst-post-back"
                    val payload = JSONObject().apply { put("token", token); put("data", answers) }.toString()
                    client.newCall(
                        Request.Builder().url(postUrl).post(payload.toRequestBody("application/json".toMediaType()))
                            .header("User-Agent", UA_SOLVER).header("Referer", "$origin/").build()
                    ).execute().use { if (it.isSuccessful) return true }
                }
                false
            } catch (_: Throwable) {
                false
            }
        }
    }

    private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(data)

    private fun pbkdf2Sha256(password: ByteArray, salt: ByteArray, iterations: Int, outLen: Int): ByteArray {
        val spec = PBEKeySpec(String(password, Charsets.UTF_8).toCharArray(), salt, iterations, outLen * 8)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }

    private fun hkdfSha256(ikm: ByteArray, info: ByteArray, outLen: Int): ByteArray {
        val prk = hmacSha256(ByteArray(32), ikm)
        val out = ByteArrayOutputStream(outLen + 32)
        var t = ByteArray(0); var counter = 1
        while (out.size() < outLen) {
            t = hmacSha256(prk, t + info + byteArrayOf(counter.toByte()))
            out.write(t); counter++
        }
        return out.toByteArray().copyOf(outLen)
    }

    private fun deriveAuthPwHex(email: String, password: String): String {
        val salt = "identity.mozilla.com/picl/v1/quickStretch:${email.trim().lowercase()}".toByteArray(Charsets.UTF_8)
        val stretched = pbkdf2Sha256(password.toByteArray(Charsets.UTF_8), salt, 1000, 32)
        val authPw = hkdfSha256(stretched, "identity.mozilla.com/picl/v1/authPW".toByteArray(Charsets.UTF_8), 32)
        return authPw.joinToString("") { "%02x".format(it) }
    }

    private fun buildHawkHeader(sessionTokenHex: String, method: String, fullUrl: String, jsonBody: String? = null): String {
        val clean = sessionTokenHex.trim()
        val tokBytes = ByteArray(clean.length / 2) { i -> clean.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        val derived = hkdfSha256(tokBytes, "identity.mozilla.com/picl/v1/sessionToken".toByteArray(Charsets.UTF_8), 64)
        val hawkId = derived.copyOfRange(0, 32).joinToString("") { "%02x".format(it) }
        val hawkKey = derived.copyOfRange(32, 64)
        val ts = (System.currentTimeMillis() / 1000L).toString()
        val nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(6).also { secureRandom.nextBytes(it) })
        val u = URI(fullUrl)
        val pathQ = (u.rawPath.ifBlank { "/" }) + (if (!u.rawQuery.isNullOrBlank()) "?${u.rawQuery}" else "")
        val port = if (u.port > 0) u.port else 443
        val payloadHash = if (jsonBody != null) {
            val pNorm = "hawk.1.payload\napplication/json\n$jsonBody\n"
            Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(pNorm.toByteArray(Charsets.UTF_8)))
        } else ""
        val normalized = "hawk.1.header\n$ts\n$nonce\n${method.uppercase()}\n$pathQ\n${u.host}\n$port\n$payloadHash\n\n"
        val mac = Base64.getEncoder().encodeToString(hmacSha256(hawkKey, normalized.toByteArray(Charsets.UTF_8)))
        return if (payloadHash.isNotEmpty()) {
            "Hawk id=\"$hawkId\", ts=\"$ts\", nonce=\"$nonce\", hash=\"$payloadHash\", mac=\"$mac\""
        } else {
            "Hawk id=\"$hawkId\", ts=\"$ts\", nonce=\"$nonce\", mac=\"$mac\""
        }
    }

    suspend fun exchangeOAuthCode(rawCodeOrUrl: String, codeVerifier: String, emailHint: String = ""): Pair<Boolean, String> =
        withContext(Dispatchers.IO) {
            val code = extractOAuthCodeFromRedirectInput(rawCodeOrUrl)
            if (code.length < 8) return@withContext false to "Invalid OAuth code or redirect URL"
            val client = buildControlClient()
            var lastErr = "Token exchange failed"
            for (base in listOf(FXA_PRIMARY, FXA_SIBLING)) {
                val url = "$base/token"
                val form = FormBody.Builder()
                    .add("client_id", OAUTH_CLIENT_ID)
                    .add("grant_type", "authorization_code")
                    .add("code", code)
                    .add("code_verifier", codeVerifier.trim())
                    .add("redirect_uri", OAUTH_REDIRECT_URI)
                    .build()
                for (attempt in 0 until 2) {
                    try {
                        val req = Request.Builder().url(url).post(form).header("User-Agent", UA_FXA).header("Accept", "application/json").build()
                        client.newCall(req).execute().use { resp ->
                            val body = resp.body?.string().orEmpty()
                            if (resp.code == 406 && attempt == 0) { solveFastlyChallenge(client, url); return@use }
                            if (resp.isSuccessful) {
                                val j = JSONObject(body)
                                val access = j.optString("access_token", "").trim()
                                val refresh = j.optString("refresh_token", "").trim()
                                val expIn = j.optLong("expires_in", 86400L)
                                if (access.isNotEmpty()) {
                                    val email = fetchFxaProfileEmail(client, access).ifBlank { emailHint.ifBlank { "Mozilla Account" } }
                                    val nowSec = System.currentTimeMillis() / 1000L
                                    val acc = FxAccountRecord(
                                        id = "fx_${email.hashCode()}_$nowSec",
                                        email = email, accessToken = access, refreshToken = refresh,
                                        accessExpiresAtSec = nowSec + expIn, authMethod = "browser"
                                    )
                                    upsertAccount(acc)
                                    val passRes = fetchOrRenewProxyPassSync(getActiveAccount() ?: acc, forceNew = true)
                                    fetchServerListSync(forceRefresh = true)
                                    return@withContext true to if (passRes.first) "Signed in as $email & Guardian JWT ready!" else "Signed in as $email (${passRes.second})"
                                }
                            } else {
                                lastErr = "HTTP ${resp.code}: ${body.take(100)}"
                            }
                        }
                    } catch (e: Throwable) {
                        lastErr = e.message ?: "Network error"
                    }
                }
            }
            false to lastErr
        }

    suspend fun loginWithEmailPassword(email: String, password: String): FxAuthStepResult = withContext(Dispatchers.IO) {
        val cleanEmail = email.trim()
        if (!cleanEmail.contains("@") || password.isEmpty()) return@withContext FxAuthStepResult(false, message = "Invalid email or password")
        val client = buildControlClient()
        val authPw = deriveAuthPwHex(cleanEmail, password)
        var lastErr = ""
        for (base in listOf(FXA_SIBLING, FXA_PRIMARY)) {
            val loginUrl = "$base/account/login"
            var includeMethod = true
            for (attempt in 0 until 2) {
                val bodyJson = JSONObject().apply {
                    put("email", cleanEmail); put("authPW", authPw)
                    if (includeMethod) put("verificationMethod", "email-2fa")
                }.toString()
                try {
                    val req = Request.Builder().url(loginUrl)
                        .post(bodyJson.toRequestBody("application/json".toMediaType()))
                        .header("User-Agent", UA_FXA).header("Accept", "application/json").build()
                    client.newCall(req).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        if (resp.code == 406 && attempt == 0) { solveFastlyChallenge(client, loginUrl); return@use }
                        if (resp.isSuccessful) {
                            val j = JSONObject(body)
                            val sessionTok = j.optString("sessionToken", "")
                            val uid = j.optString("uid", "")
                            val verified = j.optBoolean("sessionVerified", j.optBoolean("verified", false))
                            val verMethod = j.optString("verificationMethod", "")
                            if (sessionTok.isBlank()) return@use
                            if (!verified) {
                                return@withContext FxAuthStepResult(
                                    success = true,
                                    needs2Fa = !verMethod.equals("email", true),
                                    needsEmailLink = verMethod.equals("email", true),
                                    sessionToken = sessionTok, uid = uid,
                                    message = "Verification code sent to $cleanEmail — enter it below"
                                )
                            }
                            val ex = completeSessionToOAuth(client, sessionTok, cleanEmail)
                            return@withContext FxAuthStepResult(ex.first, message = ex.second)
                        } else {
                            val ej = runCatching { JSONObject(body) }.getOrNull()
                            if ((ej?.optInt("errno", 0) ?: 0) == 107 && includeMethod) { includeMethod = false; return@use }
                            lastErr = if (resp.code == 406) "Fastly blocked direct login (HTTP 406) — use Browser OAuth Sign-In"
                            else ej?.optString("message")?.ifBlank { null } ?: "HTTP ${resp.code}"
                        }
                    }
                } catch (e: Throwable) {
                    lastErr = e.message ?: "Network error"
                }
            }
        }
        FxAuthStepResult(false, message = lastErr.ifBlank { "Login failed" })
    }

    suspend fun verifyEmail2FaAndComplete(sessionToken: String, code: String, email: String): FxAuthStepResult =
        withContext(Dispatchers.IO) {
            val client = buildControlClient()
            val cleanCode = code.trim()
            if (cleanCode.isNotEmpty()) {
                val bodyJson = JSONObject().put("code", cleanCode).toString()
                var ok = false; var errMsg = ""
                for (base in listOf(FXA_SIBLING, FXA_PRIMARY)) {
                    val url = "$base/session/verify_code"
                    try {
                        val hawk = buildHawkHeader(sessionToken, "POST", url, bodyJson)
                        val req = Request.Builder().url(url).post(bodyJson.toRequestBody("application/json".toMediaType()))
                            .header("Authorization", hawk).header("User-Agent", UA_FXA).header("Accept", "application/json").build()
                        client.newCall(req).execute().use { resp ->
                            if (resp.isSuccessful) ok = true else errMsg = "HTTP ${resp.code}: ${resp.body?.string()?.take(90)}"
                        }
                        if (ok) break
                    } catch (e: Throwable) {
                        errMsg = e.message ?: "Error"
                    }
                }
                if (!ok) return@withContext FxAuthStepResult(false, needs2Fa = true, sessionToken = sessionToken, message = errMsg)
            }
            val ex = completeSessionToOAuth(client, sessionToken, email)
            FxAuthStepResult(ex.first, message = ex.second)
        }

    private suspend fun completeSessionToOAuth(client: OkHttpClient, sessionToken: String, email: String): Pair<Boolean, String> {
        val pkce = createBrowserOAuthSession()
        val challenge = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(MessageDigest.getInstance("SHA-256").digest(pkce.codeVerifier.toByteArray(Charsets.US_ASCII)))
        val bodyJson = JSONObject().apply {
            put("response_type", "code"); put("client_id", OAUTH_CLIENT_ID)
            put("redirect_uri", OAUTH_REDIRECT_URI); put("scope", OAUTH_SCOPE)
            put("state", pkce.state); put("access_type", "offline")
            put("code_challenge", challenge); put("code_challenge_method", "S256")
        }.toString()
        for (base in listOf(FXA_SIBLING, FXA_PRIMARY)) {
            val url = "$base/oauth/authorization"
            try {
                val hawk = buildHawkHeader(sessionToken, "POST", url, bodyJson)
                val req = Request.Builder().url(url).post(bodyJson.toRequestBody("application/json".toMediaType()))
                    .header("Authorization", hawk).header("User-Agent", UA_FXA).header("Accept", "application/json").build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val code = JSONObject(resp.body?.string().orEmpty()).optString("code", "").trim()
                        if (code.isNotEmpty()) return exchangeOAuthCode(code, pkce.codeVerifier, email)
                    }
                }
            } catch (_: Throwable) {}
        }
        return false to "OAuth authorization failed — use Browser OAuth Sign-In"
    }

    suspend fun importRefreshToken(refreshToken: String, label: String = ""): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val clean = refreshToken.trim()
        if (clean.length < 16) return@withContext false to "Invalid refresh token"
        val acc = FxAccountRecord(
            id = "fx_tok_${System.currentTimeMillis()}",
            email = label.trim().ifBlank { "Firefox Token" },
            accessToken = "", refreshToken = clean, accessExpiresAtSec = 0L, authMethod = "token"
        )
        val refreshed = refreshAccessTokenSync(acc) ?: return@withContext false to "Refresh token rejected by Mozilla"
        val email = fetchFxaProfileEmail(buildControlClient(), refreshed.accessToken).ifBlank { refreshed.email }
        val finalAcc = refreshed.copy(email = email)
        upsertAccount(finalAcc)
        val passRes = fetchOrRenewProxyPassSync(getActiveAccount() ?: finalAcc, forceNew = true)
        fetchServerListSync(forceRefresh = true)
        true to if (passRes.first) "Token imported ($email) & Guardian JWT ready!" else "Token imported ($email): ${passRes.second}"
    }

    private fun fetchFxaProfileEmail(client: OkHttpClient, accessToken: String): String = try {
        val req = Request.Builder().url("https://profile.accounts.firefox.com/v1/profile")
            .header("Authorization", "Bearer $accessToken").header("User-Agent", UA_FXA).build()
        client.newCall(req).execute().use { if (it.isSuccessful) JSONObject(it.body?.string().orEmpty()).optString("email", "").trim() else "" }
    } catch (_: Throwable) { "" }

    private fun refreshAccessTokenSync(acc: FxAccountRecord): FxAccountRecord? {
        if (acc.refreshToken.isBlank()) return null
        val client = buildControlClient()
        for (cid in listOf(OAUTH_CLIENT_ID, LEGACY_CLIENT_ID)) {
            for (base in listOf(FXA_PRIMARY, FXA_SIBLING)) {
                val url = "$base/token"
                val form = FormBody.Builder()
                    .add("client_id", cid).add("grant_type", "refresh_token")
                    .add("refresh_token", acc.refreshToken).add("scope", OAUTH_SCOPE).build()
                for (attempt in 0 until 2) {
                    try {
                        val req = Request.Builder().url(url).post(form).header("User-Agent", UA_FXA).header("Accept", "application/json").build()
                        client.newCall(req).execute().use { resp ->
                            if (resp.code == 406 && attempt == 0) { solveFastlyChallenge(client, url); return@use }
                            if (resp.isSuccessful) {
                                val j = JSONObject(resp.body?.string().orEmpty())
                                val newAccess = j.optString("access_token", "").trim()
                                val newRefresh = j.optString("refresh_token", "").trim().ifBlank { acc.refreshToken }
                                val expIn = j.optLong("expires_in", 86400L)
                                if (newAccess.isNotEmpty()) {
                                    val updated = acc.copy(
                                        accessToken = newAccess, refreshToken = newRefresh,
                                        accessExpiresAtSec = (System.currentTimeMillis() / 1000L) + expIn
                                    )
                                    upsertAccount(updated)
                                    return updated
                                }
                            }
                        }
                    } catch (_: Throwable) {}
                }
            }
        }
        return null
    }

    // ==================== GUARDIAN PROXYPASS JWT & 50GB QUOTA ====================

    private fun decodeJwtExp(jwt: String): Long = try {
        val parts = jwt.split(".")
        if (parts.size < 2) 0L else {
            val bytes = Base64.getUrlDecoder().decode(parts[1])
            JSONObject(String(bytes, Charsets.UTF_8)).optLong("exp", 0L)
        }
    } catch (_: Throwable) { 0L }

    private fun activateGuardian(client: OkHttpClient, accessToken: String): Boolean = try {
        val req = Request.Builder().url("$GUARDIAN_BASE/api/v1/fpn/activate")
            .post("{}".toRequestBody("application/json".toMediaType()))
            .header("Authorization", "Bearer $accessToken").header("User-Agent", UA_GUARDIAN).header("Accept", "application/json").build()
        client.newCall(req).execute().use { it.isSuccessful }
    } catch (_: Throwable) { false }

    fun fetchOrRenewProxyPassSync(startAccount: FxAccountRecord, forceNew: Boolean = false): Pair<Boolean, String> {
        val nowSec = System.currentTimeMillis() / 1000L
        if (!forceNew && startAccount.proxyPassJwt.isNotBlank() && startAccount.proxyPassExpSec > nowSec + 60L) {
            currentBearerJwt = startAccount.proxyPassJwt
            return true to "Cached ProxyPass valid"
        }
        var acc = startAccount
        if (acc.accessToken.isBlank() || acc.accessExpiresAtSec < nowSec + 60L) {
            acc = refreshAccessTokenSync(acc) ?: acc
        }
        if (acc.accessToken.isBlank()) return false to "Mozilla access token expired; sign in again"

        val client = buildControlClient()
        var triedRefresh = false; var triedActivate = false
        for (attempt in 0 until 4) {
            val url = "$GUARDIAN_BASE/api/v1/fpn/token"
            try {
                val req = Request.Builder().url(url).get()
                    .header("Authorization", "Bearer ${acc.accessToken}")
                    .header("User-Agent", UA_GUARDIAN).header("Accept", "application/json").build()
                client.newCall(req).execute().use { resp ->
                    val code = resp.code
                    val body = resp.body?.string().orEmpty()
                    if (code == 406) { solveFastlyChallenge(client, url); return@use }
                    if (code == 451) {
                        lastError = "HTTP 451 (Region restricted): connect another VPN first with 'Use Active VPN for API' enabled"
                        return false to lastError
                    }
                    if (code == 429) {
                        upsertAccount(acc.copy(quotaRemainingBytes = 0L))
                        if (settingsBacking.autoRotateAccounts && accountsBacking.size > 1) {
                            val next = accountsBacking.firstOrNull { it.id != acc.id && it.quotaRemainingBytes != 0L }
                            if (next != null) { setActiveAccount(next.id); return fetchOrRenewProxyPassSync(next, forceNew = true) }
                        }
                        lastError = "Monthly quota exhausted (HTTP 429)"
                        return false to lastError
                    }
                    if (code == 401 || code == 403) {
                        if (!triedRefresh) { triedRefresh = true; refreshAccessTokenSync(acc)?.let { acc = it }; return@use }
                        if (!triedActivate) { triedActivate = true; activateGuardian(client, acc.accessToken); return@use }
                        lastError = "Guardian rejected account (HTTP $code)"
                        return false to lastError
                    }
                    if (resp.isSuccessful) {
                        val jwt = JSONObject(body).optString("token", "").trim()
                        if (jwt.isNotEmpty()) {
                            val expSec = decodeJwtExp(jwt).takeIf { it > 0L } ?: (nowSec + 600L)
                            val lim = resp.header("X-Quota-Limit")?.trim()?.toLongOrNull()?.takeIf { it > 0 } ?: acc.quotaLimitBytes
                            val rem = resp.header("X-Quota-Remaining")?.trim()?.toLongOrNull() ?: acc.quotaRemainingBytes
                            val rst = resp.header("X-Quota-Reset")?.trim().orEmpty().ifBlank { acc.quotaResetAt }
                            val updated = acc.copy(
                                proxyPassJwt = jwt, proxyPassExpSec = expSec,
                                quotaLimitBytes = lim, quotaRemainingBytes = rem, quotaResetAt = rst, localUsedSinceSyncBytes = 0L
                            )
                            upsertAccount(updated)
                            currentBearerJwt = jwt
                            AppLogger.success("FirefoxVPN", "ProxyPass JWT ready (exp=${expSec - nowSec}s)")
                            return true to "OK"
                        }
                    } else {
                        lastError = "Guardian HTTP $code"
                    }
                }
            } catch (e: Throwable) {
                lastError = "Guardian error: ${e.message}"
            }
        }
        return false to lastError.ifBlank { "Guardian failed" }
    }

    // ==================== MOZILLA REMOTE SETTINGS LIVE SERVER LIST ====================

    suspend fun fetchServerList(forceRefresh: Boolean = false): List<FxServerNode> = withContext(Dispatchers.IO) {
        fetchServerListSync(forceRefresh)
    }

    fun fetchServerListSync(forceRefresh: Boolean = false): List<FxServerNode> {
        if (!forceRefresh && serversBacking.size > FALLBACK_SERVERS.size) return serversBacking.toList()
        val client = buildControlClient(8L)
        try {
            val req = Request.Builder().url(REMOTE_SETTINGS_URL)
                .header("User-Agent", UA_GUARDIAN).header("Accept", "application/json").build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    val parsed = parseServerListJson(body)
                    if (parsed.isNotEmpty()) {
                        DesktopPrefs.putString(KEY_SERVERS_CACHE, body)
                        serversBacking.clear()
                        serversBacking.addAll(parsed)
                        emitState()
                        AppLogger.info("FirefoxVPN", "Synced ${parsed.size} live Fastly servers from Mozilla Remote Settings")
                        return parsed
                    }
                }
            }
        } catch (_: Throwable) {}
        if (serversBacking.isEmpty()) { serversBacking.addAll(FALLBACK_SERVERS); emitState() }
        return serversBacking.toList()
    }

    private fun parseServerListJson(raw: String): List<FxServerNode> {
        val out = mutableListOf<FxServerNode>()
        try {
            val data = JSONObject(raw).optJSONArray("data") ?: return emptyList()
            for (i in 0 until data.length()) {
                val rec = data.optJSONObject(i) ?: continue
                if (rec.optString("filter_expression", "").contains("< 0")) continue
                val countryObj = rec.optJSONObject("country") ?: rec
                val cc = countryObj.optString("code", "").trim().uppercase()
                var cName = countryObj.optString("name", "").trim()
                if (cc.isEmpty() || cName.contains("CatchAll", true)) continue
                val isRec = cc.equals("REC", true)
                if (isRec) cName = "Recommended"
                val cities = countryObj.optJSONArray("cities") ?: continue
                for (c in 0 until cities.length()) {
                    val cityObj = cities.optJSONObject(c) ?: continue
                    val rawCity = cityObj.optString("name", "").trim()
                    val cityCode = cityObj.optString("code", "").trim().uppercase()
                    if (rawCity.contains("CatchAll", true)) continue
                    val friendlyCity = when {
                        isRec -> "Fastest Edge"
                        rawCity.isNotBlank() && !rawCity.equals(cName, true) && !rawCity.equals(cc, true) -> rawCity
                        POP_CITY_MAP.containsKey(cityCode) -> POP_CITY_MAP[cityCode].orEmpty()
                        else -> ""
                    }
                    val srvs = cityObj.optJSONArray("servers") ?: continue
                    for (s in 0 until srvs.length()) {
                        val sObj = srvs.optJSONObject(s) ?: continue
                        if (sObj.optBoolean("quarantined", false)) continue
                        var host = sObj.optString("hostname", "").trim()
                        var port = sObj.optInt("port", 2499).takeIf { it in 1..65535 } ?: 2499
                        val protos = sObj.optJSONArray("protocols")
                        if (protos != null && protos.length() > 0) {
                            for (p in 0 until protos.length()) {
                                val pObj = protos.optJSONObject(p) ?: continue
                                if (pObj.optString("name", "").equals("connect", true)) {
                                    host = pObj.optString("host", host).trim()
                                    port = pObj.optInt("port", port).takeIf { it in 1..65535 } ?: port
                                    break
                                }
                            }
                        }
                        if (host.isNotBlank()) {
                            out.add(FxServerNode(cc, cName.ifBlank { cc }, friendlyCity, host.lowercase(), port, isRec, -1, if (isRec) "AUTO" else cityCode))
                        }
                    }
                }
            }
        } catch (_: Throwable) {}
        return out.sortedWith(compareByDescending<FxServerNode> { it.isRecommended }.thenBy { it.countryName.lowercase() }.thenBy { it.cityName.lowercase() })
            .distinctBy { "${it.host.lowercase()}:${it.port}" }
    }

    fun buildUriForServer(node: FxServerNode, settings: FxVpnSettings = settingsBacking): String {
        val params = mutableListOf("country=${URLEncoder.encode(node.countryCode, "UTF-8")}", "transport=${settings.transport}")
        if (node.cityName.isNotBlank()) params.add("city=${URLEncoder.encode(node.cityName, "UTF-8")}")
        if (settings.tlsFragmentMode != "off") params.add("frag=${settings.tlsFragmentMode}")
        if (settings.pinnedEdgeIp.isNotBlank()) params.add("edge=${URLEncoder.encode(settings.pinnedEdgeIp.trim(), "UTF-8")}")
        val remark = URLEncoder.encode("FirefoxVPN ${node.displayTitle}", "UTF-8").replace("+", "%20")
        return "firefoxvpn://${node.countryCode}@${node.host}:${node.port}?${params.joinToString("&")}#$remark"
    }

    // ==================== FASTLY EDGE TLS + REAL PING ====================

    private fun resolveEdgeIpCached(edgeHost: String, pinnedIp: String): String {
        val pin = pinnedIp.trim().removeSurrounding("[", "]")
        if (pin.isNotEmpty()) return pin
        val clean = edgeHost.trim().removeSurrounding("[", "]")
        if (clean.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")) || clean.contains(":")) return clean
        val now = System.currentTimeMillis()
        dnsIpCache[clean]?.let { (c, ts) -> if (now - ts < 300_000L && c.isNotBlank()) return c }
        val resolved = DnsCleanResolver.resolveCleanIpv4(clean).takeIf { it.isNotBlank() && !it.startsWith("10.") && !it.startsWith("127.") }
            ?: if (clean.endsWith("fastly-masque.net", true)) FASTLY_FALLBACK_EDGE_IPS.first() else clean
        dnsIpCache[clean] = resolved to now
        return resolved
    }

    fun measureEdgePing(cfg: ParsedConfig, timeoutMs: Int = 2400): Long {
        val edgeHost = cfg.server.trim().ifBlank { "p.m1.fastly-masque.net" }
        val edgePort = cfg.port.takeIf { it in 1..65535 } ?: 2499
        val pinnedIp = cfg.host.trim().ifBlank { settingsBacking.pinnedEdgeIp }
        val dialIp = resolveEdgeIpCached(edgeHost, pinnedIp)
        val frag = if (cfg.allowInsecure && settingsBacking.tlsFragmentMode == "off") "sni" else settingsBacking.tlsFragmentMode
        val perAttempt = timeoutMs.coerceIn(1400, 3200)
        for (fm in if (frag == "off") listOf("off", "sni") else listOf(frag)) {
            var ssl: SSLSocket? = null
            try {
                val t0 = System.nanoTime()
                val (s, _) = openSingleEdgeTlsAttempt(dialIp, edgeHost, edgePort, fm, wantH2 = true, timeoutMs = perAttempt)
                ssl = s
                return ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)
            } catch (_: Throwable) {
            } finally {
                runCatching { ssl?.close() }
            }
        }
        return -1L
    }

    private class TlsClientHelloFragmenter(out: OutputStream, private val mode: String) : FilterOutputStream(out) {
        private var remaining = if (mode == "first-byte") 1 else 180
        override fun write(b: ByteArray, off: Int, len: Int) {
            if (remaining > 0 && len > 0) {
                if (mode == "first-byte") {
                    out.write(b, off, 1); out.flush(); remaining = 0
                    if (len > 1) { runCatching { Thread.sleep(3) }; out.write(b, off + 1, len - 1); out.flush() }
                } else {
                    var pos = off; val end = off + len
                    while (pos < end) {
                        val step = if (remaining > 0) minOf(9, end - pos) else (end - pos)
                        out.write(b, pos, step); out.flush(); pos += step
                        if (remaining > 0) {
                            remaining = (remaining - step).coerceAtLeast(0)
                            if (pos < end) runCatching { Thread.sleep(2) }
                        }
                    }
                }
            } else out.write(b, off, len)
        }
    }

    private val FASTLY_TRUSTED_ROOTS_PEM = """
-----BEGIN CERTIFICATE-----
MIICCzCCAZGgAwIBAgISEdK7ujNu1LzmJGjFDYQdmOhDMAoGCCqGSM49BAMDMEYx
CzAJBgNVBAYTAkJFMRkwFwYDVQQKExBHbG9iYWxTaWduIG52LXNhMRwwGgYDVQQD
ExNHbG9iYWxTaWduIFJvb3QgRTQ2MB4XDTE5MDMyMDAwMDAwMFoXDTQ2MDMyMDAw
MDAwMFowRjELMAkGA1UEBhMCQkUxGTAXBgNVBAoTEEdsb2JhbFNpZ24gbnYtc2Ex
HDAaBgNVBAMTE0dsb2JhbFNpZ24gUm9vdCBFNDYwdjAQBgcqhkjOPQIBBgUrgQQA
IgNiAAScDrHPt+ieUnd1NPqlRqetMhkytAepJ8qUuwzSChDH2omwlwxwEwkBjtjq
R+q+soArzfwoDdusvKSGN+1wCAB16pMLey5SnCNoIwZD7JIvU4Tb+0cUB+hflGdd
yXqBPCCjQjBAMA4GA1UdDwEB/wQEAwIBhjAPBgNVHRMBAf8EBTADAQH/MB0GA1Ud
DgQWBBQxCpCPtsad0kRLgLWi5h+xEk8blTAKBggqhkjOPQQDAwNoADBlAjEA31SQ
7Zvvi5QCkxeCmb6zniz2C5GMn0oUsfZkvLtoURMMA/cVi4RguYv/Uo7njLwcAjA8
+RHUjE7AwWHCFUyqqx0LMV87HOIAl0Qx5v5zli/altP+CAezNIm8BZ/3Hobui3A=
-----END CERTIFICATE-----
-----BEGIN CERTIFICATE-----
MIIFWjCCA0KgAwIBAgISEdK7udcjGJ5AXwqdLdDfJWfRMA0GCSqGSIb3DQEBDAUA
MEYxCzAJBgNVBAYTAkJFMRkwFwYDVQQKExBHbG9iYWxTaWduIG52LXNhMRwwGgYD
VQQDExNHbG9iYWxTaWduIFJvb3QgUjQ2MB4XDTE5MDMyMDAwMDAwMFoXDTQ2MDMy
MDAwMDAwMFowRjELMAkGA1UEBhMCQkUxGTAXBgNVBAoTEEdsb2JhbFNpZ24gbnYtc2Ex
HDAaBgNVBAMTE0dsb2JhbFNpZ24gUm9vdCBSNDYwggIiMA0GCSqGSIb3DQEB
AQUAA4ICDwAwggIKAoICAQCsrHQy6LNl5brtQyYdpokNRbopiLKkHWPd08EsCVeJ
OaFV6Wc0dwxu5FUdUiXSE2te4R2pt32JMl8Nnp8semNgQB+msLZ4j5lUlghYruQG
vGIFAha/r6gjA7aUD7xubMLL1aa7DOn2wQL7Id5m3RerdELv8HQvJfTqa1VbkNud
316HCkD7rRlr+/fKYIje2sGP1q7Vf9Q8g+7XFkyDRTNrJ9CG0Bwta/OrffGFqfUo
0q3v84RLHIf8E6M6cqJaESvWJ3En7YEtbWaBkoe0G1h6zD8K+kZPTXhc+CtI4wSE
y132tGqzZfxCnlEmIyDLPRT5ge1lFgBPGmSXZgjPjHvjK8Cd+RTyG/FWaha/LIWF
zXg4mutCagI0GIMXTpRW+LaCtfOW3T3zvn8gdz57GSNrLNRyc0NXfeD412lPFzYE
+cCQYDdF3uYM2HSNrpyibXRdQr4G9dlkbgIQrImwTDsHTUB+JMWKmIJ5jqSngiCN
I/onccnfxkF0oE32kRbcRoxfKWMxWXEM2G/CtjJ9++ZdU6Z+Ffy7dXxd7Pj2Fxzs
x2sZy/N78CsHpdlseVR2bJ0cpm4O6XkMqCNqo98bMDGfsVR7/mrLZqrcZdCinkqa
ByFrgY/bxFn63iLABJzjqls2k+g9vXqhnQt2sQvHnf3PmKgGwvgqo6GDoLclcqUC
4wIDAQABo0IwQDAOBgNVHQ8BAf8EBAMCAYYwDwYDVR0TAQH/BAUwAwEB/zAdBgNV
HQ4EFgQUA1yrc4GHqMywptWU4jaWSf8FmSwwDQYJKoZIhvcNAQEMBQADggIBAHx4
7PYCLLtbfpIrXTncvtgdokIzTfnvpCo7RGkerNlFo048p9gkUbJUHJNOxO97k4Vg
JuoJSOD1u8fpaNK7ajFxzHmuEajwmf3lH7wvqMxX63bEIaZHU1VNaL8FpO7XJqti
2kM3S+LGteWygxk6x9PbTZ4IevPuzz5i+6zoYMzRx6Fcg0XERczzF2sUyQQCPtIk
pnnpHs6i58FZFZ8d4kuaPp92CC1r2LpXFNqD6v6MVenQTqnMdzGxRBF6XLE+0xRF
FRhiJBPSy03OXIPBNvIQtQ6IbbjhVp+J3pZmOUdkLG5NrmJ7v2B0GbhWrJKsFjLt
rWhV/pi60zTe9Mlhww6G9kuEYO4Ne7UyWHmRVSyBQ7N0H3qqJZ4d16GLuc1CLgSk
ZoNNiTW2bKg2SnkheCLQQrzRQDGQob4Ez8pn7fXwgNNgyYMqIgXQBztSvwyeqiv5
u+YfjyW6hY0XHgL+XVAEV8/+LbzvXMAaq7afJMbfc2hIkCwU9D9SGuTSyxTDYWnP
4vkYxboznxSjBF25cfe1lNj2M8FawTSLfJvdkzrnE6JwYZ+vj+vYxXX4M2bUdGc6
N3ec592kD3ZDZopD8p/7DEJ4Y9HiD2971KE9dJeFt0g5QdYg/NA6s/rob8SKunE3
vouXsXgxT7PntgMTzlSdriVZzH81Xwj3QEUxeCp6
-----END CERTIFICATE-----
""".trimIndent()

    private val bundledFastlyTrustManager: X509TrustManager? by lazy {
        runCatching {
            val cf = CertificateFactory.getInstance("X.509")
            val ks = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null) }
            var idx = 0
            cf.generateCertificates(ByteArrayInputStream(FASTLY_TRUSTED_ROOTS_PEM.toByteArray(Charsets.UTF_8))).forEach { c ->
                ks.setCertificateEntry("fastly_root_${idx++}", c)
            }
            TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(ks) }
                .trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
        }.getOrNull()
    }

    private fun certMatchesFastlyHost(cert: X509Certificate, expectedHost: String): Boolean {
        val target = expectedHost.trim().lowercase()
        val names = mutableListOf<String>()
        runCatching {
            cert.subjectAlternativeNames?.forEach { entry ->
                entry?.getOrNull(1)?.toString()?.trim()?.lowercase()?.takeIf { it.isNotBlank() }?.let { names.add(it) }
            }
        }
        Regex("CN=([^,]+)", RegexOption.IGNORE_CASE).find(cert.subjectX500Principal?.name.orEmpty())
            ?.groupValues?.getOrNull(1)?.trim()?.lowercase()?.takeIf { it.isNotBlank() }?.let { names.add(it) }
        return names.any { pat ->
            pat == target || (pat.startsWith("*.") && target.endsWith(pat.removePrefix("*")) && !target.removeSuffix(pat.removePrefix("*")).contains('.'))
        }
    }

    private fun buildFastlyEdgeSslContext(expectedHost: String): SSLContext {
        val sysTm = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            .apply { init(null as KeyStore?) }.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
        val extraTm = bundledFastlyTrustManager
        val fastlyTm = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> =
                ((sysTm?.acceptedIssuers?.toList() ?: emptyList()) + (extraTm?.acceptedIssuers?.toList() ?: emptyList())).toTypedArray()
            override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) {
                if (chain.isNullOrEmpty()) throw java.security.cert.CertificateException("Empty chain")
                var err: Throwable? = null
                if (sysTm != null) {
                    try {
                        sysTm.checkServerTrusted(chain, authType)
                        if (!certMatchesFastlyHost(chain[0], expectedHost)) throw java.security.cert.CertificateException("Hostname mismatch")
                        return
                    } catch (e: Throwable) { err = e }
                }
                if (extraTm != null) {
                    extraTm.checkServerTrusted(chain, authType)
                    if (!certMatchesFastlyHost(chain[0], expectedHost)) throw java.security.cert.CertificateException("Hostname mismatch")
                    return
                }
                throw java.security.cert.CertificateException("Fastly TLS verification failed for $expectedHost", err)
            }
        }
        return SSLContext.getInstance("TLS").apply { init(null, arrayOf<TrustManager>(fastlyTm), secureRandom) }
    }

    private fun openSingleEdgeTlsAttempt(
        dialIp: String, edgeHost: String, edgePort: Int, fragMode: String, wantH2: Boolean, timeoutMs: Int
    ): Pair<SSLSocket, String> {
        val raw = Socket().apply { tcpNoDelay = true }
        runCatching { raw.receiveBufferSize = 512 * 1024; raw.sendBufferSize = 512 * 1024 }
        try {
            raw.connect(InetSocketAddress(InetAddress.getByName(dialIp), edgePort), timeoutMs)
            val base = if (fragMode == "first-byte" || fragMode == "sni") {
                object : Socket() {
                    override fun getInputStream() = raw.getInputStream()
                    override fun getOutputStream() = TlsClientHelloFragmenter(raw.getOutputStream(), fragMode)
                    override fun close() = raw.close()
                    override fun isConnected() = raw.isConnected
                    override fun isClosed() = raw.isClosed
                    override fun getInetAddress() = raw.inetAddress
                    override fun getPort() = raw.port
                    override fun getLocalAddress() = raw.localAddress
                    override fun getLocalPort() = raw.localPort
                    override fun getRemoteSocketAddress() = raw.remoteSocketAddress
                    override fun getLocalSocketAddress() = raw.localSocketAddress
                    override fun setSoTimeout(t: Int) { raw.soTimeout = t }
                    override fun getSoTimeout() = raw.soTimeout
                    override fun setTcpNoDelay(on: Boolean) { raw.tcpNoDelay = on }
                    override fun getTcpNoDelay() = raw.tcpNoDelay
                }
            } else raw
            val factory = buildFastlyEdgeSslContext(edgeHost).socketFactory as SSLSocketFactory
            val ssl = factory.createSocket(base, edgeHost, edgePort, true) as SSLSocket
            val params = ssl.sslParameters
            params.endpointIdentificationAlgorithm = "HTTPS"
            params.applicationProtocols = if (wantH2) arrayOf("h2", "http/1.1") else arrayOf("http/1.1")
            runCatching { params.serverNames = listOf(SNIHostName(edgeHost)) }
            ssl.sslParameters = params
            ssl.soTimeout = timeoutMs
            ssl.startHandshake()
            ssl.soTimeout = 0
            return ssl to (ssl.applicationProtocol ?: "")
        } catch (e: Throwable) {
            runCatching { raw.close() }
            throw e
        }
    }

    private fun openEdgeTlsSocket(
        edgeHost: String, edgePort: Int, pinnedIp: String, fragMode: String, wantH2: Boolean, timeoutMs: Int = 5500
    ): Pair<SSLSocket, String> {
        val primaryIp = resolveEdgeIpCached(edgeHost, pinnedIp)
        val attempts = buildList {
            add(primaryIp to fragMode)
            if (fragMode == "off") add(primaryIp to "sni")
            if (pinnedIp.isBlank() && edgeHost.endsWith("fastly-masque.net", true)) {
                FASTLY_FALLBACK_EDGE_IPS.firstOrNull { it != primaryIp }?.let { add(it to (if (fragMode == "off") "sni" else fragMode)) }
            }
        }
        var lastEx: Throwable? = null
        for ((ip, fm) in attempts) {
            try { return openSingleEdgeTlsAttempt(ip, edgeHost, edgePort, fm, wantH2, timeoutMs) } catch (e: Throwable) { lastEx = e }
        }
        throw lastEx ?: java.io.IOException("Fastly TLS connect failed for $edgeHost:$edgePort")
    }

    // ==================== RFC 7540 HTTP/2 MULTIPLEXED CONNECT POOL ====================

    private class H2Stream(val id: Int, initSendWin: Int) {
        val connectLatch = CountDownLatch(1)
        @Volatile var statusCode: Int = 0
        @Volatile var remoteClosed: Boolean = false
        @Volatile var localClosed: Boolean = false
        val sendWindow = AtomicInteger(initSendWin)
        val rxSinceWinUpdate = AtomicInteger(0)
        val rxQueue = LinkedBlockingQueue<ByteArray>(512)
    }

    private class H2ConnectSession(private val ssl: SSLSocket) {
        private val out: OutputStream = ssl.getOutputStream()
        private val inp = DataInputStream(ssl.getInputStream())
        private val writeLock = Any()
        private val windowLock = Object()
        private val nextStreamId = AtomicInteger(1)
        private val streams = ConcurrentHashMap<Int, H2Stream>()
        private val connSendWindow = AtomicInteger(65535)
        private val connRxSinceUpdate = AtomicInteger(0)
        @Volatile var peerInitWindow: Int = 65535
        @Volatile var peerMaxFrame: Int = 32768
        @Volatile var closed: Boolean = false
        @Volatile var goAway: Boolean = false
        private val lastActivityMs = AtomicLong(System.currentTimeMillis())

        init {
            synchronized(writeLock) {
                out.write("PRI * HTTP/2.0\r\n\r\nSM\r\n\r\n".toByteArray(Charsets.US_ASCII))
                val settingsPayload = ByteBuffer.allocate(24).order(ByteOrder.BIG_ENDIAN)
                    .putShort(0x01).putInt(0).putShort(0x02).putInt(0)
                    .putShort(0x04).putInt(2 * 1024 * 1024).putShort(0x05).putInt(32768).array()
                writeFrameLocked(0x04, 0x00, 0, settingsPayload)
                writeFrameLocked(0x08, 0x00, 0, ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(8 * 1024 * 1024).array())
                out.flush()
            }
            thread(start = true, isDaemon = true, name = "Kpc-FxH2Reader") { readLoop() }
            thread(start = true, isDaemon = true, name = "Kpc-FxH2Ping") { keepaliveLoop() }
        }

        private fun writeFrameLocked(type: Int, flags: Int, streamId: Int, payload: ByteArray, offset: Int = 0, len: Int = payload.size) {
            val hdr = byteArrayOf(
                ((len ushr 16) and 0xFF).toByte(), ((len ushr 8) and 0xFF).toByte(), (len and 0xFF).toByte(),
                type.toByte(), flags.toByte(),
                ((streamId ushr 24) and 0x7F).toByte(), ((streamId ushr 16) and 0xFF).toByte(),
                ((streamId ushr 8) and 0xFF).toByte(), (streamId and 0xFF).toByte()
            )
            out.write(hdr)
            if (len > 0) out.write(payload, offset, len)
        }

        private fun writeHpackString(bos: ByteArrayOutputStream, s: String) {
            val bytes = s.toByteArray(Charsets.US_ASCII)
            if (bytes.size < 127) bos.write(bytes.size) else {
                bos.write(127); var rem = bytes.size - 127
                while (rem >= 128) { bos.write((rem and 0x7F) or 0x80); rem = rem ushr 7 }
                bos.write(rem)
            }
            bos.write(bytes)
        }

        private fun encodeConnectHeaders(authority: String, bearerJwt: String): ByteArray {
            val bos = ByteArrayOutputStream(256 + bearerJwt.length)
            bos.write(0x02); writeHpackString(bos, "CONNECT")
            bos.write(0x01); writeHpackString(bos, authority)
            bos.write(0x10); writeHpackString(bos, "proxy-authorization"); writeHpackString(bos, "Bearer $bearerJwt")
            bos.write(0x00); writeHpackString(bos, "user-agent"); writeHpackString(bos, UA_FXA)
            return bos.toByteArray()
        }

        private fun decodeStatusFromHeaderBlock(block: ByteArray): Int {
            if (block.isEmpty()) return 0
            var pos = 0
            while (pos < block.size && (block[pos].toInt() and 0xE0) == 0x20) {
                val sz = block[pos++].toInt() and 0x1F
                if (sz == 31) while (pos < block.size && (block[pos++].toInt() and 0x80) != 0) {}
            }
            if (pos >= block.size) return 0
            val b0 = block[pos].toInt() and 0xFF
            if ((b0 and 0x80) != 0) {
                return when (b0 and 0x7F) { 8 -> 200; 9 -> 204; 10 -> 206; 11 -> 304; 12 -> 400; 13 -> 404; 14 -> 500; else -> 0 }
            }
            // Literal :status header (name index 8): e.g. 0x48 / 0x08 / 0x18 followed by string length & bytes
            val nameIdx = when {
                (b0 and 0xC0) == 0x40 -> b0 and 0x3F
                (b0 and 0xF0) == 0x00 || (b0 and 0xF0) == 0x10 -> b0 and 0x0F
                else -> -1
            }
            if (nameIdx == 8 && pos + 2 < block.size) {
                val lenByte = block[pos + 1].toInt() and 0xFF
                val isHuff = (lenByte and 0x80) != 0
                val strLen = lenByte and 0x7F
                if (!isHuff && pos + 2 + strLen <= block.size) {
                    val str = String(block, pos + 2, strLen, Charsets.US_ASCII)
                    str.toIntOrNull()?.let { return it }
                } else if (isHuff && pos + 2 + strLen <= block.size) {
                    // Common Huffman-encoded 3-digit HTTP status codes (RFC 7541 Appendix B)
                    val hex = (pos + 2 until pos + 2 + strLen).joinToString("") { "%02x".format(block[it]) }
                    return when (hex) {
                        "6402" -> 302
                        "6403" -> 303
                        "640e" -> 401
                        "640eff" -> 401
                        "6403ff" -> 403
                        "640fff" -> 407
                        else -> 407
                    }
                }
            }
            return 200
        }

        fun openConnectStream(authority: String, bearerJwt: String, timeoutMs: Long = 8000L): H2Stream? {
            if (closed || goAway || !runningFlag.get()) return null
            val hdrBlock = encodeConnectHeaders(authority, bearerJwt)
            val stream: H2Stream
            try {
                synchronized(writeLock) {
                    if (closed || goAway || !runningFlag.get()) return null
                    val sid = nextStreamId.getAndAdd(2)
                    stream = H2Stream(sid, peerInitWindow)
                    streams[sid] = stream
                    writeFrameLocked(0x01, 0x04, sid, hdrBlock)
                    out.flush()
                }
                lastActivityMs.set(System.currentTimeMillis())
            } catch (_: Throwable) { closeSession(); return null }
            val got = runCatching { stream.connectLatch.await(timeoutMs, TimeUnit.MILLISECONDS) }.getOrDefault(false)
            if (!got || stream.statusCode !in 200..299) {
                if (stream.statusCode == 407 || stream.statusCode == 401) {
                    getActiveAccount()?.let { acc -> workerExecutor.execute { runCatching { fetchOrRenewProxyPassSync(acc, forceNew = true) } } }
                }
                closeStream(stream, sendRst = true)
                return null
            }
            return stream
        }

        fun sendData(stream: H2Stream, buf: ByteArray, length: Int): Boolean {
            if (closed || !runningFlag.get() || stream.localClosed || stream.remoteClosed) return false
            var off = 0
            while (off < length && !closed && runningFlag.get() && !stream.remoteClosed) {
                var avail = 0; var aborted = false
                synchronized(windowLock) {
                    var waited = 0
                    while (!closed && runningFlag.get() && !stream.remoteClosed && (connSendWindow.get() <= 0 || stream.sendWindow.get() <= 0)) {
                        try { windowLock.wait(200) } catch (_: Throwable) { aborted = true; break }
                        waited += 200; if (waited >= 10_000) { aborted = true; break }
                    }
                    if (closed || !runningFlag.get() || stream.remoteClosed) aborted = true
                    else if (!aborted) {
                        avail = minOf(length - off, peerMaxFrame.coerceIn(4096, 32768), connSendWindow.get(), stream.sendWindow.get())
                        if (avail > 0) { connSendWindow.addAndGet(-avail); stream.sendWindow.addAndGet(-avail) }
                    }
                }
                if (aborted) return false
                if (avail <= 0) continue
                try {
                    synchronized(writeLock) { writeFrameLocked(0x00, 0x00, stream.id, buf, off, avail); out.flush() }
                    lastActivityMs.set(System.currentTimeMillis())
                } catch (_: Throwable) { closeSession(); return false }
                off += avail
            }
            return true
        }

        fun closeStream(stream: H2Stream, sendRst: Boolean = false) {
            if (stream.localClosed) return
            stream.localClosed = true
            streams.remove(stream.id)
            stream.rxQueue.offer(ByteArray(0))
            if (!closed) {
                runCatching {
                    synchronized(writeLock) {
                        if (sendRst) writeFrameLocked(0x03, 0x00, stream.id, byteArrayOf(0, 0, 0, 8))
                        else writeFrameLocked(0x00, 0x01, stream.id, ByteArray(0))
                        out.flush()
                    }
                }
            }
        }

        private fun readLoop() {
            val hdr = ByteArray(9)
            try {
                while (!closed && runningFlag.get()) {
                    inp.readFully(hdr)
                    val len = ((hdr[0].toInt() and 0xFF) shl 16) or ((hdr[1].toInt() and 0xFF) shl 8) or (hdr[2].toInt() and 0xFF)
                    val type = hdr[3].toInt() and 0xFF
                    val flags = hdr[4].toInt() and 0xFF
                    val sid = ((hdr[5].toInt() and 0x7F) shl 24) or ((hdr[6].toInt() and 0xFF) shl 16) or ((hdr[7].toInt() and 0xFF) shl 8) or (hdr[8].toInt() and 0xFF)
                    val payload = if (len > 0) ByteArray(len).also { inp.readFully(it) } else ByteArray(0)
                    lastActivityMs.set(System.currentTimeMillis())
                    when (type) {
                        0x04 -> if ((flags and 0x01) == 0) {
                            var p = 0
                            while (p + 6 <= payload.size) {
                                val sId = ((payload[p].toInt() and 0xFF) shl 8) or (payload[p + 1].toInt() and 0xFF)
                                val sVal = ByteBuffer.wrap(payload, p + 2, 4).order(ByteOrder.BIG_ENDIAN).int
                                if (sId == 0x04 && sVal > 0) {
                                    val delta = sVal - peerInitWindow; peerInitWindow = sVal
                                    streams.values.forEach { it.sendWindow.addAndGet(delta) }
                                    synchronized(windowLock) { windowLock.notifyAll() }
                                } else if (sId == 0x05 && sVal in 16384..16777215) peerMaxFrame = sVal.coerceAtMost(32768)
                                p += 6
                            }
                            synchronized(writeLock) { writeFrameLocked(0x04, 0x01, 0, ByteArray(0)); out.flush() }
                        }
                        0x06 -> if ((flags and 0x01) == 0 && payload.size == 8) {
                            synchronized(writeLock) { writeFrameLocked(0x06, 0x01, 0, payload); out.flush() }
                        }
                        0x08 -> if (payload.size >= 4) {
                            val inc = ByteBuffer.wrap(payload, 0, 4).order(ByteOrder.BIG_ENDIAN).int and 0x7FFFFFFF
                            if (inc > 0) {
                                if (sid == 0) connSendWindow.addAndGet(inc) else streams[sid]?.sendWindow?.addAndGet(inc)
                                synchronized(windowLock) { windowLock.notifyAll() }
                            }
                        }
                        0x01 -> {
                            val st = streams[sid] ?: continue
                            var start = 0; var end = payload.size
                            if ((flags and 0x08) != 0 && start < end) { val pl = payload[start++].toInt() and 0xFF; end = (end - pl).coerceAtLeast(start) }
                            if ((flags and 0x20) != 0) start = (start + 5).coerceAtMost(end)
                            val code = decodeStatusFromHeaderBlock(if (start < end) payload.copyOfRange(start, end) else ByteArray(0))
                            if (code > 0) st.statusCode = code
                            if ((flags and 0x01) != 0) { st.remoteClosed = true; st.rxQueue.offer(ByteArray(0)) }
                            st.connectLatch.countDown()
                        }
                        0x00 -> {
                            val st = streams[sid]
                            var start = 0; var end = payload.size
                            if ((flags and 0x08) != 0 && start < end) { val pl = payload[start++].toInt() and 0xFF; end = (end - pl).coerceAtLeast(start) }
                            if (len > 0) {
                                if (connRxSinceUpdate.addAndGet(len) >= 256 * 1024) {
                                    val inc = connRxSinceUpdate.getAndSet(0)
                                    if (inc > 0) synchronized(writeLock) {
                                        writeFrameLocked(0x08, 0x00, 0, ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(inc).array()); out.flush()
                                    }
                                }
                                if (st != null && !st.localClosed) {
                                    if (end > start && !runCatching { st.rxQueue.offer(payload.copyOfRange(start, end), 2500L, TimeUnit.MILLISECONDS) }.getOrDefault(false)) {
                                        closeStream(st, sendRst = true); continue
                                    }
                                    if (st.rxSinceWinUpdate.addAndGet(len) >= 256 * 1024 && !st.remoteClosed && !st.localClosed) {
                                        val sInc = st.rxSinceWinUpdate.getAndSet(0)
                                        if (sInc > 0) synchronized(writeLock) {
                                            writeFrameLocked(0x08, 0x00, sid, ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(sInc).array()); out.flush()
                                        }
                                    }
                                }
                            }
                            if (st != null && (flags and 0x01) != 0) { st.remoteClosed = true; st.rxQueue.offer(ByteArray(0)) }
                        }
                        0x03 -> streams.remove(sid)?.let { st -> st.remoteClosed = true; st.statusCode = -1; st.connectLatch.countDown(); st.rxQueue.offer(ByteArray(0)) }
                        0x07 -> goAway = true
                    }
                }
            } catch (_: Throwable) {
            } finally { closeSession() }
        }

        private fun keepaliveLoop() {
            val pingBytes = byteArrayOf(0x4B, 0x50, 0x43, 0x46, 0x58, 0x56, 0x50, 0x4E)
            try {
                while (!closed && runningFlag.get()) {
                    Thread.sleep(45_000L)
                    if (!closed && runningFlag.get() && (System.currentTimeMillis() - lastActivityMs.get()) >= 40_000L) {
                        synchronized(writeLock) { writeFrameLocked(0x06, 0x00, 0, pingBytes); out.flush() }
                    }
                }
            } catch (_: Throwable) { closeSession() }
        }

        fun closeSession() {
            if (closed) return
            closed = true
            synchronized(windowLock) { windowLock.notifyAll() }
            streams.values.forEach { st -> st.remoteClosed = true; st.connectLatch.countDown(); st.rxQueue.offer(ByteArray(0)) }
            streams.clear()
            runCatching { ssl.close() }
        }
    }

    private fun getOrCreateH2Session(slotIndex: Int): H2ConnectSession? {
        if (!runningFlag.get()) return null
        val slot = (slotIndex and 0x7FFFFFFF) % H2_POOL_SIZE
        val existing = h2Pool[slot]
        if (existing != null && !existing.closed && !existing.goAway) return existing
        synchronized(h2SlotLocks[slot]) {
            if (!runningFlag.get()) return null
            val recheck = h2Pool[slot]
            if (recheck != null && !recheck.closed && !recheck.goAway) return recheck
            return try {
                val (ssl, alpn) = openEdgeTlsSocket(currentEdgeHost, currentEdgePort, currentPinnedIp, currentTlsFrag, wantH2 = true)
                if (!runningFlag.get() || (alpn.isNotBlank() && !alpn.equals("h2", true))) { runCatching { ssl.close() }; return null }
                H2ConnectSession(ssl).also { h2Pool[slot] = it; AppLogger.success("FirefoxVPN", "H2 Pool[$slot] ready -> $currentEdgeHost:$currentEdgePort") }
            } catch (e: Throwable) {
                AppLogger.warn("FirefoxVPN", "H2 connect error: ${e.message}")
                null
            }
        }
    }

    // ==================== START / STOP LOCAL SOCKS5 + HTTP BRIDGE ====================

    fun start(cfg: ParsedConfig, socksPort: Int, httpPort: Int, allowLan: Boolean): Pair<Boolean, String> {
        stop()
        val mySeq = runSeq.incrementAndGet()
        lastError = ""
        val acc = getActiveAccount()
        if (acc == null) {
            lastError = "Not signed into Mozilla — open Free Finder & VPN -> Firefox VPN to sign in"
            emitState()
            return false to lastError
        }
        val (passOk, passMsg) = fetchOrRenewProxyPassSync(acc, forceNew = false)
        if (!passOk || currentBearerJwt.isBlank()) {
            lastError = passMsg
            emitState()
            return false to passMsg
        }
        val s = settingsBacking
        currentEdgeHost = cfg.server.trim().ifBlank { "p.m1.fastly-masque.net" }
        currentEdgePort = cfg.port.takeIf { it in 1..65535 } ?: 2499
        currentTransport = cfg.mode.trim().lowercase().takeIf { it == "h1" || it == "h2" } ?: s.transport
        currentPinnedIp = cfg.host.trim().ifBlank { s.pinnedEdgeIp }
        currentTlsFrag = if (cfg.allowInsecure && s.tlsFragmentMode == "off") "sni" else s.tlsFragmentMode

        return try {
            val bindHost = if (allowLan) "0.0.0.0" else "127.0.0.1"
            val srv = ServerSocket(socksPort, 256, InetAddress.getByName(bindHost))
            serverSocket = srv
            runningFlag.set(true)
            emitState()

            if (currentTransport != "h1") {
                workerExecutor.execute { if (runningFlag.get() && runSeq.get() == mySeq) getOrCreateH2Session(0) }
            }

            renewalThread = thread(start = true, isDaemon = true, name = "Kpc-FxRenew") {
                while (runningFlag.get() && runSeq.get() == mySeq) {
                    try {
                        Thread.sleep(60_000L)
                        val active = getActiveAccount() ?: continue
                        if (active.proxyPassExpSec - (System.currentTimeMillis() / 1000L) < 150L) {
                            fetchOrRenewProxyPassSync(active, forceNew = true)
                        }
                    } catch (_: InterruptedException) { break } catch (_: Throwable) {}
                }
            }

            thread(start = true, isDaemon = true, name = "Kpc-FxAccept") {
                while (runningFlag.get() && runSeq.get() == mySeq && !srv.isClosed) {
                    try {
                        val client = srv.accept()
                        if (!runningFlag.get() || activeWorkerCount.get() >= 128) { runCatching { client.close() }; continue }
                        workerExecutor.execute {
                            activeWorkerCount.incrementAndGet()
                            activeClientSockets.add(client)
                            try { handleLocalSocks5Client(client) } finally {
                                activeClientSockets.remove(client); activeWorkerCount.decrementAndGet()
                            }
                        }
                    } catch (_: Throwable) {
                        if (!runningFlag.get() || runSeq.get() != mySeq) break
                    }
                }
            }

            val bridge = LocalHttpToSocksBridge(bindHost, httpPort, "127.0.0.1", socksPort)
            if (bridge.start()) httpBridge = bridge
            AppLogger.success("FirefoxVPN", "Ready on 127.0.0.1:$socksPort -> $currentEdgeHost:$currentEdgePort [${currentTransport.uppercase()}]")
            true to "FIREFOX-VPN (${currentTransport.uppercase()})"
        } catch (e: Throwable) {
            stop()
            false to "Firefox VPN start error: ${e.message}"
        }
    }

    fun stop() {
        runSeq.incrementAndGet()
        runningFlag.set(false)
        runCatching { renewalThread?.interrupt() }; renewalThread = null
        runCatching { httpBridge?.stop() }; httpBridge = null
        runCatching { serverSocket?.close() }; serverSocket = null
        for (i in 0 until H2_POOL_SIZE) {
            synchronized(h2SlotLocks[i]) { h2Pool[i]?.closeSession(); h2Pool[i] = null }
        }
        activeClientSockets.toList().forEach { runCatching { it.close() } }
        activeClientSockets.clear()
        emitState()
    }

    private fun readExact(inp: InputStream, len: Int): ByteArray? {
        if (len <= 0 || len > 1024) return null
        val b = ByteArray(len); var off = 0
        while (off < len) { val r = inp.read(b, off, len - off); if (r <= 0) return null; off += r }
        return b
    }

    private fun handleLocalSocks5Client(client: Socket) {
        try {
            client.tcpNoDelay = true; client.soTimeout = 30_000
            val inp = client.getInputStream(); val out = client.getOutputStream()
            if (inp.read() != 0x05) return
            val nm = inp.read(); if (nm in 1..255) readExact(inp, nm) ?: return
            out.write(byteArrayOf(0x05, 0x00)); out.flush()
            val hdr = readExact(inp, 4) ?: return
            if (hdr[1] != 0x01.toByte()) { out.write(byteArrayOf(0x05, 0x07, 0, 1, 0, 0, 0, 0, 0, 0)); out.flush(); return }
            val host = when (hdr[3].toInt() and 0xFF) {
                0x01 -> InetAddress.getByAddress(readExact(inp, 4) ?: return).hostAddress ?: return
                0x03 -> String(readExact(inp, inp.read()) ?: return, Charsets.UTF_8)
                0x04 -> InetAddress.getByAddress(readExact(inp, 16) ?: return).hostAddress ?: return
                else -> return
            }
            val pb = readExact(inp, 2) ?: return
            val port = ((pb[0].toInt() and 0xFF) shl 8) or (pb[1].toInt() and 0xFF)
            val authority = if (host.contains(":")) "[$host]:$port" else "$host:$port"
            val jwt = currentBearerJwt
            if (jwt.isBlank() || !runningFlag.get()) { out.write(byteArrayOf(0x05, 0x01, 0, 1, 0, 0, 0, 0, 0, 0)); out.flush(); return }

            if (currentTransport != "h1") {
                val sess = getOrCreateH2Session(h2RrCounter.getAndIncrement())
                val stream = sess?.openConnectStream(authority, jwt)
                if (sess != null && stream != null) {
                    out.write(byteArrayOf(0x05, 0x00, 0, 1, 0, 0, 0, 0, 0, 0)); out.flush()
                    client.soTimeout = 0
                    val down = CountDownLatch(1)
                    workerExecutor.execute {
                        try {
                            while (runningFlag.get() && !client.isClosed && !sess.closed) {
                                val chunk = stream.rxQueue.poll(400L, TimeUnit.MILLISECONDS)
                                if (chunk == null) { if (stream.remoteClosed || stream.localClosed) break else continue }
                                if (chunk.isEmpty()) break
                                out.write(chunk); out.flush()
                                TrafficMeter.recordDownload(chunk.size.toLong())
                            }
                        } catch (_: Throwable) {
                        } finally { runCatching { client.close() }; down.countDown() }
                    }
                    val buf = ByteArray(32768)
                    try {
                        while (runningFlag.get() && !client.isClosed && !stream.remoteClosed && !sess.closed) {
                            val n = inp.read(buf); if (n <= 0) break
                            if (!sess.sendData(stream, buf, n)) break
                            TrafficMeter.recordUpload(n.toLong())
                        }
                    } finally { sess.closeStream(stream); runCatching { down.await(300L, TimeUnit.MILLISECONDS) } }
                    return
                }
            }
            // HTTP/1.1 CONNECT fallback
            var edgeSsl: SSLSocket? = null
            try {
                val (ssl, _) = openEdgeTlsSocket(currentEdgeHost, currentEdgePort, currentPinnedIp, currentTlsFrag, wantH2 = false)
                edgeSsl = ssl
                val eOut = ssl.getOutputStream(); val eIn = ssl.getInputStream()
                eOut.write("CONNECT $authority HTTP/1.1\r\nHost: $authority\r\nProxy-Authorization: Bearer $jwt\r\nUser-Agent: $UA_FXA\r\nProxy-Connection: keep-alive\r\n\r\n".toByteArray(Charsets.US_ASCII))
                eOut.flush()
                val sb = StringBuilder(); var st = 0
                while (sb.length < 4096) {
                    val b = eIn.read(); if (b < 0) return; sb.append(b.toChar())
                    st = when (st) { 0 -> if (b == 13) 1 else 0; 1 -> if (b == 10) 2 else if (b == 13) 1 else 0; 2 -> if (b == 13) 3 else 0; 3 -> if (b == 10) 4 else if (b == 13) 1 else 0; else -> 4 }
                    if (st == 4) break
                }
                if (!sb.toString().lineSequence().firstOrNull().orEmpty().contains(" 200")) { out.write(byteArrayOf(0x05, 0x02, 0, 1, 0, 0, 0, 0, 0, 0)); out.flush(); return }
                out.write(byteArrayOf(0x05, 0x00, 0, 1, 0, 0, 0, 0, 0, 0)); out.flush(); client.soTimeout = 0
                val down = CountDownLatch(1)
                workerExecutor.execute {
                    val db = ByteArray(32768)
                    try {
                        while (runningFlag.get() && !ssl.isClosed && !client.isClosed) {
                            val n = eIn.read(db); if (n <= 0) break; out.write(db, 0, n); out.flush(); TrafficMeter.recordDownload(n.toLong())
                        }
                    } catch (_: Throwable) {} finally { runCatching { client.close() }; down.countDown() }
                }
                val ub = ByteArray(32768)
                while (runningFlag.get() && !client.isClosed && !ssl.isClosed) {
                    val n = inp.read(ub); if (n <= 0) break; eOut.write(ub, 0, n); eOut.flush(); TrafficMeter.recordUpload(n.toLong())
                }
                runCatching { down.await(300L, TimeUnit.MILLISECONDS) }
            } finally { runCatching { edgeSsl?.close() } }
        } catch (_: Throwable) {
        } finally { runCatching { client.close() } }
    }
}
