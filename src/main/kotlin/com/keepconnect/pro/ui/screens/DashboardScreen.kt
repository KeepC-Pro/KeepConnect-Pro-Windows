package com.keepconnect.pro.ui.screens

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.keepconnect.pro.engine.TunnelOrchestrator
import com.keepconnect.pro.model.ConnectionMode
import com.keepconnect.pro.model.ConnectionStatus
import com.keepconnect.pro.platform.GeoAndQrUtils
import com.keepconnect.pro.platform.WindowsSystemIntegration
import com.keepconnect.pro.scanner.PingAndSpeedTester
import com.keepconnect.pro.storage.AppRepository
import com.keepconnect.pro.ui.components.CountryFlagIcon
import com.keepconnect.pro.ui.components.DesktopToastManager
import com.keepconnect.pro.ui.components.DraggableHorizontalRow
import com.keepconnect.pro.ui.components.FlowerOfLifeHeroMedallion
import com.keepconnect.pro.ui.components.LiveTrafficAreaChart
import com.keepconnect.pro.ui.components.ProConfigEditorDialog
import com.keepconnect.pro.ui.components.ProtocolBadge
import com.keepconnect.pro.ui.components.Sculpted3DCard
import com.keepconnect.pro.ui.components.SculptedButton
import com.keepconnect.pro.ui.components.SculptedChip
import com.keepconnect.pro.ui.components.SculptedWell
import com.keepconnect.pro.ui.components.SectionIconBadge
import com.keepconnect.pro.ui.theme.LocalKeepPalette
import com.keepconnect.pro.ui.theme.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DashboardScreen() {
    val p = LocalKeepPalette.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    val live by TunnelOrchestrator.liveState.collectAsState()
    val directIsp by TunnelOrchestrator.directIsp.collectAsState()
    val settings by AppRepository.settings.collectAsState()
    val servers by AppRepository.servers.collectAsState()
    val selectedId by AppRepository.selectedServerId.collectAsState()

    var searchQuery by remember { mutableStateOf("") }
    var isPingingAll by remember { mutableStateOf(false) }
    var isTestingActivePing by remember { mutableStateOf(false) }
    var pingingNodeIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var editingNode by remember { mutableStateOf<com.keepconnect.pro.model.ServerNode?>(null) }
    var localLanIps by remember { mutableStateOf<List<String>>(emptyList()) }
    var elapsedSeconds by remember { mutableStateOf(0L) }
    val isAdmin = remember { WindowsSystemIntegration.isRunningAsAdmin() }

    // Live Local LAN IPv4 polling (updates automatically when Wi-Fi / Ethernet / VPN adapter changes)
    LaunchedEffect(Unit) {
        while (true) {
            val ips = withContext(Dispatchers.IO) { WindowsSystemIntegration.detectLanIpv4Addresses() }
            localLanIps = ips
            delay(5000L)
        }
    }

    LaunchedEffect(live.status, live.connectedSinceMs) {
        if (live.status == ConnectionStatus.CONNECTED && live.connectedSinceMs > 0L) {
            while (true) {
                elapsedSeconds = ((System.currentTimeMillis() - live.connectedSinceMs) / 1000L).coerceAtLeast(0L)
                delay(1000L)
            }
        } else {
            elapsedSeconds = 0L
        }
    }

    val selectedServer = servers.firstOrNull { it.id == selectedId } ?: servers.firstOrNull()
    val filteredServers = remember(servers, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) servers
        else servers.filter {
            it.name.lowercase().contains(q) ||
                it.protocol.lowercase().contains(q) ||
                it.address.lowercase().contains(q) ||
                it.countryCode.lowercase().contains(q)
        }
    }

    val leftScrollState = rememberScrollState()
    val serversListState = rememberLazyListState()

    Row(
        modifier = Modifier.fillMaxSize().padding(18.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // ==================== LEFT HERO COLUMN ====================
        Box(modifier = Modifier.weight(1.18f).fillMaxHeight()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(leftScrollState)
                    .padding(end = 10.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
            // 1. Hero Connect Medallion Deck
            Sculpted3DCard(
                accent = if (live.status == ConnectionStatus.CONNECTED) p.emerald else p.accentCyan,
                selected = live.status == ConnectionStatus.CONNECTED
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    FlowerOfLifeHeroMedallion(
                        status = live.status,
                        onClick = { TunnelOrchestrator.toggleConnection() },
                        size = 178.dp
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val statusTitle = when (live.status) {
                            ConnectionStatus.CONNECTED -> tr("متصل و ایمن", "CONNECTED & PROTECTED")
                            ConnectionStatus.CONNECTING -> tr("در حال برقراری اتصال...", "CONNECTING...")
                            ConnectionStatus.DISCONNECTING -> tr("در حال قطع اتصال...", "DISCONNECTING...")
                            ConnectionStatus.ERROR -> tr("خطا در اتصال", "CONNECTION ERROR")
                            ConnectionStatus.DISCONNECTED -> tr("آماده اتصال", "READY TO CONNECT")
                        }
                        val statusColor = when (live.status) {
                            ConnectionStatus.CONNECTED -> p.emerald
                            ConnectionStatus.CONNECTING, ConnectionStatus.DISCONNECTING -> p.accentGold
                            ConnectionStatus.ERROR -> p.danger
                            ConnectionStatus.DISCONNECTED -> p.accentCyan
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(statusColor)
                            )
                            Text(
                                text = statusTitle,
                                color = statusColor,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Black
                            )
                        }

                        // Active / Selected Config Pill — Click to test real live ping immediately!
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(p.wellBg)
                                .border(
                                    0.85.dp,
                                    if (live.status == ConnectionStatus.CONNECTED) p.emerald.copy(alpha = 0.55f) else p.cardBorder.copy(alpha = 0.5f),
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable(enabled = selectedServer != null && !isTestingActivePing) {
                                    val srv = selectedServer ?: return@clickable
                                    isTestingActivePing = true
                                    scope.launch {
                                        val ms = if (live.status == ConnectionStatus.CONNECTED && live.activeServer?.id == srv.id) {
                                            TunnelOrchestrator.retestActiveConnectionLatency().toInt()
                                        } else {
                                            val r = PingAndSpeedTester.pingSingleServer(srv)
                                            AppRepository.updateServerPing(srv.id, r)
                                            r
                                        }
                                        isTestingActivePing = false
                                        DesktopToastManager.show(
                                            if (ms > 0) "${srv.name}: ${ms} ms" else "${srv.name}: Timeout",
                                            error = ms <= 0
                                        )
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = selectedServer?.name ?: tr("هیچ سروری انتخاب نشده است", "No server selected"),
                                color = p.textPrimary,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            val shownMs = if (live.status == ConnectionStatus.CONNECTED && live.liveLatencyMs > 0L) {
                                live.liveLatencyMs.toInt()
                            } else {
                                selectedServer?.pingMs ?: -1
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Rounded.Speed, contentDescription = "Ping", tint = p.accentCyan, modifier = Modifier.size(14.dp))
                                Text(
                                    text = when {
                                        isTestingActivePing -> "..."
                                        shownMs > 0 -> "${shownMs}ms"
                                        shownMs == -2 -> "Fail"
                                        else -> tr("پینگ", "Ping")
                                    },
                                    color = when {
                                        isTestingActivePing -> p.accentGold
                                        shownMs in 1..200 -> p.emerald
                                        shownMs > 200 -> p.accentGold
                                        shownMs == -2 -> p.danger
                                        else -> p.accentCyan
                                    },
                                    fontSize = 11.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (selectedServer != null) {
                                ProtocolBadge(selectedServer.protocol)
                            }
                            if (live.status == ConnectionStatus.CONNECTED) {
                                ProtocolBadge(live.activeEngineName)
                                Text(
                                    text = formatDuration(elapsedSeconds),
                                    color = p.accentGold,
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        if (live.statusMessage.isNotBlank()) {
                            Text(
                                text = live.statusMessage,
                                color = if (live.status == ConnectionStatus.ERROR) p.danger else p.textMuted,
                                fontSize = 11.5.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SculptedButton(
                                text = if (live.status == ConnectionStatus.CONNECTED || live.status == ConnectionStatus.CONNECTING) {
                                    tr("قطع اتصال", "Disconnect")
                                } else {
                                    tr("اتصال سریع", "Connect")
                                },
                                colorStart = if (live.status == ConnectionStatus.CONNECTED) p.danger else p.accentCyan,
                                colorEnd = if (live.status == ConnectionStatus.CONNECTED) Color(0xFFB91C1C) else p.emerald,
                                loading = live.status == ConnectionStatus.CONNECTING,
                                onClick = { TunnelOrchestrator.toggleConnection() },
                                modifier = Modifier.weight(1f)
                            )
                            SculptedButton(
                                text = tr("سرور بعدی", "Next"),
                                icon = Icons.Rounded.SwapHoriz,
                                colorStart = p.accentAmethyst,
                                colorEnd = Color(0xFF6366F1),
                                onClick = { TunnelOrchestrator.switchToNextServer() }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                // Connection Mode Selector Row (Draggable Horizontal Scroll on Narrow Windows)
                DraggableHorizontalRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = tr("حالت اتصال:", "Mode:"),
                        color = p.textMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    SculptedChip(
                        label = tr("پروکسی سیستم ویندوز", "Windows System Proxy"),
                        selected = settings.connectionMode == ConnectionMode.SYSTEM_PROXY,
                        onClick = { AppRepository.updateSettings { it.copy(connectionMode = ConnectionMode.SYSTEM_PROXY) } }
                    )
                    SculptedChip(
                        label = tr("VPN سراسری (TUN)", "Full TUN VPN"),
                        selected = settings.connectionMode == ConnectionMode.TUN_VPN,
                        accent = p.accentGold,
                        onClick = {
                            if (isAdmin) {
                                AppRepository.updateSettings { it.copy(connectionMode = ConnectionMode.TUN_VPN) }
                            } else {
                                // Seamlessly close current window and reopen directly in Full TUN mode (no duplicate window!)
                                val ok = WindowsSystemIntegration.relaunchElevatedAndExit("mode_tun") {
                                    TunnelOrchestrator.shutdownSynchronouslyOnExit()
                                }
                                if (!ok) {
                                    DesktopToastManager.show(
                                        "Administrator permission is needed for Full TUN mode",
                                        error = true
                                    )
                                }
                            }
                        }
                    )
                    SculptedChip(
                        label = tr("فقط پورت محلی", "Proxy Port Only"),
                        selected = settings.connectionMode == ConnectionMode.PROXY_ONLY,
                        accent = p.accentAmethyst,
                        onClick = { AppRepository.updateSettings { it.copy(connectionMode = ConnectionMode.PROXY_ONLY) } }
                    )
                }
            }

            // 2. Live Speed & Dual-Wave Traffic Chart Card
            Sculpted3DCard(accent = p.accentCyan) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionIconBadge(icon = Icons.Rounded.ShowChart, accent = p.accentCyan, size = 28.dp, iconSize = 16.dp)
                        Text(
                            text = tr("ترافیک و سرعت لحظه‌ای", "Real-Time Traffic Telemetry"),
                            color = p.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text(
                            text = "↓ ${GeoAndQrUtils.formatSpeed(live.downloadSpeedBps)}",
                            color = p.accentCyan,
                            fontSize = 12.5.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "↑ ${GeoAndQrUtils.formatSpeed(live.uploadSpeedBps)}",
                            color = p.accentGold,
                            fontSize = 12.5.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                SculptedWell(modifier = Modifier.fillMaxWidth().height(138.dp), padding = PaddingValues(8.dp)) {
                    LiveTrafficAreaChart(
                        downloadHistoryBps = live.downloadHistoryBps,
                        uploadHistoryBps = live.uploadHistoryBps,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TelemetryStatTile(
                        label = tr("کل دانلود نشست", "Session Down"),
                        value = GeoAndQrUtils.formatBytes(live.sessionDownloadBytes),
                        accent = p.accentCyan,
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryStatTile(
                        label = tr("کل آپلود نشست", "Session Up"),
                        value = GeoAndQrUtils.formatBytes(live.sessionUploadBytes),
                        accent = p.accentGold,
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryStatTile(
                        label = tr("تأخیر واقعی (کلیک برای تست)", "Real Delay (Click)"),
                        value = if (isTestingActivePing) "..." else if (live.liveLatencyMs > 0) "${live.liveLatencyMs} ms" else "--",
                        accent = p.emerald,
                        onClick = if (live.status == ConnectionStatus.CONNECTED && !isTestingActivePing) {
                            {
                                isTestingActivePing = true
                                scope.launch {
                                    val ms = TunnelOrchestrator.retestActiveConnectionLatency()
                                    isTestingActivePing = false
                                    DesktopToastManager.show(
                                        if (ms > 0L) "Live tunnel delay: ${ms} ms" else "Live delay probe failed",
                                        error = ms <= 0L
                                    )
                                }
                            }
                        } else null,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 3. Dedicated Network & ISP Identity Card (Direct ISP, IP ISP, Exit IP & Exit ISP + Local LAN IP)
            Sculpted3DCard(accent = p.accentAmethyst) {
                val primaryLocalIp = localLanIps.firstOrNull() ?: "127.0.0.1"
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SectionIconBadge(icon = Icons.Rounded.Public, accent = p.accentAmethyst, size = 30.dp, iconSize = 17.dp)
                            Column {
                                Text(
                                    text = tr("اطلاعات دقیق ISP، آی‌پی مستقیم و خروجی", "ISP, Direct IP ISP & Exit IP Identity"),
                                    color = p.textPrimary,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Black
                                )
                                Text(
                                    text = "Local LAN: $primaryLocalIp  •  SOCKS5 :${settings.localSocksPort}  •  HTTP :${settings.localHttpPort}",
                                    color = p.textMuted,
                                    fontSize = 10.5.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                TunnelOrchestrator.refreshDirectIspInfoAsync()
                                if (live.status == ConnectionStatus.CONNECTED) {
                                    scope.launch { TunnelOrchestrator.retestActiveConnectionLatency() }
                                }
                                DesktopToastManager.show("Refreshing ISP & IP info...")
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh ISP", tint = p.accentCyan, modifier = Modifier.size(18.dp))
                        }
                    }

                    // 3-Tile Structured Identity Grid: (1) ISP  |  (2) IP ISP  |  (3) Exit IP & Exit ISP
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Tile 1: Direct ISP Name & Location
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(11.dp))
                                .background(p.wellBg)
                                .border(0.85.dp, p.accentCyan.copy(alpha = 0.45f), RoundedCornerShape(11.dp))
                                .clickable {
                                    val txt = directIsp.directIsp.ifBlank { "Unknown" }
                                    clipboard.setText(AnnotatedString(txt))
                                    DesktopToastManager.show("Copied ISP: $txt")
                                }
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Icon(Icons.Rounded.Router, contentDescription = null, tint = p.accentCyan, modifier = Modifier.size(14.dp))
                                Text(tr("سرویس‌دهنده (ISP)", "ISP"), color = p.accentCyan, fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold)
                            }
                            Text(
                                text = when {
                                    directIsp.isLoading && directIsp.directIsp.isBlank() -> "..."
                                    directIsp.directIsp.isNotBlank() -> directIsp.directIsp
                                    else -> "--"
                                },
                                color = p.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                if (directIsp.directCountryCode.isNotBlank()) {
                                    CountryFlagIcon(countryCode = directIsp.directCountryCode, width = 18.dp, height = 13.dp, cornerRadius = 3.dp)
                                }
                                Text(
                                    text = if (directIsp.directLocation.isNotBlank()) {
                                        directIsp.directLocation
                                    } else tr("مستقیم (بدون VPN)", "Direct Line"),
                                    color = p.textMuted,
                                    fontSize = 10.2.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // Tile 2: Direct IP ISP (Your Public IP)
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(11.dp))
                                .background(p.wellBg)
                                .border(0.85.dp, p.accentGold.copy(alpha = 0.45f), RoundedCornerShape(11.dp))
                                .clickable {
                                    val txt = directIsp.directIp.ifBlank { primaryLocalIp }
                                    clipboard.setText(AnnotatedString(txt))
                                    DesktopToastManager.show("Copied IP ISP: $txt")
                                }
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Icon(Icons.Rounded.Lan, contentDescription = null, tint = p.accentGold, modifier = Modifier.size(14.dp))
                                Text(tr("آی‌پی مستقیم (IP ISP)", "IP ISP"), color = p.accentGold, fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold)
                            }
                            Text(
                                text = when {
                                    directIsp.isLoading && directIsp.directIp.isBlank() -> "..."
                                    directIsp.directIp.isNotBlank() -> directIsp.directIp
                                    else -> "--"
                                },
                                color = p.textPrimary,
                                fontSize = 12.2.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "LAN: $primaryLocalIp",
                                color = p.textMuted,
                                fontSize = 10.2.sp,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Row 2: Dedicated Exit IP & Exit IP ISP Box (Highlighted in Emerald when VPN Connected!)
                    val hasExit = live.exitIp.isNotBlank() && live.status == ConnectionStatus.CONNECTED
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(11.dp))
                            .background(if (hasExit) p.emerald.copy(alpha = 0.09f) else p.wellBg)
                            .border(
                                0.9.dp,
                                if (hasExit) p.emerald.copy(alpha = 0.55f) else p.cardBorder.copy(alpha = 0.5f),
                                RoundedCornerShape(11.dp)
                            )
                            .clickable {
                                if (hasExit) {
                                    val copyTxt = "${live.exitIp} (${live.exitIsp})"
                                    clipboard.setText(AnnotatedString(copyTxt))
                                    DesktopToastManager.show("Copied Exit IP: $copyTxt")
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(if (hasExit) p.emerald else p.textMuted.copy(alpha = 0.45f))
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = tr("خروجی VPN (Exit IP & Exit IP ISP)", "VPN Exit IP & Exit IP ISP"),
                                    color = if (hasExit) p.emerald else p.textMuted,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (hasExit) {
                                        CountryFlagIcon(countryCode = live.exitCountryCode, width = 20.dp, height = 14.dp, cornerRadius = 3.dp)
                                    }
                                    Text(
                                        text = if (hasExit) {
                                            "${live.exitIp}  •  ${live.exitLocation}"
                                        } else {
                                            tr("پس از اتصال به VPN نمایش داده می‌شود", "Appears automatically once connected")
                                        },
                                        color = p.textPrimary,
                                        fontSize = 12.5.sp,
                                        fontFamily = if (hasExit) FontFamily.Monospace else FontFamily.Default,
                                        fontWeight = FontWeight.Black,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = if (hasExit) {
                                        "Exit ISP: ${live.exitIsp.ifBlank { "Verified Tunnel Exit" }}"
                                    } else {
                                        "Exit ISP: --"
                                    },
                                    color = p.textMuted,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (hasExit) {
                            IconButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(live.exitIp))
                                    DesktopToastManager.show("Copied Exit IP: ${live.exitIp}")
                                },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy Exit IP", tint = p.emerald, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
            }
            VerticalScrollbar(
                adapter = rememberScrollbarAdapter(leftScrollState),
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
            )
        }

        // ==================== RIGHT QUICK SERVER PANEL ====================
        Sculpted3DCard(
            accent = p.accentGold,
            modifier = Modifier.weight(0.82f).fillMaxHeight()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionIconBadge(icon = Icons.Rounded.Dns, accent = p.accentGold, size = 28.dp, iconSize = 16.dp)
                    Text(
                        text = tr("انتخاب سریع سرور (${servers.size})", "Quick Servers (${servers.size})"),
                        color = p.textPrimary,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Black
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SculptedButton(
                        text = tr("کلیپ‌بورد", "Paste"),
                        icon = Icons.Rounded.ContentPaste,
                        height = 32.dp,
                        colorStart = p.accentAmethyst,
                        colorEnd = Color(0xFF6366F1),
                        onClick = {
                            val text = clipboard.getText()?.text.orEmpty()
                            val count = AppRepository.importConfigsFromText(text, "Clipboard")
                            if (count > 0) DesktopToastManager.show("Imported $count server(s) from clipboard")
                            else DesktopToastManager.show("No valid VPN config found in clipboard", error = true)
                        }
                    )
                    SculptedButton(
                        text = tr("تست پینگ", "Ping All"),
                        icon = Icons.Rounded.Speed,
                        height = 32.dp,
                        loading = isPingingAll,
                        onClick = {
                            if (!isPingingAll && servers.isNotEmpty()) {
                                isPingingAll = true
                                scope.launch {
                                    PingAndSpeedTester.pingAllServersBatch(servers)
                                    AppRepository.sortServersByPing()
                                    isPingingAll = false
                                    DesktopToastManager.show("Latency test complete & sorted")
                                }
                            }
                        }
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(tr("جستجو نام، پروتکل یا کشور...", "Search name, protocol, country..."), fontSize = 12.sp) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = p.accentCyan,
                    unfocusedBorderColor = p.cardBorder,
                    focusedTextColor = p.textPrimary,
                    unfocusedTextColor = p.textPrimary
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(10.dp))

            Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = serversListState,
                    modifier = Modifier.fillMaxSize().padding(end = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filteredServers, key = { it.id }) { node ->
                        val isSel = node.id == selectedId
                        val isActiveConnected = isSel && live.status == ConnectionStatus.CONNECTED
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(13.dp))
                                .background(if (isSel) p.cardSelectedTop else p.wellBg)
                                .border(
                                    width = if (isSel) 1.2.dp else 0.7.dp,
                                    color = when {
                                        isActiveConnected -> p.emerald
                                        isSel -> p.accentCyan
                                        else -> p.cardBorder.copy(alpha = 0.5f)
                                    },
                                    shape = RoundedCornerShape(13.dp)
                                )
                                .clickable {
                                    AppRepository.selectServer(node.id)
                                    if (live.status == ConnectionStatus.CONNECTED) {
                                        TunnelOrchestrator.connect(node)
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CountryFlagIcon(
                                countryCode = node.countryCode,
                                width = 26.dp,
                                height = 18.dp,
                                cornerRadius = 4.dp
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = node.name,
                                    color = p.textPrimary,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(3.dp))
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    ProtocolBadge(node.protocol)
                                    Text(
                                        text = if (node.isExportProtected) tr("محافظت‌شده", "Protected") else "${node.address}:${node.port}",
                                        color = p.textMuted,
                                        fontSize = 10.5.sp,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            val isNodePinging = pingingNodeIds.contains(node.id)
                            val pingColor = when {
                                isNodePinging -> p.accentCyan
                                node.pingMs in 1..180 -> p.emerald
                                node.pingMs in 181..420 -> p.accentGold
                                node.pingMs > 420 -> Color(0xFFF97316)
                                node.pingMs == -2 -> p.danger
                                else -> p.textMuted
                            }
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(pingColor.copy(alpha = 0.14f))
                                    .border(0.75.dp, pingColor.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                                    .clickable(enabled = !isNodePinging) {
                                        pingingNodeIds = pingingNodeIds + node.id
                                        scope.launch {
                                            val ms = if (isActiveConnected) {
                                                TunnelOrchestrator.retestActiveConnectionLatency().toInt()
                                            } else {
                                                val r = PingAndSpeedTester.pingSingleServer(node)
                                                AppRepository.updateServerPing(node.id, r)
                                                r
                                            }
                                            pingingNodeIds = pingingNodeIds - node.id
                                            DesktopToastManager.show(
                                                if (ms > 0) "${node.name}: ${ms} ms" else "${node.name}: Timeout",
                                                error = ms <= 0
                                            )
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = when {
                                        isNodePinging -> "..."
                                        node.pingMs > 0 -> "${node.pingMs}ms"
                                        node.pingMs == -2 -> "Fail"
                                        else -> "Ping"
                                    },
                                    color = pingColor,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            if (!node.isExportProtected) {
                                IconButton(
                                    onClick = { editingNode = node },
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Edit,
                                        contentDescription = "Edit Config",
                                        tint = p.accentAmethyst,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }

                            IconButton(
                                onClick = { AppRepository.toggleFavorite(node.id) },
                                modifier = Modifier.size(26.dp)
                            ) {
                                Icon(
                                    imageVector = if (node.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                                    contentDescription = "Fav",
                                    tint = if (node.isFavorite) p.accentGold else p.textMuted,
                                    modifier = Modifier.size(17.dp)
                                )
                            }

                            IconButton(
                                onClick = {
                                    if (isActiveConnected) {
                                        TunnelOrchestrator.disconnect()
                                    }
                                    AppRepository.deleteServer(node.id)
                                    DesktopToastManager.show("Deleted ${node.name}")
                                },
                                modifier = Modifier.size(26.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Delete,
                                    contentDescription = "Delete Config",
                                    tint = p.danger.copy(alpha = 0.85f),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
                VerticalScrollbar(
                    adapter = rememberScrollbarAdapter(serversListState),
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                )
            }
        }
    }

    editingNode?.let { srv ->
        ProConfigEditorDialog(
            server = srv,
            onDismiss = { editingNode = null },
            onSave = { updated ->
                AppRepository.addOrUpdateServer(updated)
                if (TunnelOrchestrator.isConnected && live.activeServer?.id == updated.id) {
                    TunnelOrchestrator.connect(updated)
                }
                DesktopToastManager.show("Config saved: ${updated.name}")
                editingNode = null
            }
        )
    }
}

@Composable
private fun TelemetryStatTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val p = LocalKeepPalette.current
    SculptedWell(
        modifier = modifier.then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        padding = PaddingValues(10.dp)
    ) {
        Text(label, color = p.textMuted, fontSize = 10.5.sp)
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            color = accent,
            fontSize = 14.sp,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = FontFamily.Monospace
        )
    }
}

private fun formatDuration(totalSec: Long): String {
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return String.format(java.util.Locale.US, "%02d:%02d:%02d", h, m, s)
}
