package com.keepconnect.pro.engine

import com.keepconnect.pro.parser.ParsedConfig
import com.keepconnect.pro.platform.AppLogger
import com.keepconnect.pro.platform.DesktopPrefs
import com.keepconnect.pro.scanner.DnsCleanResolver
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.FilterOutputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

/**
 * Real Opera Free VPN (SurfEasy v4 HTTPS CONNECT Proxy) engine for Windows.
 * Matches the verified live SurfEasy v4 RPC flow:
 * 1) `/v4/register_subscriber` (email + SHA1 password, Digest Auth API_LOGIN:API_PASS + Cookies)
 * 2) `/v4/register_device` (client_type, device_hash, device_name -> device_id + device_password)
 * 3) `/v4/subscriber_login` + `/v4/discover` (serial_no + requested_geo -> regional TLS gateways)
 * 4) Local SOCKS5 + HTTP CONNECT bridge -> HTTPS CONNECT gateway with Anti-DPI 3-byte TLS fragmentation.
 */
object OperaFreeVpnEngine {
    private const val API_HOST = "api2.sec-tunnel.com"
    private const val API_LOGIN = "se0316"
    private const val API_PASS = "SILrMEPBmJuhomxWkfm3JalqHX2Eheg1YhlEZiMh8II"
    private const val CLIENT_TYPE = "se0316"
    private const val CLIENT_VERSION = "Stable 114.0.5282.21"
    private const val CLIENT_OS = "Windows"
    private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36 OPR/114.0.0.0"
    private val FALLBACK_API_IPS = listOf("77.111.247.143", "77.111.247.139")

    data class OperaGateway(
        val country: String,
        val host: String,
        val ip: String,
        val port: Int,
        val region: String
    )

    data class OperaCredentials(
        val deviceId: String,
        val deviceIdHash: String,
        val devicePassword: String,
        val subscriberEmail: String,
        val subscriberPassword: String
    )

    private val running = AtomicBoolean(false)
    private var socksServer: ServerSocket? = null
    private var httpBridge: LocalHttpToSocksBridge? = null
    private var pool: ExecutorService? = null
    private val random = SecureRandom()

    @Volatile
    var activeGatewaySummary: String = ""
        private set

    val isRunning: Boolean get() = running.get()

    fun start(
        cfg: ParsedConfig,
        socksPort: Int,
        httpPort: Int,
        allowLan: Boolean
    ): Boolean {
        stop()
        val region = cfg.spiderX.trim().uppercase().takeIf { it in setOf("EU", "AM", "AS") } ?: "EU"
        val useFrag = cfg.allowInsecure
        AppLogger.info("OperaVPN", "Initializing Opera Free VPN (Region: $region, Anti-DPI Fragment: $useFrag)...")

        val creds = loadOrRegisterCredentials()
        if (creds == null) {
            AppLogger.error("OperaVPN", "Could not register Opera Free VPN credentials")
            return false
        }

        val gateways = discoverRegionalGateways(region, creds)
        val chosen = gateways.firstOrNull()
        if (chosen == null) {
            AppLogger.error("OperaVPN", "No live Opera VPN gateways available for region $region")
            return false
        }
        activeGatewaySummary = "${chosen.country} (${chosen.ip}:${chosen.port})"
        val basicAuth = Base64.getEncoder()
            .encodeToString("${creds.deviceIdHash}:${creds.devicePassword}".toByteArray(Charsets.UTF_8))

        val bindHost = if (allowLan) "0.0.0.0" else "127.0.0.1"
        return try {
            val srv = ServerSocket()
            srv.reuseAddress = true
            srv.bind(InetSocketAddress(InetAddress.getByName(bindHost), socksPort))
            socksServer = srv
            running.set(true)

            val exec = Executors.newCachedThreadPool { r ->
                Thread(r, "KpcOperaVpnWorker").apply { isDaemon = true }
            }
            pool = exec
            exec.submit {
                while (running.get()) {
                    val client = try {
                        srv.accept()
                    } catch (_: Throwable) {
                        break
                    }
                    exec.submit { handleSocksClient(client, chosen, basicAuth, useFrag, exec) }
                }
            }

            val bridge = LocalHttpToSocksBridge(
                listenHost = bindHost,
                httpListenPort = httpPort,
                targetSocksHost = "127.0.0.1",
                targetSocksPort = socksPort
            )
            if (bridge.start()) {
                httpBridge = bridge
            }
            AppLogger.success("OperaVPN", "Connected to Opera Free VPN gateway -> $activeGatewaySummary")
            true
        } catch (e: Throwable) {
            AppLogger.error("OperaVPN", "Opera local proxy bind error: ${e.message}")
            stop()
            false
        }
    }

