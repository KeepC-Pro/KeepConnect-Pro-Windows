package com.keepconnect.pro.engine

import com.keepconnect.pro.model.AppSettingsState
import com.keepconnect.pro.model.ConnectionMode
import com.keepconnect.pro.model.ConnectionStatus
import com.keepconnect.pro.model.CoreEngineChoice
import com.keepconnect.pro.model.ServerNode
import com.keepconnect.pro.model.TunnelLiveState
import com.keepconnect.pro.parser.ConfigParser
import com.keepconnect.pro.parser.ParsedConfig
import com.keepconnect.pro.parser.SingBoxConfigGenerator
import com.keepconnect.pro.parser.XrayConfigGenerator
import com.keepconnect.pro.platform.AppLogger
import com.keepconnect.pro.platform.AppPaths
import com.keepconnect.pro.platform.WindowsSystemIntegration
import com.keepconnect.pro.storage.AppRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

object TunnelOrchestrator {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connectSeq = AtomicLong(0L)

    private val _liveState = MutableStateFlow(TunnelLiveState())
    val liveState: StateFlow<TunnelLiveState> = _liveState.asStateFlow()

    @Volatile
    private var nativeProcess: Process? = null

    @Volatile
    private var nativeHttpBridge: LocalHttpToSocksBridge? = null

    @Volatile
    private var monitorJob: Job? = null

    @Volatile
    private var connectJob: Job? = null

    val isConnected: Boolean
        get() = _liveState.value.status == ConnectionStatus.CONNECTED

    fun toggleConnection() {
        val st = _liveState.value.status
        if (st == ConnectionStatus.CONNECTED || st == ConnectionStatus.CONNECTING) {
            disconnect()
        } else {
            val server = AppRepository.getSelectedServer()
            if (server != null) {
                connect(server)
            } else {
                AppLogger.warn("Tunnel", "No server selected. Import or select a server first.")
                _liveState.value = _liveState.value.copy(
                    status = ConnectionStatus.ERROR,
                    statusMessage = "No server profile selected"
                )
            }
        }
    }

    fun connect(server: ServerNode) {
        val mySeq = connectSeq.incrementAndGet()
        connectJob?.cancel()
        AppRepository.selectServer(server.id)

        val settings = AppRepository.settings.value
        if (settings.connectionMode == ConnectionMode.TUN_VPN && !WindowsSystemIntegration.isRunningAsAdmin()) {
            AppLogger.warn("TUN", "Windows TUN VPN mode requires Administrator rights. Falling back to System Proxy or elevate via UAC.")
            _liveState.value = _liveState.value.copy(
                status = ConnectionStatus.ERROR,
                statusMessage = "TUN Mode requires Administrator (Run as Admin or use System Proxy)"
            )
            return
        }

        _liveState.value = TunnelLiveState(
            status = ConnectionStatus.CONNECTING,
            activeServer = server,
            activeMode = settings.connectionMode,
            localSocksPort = settings.localSocksPort,
            localHttpPort = settings.localHttpPort,
            statusMessage = "Starting ${server.name}..."
        )

        connectJob = scope.launch {
            stopAllEnginesInternal(disableWinProxy = false, flushDns = false)
            TrafficMeter.reset()
            AppPaths.ensureBundledAssetsExtracted()

            val rawDecrypted = SubscriptionAndVipManager.decryptVipPayload(server.rawConfig)
            val parsed = ConfigParser.parse(rawDecrypted)
            if (parsed == null) {
                AppLogger.error("Tunnel", "Invalid server configuration: ${server.name}")
                _liveState.value = _liveState.value.copy(
                    status = ConnectionStatus.ERROR,
                    statusMessage = "Invalid configuration format"
                )
                return@launch
            }

            val engineResult = startAppropriateEngine(rawDecrypted, parsed, settings, mySeq)
            if (mySeq != connectSeq.get()) return@launch

            if (!engineResult.first) {
                stopAllEnginesInternal(disableWinProxy = true, flushDns = false)
                _liveState.value = _liveState.value.copy(
                    status = ConnectionStatus.ERROR,
                    statusMessage = engineResult.second
                )
                return@launch
            }

            val engineName = engineResult.second
            if (settings.connectionMode == ConnectionMode.SYSTEM_PROXY) {
                WindowsSystemIntegration.enableSystemProxy(
                    host = "127.0.0.1",
                    httpPort = settings.localHttpPort,
                    bypassIran = settings.bypassIran
                )
            } else {
                WindowsSystemIntegration.disableSystemProxy()
            }

            if (settings.lanShareEnabled) {
                LanShareProxyServer.start(
                    listenPort = settings.lanSharePort,
                    targetSocksPort = settings.localSocksPort,
                    targetHttpPort = settings.localHttpPort
                )
            }

            if (settings.killSwitchEnabled) {
                val srvIp = runCatching { com.keepconnect.pro.scanner.DnsCleanResolver.resolveCleanIpv4(parsed.server) }
                    .getOrNull().orEmpty()
                WindowsSystemIntegration.engageKillSwitch(
                    allowedServerIps = listOfNotNull(srvIp.takeIf { it.isNotBlank() }),
                    allowLan = settings.bypassIran || settings.lanShareEnabled
                )
            } else if (WindowsSystemIntegration.isKillSwitchActive) {
                WindowsSystemIntegration.disengageKillSwitch()
            }

            val now = System.currentTimeMillis()
            val isOvpn = engineName.startsWith("OPENVPN", ignoreCase = true)
            _liveState.value = TunnelLiveState(
                status = ConnectionStatus.CONNECTED,
                activeServer = server,
                activeEngineName = engineName,
                activeMode = if (isOvpn) ConnectionMode.TUN_VPN else settings.connectionMode,
                localSocksPort = if (isOvpn) 0 else settings.localSocksPort,
                localHttpPort = if (isOvpn) 0 else settings.localHttpPort,
                connectedSinceMs = now,
                statusMessage = "Connected via $engineName"
            )
            AppLogger.success("Tunnel", "CONNECTED: ${server.name} [$engineName | ${if (isOvpn) "TUN_VPN" else settings.connectionMode.key}]")

            startTelemetryLoop(mySeq, settings)
            probeExitGeoAndLatencyAsync(
                seq = mySeq,
                socksPort = if (isOvpn) 0 else settings.localSocksPort,
                httpPort = if (isOvpn) 0 else settings.localHttpPort
            )
        }
    }

