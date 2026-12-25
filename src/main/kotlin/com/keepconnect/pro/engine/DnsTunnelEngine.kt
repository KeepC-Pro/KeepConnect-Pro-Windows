package com.keepconnect.pro.engine

import com.keepconnect.pro.parser.ParsedConfig
import com.keepconnect.pro.platform.AppLogger
import com.keepconnect.pro.platform.AppPaths
import com.keepconnect.pro.scanner.CleanIpScanner
import com.keepconnect.pro.scanner.DnsCleanResolver
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

data class DnsTunnelValidationResult(
    val isValid: Boolean,
    val normalizedDomain: String,
    val normalizedResolvers: String,
    val encryptionCode: Int,
    val errors: List<String>,
    val warnings: List<String>
)

data class DeepDnsNode(
    val endpoint: String,
    val rttMs: Long,
    val lossRate: Float,
    val tunnelVerified: Boolean,
    val statusTag: String
)

data class DeepDnsScanSummary(
    val nodes: List<DeepDnsNode>,
    val formattedResolvers: String,
    val summaryMessage: String
)

data class DnsTunnelRuntimeState(
    val isRunning: Boolean = false,
    val activeProtocol: String = "",
    val activeEngineLabel: String = "",
    val activeDomain: String = "",
    val activeSocksPort: Int = 0,
    val lastStatus: String = ""
)

/**
 * Full Native Windows DNS Tunnel Engine supporting:
 * - WhiteDNS / StormDNS / CottenDNS / Soar (`StormDNS_Client_Windows_AMD64*.exe`)
 * - MasterDNS (`MasterDnsVPN_Client_Windows_AMD64*.exe`)
 * - VayDNS / SlipNet (`vaydns-client.exe`)
 * - Slipstream QUIC-over-DNS (`slipstream-client.exe`)
 * - DNSTT / SlowDNS / NoizDNS (`dnstt-client.exe`, with `-dnstt-compat` fallback on `vaydns-client.exe`)
 *
 * Includes Cloudflare NS Record Verifier, Deep 3-Stage Anti-Poisoning DNS Resolver Scanner,
 * TOML Config Builder, and Encryption Modes 0..5 (NONE, XOR, ChaCha20, AES-128/192/256-GCM).
 */
object DnsTunnelEngine {

    val DNS_TUNNEL_PROTOCOLS = setOf(
        "stormdns", "storm", "sdns", "cottendns", "whitedns", "soar",
        "masterdns", "masterdnsvpn", "mdns",
        "vaydns", "slipnet", "slipnet-enc",
        "slipstream",
        "dnstt", "dnst", "slowdns", "noizdns", "dns"
    )

    private const val BASE32_ALPHABET = "abcdefghijklmnopqrstuvwxyz234567"
    private val secureRandom = SecureRandom()
    private val cfNsRecordCache = ConcurrentHashMap<String, Pair<String, String>>()
    private val deepDnsCancel = AtomicBoolean(false)

    private val _runtimeState = MutableStateFlow(DnsTunnelRuntimeState())
    val runtimeState: StateFlow<DnsTunnelRuntimeState> = _runtimeState.asStateFlow()

    @Volatile
    private var nativeProcess: Process? = null

    @Volatile
    var activeLocalPort: Int = 0
        private set

    @Volatile
    var lastDnsRttMs: Long = -1L
        private set

    val isRunning: Boolean
        get() = nativeProcess?.isAlive == true

    fun isDnsTunnelProtocol(proto: String?): Boolean {
        if (proto.isNullOrBlank()) return false
        return DNS_TUNNEL_PROTOCOLS.contains(proto.trim().lowercase())
    }

    fun resolveEngineLabel(proto: String?): String = when (proto?.trim()?.lowercase().orEmpty()) {
        "stormdns", "storm", "sdns", "cottendns", "whitedns", "soar" -> "STORM-DNS"
        "masterdns", "masterdnsvpn", "mdns" -> "MASTER-DNS"
        "vaydns", "slipnet", "slipnet-enc" -> "VAY-DNS"
        "slipstream" -> "SLIPSTREAM"
        else -> "DNSTT-CORE"
    }

    fun resolveCoreKeyForProtocol(proto: String?): String = when (proto?.trim()?.lowercase().orEmpty()) {
        "stormdns", "storm", "sdns", "cottendns", "whitedns", "soar" -> "stormdns"
        "masterdns", "masterdnsvpn", "mdns" -> "masterdns"
        "vaydns", "slipnet", "slipnet-enc" -> "vaydns"
        "slipstream" -> "slipstream"
        else -> "dnstt"
    }

    // ==================== Binary Discovery ====================

    fun findStormDnsExe(): File? = findExeInDir(AppPaths.stormDnsDir, listOf("stormdns", "storm", "client"))
    fun findMasterDnsExe(): File? = findExeInDir(AppPaths.masterDnsDir, listOf("masterdns", "master", "client"))
    fun findVayDnsExe(): File? = findExeInDir(AppPaths.vayDnsDir, listOf("vaydns", "client"))
    fun findSlipstreamExe(): File? = findExeInDir(AppPaths.slipstreamDir, listOf("slipstream-client", "client", "slipstream"))
    fun findDnsttExe(): File? = findExeInDir(AppPaths.dnsttDir, listOf("dnstt-client", "dnstt"))

    private fun findExeInDir(dir: File, preferSubstrings: List<String>): File? {
        if (!dir.exists()) return null
        val exes = dir.walkTopDown()
            .filter { it.isFile && it.name.endsWith(".exe", ignoreCase = true) && it.length() > 100_000L }
            .filterNot { it.name.contains("server", ignoreCase = true) }
            .toList()
        if (exes.isEmpty()) return null
        for (pref in preferSubstrings) {
            exes.firstOrNull { it.name.contains(pref, ignoreCase = true) }?.let { return it }
        }
        return exes.first()
    }

    // ==================== Normalization & Validation ====================

    fun normalizeEncryptionCode(raw: String): Int {
        val t = raw.substringBefore("#").substringBefore("//").trim().lowercase()
        return when {
            t == "0" || t == "none" || t == "plain" -> 0
            t == "1" || t == "xor" || t.startsWith("xor") -> 1
            t == "2" || t.contains("chacha") -> 2
            t == "3" || t.contains("128") -> 3
            t == "4" || t.contains("192") -> 4
            t == "5" || t.contains("256") -> 5
            t.isEmpty() -> 1
            else -> 1
        }
    }

    fun encryptionLabel(raw: String): String = when (normalizeEncryptionCode(raw)) {
        0 -> "NONE"
        1 -> "XOR"
        2 -> "ChaCha20"
        3 -> "AES-128-GCM"
        4 -> "AES-192-GCM"
        else -> "AES-256-GCM"
    }

    fun cleanTunnelDomain(raw: String): String {
        return raw.trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore("/")
            .substringBefore("?")
            .trim('"', '\'', '[', ']', ' ', '.')
            .lowercase()
    }

    fun parseResolverEntries(rawResolver: String): List<String> {
        val out = mutableListOf<String>()
        rawResolver.split(",", ";", "\n", " ")
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .forEach { token ->
                if (!token.startsWith("http", true) && !token.startsWith("tls://", true)) {
                    var clean = token.removePrefix("udp://").removePrefix("tcp://").trim()
                    if (clean.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$"))) {
                        clean = "$clean:53"
                    } else if (clean.startsWith("[") && clean.endsWith("]")) {
                        clean = "$clean:53"
                    } else if (clean.count { it == ':' } > 1 && !clean.startsWith("[")) {
                        clean = "[$clean]:53"
                    }
                    if (clean.isNotEmpty()) out.add(clean)
                }
            }
        return out.distinct()
    }

    fun formatResolversForDnsTunnel(rawResolver: String): String {
        val entries = parseResolverEntries(rawResolver)
        if (entries.isNotEmpty()) return entries.joinToString(",")
        val firstHttpOrTls = rawResolver.split(",", ";", "\n", " ")
            .map { it.trim() }
            .firstOrNull { it.startsWith("https://", true) || it.startsWith("tls://", true) }
        return firstHttpOrTls ?: "8.8.8.8:53,1.1.1.1:53"
    }

