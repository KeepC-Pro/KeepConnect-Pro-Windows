package com.keepconnect.pro.engine

import com.keepconnect.pro.platform.AppLogger
import com.keepconnect.pro.platform.AppPaths
import com.keepconnect.pro.platform.DesktopPrefs
import com.keepconnect.pro.platform.WindowsSystemIntegration
import com.keepconnect.pro.scanner.DnsCleanResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

enum class SniInjectorMode(val cliValue: String, val label: String) {
    ACTIVE("active", "WinDivert Active (Wrong-Seq)"),
    PASSIVE("passive", "WinDivert Passive (Sniff/Send)"),
    JVM_SNI_SPLIT("jvm_split", "Built-in SNI-Chunk Split (Zero-Admin)")
}

data class SniSpoofingConfig(
    val listenHost: String = "127.0.0.1",
    val listenPort: Int = 40443,
    val connectTarget: String = "104.19.229.21:443",
    val fakeSni: String = "hcaptcha.com",
    val utlsPreset: String = "firefox",
    val injectorMode: SniInjectorMode = SniInjectorMode.ACTIVE,
    val fakeRepeat: Int = 1,
    val fakeDelayMs: Int = 2,
    val ackTimeoutSec: Int = 2,
    val enableFragment: Boolean = false,
    val fragmentDelayMs: Int = 50,
    val sniChunkBytes: Int = 3
)

data class SniSpoofingLiveState(
    val isRunning: Boolean = false,
    val activeBackend: String = "IDLE",
    val listenAddress: String = "127.0.0.1:40443",
    val connectTarget: String = "",
    val fakeSni: String = "",
    val activeConnections: Long = 0L,
    val totalConnections: Long = 0L,
    val statusMessage: String = ""
)

data class SniPreflightResult(
    val success: Boolean,
    val externalIp: String = "",
    val internalIp: String = "",
    val colo: String = "",
    val tlsVersion: String = "",
    val ipsMatched: Boolean = false,
    val message: String = ""
)

data class SniMatrixCaseResult(
    val utls: String,
    val fakeRepeat: Int,
    val enableFragment: Boolean,
    val sniChunk: Int = 3,
    val passed: Boolean,
    val latencyMs: Long = -1L,
    val detail: String = ""
)

data class SniLiveVerifyResult(
    val success: Boolean,
    val targetDomain: String,
    val httpStatus: Int = 0,
    val tlsVersion: String = "",
    val alpn: String = "",
    val rttMs: Long = -1L,
    val colo: String = "",
    val preview: String = "",
    val error: String = ""
)

/**
 * Full-featured SNI-Spoofing DPI Bypass Engine for Windows integrating:
 * 1) Native WinDivert wrong-seq ClientHello injector (`active` & `passive` modes, uTLS presets, 24-case `-test` matrix).
 * 2) Standard `config.ini` & `config.json` export compatibility.
 * 3) Built-in Zero-Admin pure-JVM exact TLS ClientHello SNI-boundary splitter
 *    so users can test and bypass SNI DPI immediately even without Administrator rights!
 */
object SniSpoofingEngine {
    val UTLS_PRESETS = listOf(
        "firefox", "chrome", "chrome_120", "chrome_131", "chrome_133",
        "edge", "safari", "ios", "android_11_okhttp", "randomized", "qq", "360browser", "none"
    )

    val FAKE_SNI_PRESETS = listOf(
        "hcaptcha.com",
        "auth.vercel.com",
        "www.microsoft.com",
        "cdn.jsdelivr.net",
        "www.digikala.com",
        "www.aparat.com",
        "www.speedtest.net"
    )

    val CONNECT_TARGET_PRESETS = listOf(
        "104.19.229.21:443",
        "188.114.98.0:443",
        "162.159.135.42:443",
        "104.18.2.161:443"
    )

    private val _config = MutableStateFlow(loadSavedConfig())
    val config: StateFlow<SniSpoofingConfig> = _config.asStateFlow()

    private val _liveState = MutableStateFlow(SniSpoofingLiveState())
    val liveState: StateFlow<SniSpoofingLiveState> = _liveState.asStateFlow()

    private val _engineLogs = MutableStateFlow<List<String>>(emptyList())
    val engineLogs: StateFlow<List<String>> = _engineLogs.asStateFlow()

    @Volatile
    private var nativeProcess: Process? = null
    @Volatile
    private var jvmServerSocket: ServerSocket? = null
    @Volatile
    private var jvmPool: ExecutorService? = null
    private val jvmRunning = AtomicBoolean(false)
    private val activeConnCounter = AtomicLong(0L)
    private val totalConnCounter = AtomicLong(0L)

    val isRunning: Boolean get() = _liveState.value.isRunning

