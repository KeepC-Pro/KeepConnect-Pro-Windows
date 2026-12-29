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

data class DirectIspInfo(
    val directIp: String = "",
    val directIsp: String = "",
    val directCountryCode: String = "",
    val directLocation: String = "",
    val isLoading: Boolean = false
)

object TunnelOrchestrator {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connectSeq = AtomicLong(0L)

    private val _liveState = MutableStateFlow(TunnelLiveState())
    val liveState: StateFlow<TunnelLiveState> = _liveState.asStateFlow()

    private val _directIsp = MutableStateFlow(DirectIspInfo())
    val directIsp: StateFlow<DirectIspInfo> = _directIsp.asStateFlow()

    @Volatile
    private var nativeProcess: Process? = null

    @Volatile
    private var tunWrapperProcess: Process? = null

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
        val needsAdmin = settings.connectionMode == ConnectionMode.TUN_VPN ||
            server.protocol.equals("OPENVPN", ignoreCase = true) ||
            server.protocol.equals("OVPN", ignoreCase = true)
        if (needsAdmin && !WindowsSystemIntegration.isRunningAsAdmin()) {
            AppLogger.info("TUN", "Restarting in Administrator mode for Full TUN / OpenVPN...")
            val ok = WindowsSystemIntegration.relaunchElevatedAndExit("connect_tun:${server.id}") {
                shutdownSynchronouslyOnExit()
            }
            if (!ok) {
                _liveState.value = _liveState.value.copy(
                    status = ConnectionStatus.ERROR,
                    statusMessage = "Administrator permission was cancelled"
                )
            }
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
            val isOvpn = engineName.startsWith("OPENVPN", ignoreCase = true)
            if (settings.connectionMode == ConnectionMode.SYSTEM_PROXY && !isOvpn) {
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
                    targetSocksPort = if (isOvpn) 0 else settings.localSocksPort,
                    targetHttpPort = if (isOvpn) 0 else settings.localHttpPort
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
            val ok = WindowsSystemIntegration.relaunchElevatedAndExit("game_boost:${server.id}") {
                shutdownSynchronouslyOnExit()
            }
            if (!ok) {
                _liveState.value = _liveState.value.copy(
                    status = ConnectionStatus.ERROR,
                    statusMessage = "Administrator permission was cancelled"
                )
            }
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
            val rawDecrypted = SubscriptionAndVipManager.decryptVipPayload(server.rawConfig)
            val parsed = ConfigParser.parse(rawDecrypted)
            val useSingBoxPrimary = parsed == null ||
                settings.coreEngineChoice == CoreEngineChoice.SING_BOX ||
                SingBoxConfigGenerator.isRawSingBoxJson(rawDecrypted) ||
                (settings.coreEngineChoice == CoreEngineChoice.AUTO && SingBoxConfigGenerator.shouldPreferSingBox(parsed))

            val res: Pair<Boolean, String> = if (useSingBoxPrimary) {
                var sbExe = WindowsNativeCoreManager.getSingBoxExe()
                if (!sbExe.isFile) {
                    updateConnectingMessage(mySeq, "Downloading Sing-box Windows x64 core for Game TUN...")
                    WindowsNativeCoreManager.installOrUpdateCore("singbox", 0)
                    sbExe = WindowsNativeCoreManager.getSingBoxExe()
                }
                if (!sbExe.isFile) {
                    false to "Sing-box core required for Per-Game TUN Boost (install in Check for Update tab)"
                } else {
                    startSingBoxProcess(sbExe, rawDecrypted, settings, forceTun = true, gameProcessNames = gameProcesses)
                }
            } else {
                // Two-Core Game Boost TUN: Xray-core handles VLESS/MLKEM/XHTTP/Reality/Fragment/WG,
                // while lightweight Wintun TUN sidecar routes ONLY selected game .exe processes into Xray!
                var xrayExe = WindowsNativeCoreManager.getXrayExe()
                if (!xrayExe.isFile) {
                    updateConnectingMessage(mySeq, "Downloading Xray-core Windows x64 for Game Boost...")
                    WindowsNativeCoreManager.installOrUpdateCore("xray", 0)
                    xrayExe = WindowsNativeCoreManager.getXrayExe()
                }
                if (!xrayExe.isFile) {
                    false to "Xray-core required for Game Boost (install in Check for Update tab)"
                } else {
                    val xrayRes = startXrayProcess(xrayExe, rawDecrypted, settings)
                    if (!xrayRes.first) {
                        xrayRes
                    } else {
                        updateConnectingMessage(mySeq, "Attaching Per-Game Wintun TUN (${gameProcesses.size} EXEs)...")
                        val tunRes = attachTunSidecarToLocalSocks(
                            socksPort = settings.localSocksPort,
                            settings = settings,
                            serverHostOrIp = parsed.server,
                            seq = mySeq,
                            gameProcessNames = gameProcesses
                        )
                        if (!tunRes.first) false to tunRes.second else true to "${xrayRes.second} + GAME-TUN"
                    }
                }
            }
            if (mySeq != connectSeq.get()) return@launch
            if (!res.first) {
                stopAllEnginesInternal(disableWinProxy = true, flushDns = false)
                _liveState.value = _liveState.value.copy(status = ConnectionStatus.ERROR, statusMessage = res.second)
                return@launch
            }
            if (settings.lanShareEnabled) {
                LanShareProxyServer.start(
                    listenPort = settings.lanSharePort,
                    targetSocksPort = settings.localSocksPort,
                    targetHttpPort = settings.localHttpPort
                )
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
            AppLogger.success("GameBoost", "Per-Game TUN active (${res.second}) for ${gameProcesses.joinToString(", ")} via ${server.name}")
            startTelemetryLoop(mySeq, settings)
            probeExitGeoAndLatencyAsync(mySeq, settings.localSocksPort, settings.localHttpPort)
        }
    }

    /**
     * Dedicated OpenVPN launcher supporting both standalone Tunneling and Low-Latency Gaming (Wintun + Fast-IO + MTU 1360 / Split Regions).
     */
    fun connectOpenVpn(server: ServerNode, launchOptions: OpenVpnLaunchOptions) {
        if (!WindowsSystemIntegration.isRunningAsAdmin()) {
            val ok = WindowsSystemIntegration.relaunchElevatedAndExit("connect_ovpn:${server.id}") {
                shutdownSynchronouslyOnExit()
            }
            if (!ok) {
                _liveState.value = _liveState.value.copy(
                    status = ConnectionStatus.ERROR,
                    statusMessage = "Administrator permission was cancelled"
                )
            }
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

            if (settings.lanShareEnabled) {
                LanShareProxyServer.start(
                    listenPort = settings.lanSharePort,
                    targetSocksPort = 0,
                    targetHttpPort = 0
                )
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

    /**
     * Starts or stops the LAN Proxy Share server using the actual live tunnel upstream ports
     * (Direct-TUN 0/0 when OpenVPN is active, or localSocksPort/localHttpPort for all proxy-core tunnels).
     */
    fun syncLanShareServer(settings: AppSettingsState = AppRepository.settings.value): Boolean {
        if (!settings.lanShareEnabled) {
            LanShareProxyServer.stop(removeFirewallRule = false)
            return true
        }
        val cur = _liveState.value
        val isOvpnConnected = cur.status == ConnectionStatus.CONNECTED &&
            cur.activeEngineName.startsWith("OPENVPN", ignoreCase = true)
        val targetSocks = if (isOvpnConnected) 0 else settings.localSocksPort
        val targetHttp = if (isOvpnConnected) 0 else settings.localHttpPort
        return LanShareProxyServer.start(
            listenPort = settings.lanSharePort,
            targetSocksPort = targetSocks,
            targetHttpPort = targetHttp
        )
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
     * Measures true WARM 1-RTT HTTP 204 latency right through the currently connected tunnel
     * (reusing Keep-Alive socket so cold TLS handshake never inflates ping!)
     */
    suspend fun retestActiveConnectionLatency(timeoutMs: Int = 5500): Long = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val cur = _liveState.value
        if (cur.status != ConnectionStatus.CONNECTED) {
            return@withContext -2L
        }

        var ms = -1L
        // 1. Prefer SOCKS5 persistent TCP stream (1-RTT with zero extra TLS/HTTP-proxy overhead!)
        if (cur.localSocksPort in 1024..65535) {
            ms = com.keepconnect.pro.scanner.PingAndSpeedTester
                .measureWarmHttp204ViaProxy(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", cur.localSocksPort)), timeoutMs)
                .toLong()
        }
        // 2. Fallback: HTTP CONNECT persistent tunnel
        if (ms <= 0L && cur.localHttpPort in 1024..65535) {
            ms = com.keepconnect.pro.scanner.PingAndSpeedTester
                .measureWarmHttp204ViaProxy(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", cur.localHttpPort)), timeoutMs)
                .toLong()
        }
        // 3. OS-level TUN (e.g. OpenVPN with no local proxy port): direct warm HTTP 204 over active TUN
        if (ms <= 0L && cur.localHttpPort !in 1024..65535 && cur.localSocksPort !in 1024..65535) {
            ms = com.keepconnect.pro.scanner.PingAndSpeedTester
                .measureWarmHttp204ViaProxy(Proxy.NO_PROXY, timeoutMs)
                .toLong()
        }

        val finalMs = if (ms > 0L) ms else -2L
        if (_liveState.value.status == ConnectionStatus.CONNECTED) {
            _liveState.value = _liveState.value.copy(liveLatencyMs = if (finalMs > 0L) finalMs else -1L)
            cur.activeServer?.id?.let { AppRepository.updateServerPing(it, finalMs.toInt()) }
        }
        finalMs
    }

    /**
     * Queries the user's real Direct ISP IP, ISP Name, and Location directly (bypassing local proxy)
     * across 3 resilient GeoIP providers so the Dashboard always shows accurate Direct IP ISP + ISP!
     */
    fun refreshDirectIspInfoAsync() {
        scope.launch {
            _directIsp.value = _directIsp.value.copy(isLoading = true)
            val info = fetchIpAndIspFromProviders(Proxy.NO_PROXY, timeoutSec = 6)
            if (info != null) {
                _directIsp.value = DirectIspInfo(
                    directIp = info.first,
                    directIsp = info.second,
                    directCountryCode = info.third,
                    directLocation = info.fourth,
                    isLoading = false
                )
            } else {
                _directIsp.value = _directIsp.value.copy(isLoading = false)
            }
        }
    }

    private data class GeoQuad(
        val first: String,
        val second: String,
        val third: String,
        val fourth: String,
        val timezone: String = ""
    )

    private fun fetchIpAndIspFromProviders(proxy: Proxy, timeoutSec: Long = 7): GeoQuad? {
        val client = OkHttpClient.Builder()
            .proxy(proxy)
            .connectTimeout(timeoutSec, TimeUnit.SECONDS)
            .readTimeout(timeoutSec, TimeUnit.SECONDS)
            .build()
        val endpoints = listOf(
            "https://ipwho.is/",
            "http://ip-api.com/json/?fields=status,country,countryCode,city,isp,org,as,query,timezone",
            "https://ipapi.co/json/"
        )
        for (url in endpoints) {
            try {
                val req = Request.Builder().url(url).header("User-Agent", "KeepConnectPro/1.1.4").build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val raw = resp.body?.string().orEmpty()
                    if (!raw.trim().startsWith("{")) return@use
                    val obj = JSONObject(raw)
                    val ip = obj.optString("ip").ifBlank { obj.optString("query") }.trim()
                    if (ip.isBlank()) return@use
                    val cc = obj.optString("country_code").ifBlank { obj.optString("countryCode") }.uppercase().trim()
                    val city = obj.optString("city").ifBlank { obj.optString("country") }.trim()
                    val connObj = obj.optJSONObject("connection")
                    val isp = listOf(
                        connObj?.optString("isp").orEmpty(),
                        connObj?.optString("org").orEmpty(),
                        obj.optString("isp"),
                        obj.optString("org"),
                        obj.optString("as")
                    ).firstOrNull { it.isNotBlank() }.orEmpty().trim()
                    val tz = obj.optJSONObject("timezone")?.optString("id").orEmpty()
                        .ifBlank { obj.optString("timezone").takeUnless { it.startsWith("{") }.orEmpty() }
                        .trim()
                    val loc = if (cc.isNotBlank() && city.isNotBlank()) "$cc • $city" else city.ifBlank { cc }
                    return GeoQuad(ip, isp.ifBlank { "Unknown ISP" }, cc, loc, tz)
                }
            } catch (_: Throwable) {
            }
        }
        return null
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
        if (VpnIdentityCloakEngine.settings.value.autoRestoreOnDisconnect) {
            runCatching { VpnIdentityCloakEngine.restoreOriginalIdentity() }
        }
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
        if (proto in setOf("firefoxvpn", "fxvpn", "ffvpn")) {
            val res = FirefoxVpnEngine.start(parsed, settings.localSocksPort, settings.localHttpPort, settings.lanShareEnabled)
            if (!res.first) return res
            if (settings.connectionMode == ConnectionMode.TUN_VPN) {
                val tunRes = attachTunSidecarToLocalSocks(settings.localSocksPort, settings, parsed.server, seq)
                if (!tunRes.first) return false to tunRes.second
                return true to "${res.second} + TUN"
            }
            return res
        }
        if (proto == "ssh") {
            val ok = SshTunnelEngine.start(parsed, settings.localSocksPort, settings.localHttpPort, settings.lanShareEnabled)
            if (!ok) return false to "SSH authentication or connection failed"
            if (settings.connectionMode == ConnectionMode.TUN_VPN) {
                val tunRes = attachTunSidecarToLocalSocks(settings.localSocksPort, settings, parsed.server, seq)
                if (!tunRes.first) return false to tunRes.second
                return true to "SSH-JSCH + TUN"
            }
            return true to "SSH-JSCH"
        }
        if (proto in setOf("serverless", "domainfronting") &&
            (parsed.dialMode.equals("jvm", true) || settings.coreEngineChoice == CoreEngineChoice.BUILT_IN || !WindowsNativeCoreManager.getXrayExe().isFile)
        ) {
            val ok = DpiBypassEngine.start(parsed, settings.localSocksPort, settings.localHttpPort, settings.lanShareEnabled)
            if (!ok) return false to "Could not bind Anti-DPI local ports"
            if (settings.connectionMode == ConnectionMode.TUN_VPN) {
                val tunRes = attachTunSidecarToLocalSocks(settings.localSocksPort, settings, parsed.server, seq)
                if (!tunRes.first) return false to tunRes.second
                return true to "ANTI-DPI-JVM + TUN"
            }
            return true to "ANTI-DPI-JVM"
        }

        // 1b. OpenVPN (.ovpn) via native OpenVPN 2.6 + Wintun
        if (proto == "openvpn" || proto == "ovpn") {
            if (!WindowsSystemIntegration.isRunningAsAdmin()) {
                return false to "OpenVPN requires Administrator rights"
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
                val tunRes = attachTunSidecarToLocalSocks(socksPort, settings, parsed.server, seq)
                if (!tunRes.first) return false to tunRes.second
                return true to "$engineLabel + TUN"
            }
            return true to engineLabel
        }
        if (proto == "riseupvpn") {
            return false to "RiseupVPN desktop bridge is not yet enabled; use Firefox Free VPN, Psiphon Free VPN, Serverless Anti-DPI, or Aether"
        }

        // 2. Native CluvexStudio/Aether Engine (MASQUE H2/H3, WARP, WIW, MIM, Gool, Psiphon, Tor)
        if (AetherEngine.shouldUseAether(parsed)) {
            if (!AetherEngine.isBinaryInstalled()) {
                updateConnectingMessage(seq, "Downloading Aether Engine Windows x64...")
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

                // If user selected Full Windows TUN mode, wrap Aether's SOCKS5 port inside thin Wintun TUN sidecar!
                if (settings.connectionMode == ConnectionMode.TUN_VPN) {
                    val tunRes = attachTunSidecarToLocalSocks(socksPort, settings, parsed.server, seq)
                    if (!tunRes.first) return false to tunRes.second
                    return true to "$engineLabel + TUN"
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

        // 3. Two-Core Desktop TUN Architecture:
        // Keep Xray-core as the PRIMARY protocol engine for VLESS (including mlkem768x25519plus encryption, XHTTP, HTTPUpgrade,
        // Reality, Fragment, Mux, FinalMask, ECH), VMess, Trojan, Shadowsocks, WireGuard/AmneziaWG — even in Full TUN mode!
        // Sing-box is used as the primary engine ONLY for Sing-box-native protocols (Hysteria2, TUIC v5, ShadowTLS),
        // raw Sing-box JSON configs, or when the user explicitly selects SING_BOX core.
        // In Full TUN mode with Xray-core, a lightweight Sing-box Wintun TUN sidecar bridges Windows OS -> Xray 127.0.0.1:socksPort!
        val useSingBoxAsPrimary = settings.coreEngineChoice == CoreEngineChoice.SING_BOX ||
            SingBoxConfigGenerator.isRawSingBoxJson(rawConfig) ||
            (settings.coreEngineChoice == CoreEngineChoice.AUTO && SingBoxConfigGenerator.shouldPreferSingBox(parsed))

        if (useSingBoxAsPrimary) {
            var sbExe = WindowsNativeCoreManager.getSingBoxExe()
            if (!sbExe.isFile) {
                updateConnectingMessage(seq, "Downloading Sing-box Windows x64 core...")
                WindowsNativeCoreManager.installOrUpdateCore("singbox", 0)
                sbExe = WindowsNativeCoreManager.getSingBoxExe()
            }
            if (!sbExe.isFile) {
                return false to "Sing-box core not installed (download in Check for Update tab)"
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
                return false to "Xray-core not installed (download in Check for Update tab)"
            }
            val xrayRes = startXrayProcess(xrayExe, rawConfig, settings)
            if (!xrayRes.first) return xrayRes

            if (settings.connectionMode == ConnectionMode.TUN_VPN) {
                updateConnectingMessage(seq, "Opening Windows Wintun TUN bridge -> Xray-core...")
                val tunRes = attachTunSidecarToLocalSocks(settings.localSocksPort, settings, parsed.server, seq)
                if (!tunRes.first) {
                    stopAllEnginesInternal(disableWinProxy = true, flushDns = false)
                    return false to tunRes.second
                }
                return true to "${xrayRes.second} + TUN"
            }
            return xrayRes
        }
    }

    /**
     * Launches the lightweight Sing-box Wintun TUN sidecar bridging all Windows OS traffic -> local core SOCKS5 port
     * (with anti-loop `process_name` bypass & zero-leak `strict_route: true` + `gvisor` stack).
     */
    private suspend fun attachTunSidecarToLocalSocks(
        socksPort: Int,
        settings: AppSettingsState,
        serverHostOrIp: String,
        seq: Long,
        gameProcessNames: List<String> = emptyList()
    ): Pair<Boolean, String> {
        var sbExe = WindowsNativeCoreManager.getSingBoxExe()
        if (!sbExe.isFile) {
            updateConnectingMessage(seq, "Downloading Wintun TUN bridge core...")
            WindowsNativeCoreManager.installOrUpdateCore("singbox", 0)
            sbExe = WindowsNativeCoreManager.getSingBoxExe()
        }
        if (!sbExe.isFile) {
            return false to "TUN bridge core missing (install Sing-box in Check for Update tab)"
        }
        return try {
            val json = SingBoxConfigGenerator.generateTunSidecarToSocks(
                socksPort = socksPort,
                settings = settings,
                serverHostOrIp = serverHostOrIp,
                gameProcessNames = gameProcessNames
            )
            val cfgFile = File(AppPaths.configsDir, "active_tun_sidecar.json")
            cfgFile.writeText(json, Charsets.UTF_8)

            val pb = ProcessBuilder(sbExe.absolutePath, "run", "-c", cfgFile.absolutePath)
            pb.directory(AppPaths.singBoxDir)
            pb.redirectErrorStream(true)
            val proc = pb.start()
            tunWrapperProcess = proc
            attachProcessLogPipe(proc, "TUN-Bridge")

            // Verify Wintun interface opens cleanly and process stays alive (no fatal schema/driver error)
            val startMs = System.currentTimeMillis()
            while (System.currentTimeMillis() - startMs < 1400L) {
                if (!proc.isAlive) {
                    tunWrapperProcess = null
                    return false to "Wintun TUN bridge failed to start (ensure Administrator rights & check DogLog)"
                }
                delay(180)
            }
            AppLogger.success("TUN-Bridge", "Wintun TUN active -> forwarding OS traffic into 127.0.0.1:$socksPort")
            true to "TUN-BRIDGE"
        } catch (e: Throwable) {
            tunWrapperProcess = null
            false to "TUN bridge launch error: ${e.message}"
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
        gameProcessNames: List<String> = emptyList(),
        asWrapper: Boolean = false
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
            if (asWrapper) tunWrapperProcess = proc else nativeProcess = proc
            attachProcessLogPipe(proc, "Sing-box")

            if (!waitForLocalPortOrAlive(proc, settings.localSocksPort, 5000)) {
                runCatching { proc.destroyForcibly() }
                if (asWrapper) tunWrapperProcess = null else nativeProcess = null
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

                // Health watchdog for primary native process & TUN sidecar
                val proc = nativeProcess
                val tunProc = tunWrapperProcess
                val anyDead = (proc != null && !proc.isAlive) || (tunProc != null && !tunProc.isAlive)
                if (anyDead) {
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
            delay(550)
            if (seq != connectSeq.get()) return@launch
            try {
                val proxy = when {
                    httpPort in 1024..65535 -> Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", httpPort))
                    socksPort in 1024..65535 -> Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", socksPort))
                    else -> Proxy.NO_PROXY
                }

                // 1. Measure real WARM 1-RTT tunnel HTTP 204 latency (prefer persistent SOCKS5 stream)
                val pingProxy = when {
                    socksPort in 1024..65535 -> Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", socksPort))
                    httpPort in 1024..65535 -> Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", httpPort))
                    else -> Proxy.NO_PROXY
                }
                val gotMs = com.keepconnect.pro.scanner.PingAndSpeedTester
                    .measureWarmHttp204ViaProxy(pingProxy, 5500).toLong()
                if (gotMs > 0L && seq == connectSeq.get()) {
                    _liveState.value = _liveState.value.copy(liveLatencyMs = gotMs)
                    _liveState.value.activeServer?.id?.let { AppRepository.updateServerPing(it, gotMs.toInt()) }
                }

                // 2. Fetch Exit IP & Exit ISP from 3 resilient GeoIP providers
                val geo = fetchIpAndIspFromProviders(proxy, timeoutSec = 7)
                if (geo != null && seq == connectSeq.get()) {
                    _liveState.value = _liveState.value.copy(
                        exitIp = geo.first,
                        exitCountryCode = geo.third,
                        exitLocation = geo.fourth,
                        exitIsp = geo.second
                    )
                    AppLogger.info("GeoIP", "Tunnel Exit IP verified -> ${geo.first} (${geo.fourth} • ${geo.second})")
                    // Auto-Cloak Windows Timezone, Region & GPS to match VPN exit country if enabled!
                    if (VpnIdentityCloakEngine.settings.value.autoCloakOnConnect && geo.third.length == 2) {
                        VpnIdentityCloakEngine.applyCloakForCountry(geo.third, geo.timezone)
                    } else {
                        VpnIdentityCloakEngine.refreshAuditState(geo.third, true)
                    }
                }
            } catch (_: Throwable) {
            }
        }
    }

    private fun readWindowsTcpBytes(): Pair<Long, Long>? =
        WindowsSystemIntegration.readSystemNetworkBytesFast()

    private fun stopAllEnginesInternal(disableWinProxy: Boolean, flushDns: Boolean) {
        com.keepconnect.pro.scanner.PingAndSpeedTester.clearWarmPingPool()
        if (disableWinProxy) {
            WindowsSystemIntegration.disengageKillSwitch()
            WindowsSystemIntegration.disableSystemProxy()
            if (VpnIdentityCloakEngine.settings.value.autoRestoreOnDisconnect) {
                runCatching { VpnIdentityCloakEngine.restoreOriginalIdentity() }
            }
        }
        AetherEngine.stopAether()
        OpenVpnEngine.stop()
        DnsTunnelEngine.stop()
        FirefoxVpnEngine.stop()
        LanShareProxyServer.stop()
        AwgUdpObfuscator.stop()
        DpiBypassEngine.stop()
        SshTunnelEngine.stop()
        runCatching { nativeHttpBridge?.stop() }
        nativeHttpBridge = null
        tunWrapperProcess?.let { p ->
            runCatching {
                p.descendants().forEach { runCatching { it.destroyForcibly() } }
                p.destroy()
                if (!p.waitFor(600, TimeUnit.MILLISECONDS)) p.destroyForcibly()
            }
        }
        tunWrapperProcess = null
        nativeProcess?.let { p ->
            runCatching {
                p.descendants().forEach { runCatching { it.destroyForcibly() } }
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