    fun stop() {
        running.set(false)
        activeGatewaySummary = ""
        runCatching { httpBridge?.stop() }
        httpBridge = null
        runCatching { socksServer?.close() }
        socksServer = null
        runCatching { pool?.shutdownNow() }
        pool = null
    }

    private fun handleSocksClient(
        client: Socket,
        gateway: OperaGateway,
        basicAuth: String,
        useFrag: Boolean,
        exec: ExecutorService
    ) {
        var upstreamTls: SSLSocket? = null
        try {
            client.tcpNoDelay = true
            client.soTimeout = 15_000
            val cin = DataInputStream(client.getInputStream())
            val cout = client.getOutputStream()

            if (cin.readUnsignedByte() != 0x05) {
                client.close(); return
            }
            val nm = cin.readUnsignedByte()
            cin.readFully(ByteArray(nm))
            cout.write(byteArrayOf(0x05, 0x00))
            cout.flush()

            val ver = cin.readUnsignedByte()
            val cmd = cin.readUnsignedByte()
            cin.readUnsignedByte()
            val atyp = cin.readUnsignedByte()
            if (ver != 0x05 || cmd != 0x01) {
                cout.write(byteArrayOf(0x05, 0x07, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
                cout.flush()
                client.close()
                return
            }

            val destHost = when (atyp) {
                0x01 -> { val b = ByteArray(4); cin.readFully(b); InetAddress.getByAddress(b).hostAddress }
                0x03 -> { val len = cin.readUnsignedByte(); val b = ByteArray(len); cin.readFully(b); String(b, Charsets.UTF_8) }
                0x04 -> { val b = ByteArray(16); cin.readFully(b); "[${InetAddress.getByAddress(b).hostAddress}]" }
                else -> { client.close(); return }
            }
            val destPort = cin.readUnsignedShort()

            upstreamTls = openGatewayConnectTunnel(gateway, "$destHost:$destPort", basicAuth, useFrag)
            if (upstreamTls == null) {
                cout.write(byteArrayOf(0x05, 0x04, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
                cout.flush()
                client.close()
                return
            }

            cout.write(byteArrayOf(0x05, 0x00, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
            cout.flush()

            client.soTimeout = 0
            upstreamTls.soTimeout = 0
            val up = upstreamTls
            val closeBoth = {
                runCatching { client.close() }
                runCatching { up.close() }
                Unit
            }
            exec.submit {
                TrafficMeter.relayWithMeter(cin, up.outputStream, isUpload = true, onCloseBoth = closeBoth)
            }
            TrafficMeter.relayWithMeter(up.inputStream, cout, isUpload = false, onCloseBoth = closeBoth)
        } catch (_: Throwable) {
            runCatching { client.close() }
            runCatching { upstreamTls?.close() }
        }
    }

    private fun openGatewayConnectTunnel(
        gateway: OperaGateway,
        authority: String,
        basicAuth: String,
        useFrag: Boolean
    ): SSLSocket? {
        var raw: Socket? = null
        var ssl: SSLSocket? = null
        return try {
            raw = Socket()
            raw.tcpNoDelay = true
            raw.soTimeout = 12_000
            raw.connect(InetSocketAddress(gateway.ip, gateway.port), 10_000)

            val wrapped = if (useFrag) wrapFragmentSocket(raw, 3, 4L) else raw
            val sniName = gateway.host.ifBlank { "sec-tunnel.com" }
            val ctx = SSLContext.getInstance("TLS")
            ctx.init(null, null, null)
            ssl = ctx.socketFactory.createSocket(wrapped, sniName, gateway.port, true) as SSLSocket
            ssl.sslParameters = ssl.sslParameters.apply {
                serverNames = listOf(SNIHostName(sniName))
            }
            ssl.startHandshake()

            val connectReq = buildString {
                append("CONNECT $authority HTTP/1.1\r\n")
                append("Host: $authority\r\n")
                append("Proxy-Authorization: Basic $basicAuth\r\n")
                append("User-Agent: $USER_AGENT\r\n")
                append("Proxy-Connection: keep-alive\r\n\r\n")
            }
            ssl.outputStream.write(connectReq.toByteArray(Charsets.ISO_8859_1))
            ssl.outputStream.flush()

            val hdr = LocalHttpToSocksBridge.readHttpHeader(ssl.inputStream) ?: run {
                ssl.close()
                return null
            }
            val firstLine = String(hdr, Charsets.ISO_8859_1).lineSequence().firstOrNull().orEmpty()
            if (firstLine.contains(" 200 ")) ssl else {
                ssl.close()
                null
            }
        } catch (_: Throwable) {
            runCatching { ssl?.close() }
            runCatching { raw?.close() }
            null
        }
    }

    private fun loadOrRegisterCredentials(): OperaCredentials? {
        val savedJson = DesktopPrefs.getSecureString("opera_vpn_creds_v2", "")
        if (savedJson.isNotBlank()) {
            runCatching {
                val o = JSONObject(savedJson)
                val id = o.optString("deviceId", "")
                val hash = o.optString("deviceIdHash", "")
                val pass = o.optString("devicePassword", "")
                val email = o.optString("subscriberEmail", "")
                val spass = o.optString("subscriberPassword", "")
                if (id.isNotBlank() && hash.isNotBlank() && pass.isNotBlank()) {
                    return OperaCredentials(id, hash, pass, email, spass)
                }
            }
        }

        val candidates = resolveApiIps()
        for (useFrag in listOf(true, false)) {
            for (apiIp in candidates) {
                try {
                    val cookies = linkedMapOf<String, String>()
                    val email = "${randomHex(12).lowercase(Locale.ROOT)}@$CLIENT_TYPE.best.vpn"
                    val subPass = sha1UpperHex(email)
                    val devHashRand = randomHex(20)

                    val subResp = rpcDigestPost(
                        apiIp, useFrag, "/v4/register_subscriber",
                        mapOf("email" to email, "password" to subPass), cookies
                    )
                    if (subResp.statusCode != 200) continue
                    val subJson = JSONObject(subResp.body)
                    if (!isReturnCodeOk(subJson)) continue

                    val devResp = rpcDigestPost(
                        apiIp, useFrag, "/v4/register_device",
                        mapOf("client_type" to CLIENT_TYPE, "device_hash" to devHashRand, "device_name" to "Opera-Windows-Client"),
                        cookies
                    )
                    if (devResp.statusCode != 200) continue
                    val devJson = JSONObject(devResp.body)
                    if (!isReturnCodeOk(devJson)) continue
                    val dataObj = devJson.optJSONObject("data") ?: devJson
                    val deviceId = dataObj.optString("device_id", "").trim()
                    val devicePassword = dataObj.optString("device_password", "").trim()
                    if (deviceId.isNotEmpty() && devicePassword.isNotEmpty()) {
                        val creds = OperaCredentials(deviceId, sha1UpperHex(deviceId), devicePassword, email, subPass)
                        DesktopPrefs.putSecureString(
                            "opera_vpn_creds_v2",
                            JSONObject().apply {
                                put("deviceId", creds.deviceId)
                                put("deviceIdHash", creds.deviceIdHash)
                                put("devicePassword", creds.devicePassword)
                                put("subscriberEmail", creds.subscriberEmail)
                                put("subscriberPassword", creds.subscriberPassword)
                            }.toString()
                        )
                        AppLogger.success("OperaVPN", "Registered anonymous Opera device credentials")
                        return creds
                    }
                } catch (_: Throwable) {
                }
            }
        }
        return null
    }

    private fun discoverRegionalGateways(region: String, creds: OperaCredentials): List<OperaGateway> {
        val candidates = resolveApiIps()
        for (useFrag in listOf(true, false)) {
            for (apiIp in candidates) {
                try {
                    val cookies = linkedMapOf<String, String>()
                    if (creds.subscriberEmail.isNotBlank() && creds.subscriberPassword.isNotBlank()) {
                        rpcDigestPost(
                            apiIp, useFrag, "/v4/subscriber_login",
                            mapOf("login" to creds.subscriberEmail, "password" to creds.subscriberPassword, "client_type" to CLIENT_TYPE),
                            cookies
                        )
                    }
                    val resp = rpcDigestPost(
                        apiIp, useFrag, "/v4/discover",
                        mapOf("serial_no" to creds.deviceIdHash, "requested_geo" to region),
                        cookies
                    )
                    if (resp.statusCode != 200) continue
                    val parsed = parseDiscoverJson(resp.body, region)
                    if (parsed.isNotEmpty()) {
                        DesktopPrefs.putString("opera_gw_cache_$region", resp.body)
                        return parsed
                    }
                } catch (_: Throwable) {
                }
            }
        }
        // Fallback to cached gateways for this region
        val cached = DesktopPrefs.getString("opera_gw_cache_$region", "")
        return if (cached.isNotBlank()) parseDiscoverJson(cached, region) else emptyList()
    }

    private fun parseDiscoverJson(rawJson: String, region: String): List<OperaGateway> {
        return runCatching {
            val root = JSONObject(rawJson)
            val data = root.optJSONObject("data") ?: root
            val arr = data.optJSONArray("ips") ?: return@runCatching emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val ip = item.optString("ip", "").trim()
                    val host = item.optString("host", "").trim().ifBlank { ip }
                    val ports = item.optJSONArray("ports")
                    val port = if (ports != null && ports.length() > 0) ports.optInt(0, 443) else item.optInt("port", 443)
                    val cc = item.optJSONObject("geo")?.optString("country_code", "")?.uppercase().orEmpty().ifBlank { region }
                    if (ip.isNotBlank()) add(OperaGateway(cc, host, ip, port.coerceIn(1, 65535), region))
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun resolveApiIps(): List<String> = buildList {
        DnsCleanResolver.resolveDohIpv4(API_HOST)?.let { add(it) }
        addAll(FALLBACK_API_IPS)
    }.distinct()

    private fun isReturnCodeOk(json: JSONObject): Boolean {
        val rc = json.optJSONObject("return_code") ?: return true
        return rc.has("0")
    }

    private data class RawHttpResp(val statusCode: Int, val headers: Map<String, List<String>>, val body: String) {
        fun firstHeader(name: String): String? =
            headers.entries.firstOrNull { it.key.equals(name, true) }?.value?.firstOrNull()
        fun allHeaders(name: String): List<String> =
            headers.entries.filter { it.key.equals(name, true) }.flatMap { it.value }
    }

    private fun rpcDigestPost(
        apiIp: String,
        useFrag: Boolean,
        path: String,
        params: Map<String, String>,
        cookies: MutableMap<String, String>
    ): RawHttpResp {
        val formBody = params.entries.joinToString("&") {
            "${URLEncoder.encode(it.key, "UTF-8")}=${URLEncoder.encode(it.value, "UTF-8")}"
        }
        val first = executeSinglePost(apiIp, useFrag, path, formBody, cookies, null)
        if (first.statusCode != 401) return first
        val wwwAuth = first.firstHeader("WWW-Authenticate") ?: return first
        if (!wwwAuth.startsWith("Digest", ignoreCase = true)) return first

        val challenge = linkedMapOf<String, String>()
        Regex("""([a-zA-Z0-9_-]+)=(?:"([^"]*)"|([^,\s]*))""").findAll(wwwAuth.removePrefix("Digest ").trim()).forEach { m ->
            challenge[m.groupValues[1].lowercase(Locale.ROOT)] = m.groupValues[2].ifEmpty { m.groupValues[3] }
        }
        val realm = challenge["realm"] ?: return first
        val nonce = challenge["nonce"] ?: return first
        val opaque = challenge["opaque"].orEmpty()
        val qop = challenge["qop"].orEmpty().split(",").map { it.trim() }.firstOrNull { it == "auth" }

        val ha1 = md5Hex("$API_LOGIN:$realm:$API_PASS")
        val ha2 = md5Hex("POST:$path")
        val sb = StringBuilder("Digest username=\"$API_LOGIN\", realm=\"$realm\", nonce=\"$nonce\", uri=\"$path\"")
        if (qop != null) {
            val nc = "00000001"
            val cnonce = randomHex(8).lowercase(Locale.ROOT)
            val respHash = md5Hex("$ha1:$nonce:$nc:$cnonce:$qop:$ha2")
            sb.append(", qop=$qop, nc=$nc, cnonce=\"$cnonce\", response=\"$respHash\"")
        } else {
            val respHash = md5Hex("$ha1:$nonce:$ha2")
            sb.append(", response=\"$respHash\"")
        }
        if (opaque.isNotEmpty()) sb.append(", opaque=\"$opaque\"")

        return executeSinglePost(apiIp, useFrag, path, formBody, cookies, sb.toString())
    }

    private fun executeSinglePost(
        ip: String,
        useFrag: Boolean,
        path: String,
        formBody: String,
        cookies: MutableMap<String, String>,
        authHeader: String?
    ): RawHttpResp {
        var raw: Socket? = null
        var ssl: SSLSocket? = null
        try {
            raw = Socket()
            raw.tcpNoDelay = true
            raw.soTimeout = 12_000
            raw.connect(InetSocketAddress(ip, 443), 8_000)

            val base = if (useFrag) wrapFragmentSocket(raw, 3, 5L) else raw
            val ctx = SSLContext.getInstance("TLS")
            ctx.init(null, null, null)
            ssl = ctx.socketFactory.createSocket(base, API_HOST, 443, true) as SSLSocket
            ssl.sslParameters = ssl.sslParameters.apply {
                serverNames = listOf(SNIHostName(API_HOST))
                applicationProtocols = arrayOf("http/1.1")
            }
            ssl.startHandshake()

            val bodyBytes = formBody.toByteArray(Charsets.UTF_8)
            val req = buildString {
                append("POST $path HTTP/1.1\r\n")
                append("Host: $API_HOST\r\n")
                append("User-Agent: $USER_AGENT\r\n")
                append("SE-Client-Version: $CLIENT_VERSION\r\n")
                append("SE-Operating-System: $CLIENT_OS\r\n")
                append("Content-Type: application/x-www-form-urlencoded\r\n")
                append("Accept: application/json\r\n")
                if (cookies.isNotEmpty()) {
                    append("Cookie: ${cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }}\r\n")
                }
                if (!authHeader.isNullOrBlank()) append("Authorization: $authHeader\r\n")
                append("Content-Length: ${bodyBytes.size}\r\n")
                append("Connection: close\r\n\r\n")
            }
            ssl.outputStream.write(req.toByteArray(Charsets.ISO_8859_1))
            ssl.outputStream.write(bodyBytes)
            ssl.outputStream.flush()

            val respBytes = ssl.inputStream.readBytes()
            val parsed = parseRawHttpResp(respBytes)
            parsed.allHeaders("Set-Cookie").forEach { sc ->
                val pair = sc.substringBefore(";").trim()
                val eq = pair.indexOf('=')
                if (eq > 0) cookies[pair.substring(0, eq).trim()] = pair.substring(eq + 1).trim()
            }
            return parsed
        } finally {
            runCatching { ssl?.close() }
            runCatching { raw?.close() }
        }
    }

    private fun parseRawHttpResp(rawBytes: ByteArray): RawHttpResp {
        var sep = -1
        for (i in 0 until rawBytes.size - 3) {
            if (rawBytes[i] == 13.toByte() && rawBytes[i + 1] == 10.toByte() &&
                rawBytes[i + 2] == 13.toByte() && rawBytes[i + 3] == 10.toByte()
            ) {
                sep = i; break
            }
        }
        if (sep < 0) return RawHttpResp(0, emptyMap(), "")
        val lines = String(rawBytes, 0, sep, Charsets.ISO_8859_1).split("\r\n")
        val status = lines.firstOrNull().orEmpty().split(" ").getOrNull(1)?.toIntOrNull() ?: 0
        val hdrMap = linkedMapOf<String, MutableList<String>>()
        for (l in lines.drop(1)) {
            val c = l.indexOf(':')
            if (c > 0) hdrMap.getOrPut(l.substring(0, c).trim()) { mutableListOf() }.add(l.substring(c + 1).trim())
        }
        val bodyStart = sep + 4
        val isChunked = hdrMap.entries.any { it.key.equals("transfer-encoding", true) && it.value.any { v -> v.contains("chunked", true) } }
        val bodyStr = if (!isChunked) {
            String(rawBytes, bodyStart, rawBytes.size - bodyStart, Charsets.UTF_8).trim()
        } else {
            val out = ByteArrayOutputStream()
            var pos = bodyStart
            while (pos < rawBytes.size) {
                var lineEnd = -1
                for (i in pos until rawBytes.size - 1) {
                    if (rawBytes[i] == 13.toByte() && rawBytes[i + 1] == 10.toByte()) {
                        lineEnd = i; break
                    }
                }
                if (lineEnd < 0) break
                val sz = String(rawBytes, pos, lineEnd - pos, Charsets.ISO_8859_1).substringBefore(";").trim().toIntOrNull(16) ?: break
                if (sz == 0) break
                val start = lineEnd + 2
                val take = sz.coerceAtMost((rawBytes.size - start).coerceAtLeast(0))
                out.write(rawBytes, start, take)
                pos = (start + take + 2).coerceAtMost(rawBytes.size)
            }
            String(out.toByteArray(), Charsets.UTF_8).trim()
        }
        return RawHttpResp(status, hdrMap, bodyStr)
    }

    private fun wrapFragmentSocket(raw: Socket, chunkBytes: Int, delayMs: Long): Socket = object : Socket() {
        override fun getInputStream() = raw.getInputStream()
        override fun getOutputStream(): OutputStream = object : FilterOutputStream(raw.getOutputStream()) {
            private var rem = 512
            override fun write(b: ByteArray, off: Int, len: Int) {
                if (rem > 0 && len > 0) {
                    var p = off
                    val end = off + len
                    while (p < end) {
                        val s = if (rem > 0) (end - p).coerceAtMost(chunkBytes) else (end - p)
                        out.write(b, p, s)
                        out.flush()
                        p += s
                        if (rem > 0) {
                            rem = (rem - s).coerceAtLeast(0)
                            if (p < end && delayMs > 0) runCatching { Thread.sleep(delayMs) }
                        }
                    }
                } else out.write(b, off, len)
            }
        }
        override fun isConnected() = raw.isConnected
        override fun isClosed() = raw.isClosed
        override fun close() = raw.close()
    }

    private fun randomHex(byteCount: Int): String {
        val b = ByteArray(byteCount).also { random.nextBytes(it) }
        return b.joinToString("") { "%02X".format(it) }
    }

    private fun sha1UpperHex(text: String): String =
        MessageDigest.getInstance("SHA-1").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02X".format(it) }

    private fun md5Hex(text: String): String =
        MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}
