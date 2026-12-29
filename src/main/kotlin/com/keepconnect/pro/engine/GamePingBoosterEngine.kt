package com.keepconnect.pro.engine

import com.keepconnect.pro.platform.AppLogger
import com.keepconnect.pro.platform.DesktopPrefs
import com.keepconnect.pro.scanner.DnsCleanResolver
import com.keepconnect.pro.scanner.PingAndSpeedTester
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import kotlin.math.abs

data class GameProfile(
    val id: String,
    val name: String,
    val category: String,
    val recommendedRegions: String,
    val processNames: List<String>
)

data class GameRegionEndpoint(
    val id: String,
    val name: String,
    val countryCode: String,
    val host: String,
    val port: Int,
    val popularGames: String
)

data class GameRegionProbeResult(
    val region: GameRegionEndpoint,
    val avgPingMs: Long,
    val minPingMs: Long,
    val maxPingMs: Long,
    val jitterMs: Long,
    val packetLossPercent: Int,
    val grade: String,
    val viaTunnel: Boolean
)

data class GameDnsPreset(
    val id: String,
    val name: String,
    val primary: String,
    val secondary: String,
    val tag: String,
    val pingMs: Long = -1L,
    val jitterMs: Long = -1L
)

data class LiveGameHudState(
    val monitoring: Boolean = false,
    val targetRegion: GameRegionEndpoint = GamePingBoosterEngine.GAME_REGIONS.first(),
    val viaTunnel: Boolean = false,
    val currentPingMs: Long = -1L,
    val avgPingMs: Long = -1L,
    val jitterMs: Long = 0L,
    val packetLossPercent: Int = 0,
    val grade: String = "-",
    val pingHistoryMs: List<Long> = List(50) { 0L }
)

/**
 * Complete Game Ping Booster ("KeepPing") Engine:
 * 1) 15-Game Popular Library + Zero-Spawn Running Process Auto-Detection (`ProcessHandle.allProcesses()`).
 * 2) Per-Process Split Tunneling rule provider for Sing-box TUN (`process_name` routing).
 * 3) Real-Time Game Region Ping / Jitter / Packet Loss Prober + 50-point Live Telemetry HUD.
 * 4) Smart Gaming DNS Benchmark & Presets (Radar, Electro, Shecan, 403, Begzar, Cloudflare, Google, Quad9).
 */
