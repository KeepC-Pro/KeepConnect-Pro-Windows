package com.keepconnect.pro.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.keepconnect.pro.engine.GameDnsPreset
import com.keepconnect.pro.engine.GamePingBoosterEngine
import com.keepconnect.pro.engine.GameRegionProbeResult
import com.keepconnect.pro.engine.OpenVpnEngine
import com.keepconnect.pro.engine.OpenVpnGamingRouting
import com.keepconnect.pro.engine.OpenVpnMode
import com.keepconnect.pro.engine.SubscriptionAndVipManager
import com.keepconnect.pro.engine.TunnelOrchestrator
import com.keepconnect.pro.engine.WindowsNativeCoreManager
import com.keepconnect.pro.model.ConnectionStatus
import com.keepconnect.pro.platform.GeoAndQrUtils
import com.keepconnect.pro.platform.WindowsGameOptimizer
import com.keepconnect.pro.platform.WindowsSystemIntegration
import com.keepconnect.pro.storage.AppRepository
import com.keepconnect.pro.ui.components.CountryFlagIcon
import com.keepconnect.pro.ui.components.DesktopToastManager
import com.keepconnect.pro.ui.components.DraggableHorizontalRow
import com.keepconnect.pro.ui.components.OpenVpnBrandIcon
import com.keepconnect.pro.ui.components.Sculpted3DCard
import com.keepconnect.pro.ui.components.SculptedButton
import com.keepconnect.pro.ui.components.SculptedChip
import com.keepconnect.pro.ui.components.SculptedWell
import com.keepconnect.pro.ui.components.SectionIconBadge
import com.keepconnect.pro.ui.theme.LocalKeepPalette
import com.keepconnect.pro.ui.theme.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun GameBoosterScreen() {
    val p = LocalKeepPalette.current
    val scope = rememberCoroutineScope()

    val selectedGameIds by GamePingBoosterEngine.selectedGameIds.collectAsState()
    val customExes by GamePingBoosterEngine.customProcesses.collectAsState()
    val runningExes by GamePingBoosterEngine.runningExeNames.collectAsState()
    val hud by GamePingBoosterEngine.hudState.collectAsState()
    val tunnelLive by TunnelOrchestrator.liveState.collectAsState()
    val allServers by AppRepository.servers.collectAsState()
    val ovpnLive by OpenVpnEngine.liveState.collectAsState()
    val ovpnOpts by OpenVpnEngine.options.collectAsState()
    val coresMap by WindowsNativeCoreManager.cores.collectAsState()
    val selectedServer = AppRepository.getSelectedServer()
    val ovpnProfiles = remember(allServers) {
        allServers.filter { it.protocol.equals("OPENVPN", true) || it.protocol.equals("OVPN", true) }
    }
    var selectedOvpnId by remember(ovpnProfiles) {
        mutableStateOf(ovpnProfiles.firstOrNull()?.id ?: "")
    }
    var fetchingOvpnGaming by remember { mutableStateOf(false) }

    val isAdmin = remember { WindowsSystemIntegration.isRunningAsAdmin() }
    var tweakStatus by remember { mutableStateOf(WindowsGameOptimizer.inspectCurrentStatus()) }

    var hudRegion by remember { mutableStateOf(GamePingBoosterEngine.GAME_REGIONS[2]) } // Frankfurt default
    var hudViaTunnel by remember { mutableStateOf(false) }

    var regionBusy by remember { mutableStateOf(false) }
    var regionResults by remember { mutableStateOf<List<GameRegionProbeResult>>(emptyList()) }

    var dnsBusy by remember { mutableStateOf(false) }
    var dnsList by remember { mutableStateOf(GamePingBoosterEngine.DEFAULT_GAME_DNS_PRESETS) }

    var customExeInput by remember { mutableStateOf("") }
    val pageScrollState = rememberScrollState()
    val isGameBoostActive = tunnelLive.status == ConnectionStatus.CONNECTED &&
        tunnelLive.activeEngineName.contains("GAME-TUN", ignoreCase = true)

    fun ensureAdminForGameTweak(actionTag: String): Boolean {
        if (WindowsSystemIntegration.isRunningAsAdmin()) return true
        val ok = WindowsSystemIntegration.relaunchElevatedAndExit(actionTag) {
            TunnelOrchestrator.shutdownSynchronouslyOnExit()
        }
        if (!ok) DesktopToastManager.show("Administrator permission was cancelled", error = true)
        return false
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            GamePingBoosterEngine.scanRunningProcesses()
            tweakStatus = WindowsGameOptimizer.inspectCurrentStatus()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(pageScrollState)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // ==================== 1. TOP LIVE GAMING TELEMETRY HUD ====================
        Sculpted3DCard(
            accent = if (hud.monitoring) p.emerald else p.accentCyan,
            selected = hud.monitoring
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionIconBadge(
                        icon = Icons.Rounded.SportsEsports,
                        accent = Color(0xFFEC4899),
                        size = 38.dp,
                        iconSize = 22.dp
                    )
                    Column {
                        Text(
                            text = tr("سرویس کاهش پینگ و شتاب‌دهنده بازی (KeepPing Game Booster)", "KeepPing — Gaming Ping Reducer & Telemetry HUD"),
                            color = p.textPrimary,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Black
                        )
                        Text(
                            text = tr("مسیریابی اختصاصی Per-Game (مشابه ExitLag) • بنچمارک ریجن بازی‌ها • DNS ضدتحریم • بهینه‌ساز شبکه ویندوز",
                                "Per-Process TUN Game Routing (ExitLag-style) • Live Game Region Jitter HUD • Anti-Sanction Game DNS • Windows TCP Optimizer"),
                            color = p.textMuted,
                            fontSize = 11.sp
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Live 50-point Ping Waveform Chart
                SculptedWell(modifier = Modifier.weight(1.4f).height(118.dp), padding = PaddingValues(10.dp)) {
                    LiveGamePingWaveformChart(
                        historyMs = hud.pingHistoryMs,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Live Numeric HUD Metrics
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HudMetricPill(
                            label = tr("پینگ فعلی", "LIVE PING"),
                            value = if (hud.currentPingMs > 0) "${hud.currentPingMs} ms" else "--",
                            accent = pingColor(hud.currentPingMs, p.emerald, p.accentGold, p.danger),
                            modifier = Modifier.weight(1f)
                        )
                        HudMetricPill(
                            label = tr("جیتر (نوسان)", "JITTER"),
                            value = "${hud.jitterMs} ms",
                            accent = if (hud.jitterMs <= 12) p.emerald else p.accentGold,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HudMetricPill(
                            label = tr("پکت‌لاس", "PACKET LOSS"),
                            value = "${hud.packetLossPercent}%",
                            accent = if (hud.packetLossPercent == 0) p.emerald else p.danger,
                            modifier = Modifier.weight(1f)
                        )
                        HudMetricPill(
                            label = tr("رتبه پایداری", "GRADE"),
                            value = hud.grade,
                            accent = p.accentCyan,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                DraggableHorizontalRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GamePingBoosterEngine.GAME_REGIONS.forEach { reg ->
                        val isSel = hudRegion.id == reg.id
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSel) p.accentCyan.copy(alpha = 0.20f) else p.wellBg)
                                .border(
                                    width = if (isSel) 1.dp else 0.75.dp,
                                    color = if (isSel) p.accentCyan else p.cardBorder.copy(alpha = 0.55f),
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .clickable {
                                    hudRegion = reg
                                    if (hud.monitoring) GamePingBoosterEngine.startLiveHudMonitor(reg, hudViaTunnel)
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            CountryFlagIcon(countryCode = reg.countryCode, width = 18.dp, height = 13.dp, cornerRadius = 3.dp)
                            Text(
                                text = reg.name.substringBefore(" "),
                                color = if (isSel) p.accentCyan else p.textPrimary,
                                fontSize = 11.5.sp,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
                Spacer(Modifier.width(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    SculptedChip(
                        label = if (hudViaTunnel) tr("مسیر: تونل VPN", "Via Tunnel") else tr("مسیر: مستقیم", "Direct ISP"),
                        selected = hudViaTunnel,
                        accent = p.accentAmethyst,
                        onClick = {
                            hudViaTunnel = !hudViaTunnel
                            if (hud.monitoring) GamePingBoosterEngine.startLiveHudMonitor(hudRegion, hudViaTunnel)
                        }
                    )
                    SculptedButton(
                        text = if (hud.monitoring) tr("توقف مانیتور", "Stop HUD") else tr("شروع مانیتور زنده", "Live Ping HUD"),
                        icon = if (hud.monitoring) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        height = 34.dp,
                        colorStart = if (hud.monitoring) p.danger else p.emerald,
                        colorEnd = if (hud.monitoring) Color(0xFFB91C1C) else p.accentCyan,
                        onClick = {
                            if (hud.monitoring) GamePingBoosterEngine.stopLiveHudMonitor()
                            else GamePingBoosterEngine.startLiveHudMonitor(hudRegion, hudViaTunnel)
                        }
                    )
                }
            }
        }

        // ==================== 2. TWO-COLUMN MAIN WORKSPACE ====================
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // ==================== LEFT COLUMN: PER-PROCESS GAME BOOST + REGION BENCHMARK ====================
            Column(
                modifier = Modifier.weight(1.06f),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Pillar 1: Popular Game Library + Per-Process Split TUN Boost
                Sculpted3DCard(accent = p.accentAmethyst) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = tr("شتاب‌دهنده اختصاصی بازی‌ها (Per-Process TUN Boost)", "Per-Game Process Split Booster"),
                                color = p.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Black
                            )
                            Text(
                                text = tr("فقط ترافیک بازی‌های تیک‌خورده از سرور گیمینگ رد می‌شود (سایر برنامه‌ها مستقیم و بدون تداخل)",
                                    "Routes ONLY checked games via Sing-box TUN (MTU 1360, UDP open); OS & downloads stay 100% direct"),
                                color = p.textMuted,
                                fontSize = 10.5.sp
                            )
                        }
                        IconButton(onClick = {
                            scope.launch {
                                val procs = withContext(Dispatchers.IO) { GamePingBoosterEngine.scanRunningProcesses() }
                                val matched = GamePingBoosterEngine.GAME_LIBRARY.count { GamePingBoosterEngine.isGameRunningNow(it, procs) }
                                DesktopToastManager.show("Scanned active processes ($matched library game(s) running)")
                            }
                        }) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Scan Running", tint = p.accentCyan)
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    val selectedCount = GamePingBoosterEngine.getSelectedProcessNames().size
                    SculptedButton(
                        text = if (isGameBoostActive) {
                            tr("قطع شتاب‌دهنده بازی (${tunnelLive.activeEngineName})", "Stop Per-Game TUN Boost")
                        } else {
                            tr(
                                "بوست ${selectedGameIds.size} بازی انتخابی ($selectedCount فایل .exe) با سرور: ${selectedServer?.name ?: "انتخاب نشده"}",
                                "Boost ${selectedGameIds.size} Games ($selectedCount EXEs) via ${selectedServer?.name ?: "No Server"}"
                            )
                        },
                        icon = if (isGameBoostActive) Icons.Rounded.Stop else Icons.Rounded.RocketLaunch,
                        colorStart = if (isGameBoostActive) p.danger else p.accentAmethyst,
                        colorEnd = if (isGameBoostActive) Color(0xFFB91C1C) else p.accentCyan,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            if (isGameBoostActive) {
                                TunnelOrchestrator.disconnect()
                                DesktopToastManager.show("Per-Game Boost stopped")
                            } else {
                                val srv = selectedServer
                                val procs = GamePingBoosterEngine.getSelectedProcessNames()
                                if (srv == null) {
                                    DesktopToastManager.show("Select a low-ping WireGuard/Hysteria2/VLESS server first", error = true)
                                } else if (procs.isEmpty()) {
                                    DesktopToastManager.show("Check at least one game below", error = true)
                                } else {
                                    TunnelOrchestrator.connectGameBoosterSplitTun(srv, procs)
                                    DesktopToastManager.show("Activating Per-Game TUN Boost for ${procs.size} process(es)...")
                                }
                            }
                        }
                    )

                    Spacer(Modifier.height(10.dp))

                    // Popular Games Grid (2 columns)
                    val chunkedGames = GamePingBoosterEngine.GAME_LIBRARY.chunked(2)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        chunkedGames.forEach { rowPair ->
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                rowPair.forEach { game ->
                                    val checked = game.id in selectedGameIds
                                    val isLive = GamePingBoosterEngine.isGameRunningNow(game, runningExes)
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(11.dp))
                                            .background(if (checked) p.cardSelectedTop else p.wellBg)
                                            .border(
                                                width = if (isLive) 1.2.dp else if (checked) 1.dp else 0.7.dp,
                                                color = when {
                                                    isLive -> p.emerald
                                                    checked -> p.accentCyan
                                                    else -> p.cardBorder.copy(0.45f)
                                                },
                                                shape = RoundedCornerShape(11.dp)
                                            )
                                            .clickable { GamePingBoosterEngine.toggleGameSelection(game.id) }
                                            .padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Checkbox(
                                            checked = checked,
                                            onCheckedChange = { GamePingBoosterEngine.toggleGameSelection(game.id) },
                                            colors = CheckboxDefaults.colors(checkedColor = p.accentCyan),
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                Text(game.name, color = p.textPrimary, fontSize = 11.8.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                if (isLive) {
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(4.dp))
                                                            .background(p.emerald.copy(0.22f))
                                                            .padding(horizontal = 4.dp, vertical = 1.dp)
                                                    ) {
                                                        Text("LIVE", color = p.emerald, fontSize = 8.5.sp, fontWeight = FontWeight.Black)
                                                    }
                                                }
                                            }
                                            Text(game.recommendedRegions, color = p.textMuted, fontSize = 9.8.sp, fontFamily = FontFamily.Monospace)
                                        }
                                    }
                                }
                                if (rowPair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Custom .exe Adder
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = customExeInput,
                            onValueChange = { customExeInput = it },
                            placeholder = { Text(tr("افزودن فایل .exe دلخواه (مثلاً RustClient.exe)", "Add custom game .exe (e.g. RustClient.exe)"), fontSize = 11.5.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        SculptedButton(
                            text = tr("افزودن", "Add"),
                            icon = Icons.Rounded.Add,
                            height = 38.dp,
                            onClick = {
                                if (customExeInput.isNotBlank()) {
                                    GamePingBoosterEngine.addCustomProcess(customExeInput)
                                    customExeInput = ""
                                }
                            }
                        )
                    }
                    if (customExes.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            customExes.forEach { exe ->
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(p.accentCyan.copy(0.16f))
                                        .border(0.8.dp, p.accentCyan.copy(0.6f), RoundedCornerShape(8.dp))
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(exe, color = p.textPrimary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = "Remove",
                                        tint = p.danger,
                                        modifier = Modifier.size(14.dp).clickable { GamePingBoosterEngine.removeCustomProcess(exe) }
                                    )
                                }
                            }
                        }
                    }
                }

                // Pillar 2: Game Region Ping / Jitter / Packet Loss Matrix
                Sculpted3DCard(accent = p.accentCyan) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(tr("تست پینگ و پکت‌لاس ریجن‌های گیمینگ", "Game Datacenter Regions Benchmark"), color = p.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Black)
                        SculptedButton(
                            text = tr("تست تمام ریجن‌ها", "Benchmark Regions"),
                            icon = Icons.Rounded.Speed,
                            height = 34.dp,
                            loading = regionBusy,
                            onClick = {
                                if (!regionBusy) {
                                    regionBusy = true
                                    scope.launch {
                                        val port = if (TunnelOrchestrator.isConnected) tunnelLive.localSocksPort else 0
                                        regionResults = GamePingBoosterEngine.benchmarkAllGameRegions(hudViaTunnel, port, rounds = 4)
                                        regionBusy = false
                                    }
                                }
                            }
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    if (regionResults.isEmpty()) {
                        Text(
                            tr("برای مشاهده دقیق پینگ، جیتر و پکت‌لاس به دیتاسنترهای دبی، بحرین، فرانکفورت، استانبول، استکهلم و لندن دکمه تست را بزنید.",
                                "Click Benchmark Regions to measure real RTT, Jitter, and Packet Loss across Dubai, Bahrain, Frankfurt, Istanbul, Stockholm, and London."),
                            color = p.textMuted,
                            fontSize = 11.5.sp
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            regionResults.forEach { res ->
                                SculptedWell(padding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        CountryFlagIcon(countryCode = res.region.countryCode, width = 25.dp, height = 18.dp, cornerRadius = 4.dp)
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(res.region.name, color = p.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                                            Text(res.region.popularGames, color = p.textMuted, fontSize = 10.sp)
                                        }
                                        Text(
                                            text = if (res.avgPingMs > 0) "${res.avgPingMs} ms" else "Timeout",
                                            color = pingColor(res.avgPingMs, p.emerald, p.accentGold, p.danger),
                                            fontSize = 12.5.sp,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Black,
                                            modifier = Modifier.width(62.dp)
                                        )
                                        Text(
                                            text = "J:${res.jitterMs}ms • L:${res.packetLossPercent}%",
                                            color = p.textMuted,
                                            fontSize = 10.5.sp,
                                            fontFamily = FontFamily.Monospace
                                        )
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(p.accentCyan.copy(0.18f))
                                                .padding(horizontal = 7.dp, vertical = 2.dp)
                                        ) {
                                            Text(res.grade, color = p.accentCyan, fontSize = 11.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Monospace)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ==================== RIGHT COLUMN: OPENVPN GAMING + SMART GAME DNS BOOSTER + WINDOWS NETWORK OPTIMIZER ====================
            Column(
                modifier = Modifier.weight(0.94f),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Pillar 2.5: OpenVPN Gaming Low-Latency Tunnel (Wintun + Fast-IO + MTU 1360)
                val ovpnOrange = Color(0xFFEA580C)
                val ovpnInstalled = coresMap["openvpn"]?.installed == true
                val ovpnActive = ovpnLive.running ||
                    (tunnelLive.status == ConnectionStatus.CONNECTED && tunnelLive.activeEngineName.startsWith("OPENVPN", true))
                val activeOvpnProfile = ovpnProfiles.firstOrNull { it.id == selectedOvpnId } ?: ovpnProfiles.firstOrNull()

                Sculpted3DCard(accent = ovpnOrange) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OpenVpnBrandIcon(size = 30.dp)
                            Column {
                                Text(
                                    text = tr("گیمینگ با OpenVPN (کم‌پینگ + Wintun)", "OpenVPN Gaming Mode (Wintun)"),
                                    color = p.textPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Black
                                )
                                Text(
                                    text = "MTU 1360 • Fast-IO • 384KB UDP Buffers • ${if (ovpnInstalled) "Core Ready" else "Auto-Install"}",
                                    color = if (ovpnActive) p.emerald else p.accentCyan,
                                    fontSize = 10.5.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background((if (ovpnActive) p.emerald else ovpnOrange).copy(alpha = 0.14f))
                                .border(0.9.dp, (if (ovpnActive) p.emerald else ovpnOrange).copy(0.55f), RoundedCornerShape(9.dp))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(if (ovpnActive) p.emerald else ovpnOrange)
                                )
                                Text(
                                    text = if (ovpnActive) "GAMING ON" else "OVPN",
                                    color = if (ovpnActive) p.emerald else ovpnOrange,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Black,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SculptedChip(
                            label = tr("گیمینگ کامل (Wintun)", "Full Gaming Tunnel"),
                            selected = ovpnOpts.gamingRouting == OpenVpnGamingRouting.FULL_GAMING,
                            accent = ovpnOrange,
                            onClick = { OpenVpnEngine.updateOptions { it.copy(mode = OpenVpnMode.GAMING, gamingRouting = OpenVpnGamingRouting.FULL_GAMING) } }
                        )
                        SculptedChip(
                            label = tr("فقط ریجن بازی‌ها (Split)", "Split Game Regions"),
                            selected = ovpnOpts.gamingRouting == OpenVpnGamingRouting.SPLIT_GAME_REGIONS,
                            accent = p.accentAmethyst,
                            onClick = { OpenVpnEngine.updateOptions { it.copy(mode = OpenVpnMode.GAMING, gamingRouting = OpenVpnGamingRouting.SPLIT_GAME_REGIONS) } }
                        )
                    }

                    Spacer(Modifier.height(8.dp))

                    if (ovpnProfiles.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ovpnProfiles.forEach { prof ->
                                SculptedChip(
                                    label = prof.name.take(24),
                                    selected = activeOvpnProfile?.id == prof.id,
                                    accent = p.accentCyan,
                                    onClick = { selectedOvpnId = prof.id }
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SculptedButton(
                            text = if (ovpnActive) tr("قطع OpenVPN گیمینگ", "Stop OpenVPN Gaming") else tr("شروع OpenVPN گیمینگ", "Start OpenVPN Gaming"),
                            icon = if (ovpnActive) Icons.Rounded.Stop else Icons.Rounded.RocketLaunch,
                            height = 36.dp,
                            colorStart = if (ovpnActive) p.danger else ovpnOrange,
                            colorEnd = if (ovpnActive) Color(0xFFB91C1C) else Color(0xFFEC4899),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (ovpnActive) {
                                    TunnelOrchestrator.disconnect()
                                } else if (activeOvpnProfile == null) {
                                    val isFaNow = AppRepository.settings.value.language == com.keepconnect.pro.model.AppLanguage.FA
                                    DesktopToastManager.show(
                                        if (isFaNow) "ابتدا پروفایل OpenVPN دریافت یا ایمپورت کنید" else "Fetch or import an OpenVPN (.ovpn) profile first",
                                        error = true
                                    )
                                } else {
                                    TunnelOrchestrator.connectOpenVpn(
                                        activeOvpnProfile,
                                        ovpnOpts.copy(
                                            mode = OpenVpnMode.GAMING,
                                            useWintunDriver = true,
                                            enableFastIoAndBuffers = true,
                                            mtuSize = 1360
                                        )
                                    )
                                }
                            }
                        )
                        SculptedButton(
                            text = tr("دریافت ۱-کلیک", "Fetch"),
                            icon = Icons.Rounded.CloudDownload,
                            loading = fetchingOvpnGaming,
                            height = 36.dp,
                            colorStart = p.accentCyan,
                            colorEnd = Color(0xFF0284C7),
                            onClick = {
                                if (!fetchingOvpnGaming) {
                                    fetchingOvpnGaming = true
                                    scope.launch {
                                        val port = if (TunnelOrchestrator.isConnected) tunnelLive.localSocksPort else 0
                                        val res = SubscriptionAndVipManager.fetchDirectFromDomain("openvpn", port)
                                        fetchingOvpnGaming = false
                                        DesktopToastManager.show(res.message, error = !res.success)
                                    }
                                }
                            }
                        )
                        SculptedButton(
                            text = ".ovpn",
                            icon = Icons.Rounded.UploadFile,
                            height = 36.dp,
                            colorStart = Color(0xFF64748B),
                            colorEnd = Color(0xFF475569),
                            onClick = {
                                val fd = java.awt.FileDialog(null as java.awt.Frame?, "Import Gaming .ovpn Profile", java.awt.FileDialog.LOAD)
                                fd.file = "*.ovpn"
                                fd.isVisible = true
                                if (fd.directory != null && fd.file != null) {
                                    val f = java.io.File(fd.directory, fd.file)
                                    val txt = runCatching { f.readText(Charsets.UTF_8) }.getOrNull().orEmpty()
                                    val n = AppRepository.importConfigsFromText("# name: ${f.nameWithoutExtension}\n$txt", "OpenVPN Gaming")
                                    DesktopToastManager.show(if (n > 0) "Imported ${f.name}" else "Invalid .ovpn file", error = n == 0)
                                }
                            }
                        )
                    }
                }

                // Pillar 3: Smart Game DNS Booster
                Sculpted3DCard(accent = p.emerald) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.Dns, contentDescription = null, tint = p.emerald, modifier = Modifier.size(19.dp))
                                Text(tr("سوئیچر هوشمند DNS گیمینگ (ضدتحریم بدون افت پینگ)", "Smart Game DNS Booster"), color = p.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Black)
                            }
                            Text(
                                text = "${tweakStatus.activeAdapterName}: ${tweakStatus.currentDnsSummary}",
                                color = p.accentCyan,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SculptedButton(
                            text = tr("بنچمارک و یافتن سریع‌ترین DNS", "Benchmark All DNS"),
                            icon = Icons.Rounded.Bolt,
                            height = 34.dp,
                            loading = dnsBusy,
                            colorStart = p.emerald,
                            colorEnd = p.accentCyan,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (!dnsBusy) {
                                    dnsBusy = true
                                    scope.launch {
                                        dnsList = GamePingBoosterEngine.benchmarkAllGameDns()
                                        dnsBusy = false
                                        val best = dnsList.firstOrNull { it.pingMs > 0 }
                                        if (best != null) DesktopToastManager.show("Fastest Game DNS: ${best.name} (${best.pingMs}ms)")
                                    }
                                }
                            }
                        )
                        SculptedButton(
                            text = tr("بازگشت به DNS خودکار", "Reset Auto DNS"),
                            icon = Icons.Rounded.Restore,
                            height = 34.dp,
                            colorStart = Color(0xFF64748B),
                            colorEnd = Color(0xFF475569),
                            onClick = {
                                if (!ensureAdminForGameTweak("game_boost_tab")) return@SculptedButton
                                scope.launch {
                                    val (ok, msg) = withContext(Dispatchers.IO) {
                                        WindowsGameOptimizer.restoreAutoDhcpDns(tweakStatus.activeAdapterName)
                                    }
                                    tweakStatus = withContext(Dispatchers.IO) { WindowsGameOptimizer.inspectCurrentStatus() }
                                    DesktopToastManager.show(msg, error = !ok)
                                }
                            }
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        dnsList.forEach { dns ->
                            GameDnsRowItem(
                                preset = dns,
                                onApply = {
                                    if (!ensureAdminForGameTweak("game_boost_tab")) return@GameDnsRowItem
                                    scope.launch {
                                        val (ok, msg) = withContext(Dispatchers.IO) {
                                            WindowsGameOptimizer.applyGamingDnsToAdapter(tweakStatus.activeAdapterName, dns.primary, dns.secondary)
                                        }
                                        tweakStatus = withContext(Dispatchers.IO) { WindowsGameOptimizer.inspectCurrentStatus() }
                                        DesktopToastManager.show(msg, error = !ok)
                                    }
                                }
                            )
                        }
                    }
                }

                // Pillar 4: Windows Gaming Network Optimizer
                Sculpted3DCard(accent = p.accentGold) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Tune, contentDescription = null, tint = p.accentGold, modifier = Modifier.size(20.dp))
                        Text(tr("بهینه‌ساز شبکه ویندوز برای گیم (TCP / QoS Tweaker)", "Windows Gaming Network Optimizer"), color = p.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Black)
                    }

                    Spacer(Modifier.height(10.dp))

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        TweakStatusRow(
                            title = "Disable Nagle Algorithm (TCPNoDelay & TcpAckFrequency)",
                            subtitle = tr("حذف تأخیر بافر TCP ویندوز (کاهش ۴۰ تا ۲۰۰ میلی‌ثانیه لگ پکتی)", "Eliminates Windows delayed-ACK batching lag in online games"),
                            active = tweakStatus.tcpNoDelayOptimized
                        )
                        TweakStatusRow(
                            title = "Disable Network Throttling (NetworkThrottlingIndex = OFF)",
                            subtitle = tr("جلوگیری از محدودسازی پهنای‌باند گیم توسط Multimedia Scheduler ویندوز", "Prevents Windows background multimedia scheduler from throttling packets"),
                            active = tweakStatus.networkThrottlingDisabled
                        )
                    }

                    Spacer(Modifier.height(12.dp))

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SculptedButton(
                            text = tr("اعمال بهینه‌سازی گیمینگ", "Apply Gaming Tweaks"),
                            icon = Icons.Rounded.CheckCircle,
                            colorStart = p.accentGold,
                            colorEnd = Color(0xFFD97706),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (!ensureAdminForGameTweak("game_boost_tab")) return@SculptedButton
                                scope.launch {
                                    val (ok, msg) = withContext(Dispatchers.IO) { WindowsGameOptimizer.applyWindowsGamingNetworkTweaks() }
                                    tweakStatus = withContext(Dispatchers.IO) { WindowsGameOptimizer.inspectCurrentStatus() }
                                    DesktopToastManager.show(msg, error = !ok)
                                }
                            }
                        )
                        SculptedButton(
                            text = tr("بازگردانی پیش‌فرض", "Restore Defaults"),
                            icon = Icons.Rounded.Restore,
                            colorStart = Color(0xFF64748B),
                            colorEnd = Color(0xFF475569),
                            onClick = {
                                if (!ensureAdminForGameTweak("game_boost_tab")) return@SculptedButton
                                scope.launch {
                                    val (ok, msg) = withContext(Dispatchers.IO) { WindowsGameOptimizer.restoreWindowsDefaultNetworkTweaks() }
                                    tweakStatus = withContext(Dispatchers.IO) { WindowsGameOptimizer.inspectCurrentStatus() }
                                    DesktopToastManager.show(msg, error = !ok)
                                }
                            }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    SculptedButton(
                        text = tr("پاکسازی آنی کش DNS ویندوز (Flush DNS)", "Flush Windows DNS Cache Now"),
                        icon = Icons.Rounded.CleaningServices,
                        height = 34.dp,
                        colorStart = p.accentCyan,
                        colorEnd = p.accentTeal,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) { WindowsSystemIntegration.flushWindowsDnsCache() }
                                DesktopToastManager.show(if (ok) "Windows DNS cache flushed!" else "Could not flush DNS", error = !ok)
                            }
                        }
                    )
                }
            }
        }
    }
    VerticalScrollbar(
        adapter = rememberScrollbarAdapter(pageScrollState),
        modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 3.dp, top = 8.dp, bottom = 8.dp)
    )
    }
}