    fun connectViaSniSpoofing(server: ServerNode) {
        val rawDecrypted = SubscriptionAndVipManager.decryptVipPayload(server.rawConfig)
        val parsed = ConfigParser.parse(rawDecrypted)
        if (parsed == null || parsed.server.isBlank() || parsed.server.equals("auto", true)) {
            AppLogger.error("SNI-Spoof", "Selected server '${server.name}' cannot be wrapped with SNI-Spoofing")
            return
        }
        val realIp = com.keepconnect.pro.scanner.DnsCleanResolver.resolveCleanIpv4(parsed.server)
        val targetEndpoint = "$realIp:${parsed.port}"
        val baseCfg = SniSpoofingEngine.config.value.copy(connectTarget = targetEndpoint)
        SniSpoofingEngine.updateConfig { baseCfg }

        val (started, msg) = SniSpoofingEngine.start(baseCfg)
        if (!started) {
            AppLogger.error("SNI-Spoof", "Could not start SNI-Spoofing wrapper: $msg")
            _liveState.value = _liveState.value.copy(
                status = ConnectionStatus.ERROR,
                statusMessage = msg
            )
            return
        }

        // Preserve original SNI/Host/Reality fields while redirecting TCP endpoint to local SNI-Spoofing proxy!
        if (parsed.sni.isBlank() && !parsed.server.matches(Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+$"))) {
            parsed.sni = parsed.server
        }
        if (parsed.host.isBlank() && parsed.networkType in setOf("ws", "httpupgrade", "xhttp") &&
            !parsed.server.matches(Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+$"))
        ) {
            parsed.host = parsed.server
        }
        parsed.server = baseCfg.listenHost
        parsed.port = baseCfg.listenPort

        val wrappedNode = server.copy(
            name = "${server.name} [SNI-Spoof]",
            address = baseCfg.listenHost,
            port = baseCfg.listenPort,
            rawConfig = parsed.toUriString()
        )
        AppLogger.success("SNI-Spoof", "Wrapping '${server.name}' ($targetEndpoint) through SNI-Spoofing on ${baseCfg.listenHost}:${baseCfg.listenPort}")
        connect(wrappedNode)
    }

    /**
     * ExitLag-style Per-Process Game Ping Boost via Sing-box Windows TUN (`process_name` routing).
     * Routes ONLY selected game executables through the low-ping server while keeping background OS traffic direct.
     */
    fun connectGameBoosterSplitTun(server: ServerNode, gameProcesses: List<String>) {
        if (gameProcesses.isEmpty()) {
            _liveState.value = _liveState.value.copy(
                status = ConnectionStatus.ERROR,
                statusMessage = "Select at least one game process to boost"
            )
            return
        }
        if (!WindowsSystemIntegration.isRunningAsAdmin()) {
            _liveState.value = _liveState.value.copy(
                status = ConnectionStatus.ERROR,
                statusMessage = "Per-Game TUN Boost requires Administrator rights (click Elevate UAC)"
            )
            return
        }
        val mySeq = connectSeq.incrementAndGet()
        connectJob?.cancel()
        AppRepository.selectServer(server.id)

        val settings = AppRepository.settings.value
        _liveState.value = TunnelLiveState(
            status = ConnectionStatus.CONNECTING,
            activeServer = server,
            activeMode = ConnectionMode.TUN_VPN,
            localSocksPort = settings.localSocksPort,
            localHttpPort = settings.localHttpPort,
            statusMessage = "Boosting ${gameProcesses.size} game process(es) via ${server.name}..."
        )

        connectJob = scope.launch {
            stopAllEnginesInternal(disableWinProxy = true, flushDns = false)
            TrafficMeter.reset()
            var sbExe = WindowsNativeCoreManager.getSingBoxExe()
            if (!sbExe.isFile) {
                updateConnectingMessage(mySeq, "Downloading Sing-box Windows x64 core for Game TUN...")
                WindowsNativeCoreManager.installOrUpdateCore("singbox", 0)
                sbExe = WindowsNativeCoreManager.getSingBoxExe()
            }
            if (!sbExe.isFile) {
                _liveState.value = _liveState.value.copy(
                    status = ConnectionStatus.ERROR,
                    statusMessage = "Sing-box core required for Per-Game TUN Boost (install in Cores tab)"
                )
                return@launch
            }
            val rawDecrypted = SubscriptionAndVipManager.decryptVipPayload(server.rawConfig)
            val res = startSingBoxProcess(sbExe, rawDecrypted, settings, forceTun = true, gameProcessNames = gameProcesses)
            if (mySeq != connectSeq.get()) return@launch
            if (!res.first) {
                stopAllEnginesInternal(disableWinProxy = true, flushDns = false)
                _liveState.value = _liveState.value.copy(status = ConnectionStatus.ERROR, statusMessage = res.second)
                return@launch
            }
            _liveState.value = TunnelLiveState(
                status = ConnectionStatus.CONNECTED,
                activeServer = server,
                activeEngineName = "GAME-TUN (${gameProcesses.size} EXEs)",
                activeMode = ConnectionMode.TUN_VPN,
                localSocksPort = settings.localSocksPort,
                localHttpPort = settings.localHttpPort,
                connectedSinceMs = System.currentTimeMillis(),
                statusMessage = "Per-Game Boost Active: ${gameProcesses.take(3).joinToString(", ")}"
            )
            AppLogger.success("GameBoost", "Per-Game TUN active for ${gameProcesses.joinToString(", ")} via ${server.name}")
            startTelemetryLoop(mySeq, settings)
            probeExitGeoAndLatencyAsync(mySeq, settings.localSocksPort, settings.localHttpPort)
        }
    }

    /**
     * Dedicated OpenVPN launcher supporting both standalone Tunneling and Low-Latency Gaming (Wintun + Fast-IO + MTU 1360 / Split Regions).
     */
    fun connectOpenVpn(server: ServerNode, launchOptions: OpenVpnLaunchOptions) {
        if (!WindowsSystemIntegration.isRunningAsAdmin()) {
            _liveState.value = _liveState.value.copy(
                status = ConnectionStatus.ERROR,
                statusMessage = "OpenVPN Wintun/TUN requires Administrator rights (click Elevate UAC)"
            )
            return
        }
        val mySeq = connectSeq.incrementAndGet()
        connectJob?.cancel()
        AppRepository.selectServer(server.id)
        OpenVpnEngine.updateOptions { launchOptions }

        val settings = AppRepository.settings.value
        _liveState.value = TunnelLiveState(
            status = ConnectionStatus.CONNECTING,
            activeServer = server,
            activeMode = ConnectionMode.TUN_VPN,
            localSocksPort = 0,
            localHttpPort = 0,
            statusMessage = "Starting OpenVPN (${launchOptions.mode.key}) for ${server.name}..."
        )

        connectJob = scope.launch {
            stopAllEnginesInternal(disableWinProxy = true, flushDns = false)
            TrafficMeter.reset()

            var ovpnExe = WindowsNativeCoreManager.findOpenVpnExe()
            if (ovpnExe == null) {
                updateConnectingMessage(mySeq, "Downloading OpenVPN 2.6 + Wintun (Windows x64)...")
                WindowsNativeCoreManager.installOrUpdateCore("openvpn", 0)
                ovpnExe = WindowsNativeCoreManager.findOpenVpnExe()
            }
            if (ovpnExe == null) {
                _liveState.value = _liveState.value.copy(
                    status = ConnectionStatus.ERROR,
                    statusMessage = "OpenVPN binary missing (install OpenVPN + Wintun in CheckUpdate tab)"
                )
                return@launch
            }

            val rawDecrypted = SubscriptionAndVipManager.decryptVipPayload(server.rawConfig)
            val parsed = ConfigParser.parse(rawDecrypted)
            if (parsed == null || parsed.ovpnRawProfile.isBlank()) {
                _liveState.value = _liveState.value.copy(
                    status = ConnectionStatus.ERROR,
                    statusMessage = "Invalid OpenVPN (.ovpn) profile"
                )
                return@launch
            }

            val res = OpenVpnEngine.start(ovpnExe, parsed, launchOptions)
            if (mySeq != connectSeq.get()) return@launch
            if (!res.first) {
                stopAllEnginesInternal(disableWinProxy = true, flushDns = false)
                _liveState.value = _liveState.value.copy(
                    status = ConnectionStatus.ERROR,
                    statusMessage = res.second
                )
                return@launch
            }

            _liveState.value = TunnelLiveState(
                status = ConnectionStatus.CONNECTED,
                activeServer = server,
                activeEngineName = res.second,
                activeMode = ConnectionMode.TUN_VPN,
                localSocksPort = 0,
                localHttpPort = 0,
                connectedSinceMs = System.currentTimeMillis(),
                statusMessage = "Connected via ${res.second}"
            )
            AppLogger.success("OpenVPN", "CONNECTED: ${server.name} [${res.second}]")
            startTelemetryLoop(mySeq, settings)
            probeExitGeoAndLatencyAsync(mySeq, 0, 0)
        }
    }

    fun switchToNextServer() {
        val list = AppRepository.servers.value
        if (list.isEmpty()) return
        val curId = AppRepository.selectedServerId.value
        val idx = list.indexOfFirst { it.id == curId }
        val next = list[(idx + 1).coerceAtLeast(0) % list.size]
        connect(next)
    }

    /**
     * Measures real HTTPS 204 latency right through the currently connected tunnel
     * (preferring local HTTP proxy CONNECT for 100% remote DNS + HTTPS port 443 compatibility
     * across FirefoxVPN, OperaVPN, Xray, Sing-box, Aether, StormDNS, and OpenVPN)
     * and updates both liveState.liveLatencyMs and the active server's ping in AppRepository.
     */
    suspend fun retestActiveConnectionLatency(timeoutMs: Int = 6000): Long = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val cur = _liveState.value
        if (cur.status != ConnectionStatus.CONNECTED) {
            return@withContext -2L
        }

        fun probeHttps204(proxy: Proxy, perTimeoutMs: Int): Long {
            val client = OkHttpClient.Builder()
                .proxy(proxy)
                .connectTimeout(perTimeoutMs.toLong(), TimeUnit.MILLISECONDS)
                .readTimeout(perTimeoutMs.toLong(), TimeUnit.MILLISECONDS)
                .build()
            for (url in listOf("https://cp.cloudflare.com/generate_204", "https://www.gstatic.com/generate_204")) {
                val ms = runCatching {
                    val t0 = System.nanoTime()
                    client.newCall(Request.Builder().url(url).header("Connection", "close").build()).execute().use { resp ->
                        if (resp.code in 200..399) ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L) else -1L
                    }
                }.getOrDefault(-1L)
                if (ms > 0L) return ms
            }
            return -1L
        }

        var ms = -1L
        // 1. Local HTTP Proxy (CONNECT host:443 -> remote DNS + HTTPS port 443 works on EVERY engine including FirefoxVPN & OperaVPN!)
        if (cur.localHttpPort in 1024..65535) {
            ms = probeHttps204(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", cur.localHttpPort)), timeoutMs)
        }
        // 2. Fallback: raw SOCKS5 ATYP=0x03 domain connect (port 80/443)
        if (ms <= 0L && cur.localSocksPort in 1024..65535) {
            ms = AetherEngine.measureRealSocks5Http204(cur.localSocksPort, timeoutMs)
        }
        // 3. OS-level TUN (e.g. OpenVPN with no local proxy port): direct HTTPS 204 over active TUN
        if (ms <= 0L && cur.localHttpPort !in 1024..65535 && cur.localSocksPort !in 1024..65535) {
            ms = probeHttps204(Proxy.NO_PROXY, timeoutMs)
        }

        val finalMs = if (ms > 0L) ms else -2L
        if (_liveState.value.status == ConnectionStatus.CONNECTED) {
            _liveState.value = _liveState.value.copy(liveLatencyMs = if (finalMs > 0L) finalMs else -1L)
            cur.activeServer?.id?.let { AppRepository.updateServerPing(it, finalMs.toInt()) }
        }
        finalMs
    }

    fun disconnect() {
        connectSeq.incrementAndGet()
        connectJob?.cancel()
        monitorJob?.cancel()
        val flushDns = AppRepository.settings.value.flushDnsOnDisconnect
        _liveState.value = _liveState.value.copy(
            status = ConnectionStatus.DISCONNECTING,
            statusMessage = "Disconnecting..."
        )
        scope.launch {
            stopAllEnginesInternal(disableWinProxy = true, flushDns = flushDns)
            _liveState.value = TunnelLiveState(status = ConnectionStatus.DISCONNECTED)
            AppLogger.info("Tunnel", "Disconnected cleanly")
        }
    }

    fun shutdownSynchronouslyOnExit() {
        connectSeq.incrementAndGet()
        runCatching { connectJob?.cancel() }
        runCatching { monitorJob?.cancel() }
        runCatching { AetherEngine.stopAether() }
        runCatching { OpenVpnEngine.stop() }
        runCatching { FirefoxVpnEngine.stop() }
        runCatching { SniSpoofingEngine.stop() }
        runCatching { GamePingBoosterEngine.stopLiveHudMonitor() }
        stopAllEnginesInternal(disableWinProxy = true, flushDns = false)
    }

    private suspend fun startAppropriateEngine(
        rawConfig: String,
        parsed: ParsedConfig,
        settings: AppSettingsState,
        seq: Long
    ): Pair<Boolean, String> {
        val proto = parsed.protocol.lowercase()

        // 1. Built-in Zero-Binary Engines
        if (proto == "operavpn") {
            val ok = OperaFreeVpnEngine.start(parsed, settings.localSocksPort, settings.localHttpPort, settings.lanShareEnabled)
            return if (ok) true to "OPERA-FREE" else false to "Opera VPN gateway handshake failed"
        }
        if (proto in setOf("firefoxvpn", "fxvpn", "ffvpn")) {
            val res = FirefoxVpnEngine.start(parsed, settings.localSocksPort, settings.localHttpPort, settings.lanShareEnabled)
            if (!res.first) return res
            if (settings.connectionMode == ConnectionMode.TUN_VPN) {
                val sbExe = WindowsNativeCoreManager.getSingBoxExe()
                if (sbExe.isFile) {
                    val tunRes = startSingBoxProcess(
                        sbExe = sbExe,
                        rawConfig = "socks://127.0.0.1:${settings.localSocksPort}#FirefoxVPN-TUN",
                        settings = settings.copy(localSocksPort = settings.localSocksPort + 10, localHttpPort = settings.localHttpPort + 10),
                        forceTun = true
                    )
                    if (tunRes.first) return true to "${res.second} + TUN"
                }
            }
            return res
        }
        if (proto == "ssh") {
            val ok = SshTunnelEngine.start(parsed, settings.localSocksPort, settings.localHttpPort, settings.lanShareEnabled)
            return if (ok) true to "SSH-JSCH" else false to "SSH authentication or connection failed"
        }
        if (proto in setOf("serverless", "domainfronting") &&
            (settings.coreEngineChoice == CoreEngineChoice.BUILT_IN || !WindowsNativeCoreManager.getXrayExe().isFile)
        ) {
            val ok = DpiBypassEngine.start(parsed, settings.localSocksPort, settings.localHttpPort, settings.lanShareEnabled)
            return if (ok) true to "ANTI-DPI-JVM" else false to "Could not bind Anti-DPI local ports"
        }

        // 1b. OpenVPN (.ovpn) via native OpenVPN 2.6 + Wintun
        if (proto == "openvpn" || proto == "ovpn") {
            if (!WindowsSystemIntegration.isRunningAsAdmin()) {
                return false to "OpenVPN Wintun/TUN requires Administrator rights (click Elevate UAC)"
            }
            var ovpnExe = WindowsNativeCoreManager.findOpenVpnExe()
            if (ovpnExe == null) {
                updateConnectingMessage(seq, "Downloading OpenVPN 2.6 + Wintun (Windows x64)...")
                WindowsNativeCoreManager.installOrUpdateCore("openvpn", 0)
                ovpnExe = WindowsNativeCoreManager.findOpenVpnExe()
            }
            if (ovpnExe == null) {
                return false to "OpenVPN binary missing (install OpenVPN + Wintun in CheckUpdate tab)"
            }
            return startOpenVpnProcess(ovpnExe, parsed)
        }

        // 1c. Native Windows DNS Tunnel Engines (WhiteDNS / StormDNS / MasterDNS / VayDNS / SlipNet / Slipstream / DNSTT)
        if (DnsTunnelEngine.isDnsTunnelProtocol(proto)) {
            val coreKey = DnsTunnelEngine.resolveCoreKeyForProtocol(proto)
            val hasCore = when (coreKey) {
                "stormdns" -> DnsTunnelEngine.findStormDnsExe() != null || DnsTunnelEngine.findMasterDnsExe() != null
                "masterdns" -> DnsTunnelEngine.findMasterDnsExe() != null || DnsTunnelEngine.findStormDnsExe() != null
                "vaydns" -> DnsTunnelEngine.findVayDnsExe() != null
                "slipstream" -> DnsTunnelEngine.findSlipstreamExe() != null
                else -> DnsTunnelEngine.findDnsttExe() != null || DnsTunnelEngine.findVayDnsExe() != null
            }
            if (!hasCore) {
                updateConnectingMessage(seq, "Downloading native $coreKey Windows x64 core...")
                WindowsNativeCoreManager.installOrUpdateCore(coreKey, 0)
            }
            val (socksPort, engineLabel) = DnsTunnelEngine.startDnsTunnel(
                config = parsed,
                localSocksPort = settings.localSocksPort,
                allowLanBind = settings.lanShareEnabled
            )
            if (socksPort !in 1024..65535) {
                return false to engineLabel
            }
            val bridge = LocalHttpToSocksBridge(
                listenHost = if (settings.lanShareEnabled) "0.0.0.0" else "127.0.0.1",
                httpListenPort = settings.localHttpPort,
                targetSocksHost = "127.0.0.1",
                targetSocksPort = socksPort
            )
            if (bridge.start()) nativeHttpBridge = bridge

            if (settings.connectionMode == ConnectionMode.TUN_VPN) {
                val sbExe = WindowsNativeCoreManager.getSingBoxExe()
                if (sbExe.isFile) {
                    val tunRes = startSingBoxProcess(
                        sbExe = sbExe,
                        rawConfig = "socks://127.0.0.1:$socksPort#$engineLabel-TUN",
                        settings = settings.copy(localSocksPort = socksPort + 10, localHttpPort = settings.localHttpPort + 10),
                        forceTun = true
                    )
                    if (tunRes.first) return true to "$engineLabel + TUN"
                }
            }
            return true to engineLabel
        }
        if (proto == "riseupvpn") {
            return false to "RiseupVPN desktop bridge is not yet enabled; use Firefox Free VPN, Opera Free VPN, Serverless Anti-DPI, or Aether"
        }

        // 2. Native CluvexStudio/Aether Engine (MASQUE H2/H3, WARP, WIW, MIM, Gool, Psiphon, Tor)
        if (AetherEngine.shouldUseAether(parsed)) {
            if (!AetherEngine.isBinaryInstalled()) {
                updateConnectingMessage(seq, "Downloading Aether Engine Windows x64 (CluvexStudio/Aether)...")
                WindowsNativeCoreManager.installOrUpdateCore("aether", 0)
            }
            if (AetherEngine.isBinaryInstalled()) {
                val (socksPort, engineLabel) = AetherEngine.startAetherProcess(parsed, settings.localSocksPort)
                if (socksPort !in 1024..65535) {
                    return false to engineLabel
                }
                val bridge = LocalHttpToSocksBridge(
                    listenHost = if (settings.lanShareEnabled) "0.0.0.0" else "127.0.0.1",
                    httpListenPort = settings.localHttpPort,
                    targetSocksHost = "127.0.0.1",
                    targetSocksPort = socksPort
                )
                if (bridge.start()) nativeHttpBridge = bridge

                // If user selected Full Windows TUN mode, wrap Aether's SOCKS5 port inside Sing-box TUN!
                if (settings.connectionMode == ConnectionMode.TUN_VPN) {
                    val sbExe = WindowsNativeCoreManager.getSingBoxExe()
                    if (sbExe.isFile) {
                        val tunRes = startSingBoxProcess(
                            sbExe = sbExe,
                            rawConfig = "socks://127.0.0.1:$socksPort#Aether-TUN",
                            settings = settings.copy(localSocksPort = socksPort + 10, localHttpPort = settings.localHttpPort + 10),
                            forceTun = true
                        )
                        if (tunRes.first) return true to "$engineLabel + TUN"
                    }
                }
                return true to engineLabel
            }
            // Fallback to legacy Warp-Plus only if aether.exe failed to download
            var warpExe = WindowsNativeCoreManager.getWarpPlusExe()
            if (!warpExe.isFile) {
                updateConnectingMessage(seq, "Downloading Warp-Plus fallback core...")
                WindowsNativeCoreManager.installOrUpdateCore("warp", 0)
                warpExe = WindowsNativeCoreManager.getWarpPlusExe()
            }
            if (!warpExe.isFile) {
                return false to "Aether core (aether.exe) not installed (download in Aether Studio or Cores tab)"
            }
            return startWarpPlusProcess(warpExe, parsed, settings)
        }

        // 3. Decide between Sing-box and Xray-core
        val useSingBox = settings.connectionMode == ConnectionMode.TUN_VPN ||
            settings.coreEngineChoice == CoreEngineChoice.SING_BOX ||
            SingBoxConfigGenerator.isRawSingBoxJson(rawConfig) ||
            (settings.coreEngineChoice == CoreEngineChoice.AUTO && SingBoxConfigGenerator.shouldPreferSingBox(parsed))

        if (useSingBox) {
            var sbExe = WindowsNativeCoreManager.getSingBoxExe()
            if (!sbExe.isFile) {
                updateConnectingMessage(seq, "Downloading Sing-box Windows x64 core...")
                WindowsNativeCoreManager.installOrUpdateCore("singbox", 0)
                sbExe = WindowsNativeCoreManager.getSingBoxExe()
            }
            if (!sbExe.isFile) {
                return false to "Sing-box core not installed (download in Cores tab)"
            }
            return startSingBoxProcess(sbExe, rawConfig, settings)
        } else {
            var xrayExe = WindowsNativeCoreManager.getXrayExe()
            if (!xrayExe.isFile) {
                updateConnectingMessage(seq, "Downloading Xray-core Windows x64...")
                WindowsNativeCoreManager.installOrUpdateCore("xray", 0)
                xrayExe = WindowsNativeCoreManager.getXrayExe()
            }
            if (!xrayExe.isFile) {
                return false to "Xray-core not installed (download in Cores tab)"
            }
            return startXrayProcess(xrayExe, rawConfig, settings)
        }
    }

    private suspend fun startXrayProcess(
        xrayExe: File,
        rawConfig: String,
        settings: AppSettingsState
    ): Pair<Boolean, String> {
        return try {
            val parsed = ConfigParser.parse(rawConfig)
            var wgOverride: String? = null
            if (parsed != null && AwgUdpObfuscator.needsAwgObfuscation(parsed)) {
                val awgPort = AwgUdpObfuscator.start(parsed)
                if (awgPort > 0) {
                    wgOverride = "127.0.0.1:$awgPort"
                }
            }
            val json = XrayConfigGenerator.generate(rawConfig, settings, wgLocalEndpointOverride = wgOverride)
            val cfgFile = File(AppPaths.configsDir, "active_xray.json")
            cfgFile.writeText(json, Charsets.UTF_8)

            val pb = ProcessBuilder(xrayExe.absolutePath, "run", "-c", cfgFile.absolutePath)
            pb.directory(AppPaths.xrayDir)
            pb.environment()["XRAY_LOCATION_ASSET"] = AppPaths.assetsDir.absolutePath
            pb.redirectErrorStream(true)
            val proc = pb.start()
            nativeProcess = proc
            attachProcessLogPipe(proc, "Xray")

            if (!waitForLocalPortOrAlive(proc, settings.localSocksPort, 4500)) {
                runCatching { proc.destroyForcibly() }
                nativeProcess = null
                AwgUdpObfuscator.stop()
                return false to "Xray-core exited during startup (check Logs tab)"
            }
            true to if (wgOverride != null) "XRAY + AWG-OBFS" else "XRAY-CORE"
        } catch (e: Throwable) {
            AwgUdpObfuscator.stop()
            false to "Xray launch error: ${e.message}"
        }
    }

    private suspend fun startOpenVpnProcess(ovpnExe: File, cfg: ParsedConfig): Pair<Boolean, String> {
        return OpenVpnEngine.start(ovpnExe, cfg, OpenVpnEngine.options.value)
    }

    private suspend fun startSingBoxProcess(
        sbExe: File,
        rawConfig: String,
        settings: AppSettingsState,
        forceTun: Boolean = false,
        gameProcessNames: List<String> = emptyList()
    ): Pair<Boolean, String> {
        return try {
            val enableTun = forceTun || settings.connectionMode == ConnectionMode.TUN_VPN
            val parsed = ConfigParser.parse(rawConfig)
            var wgOverride: String? = null
            if (parsed != null && AwgUdpObfuscator.needsAwgObfuscation(parsed)) {
                val awgPort = AwgUdpObfuscator.start(parsed)
                if (awgPort > 0) {
                    wgOverride = "127.0.0.1:$awgPort"
                }
            }
            val json = SingBoxConfigGenerator.generate(
                rawOrUri = rawConfig,
                settings = settings,
                enableTun = enableTun,
                gameProcessNames = gameProcessNames,
                wgLocalEndpointOverride = wgOverride
            )
            val cfgFile = File(AppPaths.configsDir, "active_singbox.json")
            cfgFile.writeText(json, Charsets.UTF_8)

            val pb = ProcessBuilder(sbExe.absolutePath, "run", "-c", cfgFile.absolutePath)
            pb.directory(AppPaths.singBoxDir)
            pb.redirectErrorStream(true)
            val proc = pb.start()
            nativeProcess = proc
            attachProcessLogPipe(proc, "Sing-box")

            if (!waitForLocalPortOrAlive(proc, settings.localSocksPort, 5000)) {
                runCatching { proc.destroyForcibly() }
                nativeProcess = null
                return false to "Sing-box exited during startup (check Logs tab)"
            }
            true to if (gameProcessNames.isNotEmpty()) "GAME-TUN" else if (enableTun) "SING-BOX TUN" else "SING-BOX"
        } catch (e: Throwable) {
            false to "Sing-box launch error: ${e.message}"
        }
    }

    private suspend fun startWarpPlusProcess(
        warpExe: File,
        cfg: ParsedConfig,
        settings: AppSettingsState
    ): Pair<Boolean, String> {
        return try {
            val args = mutableListOf(
                warpExe.absolutePath,
                "-b",
                "127.0.0.1:${settings.localSocksPort}"
            )
            if (cfg.server.isNotBlank() && !cfg.server.equals("auto", true) && !cfg.server.contains("engage")) {
                args.add("-e")
                args.add("${cfg.server}:${cfg.port.takeIf { it > 0 } ?: 2408}")
            } else {
                args.add("--scan")
            }
            val proto = cfg.protocol.lowercase()
            if (proto in setOf("warp-psiphon", "psiphon-only") || cfg.spiderX.length == 2) {
                args.add("--cfon")
                args.add("--country")
                args.add(cfg.spiderX.ifBlank { "DE" }.uppercase())
            } else if (proto == "gool" || cfg.mode.contains("gool", true)) {
                args.add("--gool")
            }

            val pb = ProcessBuilder(args)
            pb.directory(AppPaths.warpDir)
            pb.redirectErrorStream(true)
            val proc = pb.start()
            nativeProcess = proc
            attachProcessLogPipe(proc, "WarpPlus")

            if (!waitForLocalPortOrAlive(proc, settings.localSocksPort, 8000)) {
                runCatching { proc.destroyForcibly() }
                nativeProcess = null
                return false to "Warp-Plus failed to initialize tunnel"
            }

            val bridge = LocalHttpToSocksBridge(
                listenHost = if (settings.lanShareEnabled) "0.0.0.0" else "127.0.0.1",
                httpListenPort = settings.localHttpPort,
                targetSocksHost = "127.0.0.1",
                targetSocksPort = settings.localSocksPort
            )
            if (bridge.start()) nativeHttpBridge = bridge

            true to "WARP-PLUS"
        } catch (e: Throwable) {
            false to "Warp-Plus error: ${e.message}"
        }
    }

    private fun attachProcessLogPipe(proc: Process, tag: String) {
        Thread({
            try {
                proc.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    lines.forEach { line ->
                        if (line.isNotBlank()) {
                            AppLogger.core(tag, line)
                        }
                    }
                }
            } catch (_: Throwable) {
            }
        }, "Kpc-${tag}-LogPipe").apply {
            isDaemon = true
            start()
        }
    }

