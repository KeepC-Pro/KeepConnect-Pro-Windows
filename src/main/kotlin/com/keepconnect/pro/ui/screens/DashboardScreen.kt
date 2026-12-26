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
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Public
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
import com.keepconnect.pro.ui.components.DesktopToastManager
import com.keepconnect.pro.ui.components.FlowerOfLifeHeroMedallion
import com.keepconnect.pro.ui.components.LiveTrafficAreaChart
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
    val settings by AppRepository.settings.collectAsState()
    val servers by AppRepository.servers.collectAsState()
    val selectedId by AppRepository.selectedServerId.collectAsState()

    var searchQuery by remember { mutableStateOf("") }
    var isPingingAll by remember { mutableStateOf(false) }
    var isTestingActivePing by remember { mutableStateOf(false) }
    var pingingNodeIds by remember { mutableStateOf<Set<String>>(emptySet()) }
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

                // Connection Mode Selector Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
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
                        onClick = { AppRepository.updateSettings { it.copy(connectionMode = ConnectionMode.TUN_VPN) } }
                    )
                    SculptedChip(
                        label = tr("فقط پورت محلی", "Proxy Port Only"),
                        selected = settings.connectionMode == ConnectionMode.PROXY_ONLY,
                        accent = p.accentAmethyst,
                        onClick = { AppRepository.updateSettings { it.copy(connectionMode = ConnectionMode.PROXY_ONLY) } }
                    )
                }

                if (settings.connectionMode == ConnectionMode.TUN_VPN && !isAdmin) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(p.accentGold.copy(alpha = 0.14f))
                            .border(0.9.dp, p.accentGold.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = tr(
                                "حالت TUN سراسری نیازمند اجرای برنامه با دسترسی Administrator است.",
                                "Full Windows TUN VPN requires Administrator privileges (UAC)."
                            ),
                            color = p.accentGold,
                            fontSize = 11.5.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        SculptedButton(
                            text = tr("اجرا با Admin", "Elevate UAC"),
                            icon = Icons.Rounded.Bolt,
                            colorStart = p.accentGold,
                            colorEnd = Color(0xFFD97706),
                            height = 32.dp,
                            onClick = {
                                val ok = WindowsSystemIntegration.relaunchAsAdmin()
                                if (!ok) DesktopToastManager.show("Run app as Administrator from right-click menu", error = true)
                            }
                        )
                    }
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

            // 3. Live Local IP & Exit IP Card
            Sculpted3DCard(accent = p.accentAmethyst) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    // Live Local Network IPv4 Row
                    val primaryLocalIp = localLanIps.firstOrNull() ?: "127.0.0.1"
                    val extraLocalIps = localLanIps.drop(1)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(p.wellBg)
                            .border(0.8.dp, p.emerald.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                            .clickable {
                                clipboard.setText(AnnotatedString(primaryLocalIp))
                                DesktopToastManager.show("Copied Local IP: $primaryLocalIp")
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SectionIconBadge(icon = Icons.Rounded.Lan, accent = p.emerald, size = 32.dp, iconSize = 18.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(p.emerald)
                                )
                                Text(
                                    text = tr("آی‌پی محلی زنده (Local IP):", "Live Local IP:"),
                                    color = p.textMuted,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = primaryLocalIp,
                                    color = p.emerald,
                                    fontSize = 13.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Black
                                )
                            }
                            Text(
                                text = buildString {
                                    append("SOCKS5 127.0.0.1:${settings.localSocksPort}  |  HTTP 127.0.0.1:${settings.localHttpPort}")
                                    if (extraLocalIps.isNotEmpty()) append("  |  Other: ${extraLocalIps.joinToString(", ")}")
                                },
                                color = p.textMuted,
                                fontSize = 10.8.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        IconButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(primaryLocalIp))
                                DesktopToastManager.show("Copied Local IP: $primaryLocalIp")
                            },
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy Local IP", tint = p.emerald, modifier = Modifier.size(16.dp))
                        }
                    }

                    // Tunnel Exit IP & Geo Location Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SectionIconBadge(icon = Icons.Rounded.Public, accent = p.accentAmethyst, size = 34.dp, iconSize = 19.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (live.exitIp.isNotBlank()) {
                                    "${GeoAndQrUtils.countryCodeToFlag(live.exitCountryCode)} ${live.exitIp}  •  ${live.exitLocation}"
                                } else {
                                    tr("آی‌پی خروجی پس از اتصال نمایش داده می‌شود", "Exit IP & Location appear once connected")
                                },
                                color = p.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                            if (live.exitIsp.isNotBlank()) {
                                Text(
                                    text = live.exitIsp,
                                    color = p.textMuted,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                        IconButton(onClick = {
                            val toCopy = live.exitIp.ifBlank { "http://127.0.0.1:${settings.localHttpPort}" }
                            clipboard.setText(AnnotatedString(toCopy))
                            DesktopToastManager.show("Copied $toCopy")
                        }) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy Exit IP", tint = p.accentCyan, modifier = Modifier.size(18.dp))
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
                            Text(
                                text = GeoAndQrUtils.countryCodeToFlag(node.countryCode),
                                fontSize = 18.sp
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
