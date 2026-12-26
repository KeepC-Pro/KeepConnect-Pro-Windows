package com.keepconnect.pro.scanner

import com.keepconnect.pro.engine.AetherEngine
import com.keepconnect.pro.engine.DnsTunnelEngine
import com.keepconnect.pro.engine.FirefoxVpnEngine
import com.keepconnect.pro.engine.SubscriptionAndVipManager
import com.keepconnect.pro.engine.TunnelOrchestrator
import com.keepconnect.pro.engine.WindowsNativeCoreManager
import com.keepconnect.pro.model.AppSettingsState
import com.keepconnect.pro.model.ConnectionMode
import com.keepconnect.pro.model.ServerNode
import com.keepconnect.pro.parser.ConfigParser
import com.keepconnect.pro.parser.SingBoxConfigGenerator
import com.keepconnect.pro.parser.XrayConfigGenerator
import com.keepconnect.pro.platform.AppLogger
import com.keepconnect.pro.platform.AppPaths
import com.keepconnect.pro.storage.AppRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import kotlin.math.abs

enum class SpeedTestPhase { IDLE, PING, DOWNLOAD, UPLOAD, DONE, ERROR }

data class SpeedTestHistoryEntry(
    val id: String = java.util.UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val viaTunnel: Boolean,
    val serverLabel: String,
    val countryCode: String,
    val pingMs: Long,
    val jitterMs: Long,
    val downloadMbps: Double,
    val uploadMbps: Double,
    val grade: String
)

data class SpeedTestLiveState(
    val phase: SpeedTestPhase = SpeedTestPhase.IDLE,
    val currentMbps: Double = 0.0,
    val downloadMbps: Double = 0.0,
    val uploadMbps: Double = 0.0,
    val pingMs: Long = -1L,
    val jitterMs: Long = -1L,
    val progress: Float = 0f,
    val viaTunnel: Boolean = true,
    val grade: String = "-",
    val message: String = "",
    val speedSamples: List<Double> = emptyList()
)

object PingAndSpeedTester {
    private val cancelSpeed = AtomicBoolean(false)
    private val cancelPing = AtomicBoolean(false)
    private val rng = SecureRandom()
    private val ephemeralPortSeq = AtomicInteger(22100)
    private val dnsCache = ConcurrentHashMap<String, Pair<String, Long>>()
    private val warmPingClients = ConcurrentHashMap<String, OkHttpClient>()

    fun clearWarmPingPool() {
        warmPingClients.values.forEach { c ->
            runCatching { c.connectionPool.evictAll() }
        }
        warmPingClients.clear()
    }

    private val _speedState = MutableStateFlow(SpeedTestLiveState())
    val speedState: StateFlow<SpeedTestLiveState> = _speedState.asStateFlow()

    private val _speedHistory = MutableStateFlow<List<SpeedTestHistoryEntry>>(emptyList())
    val speedHistory: StateFlow<List<SpeedTestHistoryEntry>> = _speedHistory.asStateFlow()

    fun clearSpeedHistory() {
        _speedHistory.value = emptyList()
    }

    fun cancelSpeedTest() {
        cancelSpeed.set(true)
    }

    fun cancelBatchPing() {
        cancelPing.set(true)
    }