object GamePingBoosterEngine {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val GAME_LIBRARY: List<GameProfile> = listOf(
        GameProfile("valorant", "Valorant", "FPS", "TR • BH • DE", listOf("VALORANT-Win64-Shipping.exe", "VALORANT.exe", "RiotClientServices.exe", "Riot Client.exe")),
        GameProfile("cs2", "Counter-Strike 2", "FPS", "DE • AE • SE", listOf("cs2.exe")),
        GameProfile("warzone", "Call of Duty: Warzone / BO6", "Battle Royale", "BH • AE • DE", listOf("cod.exe", "ModernWarfare.exe")),
        GameProfile("fortnite", "Fortnite", "Battle Royale", "BH • AE • DE", listOf("FortniteClient-Win64-Shipping.exe", "EpicGamesLauncher.exe")),
        GameProfile("dota2", "Dota 2", "MOBA", "DE • AE • SE", listOf("dota2.exe")),
        GameProfile("lol", "League of Legends", "MOBA", "DE • TR • NL", listOf("League of Legends.exe", "LeagueClientUx.exe", "Riot Client.exe")),
        GameProfile("apex", "Apex Legends", "Battle Royale", "BH • DE • NL", listOf("r5apex.exe", "r5apex_dx12.exe")),
        GameProfile("eafc", "EA Sports FC 25 / 26", "Sports", "AE • BH • DE", listOf("FC25.exe", "FC26.exe", "EAAntiCheat.GameServiceLauncher.exe")),
        GameProfile("r6", "Rainbow Six Siege", "FPS", "AE • DE • NL", listOf("RainbowSix.exe", "RainbowSix_Vulkan.exe")),
        GameProfile("pubg", "PUBG: Battlegrounds", "Battle Royale", "DE • AE • TR", listOf("TslGame.exe")),
        GameProfile("gtav", "GTA V / FiveM", "Open World", "DE • NL • TR", listOf("GTA5.exe", "FiveM.exe", "FiveM_GTAProcess.exe")),
        GameProfile("battlenet", "Battle.net (Blizzard)", "Launcher / FPS", "DE • NL • BH", listOf("Battle.net.exe", "Agent.exe", "BlizzardBrowser.exe", "Overwatch.exe", "Diablo IV.exe", "Wow.exe", "WoWClassic.exe", "Hearthstone.exe", "cod.exe")),
        GameProfile("ow2", "Overwatch 2", "FPS", "BH • DE • NL", listOf("Overwatch.exe", "Battle.net.exe")),
        GameProfile("marvel", "Marvel Rivals", "Hero Shooter", "AE • DE • NL", listOf("Marvel-Win64-Shipping.exe", "MarvelRivals_Launcher.exe")),
        GameProfile("deltaforce", "Delta Force", "Tactical FPS", "DE • AE • SG", listOf("DeltaForceClient-Win64-Shipping.exe")),
        GameProfile("roblox", "Roblox", "Sandbox", "DE • NL • US", listOf("RobloxPlayerBeta.exe")),
        GameProfile("minecraft", "Minecraft", "Sandbox", "DE • NL • FI", listOf("Minecraft.Windows.exe", "javaw.exe")),
        GameProfile("discord", "Discord Voice & App", "Voice Chat", "DE • NL • FI", listOf("Discord.exe"))
    )

    val GAME_REGIONS: List<GameRegionEndpoint> = listOf(
        GameRegionEndpoint("ae-dubai", "Dubai (Middle East)", "AE", "dynamodb.me-central-1.amazonaws.com", 443, "CS2 • EA FC • R6 • Fortnite"),
        GameRegionEndpoint("bh-bahrain", "Bahrain (AWS ME)", "BH", "dynamodb.me-south-1.amazonaws.com", 443, "Valorant BH • Warzone • Apex"),
        GameRegionEndpoint("de-frankfurt", "Frankfurt (EU Central)", "DE", "dynamodb.eu-central-1.amazonaws.com", 443, "Battle.net • Valorant • CS2 • LoL"),
        GameRegionEndpoint("tr-istanbul", "Istanbul / South EU", "TR", "dynamodb.eu-south-1.amazonaws.com", 443, "Valorant TR • PUBG • GTA"),
        GameRegionEndpoint("se-stockholm", "Stockholm (EU North)", "SE", "dynamodb.eu-north-1.amazonaws.com", 443, "CS2 • Dota 2 • Apex"),
        GameRegionEndpoint("gb-london", "London / EU West", "GB", "dynamodb.eu-west-2.amazonaws.com", 443, "LoL EUW • Fortnite • Roblox")
    )

    val DEFAULT_GAME_DNS_PRESETS: List<GameDnsPreset> = listOf(
        GameDnsPreset("radar", "Radar Game (Iran Anti-Sanction)", "10.202.10.10", "10.202.10.11", "Gaming IR"),
        GameDnsPreset("electro", "Electro Team (Gaming)", "78.157.42.100", "78.157.42.101", "Gaming IR"),
        GameDnsPreset("403", "403.online (Anti-Sanction)", "10.202.10.202", "10.202.10.102", "Anti-403"),
        GameDnsPreset("shecan", "Shecan Pro", "178.22.122.100", "185.51.200.2", "Anti-403"),
        GameDnsPreset("begzar", "Begzar DNS", "185.55.226.26", "185.55.225.25", "Anti-403"),
        GameDnsPreset("cloudflare", "Cloudflare Gaming DNS", "1.1.1.1", "1.0.0.1", "Global Fast"),
        GameDnsPreset("google", "Google Public DNS", "8.8.8.8", "8.8.4.4", "Global"),
        GameDnsPreset("quad9", "Quad9 Secure DNS", "9.9.9.9", "149.112.112.112", "Secure")
    )

