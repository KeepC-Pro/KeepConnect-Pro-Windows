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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.keepconnect.pro.engine.OpenVpnEngine
import com.keepconnect.pro.engine.OpenVpnGamingRouting
import com.keepconnect.pro.engine.OpenVpnMode
import com.keepconnect.pro.engine.SubscriptionAndVipManager
import com.keepconnect.pro.engine.TunnelOrchestrator
import com.keepconnect.pro.engine.WindowsNativeCoreManager
import com.keepconnect.pro.model.ConnectionStatus
import com.keepconnect.pro.platform.WindowsSystemIntegration
import com.keepconnect.pro.scanner.PingAndSpeedTester
import com.keepconnect.pro.storage.AppRepository
import com.keepconnect.pro.ui.components.DesktopToastManager
import com.keepconnect.pro.ui.components.OpenVpnBrandIcon
import com.keepconnect.pro.ui.components.Sculpted3DCard
import com.keepconnect.pro.ui.components.SculptedButton
import com.keepconnect.pro.ui.components.SculptedChip
import com.keepconnect.pro.ui.components.SculptedSettingRow
import com.keepconnect.pro.ui.components.SectionHeaderRow
import com.keepconnect.pro.ui.theme.LocalKeepPalette
import com.keepconnect.pro.ui.theme.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