    fun updateConfig(transform: (SniSpoofingConfig) -> SniSpoofingConfig) {
        val next = transform(_config.value)
        _config.value = next
        saveConfig(next)
    }

    fun getNativeExe(): File = File(AppPaths.sniSpoofingDir, "sni-spoofing.exe")
    fun getWinDivertDll(): File = File(AppPaths.sniSpoofingDir, "WinDivert.dll")
    fun getWinDivertSys(): File = File(AppPaths.sniSpoofingDir, "WinDivert64.sys")

    fun isNativeWinDivertBundleReady(): Boolean =
        getNativeExe().isFile && getNativeExe().length() > 500_000L &&
            getWinDivertDll().isFile && getWinDivertSys().isFile

    private fun appendEngineLog(line: String) {
        val clean = line.trim()
        if (clean.isEmpty()) return
        val cur = _engineLogs.value
        _engineLogs.value = if (cur.size >= 250) cur.drop(cur.size - 249) + clean else cur + clean
        AppLogger.core("SNI-Spoof", clean)
    }

    fun clearLogs() {
        _engineLogs.value = emptyList()
    }

    fun buildConfigIni(cfg: SniSpoofingConfig = _config.value): String = buildString {
        appendLine("# Generated by KeepConnect Pro Windows (SNI Spoofing INI format)")
        appendLine("listen = ${cfg.listenHost}:${cfg.listenPort}")
        appendLine("connect = ${cfg.connectTarget}")
        appendLine("fake-sni = ${cfg.fakeSni}")
        appendLine("utls = ${cfg.utlsPreset}")
        appendLine("fake-repeat = ${cfg.fakeRepeat.coerceIn(1, 10)}")
        appendLine("fake-delay = ${cfg.fakeDelayMs.coerceAtLeast(0)}ms")
        appendLine("ack-timeout = ${cfg.ackTimeoutSec.coerceIn(1, 30)}s")
        appendLine("injector = ${if (cfg.injectorMode == SniInjectorMode.PASSIVE) "passive" else "active"}")
        appendLine("enable-fragment = ${cfg.enableFragment}")
        appendLine("fragment-delay = ${cfg.fragmentDelayMs.coerceAtLeast(0)}ms")
        appendLine("sni-chunk = ${cfg.sniChunkBytes.coerceAtLeast(0)}")
    }

    fun buildConfigJson(cfg: SniSpoofingConfig = _config.value): String {
        val host = cfg.connectTarget.substringBeforeLast(":").trim()
        val port = cfg.connectTarget.substringAfterLast(":", "443").toIntOrNull() ?: 443
        return JSONObject().apply {
            put("LISTEN_HOST", cfg.listenHost)
            put("LISTEN_PORT", cfg.listenPort)
            put("CONNECT_IP", host)
            put("CONNECT_PORT", port)
            put("FAKE_SNI", cfg.fakeSni)
        }.toString(2)
    }

    fun buildCliCommandPreview(cfg: SniSpoofingConfig = _config.value): String {
        val inj = if (cfg.injectorMode == SniInjectorMode.PASSIVE) "passive" else "active"
        return buildString {
            append("sni-spoofing.exe -listen ${cfg.listenHost}:${cfg.listenPort}")
            append(" -connect ${cfg.connectTarget}")
            append(" -fake-sni ${cfg.fakeSni}")
            append(" -utls ${cfg.utlsPreset}")
            append(" -injector $inj")
            append(" -fake-repeat ${cfg.fakeRepeat}")
            append(" -fake-delay ${cfg.fakeDelayMs}ms")
            append(" -ack-timeout ${cfg.ackTimeoutSec}s")
            if (cfg.enableFragment) {
                append(" -enable-fragment -sni-chunk ${cfg.sniChunkBytes} -fragment-delay ${cfg.fragmentDelayMs}ms")
            }
        }
    }

    fun start(cfg: SniSpoofingConfig = _config.value): Pair<Boolean, String> {
        stop()
        activeConnCounter.set(0L)
        totalConnCounter.set(0L)

        // Export latest config.ini & config.json into sni-spoofing directory
        runCatching {
            File(AppPaths.sniSpoofingDir, "config.ini").writeText(buildConfigIni(cfg), Charsets.UTF_8)
            File(AppPaths.sniSpoofingDir, "config.json").writeText(buildConfigJson(cfg), Charsets.UTF_8)
        }

        val wantsNative = cfg.injectorMode == SniInjectorMode.ACTIVE || cfg.injectorMode == SniInjectorMode.PASSIVE
        if (wantsNative) {
            if (!isNativeWinDivertBundleReady()) {
                return false to "Native sni-spoofing.exe + WinDivert not installed yet. Click 'Install Native Engine' or switch to Zero-Admin JVM SNI-Split mode."
            }
            if (!WindowsSystemIntegration.isRunningAsAdmin()) {
                return false to "WinDivert kernel packet injection requires Administrator rights (or use Zero-Admin JVM SNI-Split mode)."
            }
            return startNativeGoProcess(cfg)
        }
        return startJvmSniSplitProxy(cfg)
    }