    private val _selectedGameIds = MutableStateFlow(loadSelectedGameIds())
    val selectedGameIds: StateFlow<Set<String>> = _selectedGameIds.asStateFlow()

    private val _customProcesses = MutableStateFlow(loadCustomProcesses())
    val customProcesses: StateFlow<List<String>> = _customProcesses.asStateFlow()

    private val _runningExeNames = MutableStateFlow<Set<String>>(emptySet())
    val runningExeNames: StateFlow<Set<String>> = _runningExeNames.asStateFlow()

    private val _hudState = MutableStateFlow(LiveGameHudState())
    val hudState: StateFlow<LiveGameHudState> = _hudState.asStateFlow()

    @Volatile
    private var hudJob: Job? = null

    fun toggleGameSelection(gameId: String) {
        val next = _selectedGameIds.value.toMutableSet()
        if (!next.add(gameId)) next.remove(gameId)
        _selectedGameIds.value = next
        DesktopPrefs.putString("game_booster_selected_ids", next.joinToString(","))
    }

    fun addCustomProcess(exeName: String) {
        val clean = exeName.trim().let { if (it.endsWith(".exe", true) || it.isBlank()) it else "$it.exe" }
        if (clean.isBlank()) return
        val next = (_customProcesses.value + clean).distinct()
        _customProcesses.value = next
        DesktopPrefs.putString("game_booster_custom_exes", next.joinToString(","))
    }

    fun removeCustomProcess(exeName: String) {
        val next = _customProcesses.value.filterNot { it.equals(exeName, true) }
        _customProcesses.value = next
        DesktopPrefs.putString("game_booster_custom_exes", next.joinToString(","))
    }