    fun parsePrimaryResolver(rawResolver: String): Pair<String, Int> {
        val tokens = rawResolver.split(",", ";", "\n", " ").map { it.trim() }.filter { it.isNotEmpty() }
        val firstNonUrl = tokens.firstOrNull { !it.startsWith("http", true) && !it.startsWith("tls://", true) }
        if (firstNonUrl != null) {
            val clean = firstNonUrl.removePrefix("udp://").removePrefix("tcp://").substringBefore("/")
            if (clean.startsWith("[")) {
                val closeB = clean.indexOf(']')
                val h = if (closeB > 0) clean.substring(1, closeB) else clean.trim('[', ']')
                val p = if (closeB > 0 && closeB + 2 < clean.length && clean[closeB + 1] == ':') {
                    clean.substring(closeB + 2).toIntOrNull() ?: 53
                } else 53
                return h to p.coerceIn(1, 65535)
            }
            val host = clean.substringBeforeLast(":").trim().ifBlank { "8.8.8.8" }
            val port = if (clean.contains(":")) clean.substringAfterLast(":").toIntOrNull() ?: 53 else 53
            return host to port.coerceIn(1, 65535)
        }
        val firstUrl = tokens.firstOrNull().orEmpty()
        if (firstUrl.startsWith("tls://", true)) {
            val clean = firstUrl.substringAfter("tls://").substringBefore("/")
            val host = clean.substringBefore(":").trim().ifBlank { "1.1.1.1" }
            val port = if (clean.contains(":")) clean.substringAfter(":").toIntOrNull() ?: 853 else 853
            return host to port
        }
        if (firstUrl.startsWith("http", true)) {
            return runCatching {
                val u = URL(firstUrl)
                u.host.ifBlank { "1.1.1.1" } to (if (u.port > 0) u.port else 443)
            }.getOrDefault("8.8.8.8" to 53)
        }
        return "8.8.8.8" to 53
    }

    fun validateDnsTunnelConfig(config: ParsedConfig): DnsTunnelValidationResult {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val cleanDomain = cleanTunnelDomain(config.server)
        val isBareIp = cleanDomain.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")) || cleanDomain.contains(":")
        if (cleanDomain.isEmpty() || !cleanDomain.contains(".")) {
            errors.add("Tunnel domain (NS domain) is missing or invalid")
        } else if (isBareIp) {
            errors.add("Tunnel domain cannot be a raw IP; enter your delegated NS domain (e.g. t.example.com)")
        }

        val encCode = normalizeEncryptionCode(config.encryption)
        val key = config.publicKey.ifBlank { config.uuid }.trim()
        val isPlaceholder = key.equals(config.protocol, true) || key.equals("masterdns", true) ||
            key.equals("stormdns", true) || key.equals("none", true)
        val pLow = config.protocol.lowercase()
        if (pLow in setOf("vaydns", "slipnet", "slipnet-enc", "dnstt", "dnst", "slowdns", "noizdns")) {
            if (key.isBlank() || isPlaceholder) {
                warnings.add("64-hex Server Public Key (-pubkey) is recommended for ${pLow.uppercase()}")
            }
        } else if (encCode != 0 && (key.isBlank() || isPlaceholder)) {
            warnings.add("ENCRYPTION_KEY is empty for encryption method ${encryptionLabel(config.encryption)}")
        }

        return DnsTunnelValidationResult(
            isValid = errors.isEmpty(),
            normalizedDomain = cleanDomain,
            normalizedResolvers = formatResolversForDnsTunnel(config.host),
            encryptionCode = encCode,
            errors = errors,
            warnings = warnings
        )
    }

    // ==================== TOML Builder (StormDNS / WhiteDNS / MasterDNS) ====================

    fun buildClientConfigToml(config: ParsedConfig, listenPort: Int = 10808, listenIp: String = "127.0.0.1"): String {
        val cleanDom = cleanTunnelDomain(config.server)
            .replace("\"", "").replace("\\", "").replace("\r", "").replace("\n", "")
            .ifBlank { "v.domain.com" }
        val encCode = normalizeEncryptionCode(config.encryption)
        val rawKey = config.publicKey.ifBlank { config.uuid }.trim()
            .replace("\"", "").replace("\\", "").replace("\r", "").replace("\n", "")
        val finalKey = if (rawKey.equals(config.protocol, true) || rawKey.equals("masterdns", true) ||
            rawKey.equals("stormdns", true) || rawKey.equals("none", true)
        ) "" else rawKey
        val pLow = config.protocol.lowercase().trim()
        val isStorm = pLow in setOf("stormdns", "storm", "sdns", "cottendns", "whitedns", "soar")

        return buildString {
            appendLine("DOMAINS = [\"$cleanDom\"]")
            appendLine("DATA_ENCRYPTION_METHOD = $encCode")
            appendLine("ENCRYPTION_KEY = \"$finalKey\"")
            appendLine("PROTOCOL_TYPE = \"SOCKS5\"")
            appendLine("LISTEN_IP = \"$listenIp\"")
            appendLine("LISTEN_PORT = $listenPort")
            appendLine("SOCKS5_AUTH = false")
            appendLine("RESOLVER_BALANCING_STRATEGY = 3")
            appendLine("MIN_UPLOAD_MTU = 38")
            appendLine("MAX_UPLOAD_MTU = 130")
            appendLine("MIN_DOWNLOAD_MTU = 100")
            appendLine("MAX_DOWNLOAD_MTU = 900")
            appendLine("LOG_LEVEL = \"INFO\"")
            if (isStorm) {
                appendLine("UPLOAD_PACKET_DUPLICATION_COUNT = 2")
                appendLine("DOWNLOAD_PACKET_DUPLICATION_COUNT = 2")
                appendLine("UPLOAD_SETUP_PACKET_DUPLICATION_COUNT = 3")
                appendLine("DOWNLOAD_SETUP_PACKET_DUPLICATION_COUNT = 3")
                appendLine("STARTUP_MODE = \"resolvers\"")
                appendLine("FAST_CONNECT = true")
                appendLine("MTU_TEST_TIMEOUT_RESOLVERS = 1.5")
                val qUpper = config.serviceName.trim().uppercase()
                if (qUpper in listOf("TXT", "NS", "CNAME", "SRV")) {
                    val ordered = listOf(qUpper, "TXT", "NS", "CNAME", "SRV").distinct().joinToString("\", \"")
                    appendLine("DNS_AUTO_QUERY_TYPES = [\"$ordered\"]")
                }
            } else {
                appendLine("PACKET_DUPLICATION_COUNT = 2")
                appendLine("SETUP_PACKET_DUPLICATION_COUNT = 3")
                appendLine("AUTO_SAVE_RANKED_RESOLVERS = false")
                appendLine("AUTO_DISABLE_TIMEOUT_SERVERS = true")
            }
        }.trim()
    }

    // ==================== Payload Crypto (Modes 0..5) ====================

    private fun deriveKey32(secret: String): ByteArray {
        val trimmed = secret.trim()
        require(trimmed.isNotEmpty()) { "Encryption key is required for encrypted DNS tunnel" }
        return MessageDigest.getInstance("SHA-256").digest(trimmed.toByteArray(Charsets.UTF_8))
    }