    private fun startNativeGoProcess(cfg: SniSpoofingConfig): Pair<Boolean, String> {
        return try {
            val exe = getNativeExe()
            val args = mutableListOf(
                exe.absolutePath,
                "-listen", "${cfg.listenHost}:${cfg.listenPort}",
                "-connect", cfg.connectTarget.trim(),
                "-fake-sni", cfg.fakeSni.trim(),
                "-utls", cfg.utlsPreset.trim().ifBlank { "firefox" },
                "-injector", cfg.injectorMode.cliValue,
                "-fake-repeat", cfg.fakeRepeat.coerceIn(1, 10).toString(),
                "-fake-delay", "${cfg.fakeDelayMs.coerceAtLeast(0)}ms",
                "-ack-timeout", "${cfg.ackTimeoutSec.coerceIn(1, 30)}s"
            )
            if (cfg.enableFragment) {
                args.add("-enable-fragment")
                args.add("-sni-chunk")
                args.add(cfg.sniChunkBytes.coerceAtLeast(0).toString())
                args.add("-fragment-delay")
                args.add("${cfg.fragmentDelayMs.coerceAtLeast(0)}ms")
            }

            appendEngineLog("Launching: ${args.joinToString(" ")}")
            val pb = ProcessBuilder(args)
            pb.directory(AppPaths.sniSpoofingDir)
            pb.redirectErrorStream(true)
            val proc = pb.start()
            nativeProcess = proc

            Thread({
                try {
                    proc.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                        lines.forEach { line ->
                            appendEngineLog(line)
                            if (line.contains("accepted", true) || line.contains("inject", true)) {
                                totalConnCounter.incrementAndGet()
                                _liveState.value = _liveState.value.copy(totalConnections = totalConnCounter.get())
                            }
                        }
                    }
                } catch (_: Throwable) {
                }
            }, "KpcSniSpoofLogPipe").apply { isDaemon = true; start() }

            // Wait up to 3.5s for local TCP listener to come up
            val deadline = System.currentTimeMillis() + 3500L
            var ready = false
            while (System.currentTimeMillis() < deadline) {
                if (!proc.isAlive) break
                ready = runCatching {
                    Socket().use { s ->
                        s.connect(InetSocketAddress(cfg.listenHost, cfg.listenPort), 200)
                        true
                    }
                }.getOrDefault(false)
                if (ready) break
                Thread.sleep(150)
            }

            if (!proc.isAlive) {
                nativeProcess = null
                return false to "sni-spoofing.exe exited unexpectedly (check logs below)"
            }

            val backendLabel = "WINDIVERT-${cfg.injectorMode.cliValue.uppercase()} (${cfg.utlsPreset})"
            _liveState.value = SniSpoofingLiveState(
                isRunning = true,
                activeBackend = backendLabel,
                listenAddress = "${cfg.listenHost}:${cfg.listenPort}",
                connectTarget = cfg.connectTarget,
                fakeSni = cfg.fakeSni,
                statusMessage = "Running native WinDivert wrong-seq injector ($backendLabel)"
            )
            AppLogger.success("SNI-Spoof", "Started native SNI-Spoofing on ${cfg.listenHost}:${cfg.listenPort} -> ${cfg.connectTarget} [FakeSNI=${cfg.fakeSni}]")
            true to "SNI-Spoofing started ($backendLabel)"
        } catch (e: Throwable) {
            stop()
            false to "Native launch error: ${e.message}"
        }
    }

    /**
     * Built-in Zero-Admin pure-JVM Local TCP Proxy implementing exact TLS ClientHello
     * SNI-boundary fragmentation (`prefix / sni-chunks / suffix`) from `SNI-Spoofing-Go/packet/ch_fragment.go`.
     */
    private fun startJvmSniSplitProxy(cfg: SniSpoofingConfig): Pair<Boolean, String> {
        val rawHost = cfg.connectTarget.substringBeforeLast(":").trim().removeSurrounding("[", "]")
        val targetPort = cfg.connectTarget.substringAfterLast(":", "443").toIntOrNull()?.coerceIn(1, 65535) ?: 443
        if (rawHost.isBlank()) return false to "Connect target host is empty"

        return try {
            val resolvedIp = DnsCleanResolver.resolveCleanIpv4(rawHost)
            val srv = ServerSocket()
            srv.reuseAddress = true
            srv.bind(InetSocketAddress(InetAddress.getByName(cfg.listenHost), cfg.listenPort))
            jvmServerSocket = srv
            jvmRunning.set(true)

            val chunkSize = cfg.sniChunkBytes.coerceIn(0, 32)
            val fragDelay = cfg.fragmentDelayMs.coerceIn(0, 1000).toLong()
            val exec = Executors.newCachedThreadPool { r ->
                Thread(r, "KpcSniSplitWorker").apply { isDaemon = true }
            }
            jvmPool = exec

            exec.submit {
                while (jvmRunning.get()) {
                    val client = try {
                        srv.accept()
                    } catch (_: Throwable) {
                        break
                    }
                    exec.submit {
                        handleJvmSplitConnection(client, resolvedIp, targetPort, chunkSize, fragDelay, exec)
                    }
                }
            }

            val label = "JVM-SNI-SPLIT (chunk=${chunkSize}B, delay=${fragDelay}ms)"
            _liveState.value = SniSpoofingLiveState(
                isRunning = true,
                activeBackend = label,
                listenAddress = "${cfg.listenHost}:${cfg.listenPort}",
                connectTarget = "$resolvedIp:$targetPort",
                fakeSni = cfg.fakeSni,
                statusMessage = "Running Zero-Admin SNI-boundary ClientHello splitter"
            )
            appendEngineLog("Started $label on ${cfg.listenHost}:${cfg.listenPort} -> $resolvedIp:$targetPort")
            true to "SNI-Split proxy started ($label)"
        } catch (e: Throwable) {
            stop()
            false to "Failed binding ${cfg.listenHost}:${cfg.listenPort}: ${e.message}"
        }
    }

    private fun handleJvmSplitConnection(
        client: Socket,
        targetIp: String,
        targetPort: Int,
        sniChunkBytes: Int,
        fragmentDelayMs: Long,
        exec: ExecutorService
    ) {
        val activeNow = activeConnCounter.incrementAndGet()
        val totalNow = totalConnCounter.incrementAndGet()
        _liveState.value = _liveState.value.copy(activeConnections = activeNow, totalConnections = totalNow)

        var upstream: Socket? = null
        try {
            client.tcpNoDelay = true
            client.soTimeout = 15_000

            upstream = Socket()
            upstream.tcpNoDelay = true
            upstream.connect(InetSocketAddress(targetIp, targetPort), 8_000)

            val cIn = client.getInputStream()
            val uOut = upstream.getOutputStream()

            // Read the first TLS ClientHello record & split cleanly across exact SNI hostname byte range!
            val firstRecord = readFirstTlsRecordOrChunk(cIn)
            if (firstRecord != null && firstRecord.isNotEmpty()) {
                val segments = splitClientHelloRecordAtSni(firstRecord, sniChunkBytes)
                if (segments.size > 1) {
                    val sniRange = findSniValueRange(firstRecord)
                    val sniStr = sniRange?.let { String(firstRecord, it.first, it.second - it.first, Charsets.US_ASCII) }.orEmpty()
                    appendEngineLog("SNI-Split [$sniStr] -> ${segments.size} TCP segments (chunk=${sniChunkBytes}B)")
                }
                segments.forEachIndexed { idx, seg ->
                    uOut.write(seg)
                    uOut.flush()
                    TrafficMeter.recordUpload(seg.size.toLong())
                    if (idx < segments.lastIndex && fragmentDelayMs > 0L) {
                        runCatching { Thread.sleep(fragmentDelayMs) }
                    }
                }
            }

            client.soTimeout = 0
            upstream.soTimeout = 0
            val up = upstream
            val closeBoth = {
                runCatching { client.close() }
                runCatching { up.close() }
                Unit
            }
            exec.submit {
                TrafficMeter.relayWithMeter(cIn, up.getOutputStream(), isUpload = true, onCloseBoth = closeBoth)
            }
            TrafficMeter.relayWithMeter(up.getInputStream(), client.getOutputStream(), isUpload = false, onCloseBoth = closeBoth)
        } catch (_: Throwable) {
            runCatching { client.close() }
            runCatching { upstream?.close() }
        } finally {
            val rem = activeConnCounter.decrementAndGet().coerceAtLeast(0L)
            _liveState.value = _liveState.value.copy(activeConnections = rem)
        }
    }

    fun stop() {
        jvmRunning.set(false)
        runCatching { jvmServerSocket?.close() }
        jvmServerSocket = null
        runCatching { jvmPool?.shutdownNow() }
        jvmPool = null
        nativeProcess?.let { p ->
            runCatching {
                p.destroy()
                if (!p.waitFor(1200, TimeUnit.MILLISECONDS)) p.destroyForcibly()
            }
        }
        nativeProcess = null
        _liveState.value = SniSpoofingLiveState(isRunning = false, statusMessage = "Stopped")
    }

    // ==================== EXACT TLS CLIENTHELLO SNI PARSER & SPLITTER ====================
    // Pure-JVM exact TLS ClientHello SNI-boundary splitter

    fun findSniValueRange(record: ByteArray): Pair<Int, Int>? {
        if (record.size < 5 || record[0] != 22.toByte()) return null
        val recordLen = ((record[3].toInt() and 0xFF) shl 8) or (record[4].toInt() and 0xFF)
        if (recordLen <= 0 || record.size < 5 + recordLen) return null
        val hsOff = 5
        if (recordLen < 4 || record[hsOff] != 1.toByte()) return null
        val hsLen = ((record[hsOff + 1].toInt() and 0xFF) shl 16) or
            ((record[hsOff + 2].toInt() and 0xFF) shl 8) or
            (record[hsOff + 3].toInt() and 0xFF)
        if (hsLen <= 0 || recordLen < 4 + hsLen) return null

        val bodyOff = hsOff + 4
        val bodyEnd = bodyOff + hsLen
        var pos = bodyOff + 2 + 32 // legacy_version + random
        if (pos + 1 > bodyEnd) return null
        val sessionLen = record[pos].toInt() and 0xFF
        pos += 1 + sessionLen
        if (pos + 2 > bodyEnd) return null
        val cipherLen = ((record[pos].toInt() and 0xFF) shl 8) or (record[pos + 1].toInt() and 0xFF)
        pos += 2 + cipherLen
        if (pos + 1 > bodyEnd) return null
        val compLen = record[pos].toInt() and 0xFF
        pos += 1 + compLen
        if (pos + 2 > bodyEnd) return null
        val extTotalLen = ((record[pos].toInt() and 0xFF) shl 8) or (record[pos + 1].toInt() and 0xFF)
        pos += 2
        val extEnd = pos + extTotalLen
        if (extEnd > bodyEnd) return null

        while (pos + 4 <= extEnd) {
            val extType = ((record[pos].toInt() and 0xFF) shl 8) or (record[pos + 1].toInt() and 0xFF)
            val extLen = ((record[pos + 2].toInt() and 0xFF) shl 8) or (record[pos + 3].toInt() and 0xFF)
            val dataStart = pos + 4
            val dataEnd = dataStart + extLen
            if (dataEnd > extEnd) return null
            if (extType == 0 && extLen >= 5) {
                val listLen = ((record[dataStart].toInt() and 0xFF) shl 8) or (record[dataStart + 1].toInt() and 0xFF)
                var p = dataStart + 2
                val listEnd = (p + listLen).coerceAtMost(dataEnd)
                while (p + 3 <= listEnd) {
                    val nameType = record[p].toInt() and 0xFF
                    val nameLen = ((record[p + 1].toInt() and 0xFF) shl 8) or (record[p + 2].toInt() and 0xFF)
                    val nStart = p + 3
                    val nEnd = nStart + nameLen
                    if (nEnd > listEnd) return null
                    if (nameType == 0 && nameLen > 0) {
                        return nStart to nEnd
                    }
                    p = nEnd
                }
            }
            pos = dataEnd
        }
        return null
    }

    fun splitClientHelloRecordAtSni(record: ByteArray, sniChunkBytes: Int): List<ByteArray> {
        if (record.isEmpty()) return emptyList()
        val range = findSniValueRange(record) ?: return listOf(record)
        val (s, e) = range
        if (e <= s) return listOf(record)

        val out = mutableListOf<ByteArray>()
        if (s > 0) out.add(record.copyOfRange(0, s))
        if (sniChunkBytes <= 0) {
            out.add(record.copyOfRange(s, e))
        } else {
            var i = s
            while (i < e) {
                val j = (i + sniChunkBytes).coerceAtMost(e)
                out.add(record.copyOfRange(i, j))
                i = j
            }
        }
        if (e < record.size) out.add(record.copyOfRange(e, record.size))
        return out
    }

    private fun readFirstTlsRecordOrChunk(input: InputStream): ByteArray? {
        val hdr = ByteArray(5)
        var read = 0
        while (read < 5) {
            val n = input.read(hdr, read, 5 - read)
            if (n <= 0) return if (read > 0) hdr.copyOf(read) else null
            read += n
        }
        if (hdr[0] != 22.toByte()) {
            return hdr
        }
        val recLen = ((hdr[3].toInt() and 0xFF) shl 8) or (hdr[4].toInt() and 0xFF)
        if (recLen <= 0 || recLen > 18432) return hdr
        val full = ByteArray(5 + recLen)
        System.arraycopy(hdr, 0, full, 0, 5)
        DataInputStream(input).readFully(full, 5, recLen)
        return full
    }

    // ==================== BUILT-IN DIAGNOSTICS & E2E VERIFICATION TOOLS ====================

    /**
     * Preflight Check (exact parity with `SNI-Spoofing-Go/proxy/matrix.go`):
     * Connects to `connectIP:port` using `fakeSNI` -> queries `/cdn-cgi/trace` to extract External IP & Colo,
     * and compares against direct IP to detect NAT mismatches.
     */
    suspend fun runPreflightCheck(connectTarget: String, fakeSni: String): SniPreflightResult = withContext(Dispatchers.IO) {
        val host = connectTarget.substringBeforeLast(":").trim().removeSurrounding("[", "]")
        val port = connectTarget.substringAfterLast(":", "443").toIntOrNull() ?: 443
        val ip = DnsCleanResolver.resolveCleanIpv4(host)
        if (ip.isBlank()) {
            return@withContext SniPreflightResult(false, message = "Could not resolve upstream target $host")
        }

        val traceRes = probeHttpsRaw(ip, port, fakeSni.trim().ifBlank { host }, "/cdn-cgi/trace", timeoutMs = 5500)
        if (!traceRes.success) {
            return@withContext SniPreflightResult(
                success = false,
                message = "Preflight failed: Fake-SNI ($fakeSni) handshake to $ip:$port failed (${traceRes.error})"
            )
        }

        val extIp = Regex("""ip=([^\r\n]+)""").find(traceRes.preview)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val colo = Regex("""colo=([A-Z]{3})""").find(traceRes.preview)?.groupValues?.getOrNull(1)?.trim().orEmpty()

        // Try fetching direct IP (Arvan/ipify) to compare NAT visibility
        val directBody = DnsCleanResolver.fetchUrlSmart("https://api.ipify.org", 0, 3500)?.trim().orEmpty()
        val matched = extIp.isNotBlank() && (directBody.isBlank() || extIp == directBody)

        SniPreflightResult(
            success = true,
            externalIp = extIp.ifBlank { "Reachable" },
            internalIp = directBody.ifBlank { "N/A" },
            colo = colo.ifBlank { "EDGE" },
            tlsVersion = traceRes.tlsVersion,
            ipsMatched = matched,
            message = if (matched) {
                "Preflight OK • Fake-SNI '$fakeSni' passed TLS (${traceRes.tlsVersion}) via $ip [$colo]"
            } else {
                "Preflight Warning: External IP ($extIp) != Direct IP ($directBody)"
            }
        )
    }

    /**
     * Live E2E HTTPS Test through the active local SNI-Spoofing TCP proxy (`127.0.0.1:<listenPort>`),
     * equivalent to `curl --resolve one.one.one.one:40443:127.0.0.1 https://one.one.one.one:40443/`.
     */
    suspend fun verifyLiveHttpsThroughProxy(
        listenHost: String,
        listenPort: Int,
        testDomain: String = "one.one.one.one",
        path: String = "/cdn-cgi/trace"
    ): SniLiveVerifyResult = withContext(Dispatchers.IO) {
        probeHttpsRaw(listenHost, listenPort, testDomain.trim(), path, timeoutMs = 7000)
    }

    private fun probeHttpsRaw(
        connectHost: String,
        connectPort: Int,
        sniAndHostHeader: String,
        path: String,
        timeoutMs: Int
    ): SniLiveVerifyResult {
        var raw: Socket? = null
        var ssl: SSLSocket? = null
        return try {
            val t0 = System.nanoTime()
            raw = Socket()
            raw.tcpNoDelay = true
            raw.soTimeout = timeoutMs
            raw.connect(InetSocketAddress(connectHost, connectPort), timeoutMs)

            val ctx = SSLContext.getInstance("TLS")
            ctx.init(null, null, null)
            ssl = ctx.socketFactory.createSocket(raw, sniAndHostHeader, connectPort, true) as SSLSocket
            ssl.sslParameters = ssl.sslParameters.apply {
                serverNames = listOf(SNIHostName(sniAndHostHeader))
                applicationProtocols = arrayOf("http/1.1")
            }
            ssl.soTimeout = timeoutMs
            ssl.startHandshake()

            val req = "GET $path HTTP/1.1\r\nHost: $sniAndHostHeader\r\nUser-Agent: KeepConnectPro/1.2\r\nConnection: close\r\n\r\n"
            ssl.outputStream.write(req.toByteArray(Charsets.ISO_8859_1))
            ssl.outputStream.flush()

            val buf = ByteArray(4096)
            val bos = ByteArrayOutputStream()
            val inp = ssl.inputStream
            while (bos.size() < 4096) {
                val r = inp.read(buf, 0, minOf(buf.size, 4096 - bos.size()))
                if (r <= 0) break
                bos.write(buf, 0, r)
            }
            val rtt = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)
            val text = String(bos.toByteArray(), Charsets.UTF_8)
            val firstLine = text.lineSequence().firstOrNull().orEmpty()
            val code = firstLine.split(" ").getOrNull(1)?.toIntOrNull() ?: 0
            val colo = Regex("""colo=([A-Z]{3})""").find(text)?.groupValues?.getOrNull(1).orEmpty()
            val bodyPreview = text.substringAfter("\r\n\r\n", text).take(260).trim()

            SniLiveVerifyResult(
                success = code in 200..499,
                targetDomain = sniAndHostHeader,
                httpStatus = code,
                tlsVersion = ssl.session.protocol.orEmpty(),
                alpn = runCatching { ssl.applicationProtocol.orEmpty() }.getOrDefault("http/1.1"),
                rttMs = rtt,
                colo = colo,
                preview = bodyPreview,
                error = if (code in 200..499) "" else "HTTP $code"
            )
        } catch (e: Throwable) {
            SniLiveVerifyResult(
                success = false,
                targetDomain = sniAndHostHeader,
                error = e.message ?: e.javaClass.simpleName
            )
        } finally {
            runCatching { ssl?.close() }
            runCatching { raw?.close() }
        }
    }

    /**
     * Runs either the full 24-case native `sni-spoofing.exe -test` Matrix (when Admin + WinDivert installed)
     * OR a real live Zero-Admin SNI-Chunk Matrix testing multiple SNI chunk sizes & delays through loopback!
     */
    suspend fun runMethodTestMatrix(
        cfg: SniSpoofingConfig = _config.value,
        testDomain: String = "one.one.one.one",
        onRow: (SniMatrixCaseResult) -> Unit
    ): List<SniMatrixCaseResult> = withContext(Dispatchers.IO) {
        val useNative = (cfg.injectorMode != SniInjectorMode.JVM_SNI_SPLIT) &&
            isNativeWinDivertBundleReady() &&
            WindowsSystemIntegration.isRunningAsAdmin()

        if (useNative) {
            return@withContext runNative24CaseMatrix(cfg, onRow)
        }

        // Real Live Zero-Admin SNI-Split Matrix (tests real TLS handshakes through ephemeral loopback proxy!)
        val chunkOptions = listOf(1, 2, 3, 5, 0)
        val delayOptions = listOf(5, 25)
        val results = mutableListOf<SniMatrixCaseResult>()
        val tempPort = 41443

        for (chunk in chunkOptions) {
            for (dMs in delayOptions) {
                val testCfg = cfg.copy(
                    listenHost = "127.0.0.1",
                    listenPort = tempPort,
                    injectorMode = SniInjectorMode.JVM_SNI_SPLIT,
                    sniChunkBytes = chunk,
                    fragmentDelayMs = dMs,
                    enableFragment = true
                )
                val (started, startErr) = startJvmSniSplitProxy(testCfg)
                val row = if (!started) {
                    SniMatrixCaseResult("sni-split", 0, true, chunk, false, -1L, startErr)
                } else {
                    val verify = probeHttpsRaw("127.0.0.1", tempPort, testDomain, "/cdn-cgi/trace", timeoutMs = 4500)
                    stop()
                    SniMatrixCaseResult(
                        utls = "sni-split (${dMs}ms)",
                        fakeRepeat = 0,
                        enableFragment = true,
                        sniChunk = chunk,
                        passed = verify.success,
                        latencyMs = verify.rttMs,
                        detail = if (verify.success) "HTTP ${verify.httpStatus} • ${verify.tlsVersion} • ${verify.colo}" else verify.error
                    )
                }
                results.add(row)
                onRow(row)
            }
        }
        results
    }

    private fun runNative24CaseMatrix(
        cfg: SniSpoofingConfig,
        onRow: (SniMatrixCaseResult) -> Unit
    ): List<SniMatrixCaseResult> {
        val results = mutableListOf<SniMatrixCaseResult>()
        try {
            val pb = ProcessBuilder(
                getNativeExe().absolutePath,
                "-test",
                "-connect", cfg.connectTarget.trim(),
                "-fake-sni", cfg.fakeSni.trim(),
                "-injector", if (cfg.injectorMode == SniInjectorMode.PASSIVE) "passive" else "active"
            )
            pb.directory(AppPaths.sniSpoofingDir)
            pb.redirectErrorStream(true)
            val proc = pb.start()
            // Send newline immediately so `waitForExitKey()` exits without hanging!
            runCatching {
                proc.outputStream.write("\n".toByteArray())
                proc.outputStream.flush()
            }
            val rowRegex = Regex("""^(\S+)\s+(\d+)\s+(on|off)\s+(PASS|FAIL)$""", RegexOption.IGNORE_CASE)
            proc.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.forEach { rawLine ->
                    val line = rawLine.trim()
                    appendEngineLog("[TEST] $line")
                    val m = rowRegex.matchEntire(line)
                    if (m != null) {
                        val row = SniMatrixCaseResult(
                            utls = m.groupValues[1],
                            fakeRepeat = m.groupValues[2].toIntOrNull() ?: 1,
                            enableFragment = m.groupValues[3].equals("on", true),
                            sniChunk = cfg.sniChunkBytes,
                            passed = m.groupValues[4].equals("PASS", true),
                            detail = "Native WinDivert E2E ${m.groupValues[4].uppercase()}"
                        )
                        results.add(row)
                        onRow(row)
                    }
                }
            }
            proc.waitFor(10, TimeUnit.SECONDS)
            runCatching { proc.destroyForcibly() }
        } catch (e: Throwable) {
            appendEngineLog("Native matrix error: ${e.message}")
        }
        return results
    }

    private fun loadSavedConfig(): SniSpoofingConfig {
        val modeStr = DesktopPrefs.getString("sni_injector_mode", SniInjectorMode.ACTIVE.name)
        val mode = SniInjectorMode.entries.firstOrNull { it.name == modeStr } ?: SniInjectorMode.ACTIVE
        val rawConnect = DesktopPrefs.getString("sni_connect_target", "104.19.229.21:443").trim()
        val rawFake = DesktopPrefs.getString("sni_fake_sni", "hcaptcha.com").trim()
        val cleanConnect = if (!DesktopPrefs.getBoolean("sni_prefs_sanitized_v114", false)) {
            val isIpPort = Regex("^\\d{1,3}(\\.\\d{1,3}){3}:\\d{1,5}$").matches(rawConnect)
            val safe = if (isIpPort) rawConnect else "104.19.229.21:443"
            DesktopPrefs.putString("sni_connect_target", safe)
            safe
        } else rawConnect.ifBlank { "104.19.229.21:443" }
        val cleanFake = if (!DesktopPrefs.getBoolean("sni_prefs_sanitized_v114", false)) {
            val safe = if (rawFake in FAKE_SNI_PRESETS) rawFake else "hcaptcha.com"
            DesktopPrefs.putString("sni_fake_sni", safe)
            DesktopPrefs.putBoolean("sni_prefs_sanitized_v114", true)
            safe
        } else rawFake.ifBlank { "hcaptcha.com" }
        return SniSpoofingConfig(
            listenHost = DesktopPrefs.getString("sni_listen_host", "127.0.0.1"),
            listenPort = DesktopPrefs.getInt("sni_listen_port", 40443).coerceIn(1024, 65535),
            connectTarget = cleanConnect,
            fakeSni = cleanFake,
            utlsPreset = DesktopPrefs.getString("sni_utls_preset", "firefox"),
            injectorMode = mode,
            fakeRepeat = DesktopPrefs.getInt("sni_fake_repeat", 1).coerceIn(1, 10),
            fakeDelayMs = DesktopPrefs.getInt("sni_fake_delay_ms", 2).coerceIn(0, 500),
            ackTimeoutSec = DesktopPrefs.getInt("sni_ack_timeout_sec", 2).coerceIn(1, 30),
            enableFragment = DesktopPrefs.getBoolean("sni_enable_fragment", false),
            fragmentDelayMs = DesktopPrefs.getInt("sni_fragment_delay_ms", 50).coerceIn(0, 1000),
            sniChunkBytes = DesktopPrefs.getInt("sni_chunk_bytes", 3).coerceIn(0, 32)
        )
    }

    private fun saveConfig(c: SniSpoofingConfig) {
        DesktopPrefs.putString("sni_listen_host", c.listenHost)
        DesktopPrefs.putInt("sni_listen_port", c.listenPort)
        DesktopPrefs.putString("sni_connect_target", c.connectTarget)
        DesktopPrefs.putString("sni_fake_sni", c.fakeSni)
        DesktopPrefs.putString("sni_utls_preset", c.utlsPreset)
        DesktopPrefs.putString("sni_injector_mode", c.injectorMode.name)
        DesktopPrefs.putInt("sni_fake_repeat", c.fakeRepeat)
        DesktopPrefs.putInt("sni_fake_delay_ms", c.fakeDelayMs)
        DesktopPrefs.putInt("sni_ack_timeout_sec", c.ackTimeoutSec)
        DesktopPrefs.putBoolean("sni_enable_fragment", c.enableFragment)
        DesktopPrefs.putInt("sni_fragment_delay_ms", c.fragmentDelayMs)
        DesktopPrefs.putInt("sni_chunk_bytes", c.sniChunkBytes)
    }
}