    fun getSelectedProcessNames(): List<String> {
        val fromLibrary = GAME_LIBRARY
            .filter { it.id in _selectedGameIds.value }
            .flatMap { it.processNames }
        return (fromLibrary + _customProcesses.value)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    /**
     * Zero-spawn live running process scanner using Java 21+ `ProcessHandle.allProcesses()`.
     * Instantly detects which games from the library are currently running on Windows.
     */
    fun scanRunningProcesses(): Set<String> {
        val detected = HashSet<String>()
        runCatching {
            ProcessHandle.allProcesses().forEach { ph ->
                val cmd = ph.info().command().orElse("")
                if (cmd.isNotBlank()) {
                    detected.add(File(cmd).name.lowercase())
                }
            }
        }
        _runningExeNames.value = detected
        return detected
    }

    fun isGameRunningNow(game: GameProfile, runningLower: Set<String> = _runningExeNames.value): Boolean {
        return game.processNames.any { it.lowercase() in runningLower }
    }

    suspend fun benchmarkAllGameRegions(
        viaTunnel: Boolean,
        activeSocksPort: Int,
        rounds: Int = 4
    ): List<GameRegionProbeResult> = withContext(Dispatchers.IO) {
        val useProxy = viaTunnel && activeSocksPort in 1024..65535
        coroutineScope {
            GAME_REGIONS.map { reg ->
                async(Dispatchers.IO) {
                    probeSingleRegion(reg, useProxy, activeSocksPort, rounds)
                }
            }.awaitAll().sortedWith(
                compareBy<GameRegionProbeResult> { it.packetLossPercent }
                    .thenBy { if (it.avgPingMs > 0) it.avgPingMs else Long.MAX_VALUE }
            )
        }
    }

    private fun probeSingleRegion(
        region: GameRegionEndpoint,
        useSocksProxy: Boolean,
        socksPort: Int,
        rounds: Int
    ): GameRegionProbeResult {
        val targetHost = if (useSocksProxy) region.host else DnsCleanResolver.resolveCleanIpv4(region.host)
        val samples = mutableListOf<Long>()
        for (i in 0 until rounds) {
            val ms = measureSingleRtt(targetHost, region.port, useSocksProxy, socksPort, 2200)
            if (ms > 0) samples.add(ms)
        }
        val loss = (((rounds - samples.size) * 100) / rounds.coerceAtLeast(1)).coerceIn(0, 100)
        if (samples.isEmpty()) {
            return GameRegionProbeResult(region, -1L, -1L, -1L, -1L, 100, "OFF", useSocksProxy)
        }
        val avg = samples.average().toLong()
        val min = samples.min()
        val max = samples.max()
        val jitter = if (samples.size >= 2) {
            samples.zipWithNext { a, b -> abs(a - b) }.average().toLong()
        } else 0L
        val grade = computeGamingGrade(avg, jitter, loss)
        return GameRegionProbeResult(region, avg, min, max, jitter, loss, grade, useSocksProxy)
    }

    suspend fun benchmarkAllGameDns(): List<GameDnsPreset> = withContext(Dispatchers.IO) {
        coroutineScope {
            DEFAULT_GAME_DNS_PRESETS.map { preset ->
                async(Dispatchers.IO) {
                    val samples = mutableListOf<Long>()
                    repeat(3) {
                        val msUdp = udpDnsProbe(preset.primary, 1500)
                        val ms = if (msUdp > 0) msUdp else {
                            val ms53 = PingAndSpeedTester.tcpProbe(preset.primary, 53, 1200)
                            if (ms53 > 0) ms53.toLong() else PingAndSpeedTester.tcpProbe(preset.primary, 443, 1200).toLong()
                        }
                        if (ms > 0) samples.add(ms)
                    }
                    val avg = if (samples.isNotEmpty()) samples.average().toLong() else -1L
                    val jitter = if (samples.size >= 2) {
                        samples.zipWithNext { a, b -> abs(a - b) }.average().toLong()
                    } else 0L
                    preset.copy(pingMs = avg, jitterMs = jitter)
                }
            }.awaitAll().sortedBy { if (it.pingMs > 0) it.pingMs else Long.MAX_VALUE }
        }
    }

    /** Sends a real 28-byte standard UDP/53 DNS A-query (google.com) to measure authentic DNS RTT. */
    private fun udpDnsProbe(dnsIp: String, timeoutMs: Int): Long {
        var sock: DatagramSocket? = null
        return try {
            val txId = ((System.nanoTime() xor dnsIp.hashCode().toLong()) and 0xFFFF).toInt()
            val query = byteArrayOf(
                ((txId shr 8) and 0xFF).toByte(), (txId and 0xFF).toByte(),
                0x01, 0x00, // Standard query, RD=1
                0x00, 0x01, // QDCOUNT=1
                0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
                0x06, 'g'.code.toByte(), 'o'.code.toByte(), 'o'.code.toByte(), 'g'.code.toByte(), 'l'.code.toByte(), 'e'.code.toByte(),
                0x03, 'c'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(),
                0x00,
                0x00, 0x01, // QTYPE=A
                0x00, 0x01  // QCLASS=IN
            )
            sock = DatagramSocket()
            sock.soTimeout = timeoutMs
            val addr = InetAddress.getByName(dnsIp)
            val sendPkt = DatagramPacket(query, query.size, addr, 53)
            val recvBuf = ByteArray(512)
            val recvPkt = DatagramPacket(recvBuf, recvBuf.size)
            val t0 = System.nanoTime()
            sock.send(sendPkt)
            sock.receive(recvPkt)
            if (recvPkt.length >= 12) ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L) else -1L
        } catch (_: Throwable) {
            -1L
        } finally {
            runCatching { sock?.close() }
        }
    }