@Composable
fun OpenVpnStudioScreen() {
    val p = LocalKeepPalette.current
    val scope = rememberCoroutineScope()
    val servers by AppRepository.servers.collectAsState()
    val tunnelLive by TunnelOrchestrator.liveState.collectAsState()
    val ovpnLive by OpenVpnEngine.liveState.collectAsState()
    val ovpnOpts by OpenVpnEngine.options.collectAsState()
    val coresMap by WindowsNativeCoreManager.cores.collectAsState()

    val isAdmin = remember { WindowsSystemIntegration.isRunningAsAdmin() }
    val ovpnCore = coresMap["openvpn"]
    val ovpnInstalled = ovpnCore?.installed == true
    val ovpnServers = remember(servers) {
        servers.filter { it.protocol.equals("OPENVPN", true) || it.protocol.equals("OVPN", true) }
    }

    var rawPasteText by remember { mutableStateOf("") }
    var isFetchingDomain by remember { mutableStateOf(false) }
    var isInstallingCore by remember { mutableStateOf(false) }
    var pingingId by remember { mutableStateOf<String?>(null) }

    val ovpnOrange = Color(0xFFEA580C)
    val isOvpnConnected = ovpnLive.running ||
        (tunnelLive.status == ConnectionStatus.CONNECTED && tunnelLive.activeEngineName.startsWith("OPENVPN", true))

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // ==================== HEADER STATUS CARD (BOXED LED PILLS) ====================
        Sculpted3DCard(accent = ovpnOrange, padding = PaddingValues(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OpenVpnBrandIcon(size = 40.dp)
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            text = tr("استودیو اختصاصی OpenVPN (تونلینگ مجزا و گیمینگ)", "OpenVPN Studio — Standalone Tunneling & Gaming"),
                            color = p.textPrimary,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OvpnLedPill(
                                label = if (ovpnInstalled) "OpenVPN ${ovpnCore?.version ?: "2.6"} • Wintun" else tr("هسته نصب نشده", "Core Missing"),
                                color = if (ovpnInstalled) p.emerald else p.accentGold,
                                active = ovpnInstalled
                            )
                            OvpnLedPill(
                                label = if (isAdmin) "Admin • Wintun OK" else tr("نیاز به Admin (UAC)", "Admin Needed"),
                                color = if (isAdmin) p.accentCyan else p.accentGold,
                                active = isAdmin
                            )
                            OvpnLedPill(
                                label = if (isOvpnConnected) {
                                    val ipPart = ovpnLive.assignedTunIp.takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
                                    "${ovpnLive.mode.key}$ipPart"
                                } else tr("آماده اتصال", "Idle"),
                                color = if (isOvpnConnected) p.emerald else p.textMuted,
                                active = isOvpnConnected
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!ovpnInstalled) {
                        SculptedButton(
                            text = tr("نصب OpenVPN + Wintun", "Install OpenVPN"),
                            icon = Icons.Rounded.Download,
                            loading = isInstallingCore || ovpnCore?.isDownloading == true,
                            height = 36.dp,
                            colorStart = p.emerald,
                            colorEnd = p.accentCyan,
                            onClick = {
                                if (!isInstallingCore) {
                                    isInstallingCore = true
                                    scope.launch {
                                        val port = if (TunnelOrchestrator.isConnected) tunnelLive.localSocksPort else 0
                                        val ok = WindowsNativeCoreManager.installOrUpdateCore("openvpn", port)
                                        isInstallingCore = false
                                        DesktopToastManager.show(
                                            if (ok) "OpenVPN 2.6 + Wintun installed!" else "OpenVPN install failed",
                                            error = !ok
                                        )
                                    }
                                }
                            }
                        )
                    }
                    if (!isAdmin) {
                        SculptedButton(
                            text = tr("اجرا با Admin", "Elevate UAC"),
                            icon = Icons.Rounded.AdminPanelSettings,
                            height = 36.dp,
                            colorStart = p.accentGold,
                            colorEnd = Color(0xFFD97706),
                            onClick = {
                                if (!WindowsSystemIntegration.relaunchAsAdmin()) {
                                    DesktopToastManager.show("Right-click KeepConnectPro.exe -> Run as administrator", error = true)
                                }
                            }
                        )
                    }
                    if (isOvpnConnected) {
                        SculptedButton(
                            text = tr("قطع OpenVPN", "Disconnect"),
                            icon = Icons.Rounded.Stop,
                            height = 36.dp,
                            colorStart = p.danger,
                            colorEnd = Color(0xFFB91C1C),
                            onClick = { TunnelOrchestrator.disconnect() }
                        )
                    }
                }
            }
        }

        // ==================== TWO-COLUMN WORKSPACE ====================
        Row(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // LEFT COLUMN: 1-CLICK FETCH, IMPORT .OVPN & PROFILES LIST
            Column(
                modifier = Modifier.weight(1.1f).fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Import & 1-Click Fetch Card
                Sculpted3DCard(accent = ovpnOrange, padding = PaddingValues(14.dp)) {
                    SectionHeaderRow(
                        title = tr("دریافت ۱-کلیک و ورود پروفایل (.ovpn)", "1-Click Fetch & .ovpn Import"),
                        subtitle = SubscriptionAndVipManager.getPrimaryWorkerUrl(),
                        accent = ovpnOrange,
                        customIcon = { OpenVpnBrandIcon(size = 28.dp) }
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SculptedButton(
                            text = if (isFetchingDomain) tr("در حال دریافت...", "Fetching...") else tr("دریافت OpenVPN از دامنه", "Fetch OpenVPN (1-Click)"),
                            icon = Icons.Rounded.CloudDownload,
                            loading = isFetchingDomain,
                            height = 36.dp,
                            colorStart = ovpnOrange,
                            colorEnd = Color(0xFFF59E0B),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (!isFetchingDomain) {
                                    isFetchingDomain = true
                                    scope.launch {
                                        val port = if (TunnelOrchestrator.isConnected) tunnelLive.localSocksPort else 0
                                        val res = SubscriptionAndVipManager.fetchDirectFromDomain("openvpn", port)
                                        isFetchingDomain = false
                                        DesktopToastManager.show(res.message, error = !res.success)
                                    }
                                }
                            }
                        )
                        SculptedButton(
                            text = tr("فایل .ovpn", "Import .ovpn"),
                            icon = Icons.Rounded.UploadFile,
                            height = 36.dp,
                            colorStart = p.accentCyan,
                            colorEnd = Color(0xFF0284C7),
                            onClick = {
                                val fd = FileDialog(null as Frame?, "Select OpenVPN Profile (.ovpn)", FileDialog.LOAD)
                                fd.file = "*.ovpn"
                                fd.isVisible = true
                                if (fd.directory != null && fd.file != null) {
                                    val file = File(fd.directory, fd.file)
                                    val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull().orEmpty()
                                    val withName = "# name: ${file.nameWithoutExtension}\n$text"
                                    val count = AppRepository.importConfigsFromText(withName, "OpenVPN File")
                                    DesktopToastManager.show(
                                        if (count > 0) "Imported ${file.name}" else "Invalid .ovpn file",
                                        error = count == 0
                                    )
                                }
                            }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = rawPasteText,
                            onValueChange = { rawPasteText = it },
                            label = { Text(tr("متن کامل .ovpn یا لینک ovpn:// را اینجا بچسبانید", "Paste .ovpn profile text or ovpn:// URI")) },
                            maxLines = 2,
                            modifier = Modifier.weight(1f)
                        )
                        SculptedButton(
                            text = tr("افزودن", "Add"),
                            icon = Icons.Rounded.FolderOpen,
                            height = 42.dp,
                            colorStart = p.emerald,
                            colorEnd = p.accentCyan,
                            onClick = {
                                val count = AppRepository.importConfigsFromText(rawPasteText, "OpenVPN")
                                if (count > 0) {
                                    rawPasteText = ""
                                    DesktopToastManager.show("Added $count OpenVPN profile(s)")
                                } else {
                                    DesktopToastManager.show("Invalid .ovpn or ovpn:// content", error = true)
                                }
                            }
                        )
                    }
                }

                // Saved OpenVPN Profiles Card
                Sculpted3DCard(
                    accent = p.accentCyan,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) {
                    SectionHeaderRow(
                        title = tr("پروفایل‌های OpenVPN (${ovpnServers.size})", "OpenVPN Profiles (${ovpnServers.size})"),
                        icon = Icons.Rounded.Shield,
                        accent = p.accentCyan
                    )
                    Spacer(Modifier.height(10.dp))
                    if (ovpnServers.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(p.wellBg)
                                .border(0.9.dp, p.cardBorder.copy(0.5f), RoundedCornerShape(12.dp))
                                .padding(16.dp)
                        ) {
                            Text(
                                text = tr(
                                    "هنوز پروفایل OpenVPN اضافه نشده است. روی «دریافت OpenVPN از دامنه» بزنید یا فایل .ovpn خود را وارد کنید.",
                                    "No OpenVPN profiles yet. Click Fetch OpenVPN (1-Click) or import a local .ovpn file."
                                ),
                                color = p.textMuted,
                                fontSize = 12.sp
                            )
                        }
                    } else {
                        val ovpnScroll = rememberScrollState()
                        Box(modifier = Modifier.fillMaxSize()) {
                        Column(
                            modifier = Modifier.fillMaxSize().verticalScroll(ovpnScroll).padding(end = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(9.dp)
                        ) {
                            ovpnServers.forEach { srv ->
                                val isActive = tunnelLive.activeServer?.id == srv.id && isOvpnConnected
                                val isPinging = pingingId == srv.id
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(13.dp))
                                        .background(if (isActive) p.emerald.copy(alpha = 0.09f) else p.wellBg)
                                        .border(
                                            width = if (isActive) 1.2.dp else 0.9.dp,
                                            color = if (isActive) p.emerald.copy(0.65f) else p.cardBorder.copy(0.55f),
                                            shape = RoundedCornerShape(13.dp)
                                        )
                                        .padding(11.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(9.dp)
                                                    .clip(CircleShape)
                                                    .background(if (isActive) p.emerald else ovpnOrange)
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = srv.name,
                                                    color = p.textPrimary,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Black,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "${srv.address}:${srv.port} • ${srv.groupName}",
                                                    color = p.textMuted,
                                                    fontSize = 10.5.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        // Clickable ping badge
                                        val pingText = when {
                                            isPinging -> "..."
                                            srv.pingMs > 0 -> "${srv.pingMs} ms"
                                            srv.pingMs == -2 -> "Timeout"
                                            else -> "Ping"
                                        }
                                        val pingCol = when {
                                            srv.pingMs in 1..150 -> p.emerald
                                            srv.pingMs in 151..350 -> p.accentGold
                                            srv.pingMs == -2 -> p.danger
                                            else -> p.accentCyan
                                        }
                                        OvpnLedPill(
                                            label = pingText,
                                            color = pingCol,
                                            active = srv.pingMs > 0,
                                            modifier = Modifier.clickable {
                                                if (pingingId == null) {
                                                    pingingId = srv.id
                                                    scope.launch {
                                                        val ms = PingAndSpeedTester.pingSingleServer(srv)
                                                        AppRepository.updateServerPing(srv.id, ms)
                                                        pingingId = null
                                                    }
                                                }
                                            }
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        SculptedButton(
                                            text = tr("اتصال تونل (Tunnel)", "Connect Tunnel"),
                                            icon = Icons.Rounded.PlayArrow,
                                            height = 33.dp,
                                            colorStart = p.accentCyan,
                                            colorEnd = Color(0xFF0284C7),
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                TunnelOrchestrator.connectOpenVpn(
                                                    srv,
                                                    ovpnOpts.copy(mode = OpenVpnMode.TUNNELING)
                                                )
                                            }
                                        )
                                        SculptedButton(
                                            text = tr("اتصال گیمینگ (Gaming)", "Connect Gaming"),
                                            icon = Icons.Rounded.SportsEsports,
                                            height = 33.dp,
                                            colorStart = ovpnOrange,
                                            colorEnd = Color(0xFFEC4899),
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                TunnelOrchestrator.connectOpenVpn(
                                                    srv,
                                                    ovpnOpts.copy(
                                                        mode = OpenVpnMode.GAMING,
                                                        useWintunDriver = true,
                                                        enableFastIoAndBuffers = true,
                                                        mtuSize = 1360
                                                    )
                                                )
                                            }
                                        )
                                        IconButton(
                                            onClick = { AppRepository.deleteServer(srv.id) },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = p.danger, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                        VerticalScrollbar(
                            adapter = rememberScrollbarAdapter(ovpnScroll),
                            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                        )
                        }
                    }
                }
            }

            // RIGHT COLUMN: TUNNELING & GAMING CONFIGURATION + AUTH
            Column(
                modifier = Modifier
                    .weight(0.9f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Sculpted3DCard(accent = p.emerald) {
                    SectionHeaderRow(
                        title = tr("تنظیمات تونلینگ و گیمینگ OpenVPN", "OpenVPN Tunneling & Gaming Engine"),
                        icon = Icons.Rounded.SportsEsports,
                        accent = p.emerald
                    )
                    Spacer(Modifier.height(10.dp))

                    Text(tr("حالت پیش‌فرض اتصال:", "Default Engine Mode:"), color = p.textMuted, fontSize = 11.5.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SculptedChip(
                            label = tr("تونلینگ کامل (Tunneling)", "Full Tunneling"),
                            selected = ovpnOpts.mode == OpenVpnMode.TUNNELING,
                            accent = p.accentCyan,
                            onClick = { OpenVpnEngine.updateOptions { it.copy(mode = OpenVpnMode.TUNNELING) } }
                        )
                        SculptedChip(
                            label = tr("گیمینگ کم‌پینگ (Gaming)", "Low-Latency Gaming"),
                            selected = ovpnOpts.mode == OpenVpnMode.GAMING,
                            accent = ovpnOrange,
                            onClick = { OpenVpnEngine.updateOptions { it.copy(mode = OpenVpnMode.GAMING, mtuSize = 1360) } }
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    Text(tr("مسیریابی حالت گیمینگ:", "Gaming Routing Strategy:"), color = p.textMuted, fontSize = 11.5.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SculptedChip(
                            label = tr("گیمینگ کامل (Wintun + Fast-IO)", "Full Gaming Tunnel"),
                            selected = ovpnOpts.gamingRouting == OpenVpnGamingRouting.FULL_GAMING,
                            accent = p.emerald,
                            onClick = { OpenVpnEngine.updateOptions { it.copy(gamingRouting = OpenVpnGamingRouting.FULL_GAMING) } }
                        )
                        SculptedChip(
                            label = tr("فقط ریجن بازی‌ها (Split)", "Split Game Regions"),
                            selected = ovpnOpts.gamingRouting == OpenVpnGamingRouting.SPLIT_GAME_REGIONS,
                            accent = p.accentAmethyst,
                            onClick = { OpenVpnEngine.updateOptions { it.copy(gamingRouting = OpenVpnGamingRouting.SPLIT_GAME_REGIONS) } }
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SculptedSettingRow(
                            title = tr("درایور کرنل Wintun (سریع‌ترین برای ویندوز)", "Use Wintun Kernel Driver"),
                            subtitle = tr("بسیار سریع‌تر و کم‌پینگ‌تر از TAP-Windows بدون نیاز به نصب درایور اضافه", "Ultra-low latency Windows kernel TUN driver (OpenVPN 2.6+)"),
                            checked = ovpnOpts.useWintunDriver,
                            onCheckedChange = { v -> OpenVpnEngine.updateOptions { it.copy(useWintunDriver = v) } }
                        )
                        SculptedSettingRow(
                            title = tr("حالت Fast-IO و بافر ۳۸۴KB گیمینگ", "Fast-IO & 384KB Gaming Socket Buffers"),
                            subtitle = tr("کاهش شدید جیتر و جلوگیری از پکت‌لاس در ترافیک UDP بازی‌ها", "Optimizes UDP send/receive buffers & non-blocking I/O"),
                            checked = ovpnOpts.enableFastIoAndBuffers,
                            onCheckedChange = { v -> OpenVpnEngine.updateOptions { it.copy(enableFastIoAndBuffers = v) } }
                        )
                        SculptedSettingRow(
                            title = tr("جلوگیری از نشت DNS ویندوز (Block Outside DNS)", "Block Outside DNS (Zero Leak)"),
                            subtitle = tr("تمام درخواست‌های DNS فقط از داخل تونل OpenVPN عبور می‌کنند", "Prevents Windows Smart Multi-Homed DNS leaks"),
                            checked = ovpnOpts.blockOutsideDns,
                            onCheckedChange = { v -> OpenVpnEngine.updateOptions { it.copy(blockOutsideDns = v) } }
                        )
                        SculptedSettingRow(
                            title = tr("حذف تأخیر Nagle روی TCP (TCP NoDelay)", "Enable TCP NoDelay"),
                            subtitle = tr("کاهش تأخیر در پروفایل‌های OpenVPN TCP", "Disables TCP Nagle buffering on TCP OpenVPN profiles"),
                            checked = ovpnOpts.tcpNoDelay,
                            onCheckedChange = { v -> OpenVpnEngine.updateOptions { it.copy(tcpNoDelay = v) } }
                        )
                        SculptedSettingRow(
                            title = tr("عبور مستقیم شبکه محلی (Bypass Local LAN)", "Bypass Local LAN Subnets"),
                            subtitle = tr("حفظ دسترسی به مودم، پرینتر و دستگاه‌های شبکه محلی هنگام اتصال", "Keeps 192.168.x.x / 10.x.x.x direct"),
                            checked = ovpnOpts.bypassLocalLan,
                            onCheckedChange = { v -> OpenVpnEngine.updateOptions { it.copy(bypassLocalLan = v) } }
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    Text(tr("تنظیم MTU (پیشنهاد گیمینگ: 1360):", "TUN MTU Preset (Gaming Recommended: 1360):"), color = p.textMuted, fontSize = 11.5.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1280, 1360, 1420, 1500).forEach { m ->
                            SculptedChip(
                                label = if (m == 1360) "1360 Game" else "MTU $m",
                                selected = ovpnOpts.mtuSize == m,
                                accent = ovpnOrange,
                                onClick = { OpenVpnEngine.updateOptions { it.copy(mtuSize = m) } }
                            )
                        }
                    }
                }

                // Optional Auth Credentials Card
                Sculpted3DCard(accent = p.accentGold) {
                    SectionHeaderRow(
                        title = tr("احراز هویت سرور (اختیاری — auth-user-pass)", "Server Credentials (Optional)"),
                        subtitle = tr("فقط برای فایل‌های .ovpn که نام کاربری و رمز عبور می‌خواهند", "Only needed if your .ovpn profile contains auth-user-pass"),
                        icon = Icons.Rounded.VpnKey,
                        accent = p.accentGold
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = ovpnOpts.username,
                            onValueChange = { v -> OpenVpnEngine.updateOptions { it.copy(username = v) } },
                            label = { Text("Username") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = ovpnOpts.password,
                            onValueChange = { v -> OpenVpnEngine.updateOptions { it.copy(password = v) } },
                            label = { Text("Password") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OvpnLedPill(
    label: String,
    color: Color,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    val p = LocalKeepPalette.current
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) color.copy(alpha = 0.14f) else p.wellBg)
            .border(
                width = 0.9.dp,
                color = if (active) color.copy(alpha = 0.58f) else p.cardBorder.copy(alpha = 0.55f),
                shape = RoundedCornerShape(10.dp)
            )
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(11.dp)) {
            if (active) {
                Box(modifier = Modifier.size(11.dp).clip(CircleShape).background(color.copy(alpha = 0.28f)))
            }
            Box(modifier = Modifier.size(6.5.dp).clip(CircleShape).background(color))
        }
        Text(
            text = label,
            color = if (active) color else p.textMuted,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