    private suspend fun waitForLocalPortOrAlive(proc: Process, port: Int, maxWaitMs: Long): Boolean {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < maxWaitMs) {
            if (!proc.isAlive) return false
            val open = runCatching {
                Socket().use { s ->
                    s.connect(InetSocketAddress("127.0.0.1", port), 250)
                    true
                }
            }.getOrDefault(false)
            if (open) return true
            delay(180)
        }
        return proc.isAlive
    }

    private fun updateConnectingMessage(seq: Long, msg: String) {
        if (seq == connectSeq.get()) {
            _liveState.value = _liveState.value.copy(statusMessage = msg)
        }
    }

    private fun startTelemetryLoop(seq: Long, settings: AppSettingsState) {
        monitorJob?.cancel()
        monitorJob = scope.launch {
            var lastMeter = TrafficMeter.snapshot()
            var lastNetStats = readWindowsTcpBytes()
            var lastNs = System.nanoTime()
            var consecutiveDeadTicks = 0

            while (isActive && seq == connectSeq.get() && _liveState.value.status == ConnectionStatus.CONNECTED) {
                delay(1000L)
                if (seq != connectSeq.get()) break

                val nowNs = System.nanoTime()
                val elapsedSec = ((nowNs - lastNs) / 1_000_000_000.0).coerceAtLeast(0.5)
                lastNs = nowNs

                val curMeter = TrafficMeter.snapshot()
                val curNet = readWindowsTcpBytes()

                var dUp = (curMeter.first - lastMeter.first).coerceAtLeast(0L)
                var dDown = (curMeter.second - lastMeter.second).coerceAtLeast(0L)
                lastMeter = curMeter

                // When running external native Xray / Sing-box / OpenVPN, TrafficMeter only sees bridged bytes;
                // blend with OS adapter byte deltas so the live speed graph always reflects real traffic!
                if ((nativeProcess != null || OpenVpnEngine.isRunning) && dUp == 0L && dDown == 0L && lastNetStats != null && curNet != null) {
                    dUp = ((curNet.first - lastNetStats.first) / 2L).coerceAtLeast(0L)
                    dDown = ((curNet.second - lastNetStats.second) / 2L).coerceAtLeast(0L)
                }
                lastNetStats = curNet

                val upRate = (dUp / elapsedSec).toLong()
                val downRate = (dDown / elapsedSec).toLong()

                val cur = _liveState.value
                val newUpHist = (cur.uploadHistoryBps.drop(1) + upRate)
                val newDownHist = (cur.downloadHistoryBps.drop(1) + downRate)

                _liveState.value = cur.copy(
                    uploadSpeedBps = upRate,
                    downloadSpeedBps = downRate,
                    sessionUploadBytes = cur.sessionUploadBytes + dUp,
                    sessionDownloadBytes = cur.sessionDownloadBytes + dDown,
                    uploadHistoryBps = newUpHist,
                    downloadHistoryBps = newDownHist
                )

                // Health watchdog for native process
                val proc = nativeProcess
                if (proc != null && !proc.isAlive) {
                    consecutiveDeadTicks++
                    if (consecutiveDeadTicks >= 2) {
                        AppLogger.warn("Watchdog", "Core process exited unexpectedly!")
                        if (settings.autoFailover && AppRepository.servers.value.size > 1) {
                            AppLogger.info("Watchdog", "Auto-Failover engaged -> switching to next server...")
                            switchToNextServer()
                        } else if (settings.killSwitchEnabled) {
                            if (!WindowsSystemIntegration.isRunningAsAdmin()) {
                                WindowsSystemIntegration.engageProxyBlackholeGuard()
                            }
                            _liveState.value = TunnelLiveState(
                                status = ConnectionStatus.ERROR,
                                statusMessage = "Kill Switch LOCKED traffic after unexpected disconnect (click Disconnect to restore)"
                            )
                        } else {
                            disconnect()
                        }
                        break
                    }
                } else {
                    consecutiveDeadTicks = 0
                }
            }
        }
    }

    private fun probeExitGeoAndLatencyAsync(seq: Long, socksPort: Int, httpPort: Int = 0) {
        scope.launch {
            delay(650)
            if (seq != connectSeq.get()) return@launch
            try {
                // Prefer HTTP CONNECT proxy (remote DNS inside tunnel -> bypasses poisoned local ISP DNS!)
                val proxy = when {
                    httpPort in 1024..65535 -> Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", httpPort))
                    socksPort in 1024..65535 -> Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", socksPort))
                    else -> Proxy.NO_PROXY
                }
                val client = OkHttpClient.Builder()
                    .proxy(proxy)
                    .connectTimeout(7, TimeUnit.SECONDS)
                    .readTimeout(7, TimeUnit.SECONDS)
                    .build()

                // 1. Measure real tunnel HTTPS-204 latency
                var gotMs = -1L
                for (probeUrl in listOf("https://cp.cloudflare.com/generate_204", "https://www.gstatic.com/generate_204")) {
                    val t0 = System.nanoTime()
                    runCatching {
                        val req204 = Request.Builder().url(probeUrl).build()
                        client.newCall(req204).execute().use { resp ->
                            if (resp.code in 200..399 && seq == connectSeq.get()) {
                                gotMs = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)
                            }
                        }
                    }
                    if (gotMs > 0L) break
                }
                if (gotMs > 0L && seq == connectSeq.get()) {
                    _liveState.value = _liveState.value.copy(liveLatencyMs = gotMs)
                    _liveState.value.activeServer?.id?.let { AppRepository.updateServerPing(it, gotMs.toInt()) }
                }

                // 2. Fetch Exit IP & Geo Location
                val geoReq = Request.Builder()
                    .url("https://ipwho.is/")
                    .header("User-Agent", "Mozilla/5.0")
                    .build()
                client.newCall(geoReq).execute().use { resp ->
                    if (!resp.isSuccessful || seq != connectSeq.get()) return@use
                    val obj = JSONObject(resp.body?.string().orEmpty())
                    val ip = obj.optString("ip", "")
                    val cc = obj.optString("country_code", "").uppercase()
                    val city = obj.optString("city", "").ifBlank { obj.optString("country", "") }
                    val isp = obj.optJSONObject("connection")?.optString("isp", "")
                        .orEmpty().ifBlank { obj.optString("org", "") }
                    if (ip.isNotBlank() && seq == connectSeq.get()) {
                        _liveState.value = _liveState.value.copy(
                            exitIp = ip,
                            exitCountryCode = cc,
                            exitLocation = if (cc.isNotBlank() && city.isNotBlank()) "$cc • $city" else city.ifBlank { cc },
                            exitIsp = isp
                        )
                        AppLogger.info("GeoIP", "Tunnel Exit IP verified -> $ip ($cc • $city)")
                    }
                }
            } catch (_: Throwable) {
            }
        }
    }

    private fun readWindowsTcpBytes(): Pair<Long, Long>? =
        WindowsSystemIntegration.readSystemNetworkBytesFast()

    private fun stopAllEnginesInternal(disableWinProxy: Boolean, flushDns: Boolean) {
        if (disableWinProxy) {
            WindowsSystemIntegration.disengageKillSwitch()
            WindowsSystemIntegration.disableSystemProxy()
        }
        AetherEngine.stopAether()
        OpenVpnEngine.stop()
        DnsTunnelEngine.stop()
        FirefoxVpnEngine.stop()
        LanShareProxyServer.stop()
        AwgUdpObfuscator.stop()
        DpiBypassEngine.stop()
        OperaFreeVpnEngine.stop()
        SshTunnelEngine.stop()
        runCatching { nativeHttpBridge?.stop() }
        nativeHttpBridge = null
        nativeProcess?.let { p ->
            runCatching {
                p.destroy()
                if (!p.waitFor(800, TimeUnit.MILLISECONDS)) {
                    p.destroyForcibly()
                }
            }
        }
        nativeProcess = null
        if (flushDns) {
            WindowsSystemIntegration.flushWindowsDnsCache()
        }
    }
}