    fun startLiveHudMonitor(region: GameRegionEndpoint, viaTunnel: Boolean) {
        stopLiveHudMonitor()
        _hudState.value = LiveGameHudState(
            monitoring = true,
            targetRegion = region,
            viaTunnel = viaTunnel,
            pingHistoryMs = List(50) { 0L }
        )
        hudJob = scope.launch {
            val windowSamples = ArrayDeque<Long>(30)
            var totalSent = 0
            var totalLost = 0
            while (isActive && _hudState.value.monitoring) {
                val activePort = if (viaTunnel && TunnelOrchestrator.isConnected) {
                    TunnelOrchestrator.liveState.value.localSocksPort
                } else 0
                val useProxy = activePort in 1024..65535
                val target = if (useProxy) region.host else DnsCleanResolver.resolveCleanIpv4(region.host)
                val rtt = measureSingleRtt(target, region.port, useProxy, activePort, 2000)

                totalSent++
                if (rtt <= 0L) {
                    totalLost++
                } else {
                    if (windowSamples.size >= 20) windowSamples.removeFirst()
                    windowSamples.addLast(rtt)
                }

                val avg = if (windowSamples.isNotEmpty()) windowSamples.average().toLong() else -1L
                val jitter = if (windowSamples.size >= 2) {
                    windowSamples.toList().zipWithNext { a, b -> abs(a - b) }.average().toLong()
                } else 0L
                val lossPct = ((totalLost * 100) / totalSent.coerceAtLeast(1)).coerceIn(0, 100)
                val grade = if (avg > 0) computeGamingGrade(avg, jitter, lossPct) else "OFF"

                val cur = _hudState.value
                val nextHist = cur.pingHistoryMs.drop(1) + rtt.coerceAtLeast(0L)
                _hudState.value = cur.copy(
                    currentPingMs = rtt,
                    avgPingMs = avg,
                    jitterMs = jitter,
                    packetLossPercent = lossPct,
                    grade = grade,
                    pingHistoryMs = nextHist
                )
                delay(1000L)
            }
        }
        AppLogger.info("GameHUD", "Started Live Ping/Jitter Monitor -> ${region.name} (Tunnel=$viaTunnel)")
    }

    fun stopLiveHudMonitor() {
        hudJob?.cancel()
        hudJob = null
        _hudState.value = _hudState.value.copy(monitoring = false)
    }

    private fun measureSingleRtt(
        host: String,
        port: Int,
        useSocksProxy: Boolean,
        socksPort: Int,
        timeoutMs: Int
    ): Long {
        if (host.isBlank()) return -1L
        var s: Socket? = null
        return try {
            val t0 = System.nanoTime()
            s = if (useSocksProxy) {
                Socket(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", socksPort)))
            } else {
                Socket()
            }
            s.tcpNoDelay = true
            s.connect(InetSocketAddress.createUnresolved(host, port).let {
                if (useSocksProxy) it else InetSocketAddress(host, port)
            }, timeoutMs)
            ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)
        } catch (_: Throwable) {
            -1L
        } finally {
            runCatching { s?.close() }
        }
    }

    fun computeGamingGrade(avgPingMs: Long, jitterMs: Long, lossPercent: Int): String = when {
        lossPercent == 0 && avgPingMs in 1..65 && jitterMs <= 8 -> "S+"
        lossPercent == 0 && avgPingMs in 1..105 && jitterMs <= 16 -> "A"
        lossPercent <= 5 && avgPingMs in 1..155 && jitterMs <= 30 -> "B"
        lossPercent <= 15 && avgPingMs in 1..240 -> "C"
        else -> "D"
    }

    private fun loadSelectedGameIds(): Set<String> {
        val raw = DesktopPrefs.getString("game_booster_selected_ids", "valorant,cs2,discord")
        return raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    private fun loadCustomProcesses(): List<String> {
        val raw = DesktopPrefs.getString("game_booster_custom_exes", "")
        return raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    }
}