    private fun resolveHostCached(host: String): String {
        val clean = host.trim().removeSurrounding("[", "]")
        if (clean.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")) || clean.contains(":")) return clean
        val now = System.currentTimeMillis()
        dnsCache[clean]?.let { (ip, ts) -> if (now - ts < 180_000L && ip.isNotBlank()) return ip }
        val resolved = DnsCleanResolver.resolveCleanIpv4(clean)
        if (resolved.isNotBlank()) dnsCache[clean] = resolved to now
        return resolved
    }

    /**
     * Ultra-Fast, Authentic 1-RTT Ping:
     * - Resolves DNS outside the timer (cached) so DNS overhead never inflates ping
     * - TCP protocols (VLESS/VMess/Trojan/SS/SSH/Opera/Serverless): pure 1-RTT TCP SYN->SYN-ACK connect RTT
     * - UDP/QUIC protocols (Hysteria2/TUIC/WireGuard/AmneziaWG/Aether): authentic 1-RTT RFC 9000 QUIC/UDP probe
     * - Connected active server: warm 1-RTT Keep-Alive HTTP 204 latency inside the live tunnel
     */
    suspend fun pingSingleServer(node: ServerNode, timeoutMs: Int = 1800): Int = withContext(Dispatchers.IO) {
        // If this exact server is currently connected, always measure LIVE warm RTT through the active tunnel!
        val live = TunnelOrchestrator.liveState.value
        if (TunnelOrchestrator.isConnected && live.activeServer?.id == node.id) {
            val liveMs = TunnelOrchestrator.retestActiveConnectionLatency(timeoutMs.coerceAtLeast(4500)).toInt()
            if (liveMs > 0) return@withContext liveMs
        }
        val rawDecrypted = SubscriptionAndVipManager.decryptVipPayload(node.rawConfig)
        val parsed = ConfigParser.parse(rawDecrypted)
        val proto = (parsed?.protocol ?: node.protocol).lowercase().trim()
        val host = (parsed?.server?.takeIf { it.isNotBlank() && !it.equals("auto", true) }
            ?: node.address.takeIf { it.isNotBlank() && !it.equals("auto", true) })
        val port = (parsed?.port?.takeIf { it in 1..65535 } ?: node.port).coerceIn(1, 65535)

        if (DnsTunnelEngine.isDnsTunnelProtocol(proto) && parsed != null) {
            val ms = DnsTunnelEngine.measureDnsTunnelPing(parsed, timeoutMs).toInt()
            return@withContext if (ms > 0) ms else -2
        }

        if (proto in setOf("firefoxvpn", "fxvpn", "ffvpn")) {
            val cfg = parsed ?: com.keepconnect.pro.parser.ParsedConfig(protocol = "firefoxvpn", server = host ?: "p.m1.fastly-masque.net", port = port)
            val edgeIp = resolveHostCached(cfg.server.ifBlank { "p.m1.fastly-masque.net" })
            val fastTcp = tcpProbe(edgeIp, port, timeoutMs)
            if (fastTcp > 0) return@withContext fastTcp
            val ms = FirefoxVpnEngine.measureEdgePing(cfg, timeoutMs).toInt()
            return@withContext if (ms > 0) ms else -2
        }

        if (proto == "operavpn") {
            return@withContext tcpProbe("77.111.247.143", 443, timeoutMs)
        }

        if (proto in setOf("serverless", "domainfronting")) {
            val ip = resolveHostCached(host ?: "162.159.135.42")
            return@withContext tcpProbe(ip, port, timeoutMs)
        }

        if (parsed != null && AetherEngine.shouldUseAether(parsed)) {
            if (AetherEngine.isRunning) {
                val activePort = AetherEngine.runtimeState.value.activeSocksPort
                val activeMs = measureWarmHttp204ViaProxy(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", activePort)), timeoutMs)
                if (activeMs > 0) return@withContext activeMs
            }
            val edgeHost = host ?: "162.159.198.1"
            val edgePort = if (host == null) 443 else port
            val ip = resolveHostCached(edgeHost)
            val ms = if (parsed.mode in setOf("wg", "wiw")) {
                quicOrUdpProbe(ip, if (host == null) 2408 else edgePort, timeoutMs)
            } else {
                tcpProbe(ip, edgePort, timeoutMs)
            }
            return@withContext if (ms > 0) ms else tcpProbe(ip, 443, timeoutMs)
        }

        if (host.isNullOrBlank()) return@withContext -2
        val targetIp = resolveHostCached(host)
        if (targetIp.isBlank()) return@withContext -2

        if (proto in setOf("hysteria2", "hy2", "tuic", "tuicv5", "wireguard", "wg", "amneziawg", "awg")) {
            val qMs = quicOrUdpProbe(targetIp, port, timeoutMs)
            return@withContext if (qMs > 0) qMs else tcpProbe(targetIp, port, timeoutMs)
        }

        // Pure 1-RTT TCP SYN->SYN-ACK latency on pre-resolved IP (fast, smooth & authentic network RTT!)
        return@withContext tcpProbe(targetIp, port, timeoutMs)
    }

    /**
     * Measures true WARM 1-RTT HTTP 204 latency through a proxy:
     * - Reuses a persistent ConnectionPool per proxy (evicted cleanly on disconnect/server switch)
     * - CRITICAL: Closes the warm-up response (`r1`) BEFORE issuing the timed probe (`r2`), so OkHttp
     *   genuinely reuses the SAME already-established tunnel socket instead of opening a cold 5-RTT handshake!
     * - Uses plain `http://` over SOCKS5/Direct (persistent TCP tunnel) and `https://` CONNECT over HTTP proxy
     *   so Xray `http-in` keeps a single end-to-end tunnel stream open.
     */
    fun measureWarmHttp204ViaProxy(proxy: Proxy, timeoutMs: Int = 5000, usePersistentPool: Boolean = true): Int {
        val poolKey = "${proxy.type()}|${proxy.address()}|$timeoutMs"
        val client = if (usePersistentPool) {
            warmPingClients.computeIfAbsent(poolKey) {
                OkHttpClient.Builder()
                    .proxy(proxy)
                    .connectionPool(ConnectionPool(4, 90, TimeUnit.SECONDS))
                    .connectTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
                    .readTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
                    .retryOnConnectionFailure(true)
                    .build()
            }
        } else {
            OkHttpClient.Builder()
                .proxy(proxy)
                .connectionPool(ConnectionPool(2, 15, TimeUnit.SECONDS))
                .connectTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
                .readTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
                .build()
        }

        // Over HTTP proxy, HTTPS uses HTTP CONNECT (persistent end-to-end stream); over SOCKS5/direct, HTTP avoids extra TLS RTT!
        val urls = if (proxy.type() == Proxy.Type.HTTP) {
            listOf(
                "https://www.gstatic.com/generate_204",
                "https://cp.cloudflare.com/generate_204"
            )
        } else {
            listOf(
                "http://www.gstatic.com/generate_204",
                "http://cp.cloudflare.com/generate_204",
                "https://www.gstatic.com/generate_204"
            )
        }

        for (url in urls) {
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("Connection", "keep-alive")
                    .header("User-Agent", "KeepConnectPro/1.2.0")
                    .build()

                // Step 1: If no warm keep-alive socket exists yet, send warm-up & CLOSE IT COMPLETELY first!
                if (client.connectionPool.idleConnectionCount() == 0) {
                    val warmOk = client.newCall(req).execute().use { r1 ->
                        r1.body?.bytes()
                        r1.code in 200..399
                    }
                    if (!warmOk) continue
                }

                // Step 2: Now the socket is back in ConnectionPool — measure TRUE 1-RTT on the reused socket!
                val t0 = System.nanoTime()
                val ok = client.newCall(req).execute().use { r2 ->
                    r2.body?.bytes()
                    r2.code in 200..399
                }
                val rttMs = ((System.nanoTime() - t0) / 1_000_000L).toInt().coerceAtLeast(1)
                if (ok) return rttMs
            } catch (_: Throwable) {
                // Evict stale socket if peer closed idle connection and retry next URL
                runCatching { client.connectionPool.evictAll() }
            }
        }
        return -2
    }

    /**
     * GENUINE END-TO-END REAL CONNECTION TEST (Real Delay HTTP 204):
     * Spawns an isolated ephemeral core (Xray / Sing-box / Aether) on a unique loopback port,
     * sends an actual encrypted `GET /generate_204` through the VPN tunnel (`www.gstatic.com` / `cp.cloudflare.com`),
     * measures warm 1-RTT HTTP 204 latency, and cleanly tears down the ephemeral core!
     */
    suspend fun testRealConnectionDelay(node: ServerNode, timeoutMs: Int = 7500): Int = withContext(Dispatchers.IO) {
        val rawDecrypted = SubscriptionAndVipManager.decryptVipPayload(node.rawConfig)
        val parsed = ConfigParser.parse(rawDecrypted) ?: return@withContext -2
        val proto = parsed.protocol.lowercase().trim()

        // 1. If this exact server is currently connected, measure LIVE through active tunnel!
        val live = TunnelOrchestrator.liveState.value
        if (TunnelOrchestrator.isConnected && live.activeServer?.id == node.id) {
            val ms = TunnelOrchestrator.retestActiveConnectionLatency(timeoutMs.coerceIn(3500, 7000)).toInt()
            if (ms > 0) return@withContext ms
        }

        // 2. Aether / MASQUE / WARP / Psiphon / Tor -> real isolated aether.exe HTTP 204 test
        if (AetherEngine.shouldUseAether(parsed) && AetherEngine.isBinaryInstalled()) {
            val (ms, _) = AetherEngine.measureRealTunnelPing(parsed, budgetMs = timeoutMs.toLong().coerceAtLeast(12_000L))
            return@withContext if (ms > 0L) ms.toInt() else -2
        }

        // 3. Firefox VPN -> real Fastly TLS + ALPN h2 handshake
        if (DnsTunnelEngine.isDnsTunnelProtocol(proto) && parsed != null) {
            val ms = DnsTunnelEngine.measureDnsTunnelPing(parsed, timeoutMs).toInt()
            return@withContext if (ms > 0) ms else -2
        }

        if (proto in setOf("firefoxvpn", "fxvpn", "ffvpn")) {
            val ms = FirefoxVpnEngine.measureEdgePing(parsed, 3000).toInt()
            return@withContext if (ms > 0) ms else -2
        }

        // 3b. DNS Tunnel -> real UDP/DoH/DoT tunnel probe or active SOCKS5 HTTP 204
        if (DnsTunnelEngine.isDnsTunnelProtocol(proto)) {
            val ms = DnsTunnelEngine.measureDnsTunnelPing(parsed, 3200).toInt()
            return@withContext if (ms > 0) ms else -2
        }

        // 4. Built-in Opera / Serverless / SSH -> protocol-specific verified probe
        if (proto in setOf("operavpn", "serverless", "domainfronting", "ssh", "openvpn", "ovpn")) {
            return@withContext pingSingleServer(node, 2600)
        }

        // 5. Real isolated Xray-core or Sing-box core HTTP 204 connection verification!
        val preferSingBox = SingBoxConfigGenerator.isRawSingBoxJson(rawDecrypted) || SingBoxConfigGenerator.shouldPreferSingBox(parsed)
        val sbExe = WindowsNativeCoreManager.getSingBoxExe()
        val xrayExe = WindowsNativeCoreManager.getXrayExe()
        val testPort = nextEphemeralTestPort()
        val testSettings = AppSettingsState(
            connectionMode = ConnectionMode.PROXY_ONLY,
            localSocksPort = testPort,
            localHttpPort = testPort + 500,
            bypassIran = false,
            enableSniffing = false
        )

        var proc: Process? = null
        val tmpCfg = File(AppPaths.configsDir, "realtest_${testPort}_${System.nanoTime()}.json")
        return@withContext try {
            val useSb = (preferSingBox && sbExe.isFile) || (!xrayExe.isFile && sbExe.isFile)
            val exe = if (useSb) sbExe else xrayExe
            if (!exe.isFile) {
                // If neither native core is installed yet, fall back to protocol TLS/QUIC probe
                return@withContext pingSingleServer(node, 2400)
            }
            val cfgJson = if (useSb) {
                SingBoxConfigGenerator.generate(rawDecrypted, testSettings, enableTun = false)
            } else {
                XrayConfigGenerator.generate(rawDecrypted, testSettings)
            }
            tmpCfg.writeText(cfgJson, Charsets.UTF_8)

            val pb = ProcessBuilder(exe.absolutePath, "run", "-c", tmpCfg.absolutePath)
                .directory(exe.parentFile)
                .redirectErrorStream(true)
            pb.environment()["XRAY_LOCATION_ASSET"] = AppPaths.assetsDir.absolutePath
            proc = pb.start()

            // Drain stdout asynchronously so OS pipe buffer never blocks the process
            Thread { runCatching { proc.inputStream.use { it.readBytes() } } }.apply { isDaemon = true; start() }

            // Wait up to 2.2s for local SOCKS5 listener
            val readyDeadline = System.currentTimeMillis() + 2200L
            var listening = false
            while (proc.isAlive && System.currentTimeMillis() < readyDeadline) {
                val ok = runCatching { Socket().use { it.connect(InetSocketAddress("127.0.0.1", testPort), 120); true } }.getOrDefault(false)
                if (ok) { listening = true; break }
                Thread.sleep(60)
            }
            if (!listening || !proc.isAlive) return@withContext -2

            val warmRtt = measureWarmHttp204ViaProxy(
                Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", testPort)),
                (timeoutMs - 2200).coerceIn(2400, 5500),
                usePersistentPool = false
            )
            if (warmRtt > 0) warmRtt else AetherEngine.measureRealSocks5Http204(testPort, (timeoutMs - 2200).coerceIn(2200, 5000)).toInt().let { if (it > 0) it else -2 }
        } catch (_: Throwable) {
            -2
        } finally {
            proc?.let { p ->
                runCatching { p.toHandle().descendants().forEach { it.destroyForcibly() } }
                runCatching { p.destroyForcibly() }
            }
            runCatching { tmpCfg.delete() }
        }
    }

    /** High-speed 32-way parallel batch fast ping with live progress. */
    suspend fun pingAllServersBatch(
        nodes: List<ServerNode>,
        concurrency: Int = 32,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ) = coroutineScope {
        cancelPing.set(false)
        val sem = Semaphore(concurrency.coerceIn(4, 48))
        val doneCount = AtomicInteger(0)
        nodes.map { node ->
            async(Dispatchers.IO) {
                if (cancelPing.get()) return@async
                sem.withPermit {
                    if (cancelPing.get()) return@withPermit
                    val ms = pingSingleServer(node)
                    AppRepository.updateServerPing(node.id, ms)
                    onProgress(doneCount.incrementAndGet(), nodes.size)
                }
            }
        }.awaitAll()
    }

    /** Parallel Real-Connection (HTTP 204 through real Xray/Sing-box/Aether tunnels) batch verifier! */
    suspend fun testRealConnectionBatch(
        nodes: List<ServerNode>,
        concurrency: Int = 6,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ) = coroutineScope {
        cancelPing.set(false)
        val sem = Semaphore(concurrency.coerceIn(2, 10))
        val doneCount = AtomicInteger(0)
        nodes.map { node ->
            async(Dispatchers.IO) {
                if (cancelPing.get()) return@async
                sem.withPermit {
                    if (cancelPing.get()) return@withPermit
                    val ms = testRealConnectionDelay(node)
                    AppRepository.updateServerPing(node.id, ms)
                    onProgress(doneCount.incrementAndGet(), nodes.size)
                }
            }
        }.awaitAll()
    }

    private fun nextEphemeralTestPort(): Int {
        val p = ephemeralPortSeq.getAndIncrement()
        if (p > 29000) ephemeralPortSeq.set(22100)
        return p
    }

    /**
     * Sends an RFC 9000 Section 6 QUIC Version Negotiation Trigger (1200B padded Long Header with GREASE version 0x1A2A3A4A).
     * Every compliant QUIC / Hysteria2 / TUIC v5 / Cloudflare HTTP/3 server immediately replies with a Version Negotiation packet,
     * giving an authentic 1-RTT UDP latency measurement without needing session keys!
     */
    fun quicOrUdpProbe(ip: String, port: Int, timeoutMs: Int = 1800): Int {
        var ds: DatagramSocket? = null
        return try {
            ds = DatagramSocket().apply { soTimeout = timeoutMs }
            val pkt = ByteArray(1200) // Zero-padded RFC 9000 PADDING frames
            pkt[0] = 0xC0.toByte() // Long Header + Fixed Bit
            // Universal RFC 9000 GREASE version 0x0A0A0A0A -> guaranteed Version Negotiation reply (1-RTT UDP ping!)
            pkt[1] = 0x0A; pkt[2] = 0x0A; pkt[3] = 0x0A; pkt[4] = 0x0A
            pkt[5] = 0x08 // DCID len = 8
            val cid = ByteArray(16).also { rng.nextBytes(it) }
            System.arraycopy(cid, 0, pkt, 6, 8)
            pkt[14] = 0x08 // SCID len = 8
            System.arraycopy(cid, 8, pkt, 15, 8)
            val t0 = System.nanoTime()
            ds.send(DatagramPacket(pkt, pkt.size, InetAddress.getByName(ip), port))
            val recv = ByteArray(1500)
            val rp = DatagramPacket(recv, recv.size)
            ds.receive(rp)
            if (rp.length >= 7) ((System.nanoTime() - t0) / 1_000_000L).toInt().coerceAtLeast(1) else -2
        } catch (_: Throwable) {
            -2
        } finally {
            runCatching { ds?.close() }
        }
    }

    fun tcpProbe(host: String, port: Int, timeoutMs: Int = 1800): Int {
        var s: Socket? = null
        return try {
            // Resolve address OUTSIDE timer so DNS lookup never inflates pure network RTT
            val addr = InetSocketAddress(InetAddress.getByName(host), port)
            s = Socket()
            s.tcpNoDelay = true
            val t0 = System.nanoTime()
            s.connect(addr, timeoutMs)
            ((System.nanoTime() - t0) / 1_000_000L).toInt().coerceAtLeast(1)
        } catch (_: Throwable) {
            -2
        } finally {
            runCatching { s?.close() }
        }
    }

    fun tlsProbe(ip: String, port: Int, sni: String, timeoutMs: Int = 2400): Int {
        var raw: Socket? = null
        var ssl: SSLSocket? = null
        return try {
            val t0 = System.nanoTime()
            raw = Socket().apply { tcpNoDelay = true; soTimeout = timeoutMs }
            raw.connect(InetSocketAddress(ip, port), timeoutMs)
            val factory = SSLContext.getDefault().socketFactory
            ssl = factory.createSocket(raw, sni, port, true) as SSLSocket
            if (sni.isNotBlank() && !sni.matches(Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+$"))) {
                ssl.sslParameters = ssl.sslParameters.apply { serverNames = listOf(SNIHostName(sni)) }
            }
            ssl.soTimeout = timeoutMs
            ssl.startHandshake()
            ((System.nanoTime() - t0) / 1_000_000L).toInt().coerceAtLeast(1)
        } catch (_: Throwable) {
            -2
        } finally {
            runCatching { ssl?.close() }
            runCatching { raw?.close() }
        }
    }

    /**
     * Multi-Stream High-Speed Benchmark (4 Parallel Download Streams + 2 Parallel Upload Streams)
     * saturates gigabit / fiber VPN tunnels accurately without single-stream TCP window bottlenecks!
     */
    suspend fun runSpeedTest(
        viaTunnel: Boolean,
        activeSocksPort: Int
    ) = withContext(Dispatchers.IO) {
        cancelSpeed.set(false)
        val useProxy = viaTunnel && activeSocksPort in 1024..65535
        val client = OkHttpClient.Builder()
            .apply { if (useProxy) proxy(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", activeSocksPort))) }
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()

        _speedState.value = SpeedTestLiveState(
            phase = SpeedTestPhase.PING,
            viaTunnel = useProxy,
            progress = 0.08f,
            message = "Measuring Real Latency & Jitter..."
        )

        // 1. Ping & Jitter (5 probes)
        val pingSamples = mutableListOf<Long>()
        for (i in 0 until 5) {
            if (cancelSpeed.get()) {
                _speedState.value = SpeedTestLiveState(phase = SpeedTestPhase.IDLE, message = "Cancelled")
                return@withContext
            }
            val t0 = System.nanoTime()
            runCatching {
                val req = Request.Builder().url("https://speed.cloudflare.com/__down?bytes=0").build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) pingSamples.add(((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L))
                }
            }
        }
        if (pingSamples.isEmpty()) {
            _speedState.value = SpeedTestLiveState(phase = SpeedTestPhase.ERROR, viaTunnel = useProxy, message = "Could not reach SpeedTest endpoint")
            return@withContext
        }
        val avgPing = pingSamples.average().toLong()
        val jitter = if (pingSamples.size >= 2) pingSamples.zipWithNext { a, b -> abs(a - b) }.average().toLong() else 0L

        // 2. 4-Stream Parallel Download (saturates high-speed tunnels!)
        _speedState.value = _speedState.value.copy(
            phase = SpeedTestPhase.DOWNLOAD,
            pingMs = avgPing,
            jitterMs = jitter,
            progress = 0.25f,
            message = "Testing Multi-Stream Download (4x)..."
        )
        val totalDlBytes = AtomicLong(0L)
        val dlStartNs = System.nanoTime()
        val lastEmitNs = AtomicLong(dlStartNs)
        var dlMbps = 0.0
        try {
            coroutineScope {
                (0 until 4).map {
                    async(Dispatchers.IO) {
                        runCatching {
                            val req = Request.Builder().url("https://speed.cloudflare.com/__down?bytes=10485760").build()
                            client.newCall(req).execute().use { resp ->
                                val stream = resp.body?.byteStream() ?: return@use
                                val buf = ByteArray(64 * 1024)
                                while (!cancelSpeed.get()) {
                                    val n = stream.read(buf)
                                    if (n <= 0) break
                                    val total = totalDlBytes.addAndGet(n.toLong())
                                    val now = System.nanoTime()
                                    val elapsed = (now - dlStartNs) / 1_000_000_000.0
                                    if (elapsed >= 6.0) break
                                    val prev = lastEmitNs.get()
                                    if (now - prev > 160_000_000L && elapsed > 0.15 && lastEmitNs.compareAndSet(prev, now)) {
                                        val curMbps = (total * 8.0) / (elapsed * 1_000_000.0)
                                        val p = (0.25f + (elapsed.toFloat() / 6.0f) * 0.40f).coerceIn(0.25f, 0.65f)
                                        val samples = (_speedState.value.speedSamples + curMbps).takeLast(36)
                                        _speedState.value = _speedState.value.copy(
                                            currentMbps = curMbps,
                                            downloadMbps = curMbps,
                                            progress = p,
                                            speedSamples = samples
                                        )
                                    }
                                }
                            }
                        }
                    }
                }.awaitAll()
            }
            val totalSec = ((System.nanoTime() - dlStartNs) / 1_000_000_000.0).coerceAtLeast(0.1)
            dlMbps = (totalDlBytes.get() * 8.0) / (totalSec * 1_000_000.0)
        } catch (e: Throwable) {
            AppLogger.warn("SpeedTest", "Download phase warning: ${e.message}")
        }

        if (cancelSpeed.get()) {
            _speedState.value = SpeedTestLiveState(phase = SpeedTestPhase.IDLE, message = "Cancelled")
            return@withContext
        }

        // 3. 2-Stream Parallel Upload
        _speedState.value = _speedState.value.copy(
            phase = SpeedTestPhase.UPLOAD,
            downloadMbps = dlMbps,
            currentMbps = 0.0,
            progress = 0.70f,
            message = "Testing Multi-Stream Upload (2x)..."
        )
        val ulStartNs = System.nanoTime()
        val totalUlBytes = AtomicLong(0L)
        var ulMbps = 0.0
        try {
            val chunk = ByteArray(2 * 1024 * 1024) { 0x5A }
            coroutineScope {
                (0 until 2).map {
                    async(Dispatchers.IO) {
                        runCatching {
                            val body = chunk.toRequestBody("application/octet-stream".toMediaType())
                            val req = Request.Builder().url("https://speed.cloudflare.com/__up").post(body).build()
                            client.newCall(req).execute().use { resp ->
                                if (resp.isSuccessful) totalUlBytes.addAndGet(chunk.size.toLong())
                            }
                        }
                    }
                }.awaitAll()
            }
            val ulSec = ((System.nanoTime() - ulStartNs) / 1_000_000_000.0).coerceAtLeast(0.05)
            ulMbps = (totalUlBytes.get() * 8.0) / (ulSec * 1_000_000.0)
        } catch (e: Throwable) {
            AppLogger.warn("SpeedTest", "Upload phase warning: ${e.message}")
        }

        val grade = when {
            dlMbps >= 60.0 && avgPing < 120 -> "S+"
            dlMbps >= 30.0 && avgPing < 200 -> "A"
            dlMbps >= 12.0 && avgPing < 350 -> "B"
            dlMbps >= 3.0 -> "C"
            else -> "D"
        }

        val finalSamples = (_speedState.value.speedSamples + dlMbps + ulMbps).takeLast(40)
        _speedState.value = SpeedTestLiveState(
            phase = SpeedTestPhase.DONE,
            currentMbps = dlMbps,
            downloadMbps = dlMbps,
            uploadMbps = ulMbps,
            pingMs = avgPing,
            jitterMs = jitter,
            progress = 1f,
            viaTunnel = useProxy,
            grade = grade,
            message = "Completed • Grade $grade",
            speedSamples = finalSamples
        )
        val live = TunnelOrchestrator.liveState.value
        val direct = TunnelOrchestrator.directIsp.value
        val label = if (useProxy) {
            live.activeServer?.name ?: live.exitLocation.ifBlank { "VPN Tunnel" }
        } else {
            direct.directIsp.ifBlank { "Direct ISP" }
        }
        val cc = if (useProxy) {
            live.exitCountryCode.ifBlank { live.activeServer?.countryCode.orEmpty() }
        } else {
            direct.directCountryCode
        }
        _speedHistory.value = (listOf(
            SpeedTestHistoryEntry(
                viaTunnel = useProxy,
                serverLabel = label,
                countryCode = cc,
                pingMs = avgPing,
                jitterMs = jitter,
                downloadMbps = dlMbps,
                uploadMbps = ulMbps,
                grade = grade
            )
        ) + _speedHistory.value).take(20)
        AppLogger.success("SpeedTest", "Done (${if (useProxy) "Tunnel" else "Direct"}): Ping ${avgPing}ms | Down ${"%.1f".format(dlMbps)} Mbps | Up ${"%.1f".format(ulMbps)} Mbps")
    }
}