@Composable
private fun GameDnsRowItem(preset: GameDnsPreset, onApply: () -> Unit) {
    val p = LocalKeepPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .background(p.wellBg)
            .border(0.75.dp, p.cardBorder.copy(0.5f), RoundedCornerShape(11.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(preset.name, color = p.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${preset.primary}  /  ${preset.secondary}", color = p.textMuted, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace)
        }
        Text(
            text = if (preset.pingMs > 0) "${preset.pingMs} ms" else preset.tag,
            color = if (preset.pingMs > 0) pingColor(preset.pingMs, p.emerald, p.accentGold, p.danger) else p.accentCyan,
            fontSize = 11.5.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold
        )
        SculptedButton(
            text = tr("اعمال", "Apply"),
            height = 28.dp,
            colorStart = p.emerald,
            colorEnd = Color(0xFF059669),
            onClick = onApply
        )
    }
}

@Composable
private fun TweakStatusRow(title: String, subtitle: String, active: Boolean) {
    val p = LocalKeepPalette.current
    SculptedWell(padding = PaddingValues(10.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(title, color = p.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text(subtitle, color = p.textMuted, fontSize = 10.5.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(if (active) p.emerald else p.textMuted))
                Text(
                    text = if (active) tr("بهینه", "OPTIMIZED") else tr("پیش‌فرض", "DEFAULT"),
                    color = if (active) p.emerald else p.textMuted,
                    fontSize = 10.5.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }
    }
}

@Composable
private fun HudMetricPill(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    val p = LocalKeepPalette.current
    SculptedWell(modifier = modifier, padding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)) {
        Text(label, color = p.textMuted, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
        Text(value, color = accent, fontSize = 15.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun LiveGamePingWaveformChart(historyMs: List<Long>, modifier: Modifier = Modifier) {
    val p = LocalKeepPalette.current
    val maxScale = maxOf(historyMs.maxOrNull() ?: 0L, 120L).toFloat()
    val latest = historyMs.lastOrNull() ?: 0L
    val lineColor = pingColor(latest, p.emerald, p.accentGold, p.danger)

    Box(modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 4f || h <= 4f || historyMs.size < 2) return@Canvas

            for (g in 1..3) {
                val y = h * (g / 4f)
                drawLine(p.cardBorder.copy(0.28f), Offset(0f, y), Offset(w, y), 0.8.dp.toPx())
            }

            val stepX = w / (historyMs.size - 1).toFloat()
            val stroke = Path()
            val fill = Path()
            historyMs.forEachIndexed { idx, v ->
                val x = idx * stepX
                val ratio = (v.toFloat() / maxScale).coerceIn(0f, 1f)
                val y = h - (ratio * h * 0.86f) - (h * 0.05f)
                if (idx == 0) {
                    stroke.moveTo(x, y)
                    fill.moveTo(x, h)
                    fill.lineTo(x, y)
                } else {
                    stroke.lineTo(x, y)
                    fill.lineTo(x, y)
                }
            }
            fill.lineTo(w, h)
            fill.close()

            drawPath(fill, Brush.verticalGradient(listOf(lineColor.copy(0.28f), Color.Transparent)))
            drawPath(stroke, lineColor, style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round))
        }
        Text(
            text = "Max ${maxScale.toInt()} ms",
            color = p.textMuted,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.align(Alignment.TopEnd)
        )
    }
}

private fun pingColor(ms: Long, good: Color, warn: Color, bad: Color): Color = when {
    ms in 1..85 -> good
    ms in 86..165 -> warn
    else -> bad
}