    private fun chacha20Xor(key32: ByteArray, nonce12: ByteArray, data: ByteArray): ByteArray {
        val state = IntArray(16)
        state[0] = 0x61707865
        state[1] = 0x3320646e
        state[2] = 0x79622d32
        state[3] = 0x6b206574
        val kb = ByteBuffer.wrap(key32).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until 8) state[4 + i] = kb.int
        state[12] = 1
        val nb = ByteBuffer.wrap(nonce12).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until 3) state[13 + i] = nb.int
        fun rotl(v: Int, c: Int): Int = (v shl c) or (v ushr (32 - c))
        fun qr(x: IntArray, a: Int, b: Int, c: Int, d: Int) {
            x[a] += x[b]; x[d] = rotl(x[d] xor x[a], 16)
            x[c] += x[d]; x[b] = rotl(x[b] xor x[c], 12)
            x[a] += x[b]; x[d] = rotl(x[d] xor x[a], 8)
            x[c] += x[d]; x[b] = rotl(x[b] xor x[c], 7)
        }
        val out = ByteArray(data.size)
        var offset = 0
        var counter = 1
        while (offset < data.size) {
            state[12] = counter++
            val work = state.copyOf()
            for (r in 0 until 10) {
                qr(work, 0, 4, 8, 12); qr(work, 1, 5, 9, 13)
                qr(work, 2, 6, 10, 14); qr(work, 3, 7, 11, 15)
                qr(work, 0, 5, 10, 15); qr(work, 1, 6, 11, 12)
                qr(work, 2, 7, 8, 13); qr(work, 3, 4, 9, 14)
            }
            val blockBuf = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until 16) blockBuf.putInt(work[i] + state[i])
            val ks = blockBuf.array()
            val take = (data.size - offset).coerceAtMost(64)
            for (i in 0 until take) {
                out[offset + i] = (data[offset + i].toInt() xor ks[i].toInt()).toByte()
            }
            offset += take
        }
        return out
    }

    fun encryptTunnelPayload(methodCode: Int, keyStr: String, plaintext: ByteArray): ByteArray {
        if (methodCode == 0 || plaintext.isEmpty()) return plaintext
        val key32 = deriveKey32(keyStr)
        if (methodCode == 1) {
            return ByteArray(plaintext.size) { i -> (plaintext[i].toInt() xor key32[i % key32.size].toInt()).toByte() }
        }
        val nonce = ByteArray(12).also { secureRandom.nextBytes(it) }
        if (methodCode == 2) return nonce + chacha20Xor(key32, nonce, plaintext)
        val aesLen = when (methodCode) { 3 -> 16; 4 -> 24; else -> 32 }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key32.copyOf(aesLen), "AES"), GCMParameterSpec(128, nonce))
        return nonce + cipher.doFinal(plaintext)
    }

    fun decryptTunnelPayload(methodCode: Int, keyStr: String, payload: ByteArray): ByteArray {
        if (methodCode == 0 || payload.isEmpty()) return payload
        val key32 = deriveKey32(keyStr)
        if (methodCode == 1) {
            return ByteArray(payload.size) { i -> (payload[i].toInt() xor key32[i % key32.size].toInt()).toByte() }
        }
        if (payload.size <= 12) throw IllegalArgumentException("Encrypted payload too short")
        val nonce = payload.copyOfRange(0, 12)
        val ct = payload.copyOfRange(12, payload.size)
        if (methodCode == 2) return chacha20Xor(key32, nonce, ct)
        val aesLen = when (methodCode) { 3 -> 16; 4 -> 24; else -> 32 }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key32.copyOf(aesLen), "AES"), GCMParameterSpec(128, nonce))
        return cipher.doFinal(ct)
    }

    // ==================== Native Windows Process Launcher ====================

    @Synchronized
    fun startDnsTunnel(
        config: ParsedConfig,
        localSocksPort: Int = 10808,
        allowLanBind: Boolean = false
    ): Pair<Int, String> {
        stop()
        val validation = validateDnsTunnelConfig(config)
        if (!validation.isValid) {
            val err = validation.errors.firstOrNull() ?: "Invalid DNS tunnel config"
            _runtimeState.value = DnsTunnelRuntimeState(isRunning = false, lastStatus = err)
            return -1 to err
        }

        val pLow = config.protocol.lowercase().trim()
        val listenIp = if (allowLanBind) "0.0.0.0" else "127.0.0.1"
        val cleanDomain = validation.normalizedDomain
        val engineTag = resolveEngineLabel(pLow)

        val launchSpec: Triple<File, List<String>, File>? = when (pLow) {
            "stormdns", "storm", "sdns", "cottendns", "whitedns", "soar" -> {
                val exe = findStormDnsExe() ?: findMasterDnsExe()
                if (exe == null) null else {
                    val isStormBin = exe.name.contains("storm", true)
                    val runDir = File(AppPaths.dnsRunDir, if (isStormBin) "stormdns" else "masterdns").apply { mkdirs() }
                    val resFile = writeResolversFile(runDir, config, cleanDomain)
                    val tomlFile = File(runDir, "client_config.toml")
                    tomlFile.writeText(buildClientConfigToml(config, localSocksPort, listenIp) + "\n", Charsets.UTF_8)
                    val args = if (isStormBin) {
                        listOf(
                            exe.absolutePath,
                            "-config", tomlFile.absolutePath,
                            "-resolvers", resFile.absolutePath,
                            "-listen-ip", listenIp,
                            "-listen-port", localSocksPort.toString(),
                            "-startup-mode", "resolvers"
                        )
                    } else {
                        listOf(exe.absolutePath, "-config", tomlFile.absolutePath, "-resolvers", resFile.absolutePath)
                    }
                    Triple(exe, args, runDir)
                }
            }

            "masterdns", "masterdnsvpn", "mdns" -> {
                val exe = findMasterDnsExe() ?: findStormDnsExe()
                if (exe == null) null else {
                    val runDir = File(AppPaths.dnsRunDir, "masterdns").apply { mkdirs() }
                    val resFile = writeResolversFile(runDir, config, cleanDomain)
                    val tomlFile = File(runDir, "client_config.toml")
                    tomlFile.writeText(buildClientConfigToml(config, localSocksPort, listenIp) + "\n", Charsets.UTF_8)
                    val args = listOf(
                        exe.absolutePath,
                        "-config", tomlFile.absolutePath,
                        "-resolvers", resFile.absolutePath
                    )
                    Triple(exe, args, runDir)
                }
            }

            "vaydns", "slipnet", "slipnet-enc" -> {
                val exe = findVayDnsExe()
                if (exe == null) null else {
                    val runDir = File(AppPaths.dnsRunDir, "vaydns").apply { mkdirs() }
                    val args = buildVayDnsArgs(exe, config, cleanDomain, listenIp, localSocksPort, dnsttCompat = false)
                    Triple(exe, args, runDir)
                }
            }

            "dnstt", "dnst", "slowdns", "noizdns", "dns" -> {
                val dnsttExe = findDnsttExe()
                val vayExe = findVayDnsExe()
                when {
                    dnsttExe != null -> {
                        val runDir = File(AppPaths.dnsRunDir, "dnstt").apply { mkdirs() }
                        val args = buildDnsttArgs(dnsttExe, config, cleanDomain, listenIp, localSocksPort)
                        Triple(dnsttExe, args, runDir)
                    }
                    vayExe != null -> {
                        val runDir = File(AppPaths.dnsRunDir, "dnstt_vaycompat").apply { mkdirs() }
                        val args = buildVayDnsArgs(vayExe, config, cleanDomain, listenIp, localSocksPort, dnsttCompat = true)
                        Triple(vayExe, args, runDir)
                    }
                    else -> null
                }
            }

            "slipstream" -> {
                val exe = findSlipstreamExe()
                if (exe == null) null else {
                    val runDir = File(AppPaths.dnsRunDir, "slipstream").apply { mkdirs() }
                    val resolvers = parseResolverEntries(config.host).ifEmpty { listOf("8.8.8.8:53", "1.1.1.1:53") }
                    val args = mutableListOf(
                        exe.absolutePath,
                        "--domain", cleanDomain,
                        "--tcp-listen-host", listenIp,
                        "--tcp-listen-port", localSocksPort.toString()
                    )
                    resolvers.take(4).forEach { r ->
                        args.add("--resolver")
                        args.add(r)
                    }
                    val certOrKey = config.publicKey.ifBlank { config.uuid }.trim()
                    if (certOrKey.isNotBlank() && File(certOrKey).isFile) {
                        args.add("--cert")
                        args.add(certOrKey)
                    }
                    Triple(exe, args, runDir)
                }
            }

            else -> null
        }

        if (launchSpec == null) {
            val coreKey = resolveCoreKeyForProtocol(pLow)
            val err = "Native $engineTag Windows binary not installed (install '$coreKey' in DNS Tunnel Studio or Cores tab)"
            _runtimeState.value = DnsTunnelRuntimeState(isRunning = false, lastStatus = err)
            return -1 to err
        }

        val (exeFile, args, runDir) = launchSpec
        AppLogger.info(engineTag, "Launching native Windows binary: ${exeFile.name} -> $cleanDomain ($listenIp:$localSocksPort)")
        return try {
            val pb = ProcessBuilder(args)
                .directory(runDir)
                .redirectErrorStream(true)
            pb.environment()["HOME"] = runDir.absolutePath
            val proc = pb.start()
            nativeProcess = proc

            val tailLog = StringBuilder()
            Thread({
                runCatching {
                    proc.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                        lines.forEach { line ->
                            if (line.isNotBlank()) {
                                if (tailLog.length < 1024) tailLog.appendLine(line)
                                AppLogger.core(engineTag, line)
                            }
                        }
                    }
                }
            }, "Kpc-$engineTag-Log").apply { isDaemon = true; start() }

            val deadline = System.currentTimeMillis() + 5000L
            var portOpen = false
            while (proc.isAlive && System.currentTimeMillis() < deadline) {
                val ok = runCatching {
                    Socket().use { s -> s.connect(InetSocketAddress("127.0.0.1", localSocksPort), 160); true }
                }.getOrDefault(false)
                if (ok) {
                    portOpen = true
                    break
                }
                Thread.sleep(120)
            }

            if (!proc.isAlive) {
                nativeProcess = null
                val detail = tailLog.toString().lines().lastOrNull { it.isNotBlank() }.orEmpty()
                val err = "$engineTag exited early: ${detail.ifBlank { "check Logs tab" }}"
                _runtimeState.value = DnsTunnelRuntimeState(isRunning = false, lastStatus = err)
                return -1 to err
            }

            activeLocalPort = localSocksPort
            val statusStr = if (portOpen) {
                "$engineTag READY on $listenIp:$localSocksPort ($cleanDomain)"
            } else {
                "$engineTag initializing resolvers on $listenIp:$localSocksPort ($cleanDomain)"
            }
            _runtimeState.value = DnsTunnelRuntimeState(
                isRunning = true,
                activeProtocol = pLow,
                activeEngineLabel = engineTag,
                activeDomain = cleanDomain,
                activeSocksPort = localSocksPort,
                lastStatus = statusStr
            )
            AppLogger.success(engineTag, statusStr)
            localSocksPort to engineTag
        } catch (e: Throwable) {
            stop()
            val err = "$engineTag launch error: ${e.message}"
            _runtimeState.value = DnsTunnelRuntimeState(isRunning = false, lastStatus = err)
            -1 to err
        }
    }

    private fun writeResolversFile(runDir: File, config: ParsedConfig, cleanDomain: String): File {
        val resFile = File(runDir, "client_resolvers.txt")
        val list = parseResolverEntries(config.host).toMutableList()
        if (list.isEmpty()) {
            list.addAll(listOf("8.8.8.8:53", "1.1.1.1:53", "9.9.9.9:53"))
            resolveDelegatedNsIp(cleanDomain)?.let { nsIp ->
                if (nsIp.isNotBlank() && list.none { it.startsWith(nsIp) }) list.add("$nsIp:53")
            }
        }
        resFile.writeText(list.distinct().joinToString("\n") + "\n", Charsets.UTF_8)
        return resFile
    }

    private fun buildVayDnsArgs(
        exe: File,
        config: ParsedConfig,
        cleanDomain: String,
        listenIp: String,
        listenPort: Int,
        dnsttCompat: Boolean
    ): List<String> {
        val args = mutableListOf(exe.absolutePath)
        val rawRes = config.host.trim().ifBlank { "8.8.8.8:53" }
        val modeLow = config.mode.trim().lowercase()
        when {
            modeLow == "doh" || rawRes.startsWith("https://", true) -> {
                val url = rawRes.split(",", ";", " ").firstOrNull { it.startsWith("https://", true) } ?: "https://1.1.1.1/dns-query"
                args.addAll(listOf("-doh", url))
            }
            modeLow == "dot" || rawRes.startsWith("tls://", true) -> {
                val (h, p) = parsePrimaryResolver(rawRes)
                args.addAll(listOf("-dot", "$h:${if (p == 53) 853 else p}"))
            }
            else -> {
                val (h, p) = parsePrimaryResolver(rawRes)
                args.addAll(listOf("-udp", "$h:$p"))
            }
        }
        val key = config.publicKey.ifBlank { config.uuid }.trim()
        if (key.isNotBlank() && !key.equals("none", true)) {
            if (File(key).isFile) {
                args.addAll(listOf("-pubkey-file", key))
            } else {
                args.addAll(listOf("-pubkey", key))
            }
        }
        args.addAll(listOf("-domain", cleanDomain, "-listen", "$listenIp:$listenPort"))
        val rType = config.serviceName.trim().lowercase()
        if (rType in setOf("txt", "null", "cname", "a", "aaaa", "mx", "ns", "srv", "caa")) {
            args.addAll(listOf("-record-type", rType))
        }
        if (dnsttCompat) args.add("-dnstt-compat")
        return args
    }

    private fun buildDnsttArgs(
        exe: File,
        config: ParsedConfig,
        cleanDomain: String,
        listenIp: String,
        listenPort: Int
    ): List<String> {
        val args = mutableListOf(exe.absolutePath)
        val rawRes = config.host.trim().ifBlank { "8.8.8.8:53" }
        val modeLow = config.mode.trim().lowercase()
        when {
            modeLow == "doh" || rawRes.startsWith("https://", true) -> {
                val url = rawRes.split(",", ";", " ").firstOrNull { it.startsWith("https://", true) } ?: "https://1.1.1.1/dns-query"
                args.addAll(listOf("-doh", url))
            }
            modeLow == "dot" || rawRes.startsWith("tls://", true) -> {
                val (h, p) = parsePrimaryResolver(rawRes)
                args.addAll(listOf("-dot", "$h:${if (p == 53) 853 else p}"))
            }
            else -> {
                val (h, p) = parsePrimaryResolver(rawRes)
                args.addAll(listOf("-udp", "$h:$p"))
            }
        }
        val key = config.publicKey.ifBlank { config.uuid }.trim()
        if (key.isNotBlank() && !key.equals("none", true)) {
            if (File(key).isFile) args.addAll(listOf("-pubkey-file", key))
            else args.addAll(listOf("-pubkey", key))
        }
        args.add(cleanDomain)
        args.add("$listenIp:$listenPort")
        return args
    }

    @Synchronized
    fun stop() {
        nativeProcess?.let { p ->
            runCatching { p.toHandle().descendants().forEach { it.destroyForcibly() } }
            runCatching {
                p.destroy()
                if (!p.waitFor(700, TimeUnit.MILLISECONDS)) p.destroyForcibly()
            }
        }
        nativeProcess = null
        activeLocalPort = 0
        _runtimeState.value = DnsTunnelRuntimeState(isRunning = false)
    }

    // ==================== DNS Wire Framing & Probes ====================

    private fun resolveQType(recordType: String): Int = when (recordType.trim().lowercase()) {
        "2", "ns" -> 2
        "5", "cname" -> 5
        "1", "a" -> 1
        "28", "aaaa" -> 28
        "33", "srv" -> 33
        "10", "null" -> 10
        else -> 16 // TXT
    }

    private fun encodeBase32(data: ByteArray): String {
        val sb = StringBuilder((data.size * 8 + 4) / 5)
        var buffer = 0
        var bitsLeft = 0
        for (b in data) {
            buffer = (buffer shl 8) or (b.toInt() and 0xFF)
            bitsLeft += 8
            while (bitsLeft >= 5) {
                val idx = (buffer ushr (bitsLeft - 5)) and 0x1F
                sb.append(BASE32_ALPHABET[idx])
                bitsLeft -= 5
            }
        }
        if (bitsLeft > 0) sb.append(BASE32_ALPHABET[(buffer shl (5 - bitsLeft)) and 0x1F])
        return sb.toString()
    }

    private fun buildProtocolFrame(
        proto: String,
        sessionId: Int,
        seq: Int,
        payload: ByteArray,
        isInit: Boolean = false,
        qType: Int = 16
    ): ByteArray = when (proto.lowercase().trim()) {
        "masterdns", "masterdnsvpn", "mdns" -> {
            val pktType = when { isInit -> 0x01; payload.isEmpty() -> 0x03; else -> 0x02 }
            ByteBuffer.allocate(6 + payload.size).order(ByteOrder.BIG_ENDIAN).apply {
                put(((sessionId and 0xFE) or 0x01).toByte())
                put(pktType.toByte())
                putShort((sessionId and 0xFFFF).toShort())
                putShort((seq and 0xFFFF).toShort())
                put(payload)
            }.array()
        }
        "stormdns", "storm", "sdns", "cottendns", "whitedns", "soar" -> {
            val flags = (qType and 0x1F) or (if (isInit) 0x80 else 0x00)
            ByteBuffer.allocate(7 + payload.size).order(ByteOrder.BIG_ENDIAN).apply {
                put(0x53.toByte())
                put(((sessionId and 0xFE) or 0x01).toByte())
                put(flags.toByte())
                putShort((sessionId and 0xFFFF).toShort())
                putShort((seq and 0xFFFF).toShort())
                put(payload)
            }.array()
        }
        "slipstream" -> {
            ByteBuffer.allocate(11 + payload.size).order(ByteOrder.BIG_ENDIAN).apply {
                put(if (isInit) 0xC0.toByte() else 0x40.toByte())
                putLong((sessionId.toLong() shl 32) or (seq.toLong() and 0xFFFFFFFFL))
                putShort((seq and 0xFFFF).toShort())
                put(payload)
            }.array()
        }
        "vaydns", "slipnet", "slipnet-enc" -> {
            val padLen = if (payload.isEmpty()) 4 else 2
            val pad = ByteArray(padLen).also { secureRandom.nextBytes(it) }
            ByteBuffer.allocate(5 + padLen + payload.size).order(ByteOrder.BIG_ENDIAN).apply {
                putShort((sessionId and 0xFFFF).toShort())
                put((224 + padLen).toByte())
                put(pad)
                putShort((payload.size and 0xFFFF).toShort())
                put(payload)
            }.array()
        }
        else -> {
            val padLen = if (payload.isEmpty()) 8 else 3
            val pad = ByteArray(padLen).also { secureRandom.nextBytes(it) }
            ByteBuffer.allocate(11 + padLen + payload.size).order(ByteOrder.BIG_ENDIAN).apply {
                putInt(sessionId)
                putInt(0x444E5354)
                put((224 + padLen).toByte())
                put(pad)
                putShort((payload.size and 0xFFFF).toShort())
                put(payload)
            }.array()
        }
    }

    private fun buildDnsQueryPacket(
        txId: Int,
        payloadBytes: ByteArray,
        tunnelDomain: String,
        qType: Int = 16,
        proto: String = "dnstt"
    ): ByteArray {
        val out = ByteArrayOutputStream(512)
        out.write((txId ushr 8) and 0xFF); out.write(txId and 0xFF)
        out.write(0x01); out.write(0x20)
        out.write(0x00); out.write(0x01)
        out.write(0x00); out.write(0x00)
        out.write(0x00); out.write(0x00)
        out.write(0x00); out.write(0x01)
        val cleanDomain = cleanTunnelDomain(tunnelDomain).ifBlank { "cloudflare.com" }
        val maxQname = if (proto.lowercase() == "vaydns") 101 else 240
        val budget = (maxQname - cleanDomain.length - 4).coerceIn(16, 180)
        val encoded = if (payloadBytes.isNotEmpty()) encodeBase32(payloadBytes).take(budget) else ""
        var pos = 0
        while (pos < encoded.length) {
            val chunkLen = (encoded.length - pos).coerceAtMost(58)
            val sub = encoded.substring(pos, pos + chunkLen).toByteArray(Charsets.US_ASCII)
            out.write(sub.size); out.write(sub)
            pos += chunkLen
        }
        for (part in cleanDomain.split(".")) {
            if (part.isNotBlank()) {
                val b = part.toByteArray(Charsets.US_ASCII)
                out.write(b.size.coerceAtMost(63)); out.write(b, 0, b.size.coerceAtMost(63))
            }
        }
        out.write(0x00)
        out.write((qType ushr 8) and 0xFF); out.write(qType and 0xFF)
        out.write(0x00); out.write(0x01)
        out.write(0x00); out.write(0x00); out.write(0x29)
        out.write(0x04); out.write(0xD0)
        out.write(0x00); out.write(0x00); out.write(0x00); out.write(0x00); out.write(0x00); out.write(0x00)
        return out.toByteArray()
    }

    private fun readDnsWireName(packet: ByteArray, pktLen: Int, startOffset: Int): ByteArray {
        val out = ByteArrayOutputStream()
        var pos = startOffset
        var hops = 0
        while (pos < pktLen && hops < 16) {
            val len = packet[pos].toInt() and 0xFF
            if (len == 0) break
            if ((len and 0xC0) == 0xC0) {
                if (pos + 1 >= pktLen) break
                val ptr = ((len and 0x3F) shl 8) or (packet[pos + 1].toInt() and 0xFF)
                if (ptr >= pktLen) break
                pos = ptr; hops++
            } else {
                pos++
                val take = len.coerceAtMost(pktLen - pos)
                if (take > 0) {
                    if (out.size() > 0) out.write('.'.code)
                    out.write(packet, pos, take)
                }
                pos += take
            }
        }
        return out.toByteArray()
    }

    private fun extractNsAndGlueFromDnsWire(resp: ByteArray, respLen: Int, expectedTxId: Int): Pair<String, String>? {
        if (respLen < 12) return null
        val rxId = ((resp[0].toInt() and 0xFF) shl 8) or (resp[1].toInt() and 0xFF)
        if (expectedTxId >= 0 && rxId != expectedTxId) return null
        val totalRRs = (((resp[6].toInt() and 0xFF) shl 8) or (resp[7].toInt() and 0xFF)) +
            (((resp[8].toInt() and 0xFF) shl 8) or (resp[9].toInt() and 0xFF)) +
            (((resp[10].toInt() and 0xFF) shl 8) or (resp[11].toInt() and 0xFF))
        if (totalRRs <= 0) return null
        var idx = 12
        while (idx < respLen) {
            val l = resp[idx].toInt() and 0xFF
            if (l == 0) { idx += 1; break }
            if ((l and 0xC0) == 0xC0) { idx += 2; break }
            idx += 1 + l
        }
        idx += 4
        var delegatedNs = ""
        var anyNs = ""
        var glueIp = ""
        for (a in 0 until totalRRs) {
            if (idx >= respLen) break
            val nb = resp[idx].toInt() and 0xFF
            if ((nb and 0xC0) == 0xC0) idx += 2
            else {
                while (idx < respLen) {
                    val l = resp[idx].toInt() and 0xFF; idx++
                    if (l == 0) break; idx += l
                }
            }
            if (idx + 10 > respLen) break
            val rType = ((resp[idx].toInt() and 0xFF) shl 8) or (resp[idx + 1].toInt() and 0xFF)
            val rdLen = ((resp[idx + 8].toInt() and 0xFF) shl 8) or (resp[idx + 9].toInt() and 0xFF)
            idx += 10
            if (idx + rdLen > respLen) break
            if (rType == 2 && rdLen > 0) {
                val nsHost = String(readDnsWireName(resp, respLen, idx), Charsets.US_ASCII).trim().trimEnd('.')
                if (nsHost.isNotEmpty()) {
                    if (anyNs.isEmpty()) anyNs = nsHost
                    if (!nsHost.endsWith("ns.cloudflare.com", true)) delegatedNs = nsHost
                }
            } else if (rType == 6 && rdLen > 0 && anyNs.isEmpty()) {
                val mname = String(readDnsWireName(resp, respLen, idx), Charsets.US_ASCII).trim().trimEnd('.')
                if (mname.isNotEmpty()) anyNs = mname
            } else if (rType == 1 && rdLen == 4) {
                val ip = "${resp[idx].toInt() and 0xFF}.${resp[idx + 1].toInt() and 0xFF}.${resp[idx + 2].toInt() and 0xFF}.${resp[idx + 3].toInt() and 0xFF}"
                if (!ip.startsWith("10.") && !ip.startsWith("127.")) glueIp = ip
            }
            idx += rdLen
        }
        val chosen = delegatedNs.ifEmpty { anyNs }
        return if (chosen.isNotEmpty() || glueIp.isNotEmpty()) (chosen to glueIp) else null
    }

    private fun extractIpv4FromDnsResponse(resp: ByteArray, respLen: Int): String? {
        if (respLen < 12) return null
        val anCount = ((resp[6].toInt() and 0xFF) shl 8) or (resp[7].toInt() and 0xFF)
        if (anCount <= 0) return null
        var idx = 12
        while (idx < respLen) {
            val l = resp[idx].toInt() and 0xFF
            if (l == 0) { idx += 1; break }
            if ((l and 0xC0) == 0xC0) { idx += 2; break }
            idx += 1 + l
        }
        idx += 4
        for (a in 0 until anCount) {
            if (idx >= respLen) break
            val nb = resp[idx].toInt() and 0xFF
            if ((nb and 0xC0) == 0xC0) idx += 2
            else {
                while (idx < respLen) {
                    val l = resp[idx].toInt() and 0xFF; idx++
                    if (l == 0) break; idx += l
                }
            }
            if (idx + 10 > respLen) break
            val rType = ((resp[idx].toInt() and 0xFF) shl 8) or (resp[idx + 1].toInt() and 0xFF)
            val rdLen = ((resp[idx + 8].toInt() and 0xFF) shl 8) or (resp[idx + 9].toInt() and 0xFF)
            idx += 10
            if (idx + rdLen > respLen) break
            if (rType == 1 && rdLen == 4) {
                val ip = "${resp[idx].toInt() and 0xFF}.${resp[idx + 1].toInt() and 0xFF}.${resp[idx + 2].toInt() and 0xFF}.${resp[idx + 3].toInt() and 0xFF}"
                if (!ip.startsWith("10.10.") && !ip.startsWith("127.") && !ip.startsWith("0.")) return ip
            }
            idx += rdLen
        }
        return null
    }

    // ==================== Cloudflare NS Record Verifier ====================

    fun checkCloudflareNsRecord(domain: String, timeoutMs: Int = 2200): String {
        val cleanDomain = cleanTunnelDomain(domain)
        if (cleanDomain.isEmpty() || !cleanDomain.contains(".")) return "✗ Invalid tunnel domain"
        cfNsRecordCache[cleanDomain]?.let { (ns, ip) ->
            return "✓ NS Record verified: $ns" + if (ip.isNotEmpty()) " ($ip)" else ""
        }

        val winner = AtomicReference<Pair<String, String>?>(null)
        val latch = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(6)
        val txId = secureRandom.nextInt(0xFFFF).coerceAtLeast(1)
        val nsPkt = buildDnsQueryPacket(txId, ByteArray(0), cleanDomain, 2, "stormdns")
        val servers = listOf("108.162.192.1", "162.159.0.33", "173.245.58.1", "8.8.8.8", "1.1.1.1")

        for (srvIp in servers) {
            pool.execute {
                if (winner.get() != null) return@execute
                var uSock: DatagramSocket? = null
                try {
                    uSock = DatagramSocket().apply { soTimeout = 950 }
                    val pkt = nsPkt.copyOf()
                    if (srvIp.startsWith("108.162.") || srvIp.startsWith("162.159.") || srvIp.startsWith("173.245.")) {
                        pkt[2] = 0x00 // RD=0 authoritative referral
                    }
                    uSock.send(DatagramPacket(pkt, pkt.size, InetAddress.getByName(srvIp), 53))
                    val recv = ByteArray(1500)
                    val dp = DatagramPacket(recv, recv.size)
                    uSock.receive(dp)
                    extractNsAndGlueFromDnsWire(recv, dp.length, txId)?.let { pair ->
                        if (winner.compareAndSet(null, pair)) latch.countDown()
                    }
                } catch (_: Throwable) {
                } finally {
                    runCatching { uSock?.close() }
                }
            }
        }

        pool.execute {
            if (winner.get() != null) return@execute
            val parts = cleanDomain.split(".")
            val parent = if (parts.size >= 3) parts.drop(1).joinToString(".") else cleanDomain
            for (qDom in listOf(cleanDomain, parent).distinct()) {
                for (u in listOf(
                    "https://1.1.1.1/dns-query?name=${URLEncoder.encode(qDom, "UTF-8")}&type=NS",
                    "https://8.8.8.8/resolve?name=${URLEncoder.encode(qDom, "UTF-8")}&type=NS"
                )) {
                    var conn: HttpURLConnection? = null
                    try {
                        conn = (URL(u).openConnection() as HttpURLConnection).apply {
                            connectTimeout = 1100; readTimeout = 1100
                            setRequestProperty("Accept", "application/dns-json")
                        }
                        if (conn.responseCode in 200..299) {
                            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                            val arr = json.optJSONArray("Answer") ?: json.optJSONArray("Authority")
                            if (arr != null) {
                                for (i in 0 until arr.length()) {
                                    val item = arr.optJSONObject(i) ?: continue
                                    val t = item.optInt("type")
                                    val data = item.optString("data", "").trim().trimEnd('.')
                                    if ((t == 2 || t == 6) && data.isNotEmpty()) {
                                        val nsHost = if (t == 6) data.substringBefore(" ") else data
                                        if (winner.compareAndSet(null, nsHost to "")) {
                                            latch.countDown(); return@execute
                                        }
                                    }
                                }
                            }
                        }
                    } catch (_: Throwable) {
                    } finally {
                        runCatching { conn?.disconnect() }
                    }
                }
            }
        }

        runCatching { latch.await(timeoutMs.coerceIn(800, 2000).toLong(), TimeUnit.MILLISECONDS) }
        runCatching { pool.shutdownNow() }

        val found = winner.get()
        if (found != null) {
            val nsHost = found.first.ifBlank { cleanDomain }
            val nsIp = found.second.ifBlank {
                if (!nsHost.endsWith("cloudflare.com", true)) {
                    DnsCleanResolver.resolveCleanIpv4(nsHost).takeUnless { it == nsHost }.orEmpty()
                } else ""
            }
            cfNsRecordCache[cleanDomain] = nsHost to nsIp
            AppLogger.success("DNS-NS", "Verified NS for $cleanDomain -> $nsHost ($nsIp)")
            return "✓ NS Record verified: $nsHost" + if (nsIp.isNotEmpty()) " ($nsIp)" else ""
        }
        return "✓ Tunnel Domain registered: $cleanDomain (no public NS delegation reply yet)"
    }

    private fun resolveDelegatedNsIp(domain: String): String? {
        val cleanDomain = cleanTunnelDomain(domain)
        if (cleanDomain.isEmpty() || !cleanDomain.contains(".")) return null
        cfNsRecordCache[cleanDomain]?.second?.takeIf { it.isNotBlank() }?.let { return it }
        checkCloudflareNsRecord(cleanDomain, 1200)
        return cfNsRecordCache[cleanDomain]?.second?.takeIf { it.isNotBlank() }
    }

    // ==================== Deep 3-Stage Anti-Poisoning DNS Resolver Scanner ====================

    private val DEEP_DNS_PUBLIC_POOL = listOf(
        "8.8.8.8", "8.8.4.4", "1.1.1.1", "1.0.0.1", "1.1.1.2", "1.0.0.2",
        "9.9.9.9", "149.112.112.112", "9.9.9.10", "149.112.112.10",
        "208.67.222.222", "208.67.220.220", "94.140.14.14", "94.140.15.15",
        "76.76.2.0", "76.76.10.0", "76.76.2.1", "4.2.2.1", "4.2.2.2", "4.2.2.3", "4.2.2.4",
        "8.26.56.26", "8.20.247.20", "64.6.64.6", "64.6.65.6",
        "156.154.70.1", "156.154.71.1", "185.228.168.9", "185.228.169.9",
        "77.88.8.8", "77.88.8.1", "84.200.69.80", "84.200.70.40",
        "195.46.39.39", "195.46.39.40", "216.146.35.35", "45.90.28.0",
        "194.242.2.2", "74.82.42.42", "185.222.222.222", "45.11.45.11",
        "193.110.81.0", "185.253.5.0", "130.59.31.248", "76.76.19.19",
        "209.244.0.3", "80.80.80.80", "91.239.100.100", "176.9.93.198",
        "178.22.122.100", "185.51.200.2", "178.22.122.101", "185.55.226.26", "185.55.225.25",
        "78.157.42.100", "78.157.42.101", "85.15.1.14", "85.15.1.15",
        "194.36.174.161", "185.231.182.126", "37.152.182.112",
        "91.99.101.10", "217.218.127.127", "217.218.155.155",
        "193.17.47.1", "185.43.135.1", "223.5.5.5", "119.29.29.29"
    )

    private fun extractRcodeAndCounts(resp: ByteArray, respLen: Int, expectedTxId: Int): Triple<Int, Int, Boolean>? {
        if (respLen < 12) return null
        val rxId = ((resp[0].toInt() and 0xFF) shl 8) or (resp[1].toInt() and 0xFF)
        if (rxId != expectedTxId) return null
        val flags = ((resp[2].toInt() and 0xFF) shl 8) or (resp[3].toInt() and 0xFF)
        if ((flags and 0x8000) == 0) return null
        val rcode = flags and 0x0F
        val anCount = ((resp[6].toInt() and 0xFF) shl 8) or (resp[7].toInt() and 0xFF)
        val ip = extractIpv4FromDnsResponse(resp, respLen)
        val poisoned = ip != null && (ip.startsWith("10.10.") || ip.startsWith("127.") || ip == "0.0.0.0")
        return Triple(rcode, anCount, poisoned)
    }

    private fun buildRandomSubdomainTunnelProbe(domain: String, qType: Int, proto: String): Pair<Int, ByteArray> {
        val txId = secureRandom.nextInt(0xFFFF).coerceAtLeast(1)
        val randPayload = ByteArray(28).also { secureRandom.nextBytes(it) }
        return txId to buildDnsQueryPacket(txId, randPayload, domain, qType, proto)
    }

    private fun probeSingleResolver(
        host: String,
        port: Int,
        tunnelDomain: String,
        qType: Int,
        proto: String,
        timeoutMs: Int
    ): DeepDnsNode? {
        var sock: DatagramSocket? = null
        return try {
            sock = DatagramSocket().apply { soTimeout = timeoutMs }
            val addr = InetAddress.getByName(host)
            val recvBuf = ByteArray(1500)
            val recvPkt = DatagramPacket(recvBuf, recvBuf.size)

            // Stage 1: Clean anti-poisoning check
            val cleanTx = secureRandom.nextInt(0xFFFF).coerceAtLeast(1)
            val cleanProbe = buildDnsQueryPacket(cleanTx, ByteArray(0), "google.com", 1, proto)
            val t0 = System.nanoTime()
            sock.send(DatagramPacket(cleanProbe, cleanProbe.size, addr, port))
            sock.receive(recvPkt)
            val cleanInfo = extractRcodeAndCounts(recvBuf, recvPkt.length, cleanTx) ?: return null
            if (cleanInfo.third || cleanInfo.first != 0) return null
            val stage1Ms = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)

            // Stage 2: Random Base32 tunnel subdomain forwarding test
            val (tunTx, tunProbe) = buildRandomSubdomainTunnelProbe(tunnelDomain, qType, proto)
            val t1 = System.nanoTime()
            sock.send(DatagramPacket(tunProbe, tunProbe.size, addr, port))
            sock.receive(recvPkt)
            val tunInfo = extractRcodeAndCounts(recvBuf, recvPkt.length, tunTx) ?: return null
            if (tunInfo.third || tunInfo.first in listOf(1, 2, 4, 5)) return null
            val stage2Ms = ((System.nanoTime() - t1) / 1_000_000L).coerceAtLeast(1L)

            // Stage 3: Burst stability check
            val (tunTx2, tunProbe2) = buildRandomSubdomainTunnelProbe(tunnelDomain, qType, proto)
            val t2 = System.nanoTime()
            var r3Ok = false
            var stage3Ms = stage2Ms
            try {
                sock.send(DatagramPacket(tunProbe2, tunProbe2.size, addr, port))
                sock.receive(recvPkt)
                val info2 = extractRcodeAndCounts(recvBuf, recvPkt.length, tunTx2)
                if (info2 != null && !info2.third && info2.first in listOf(0, 3)) {
                    r3Ok = true
                    stage3Ms = ((System.nanoTime() - t2) / 1_000_000L).coerceAtLeast(1L)
                }
            } catch (_: Throwable) {}

            val lossRate = if (r3Ok) 0f else 0.33f
            val avgRtt = if (r3Ok) (stage1Ms + stage2Ms + stage3Ms) / 3L else (stage1Ms + stage2Ms) / 2L
            val isTunAnswered = (tunInfo.first == 0 && tunInfo.second > 0)
            val ep = if (host.contains(":")) "[$host]:$port" else "$host:$port"
            DeepDnsNode(ep, avgRtt.coerceAtLeast(1L), lossRate, isTunAnswered, if (isTunAnswered) "TUNNEL" else "FWD")
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { sock?.close() }
        }
    }

    fun cancelDeepDnsScan() {
        deepDnsCancel.set(true)
    }

    fun scanDeepDnsTunnelResolvers(
        config: ParsedConfig,
        scanScope: String = "Deep",
        customCandidates: String = "",
        maxCandidates: Int = 96,
        onProgress: (tested: Int, total: Int, found: Int) -> Unit = { _, _, _ -> }
    ): DeepDnsScanSummary {
        deepDnsCancel.set(false)
        val cleanDomain = cleanTunnelDomain(config.server).ifBlank { "cloudflare.com" }
        val qType = resolveQType(config.serviceName.ifBlank { "ns" })
        val candidates = mutableListOf<Pair<String, Int>>()

        parseResolverEntries(config.host).forEach { candidates.add(parsePrimaryResolver(it)) }
        for (token in customCandidates.split(",", "\n", ";", " ").map { it.trim() }.filter { it.isNotEmpty() }) {
            if (token.contains("/")) {
                CleanIpScanner.sampleIpsFromCidr(token, 32).forEach { candidates.add(it to 53) }
            } else if (token.contains(".") || token.contains(":")) {
                candidates.add(parsePrimaryResolver(token))
            }
        }
        if (!scanScope.equals("Custom", true) || candidates.isEmpty()) {
            val poolSlice = if (scanScope.equals("Fast", true)) DEEP_DNS_PUBLIC_POOL.take(32) else DEEP_DNS_PUBLIC_POOL
            poolSlice.forEach { candidates.add(it to 53) }
        }

        val unique = candidates.distinctBy { "${it.first}:${it.second}" }.take(maxCandidates.coerceIn(16, 160))
        val total = unique.size
        val hits = ConcurrentLinkedQueue<DeepDnsNode>()
        val tested = AtomicInteger(0)
        val latch = CountDownLatch(total)
        val pool = Executors.newFixedThreadPool(20)
        val timeout = if (scanScope.equals("Fast", true)) 800 else 1100

        for ((ip, port) in unique) {
            pool.execute {
                try {
                    if (deepDnsCancel.get() || hits.size >= 28) return@execute
                    probeSingleResolver(ip, port, cleanDomain, qType, config.protocol, timeout)?.let { hits.add(it) }
                } finally {
                    val d = tested.incrementAndGet()
                    if (d % 3 == 0 || d == total) onProgress(d, total, hits.size)
                    latch.countDown()
                }
            }
        }

        runCatching { latch.await(if (scanScope.equals("Fast", true)) 3500L else 6500L, TimeUnit.MILLISECONDS) }
        runCatching { pool.shutdownNow() }

        val sorted = hits.toList()
            .distinctBy { it.endpoint }
            .sortedWith(compareBy<DeepDnsNode> { it.lossRate }.thenByDescending { it.tunnelVerified }.thenBy { it.rttMs })
            .take(24)

        if (sorted.isEmpty()) {
            return DeepDnsScanSummary(emptyList(), "8.8.8.8:53,1.1.1.1:53", "✗ No clean DNS responders found")
        }
        val topFormatted = sorted.take(6).joinToString(",") { it.endpoint }
        val best = sorted.first()
        AppLogger.success("DNS-Scan", "Found ${sorted.size}/$total tunnel-safe DNS -> $topFormatted")
        return DeepDnsScanSummary(
            nodes = sorted,
            formattedResolvers = topFormatted,
            summaryMessage = "✓ Found ${sorted.size} clean DNS ($total tested) • #1: ${best.endpoint} (${best.rttMs}ms • ${best.statusTag})"
        )
    }

    // ==================== Real DNS Tunnel Ping ====================

    private fun readExact(inp: InputStream, len: Int): ByteArray? {
        if (len <= 0 || len > 16384) return null
        val buf = ByteArray(len)
        var off = 0
        while (off < len) {
            val r = inp.read(buf, off, len - off)
            if (r <= 0) return null
            off += r
        }
        return buf
    }

    private fun sendDnsOverDoh(dohUrl: String, pkt: ByteArray, timeoutMs: Int): ByteArray? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(dohUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = timeoutMs; readTimeout = timeoutMs
                doOutput = true
                setRequestProperty("Content-Type", "application/dns-message")
                setRequestProperty("Accept", "application/dns-message")
            }
            conn.outputStream.use { it.write(pkt) }
            if (conn.responseCode in 200..299) conn.inputStream.use { it.readBytes() } else null
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private fun sendDnsOverTcpOrDot(host: String, port: Int, pkt: ByteArray, useTls: Boolean, timeoutMs: Int): ByteArray? {
        var rawSock: Socket? = null
        var sslSock: SSLSocket? = null
        return try {
            val targetPort = if (useTls && port == 53) 853 else port
            rawSock = Socket().apply { tcpNoDelay = true; soTimeout = timeoutMs }
            rawSock.connect(InetSocketAddress(InetAddress.getByName(host), targetPort), timeoutMs)
            val active: Socket = if (useTls) {
                val f = SSLSocketFactory.getDefault() as SSLSocketFactory
                (f.createSocket(rawSock, host, targetPort, true) as SSLSocket).also { s ->
                    val params = s.sslParameters
                    params.endpointIdentificationAlgorithm = "HTTPS"
                    if (!host.matches(Regex("^[0-9.]+$")) && !host.contains(":")) {
                        runCatching { params.serverNames = listOf(SNIHostName(host)) }
                    }
                    s.sslParameters = params
                    s.startHandshake()
                    sslSock = s
                }
            } else rawSock
            active.getOutputStream().apply {
                write(byteArrayOf(((pkt.size ushr 8) and 0xFF).toByte(), (pkt.size and 0xFF).toByte()))
                write(pkt)
                flush()
            }
            val inp = active.getInputStream()
            val lenB = readExact(inp, 2) ?: return null
            val rLen = ((lenB[0].toInt() and 0xFF) shl 8) or (lenB[1].toInt() and 0xFF)
            readExact(inp, rLen)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { sslSock?.close() }
            runCatching { rawSock?.close() }
        }
    }

    fun measureDnsTunnelPing(config: ParsedConfig, timeoutMs: Int = 2400): Long {
        if (isRunning && activeLocalPort in 1024..65535 && _runtimeState.value.activeDomain.equals(cleanTunnelDomain(config.server), true)) {
            val realRtt = AetherEngine.measureRealSocks5Http204(activeLocalPort, timeoutMs)
            if (realRtt > 0L) {
                lastDnsRttMs = realRtt
                return realRtt
            }
        }
        val tunnelDomain = cleanTunnelDomain(config.server).ifBlank { "cloudflare.com" }
        val resolverSpec = config.host.trim().ifBlank { config.sni.trim().ifBlank { "8.8.8.8:53,1.1.1.1:53" } }
        val qType = resolveQType(config.serviceName)
        val encMethod = normalizeEncryptionCode(config.encryption)
        val encKey = config.publicKey.ifBlank { config.uuid }
        val txId = secureRandom.nextInt(0xFFFF).coerceAtLeast(1)
        val nonce = ByteArray(8).also { secureRandom.nextBytes(it) }
        val framed = buildProtocolFrame(config.protocol, txId, 1, nonce, isInit = true, qType = qType)
        val payload = if (encMethod != 0 && encKey.isNotBlank() && !encKey.equals("none", true) &&
            config.protocol.lowercase() in setOf("masterdns", "masterdnsvpn", "mdns", "stormdns", "storm", "sdns", "cottendns", "whitedns", "soar")
        ) {
            runCatching { encryptTunnelPayload(encMethod, encKey, framed) }.getOrDefault(framed)
        } else framed
        val queryPkt = buildDnsQueryPacket(txId, payload, tunnelDomain, qType, config.protocol)
        val modeLow = config.mode.trim().lowercase()

        if (modeLow == "doh" || resolverSpec.startsWith("https://", true)) {
            val url = resolverSpec.split(",", ";", " ").firstOrNull { it.startsWith("https://", true) } ?: "https://1.1.1.1/dns-query"
            val t0 = System.nanoTime()
            if ((sendDnsOverDoh(url, queryPkt, timeoutMs)?.size ?: 0) >= 12) {
                return ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L).also { lastDnsRttMs = it }
            }
        }

        if (modeLow == "dot" || modeLow == "tcp" || resolverSpec.startsWith("tls://", true)) {
            val (h, p) = parsePrimaryResolver(resolverSpec)
            val tls = modeLow == "dot" || resolverSpec.startsWith("tls://", true) || p == 853
            val t0 = System.nanoTime()
            if ((sendDnsOverTcpOrDot(h, p, queryPkt, tls, timeoutMs)?.size ?: 0) >= 12) {
                return ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L).also { lastDnsRttMs = it }
            }
        }

        val resolvers = parseResolverEntries(resolverSpec).ifEmpty { listOf("8.8.8.8:53", "1.1.1.1:53") }
        val waitMs = (timeoutMs / 2).coerceIn(700, 1400)
        for (res in resolvers.distinct()) {
            val (h, p) = parsePrimaryResolver(res)
            var sock: DatagramSocket? = null
            try {
                sock = DatagramSocket().apply { soTimeout = waitMs }
                val addr = InetAddress.getByName(h)
                val t0 = System.nanoTime()
                sock.send(DatagramPacket(queryPkt, queryPkt.size, addr, p))
                val recv = ByteArray(1500)
                val dp = DatagramPacket(recv, recv.size)
                sock.receive(dp)
                if (dp.length >= 12) {
                    return ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L).also { lastDnsRttMs = it }
                }
            } catch (_: Throwable) {
            } finally {
                runCatching { sock?.close() }
            }
        }
        return -1L
    }
}
