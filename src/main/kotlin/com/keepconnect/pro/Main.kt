package com.keepconnect.pro

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Masks
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Notification
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberTrayState
import androidx.compose.ui.window.rememberWindowState
import com.keepconnect.pro.engine.AppUpdaterManager
import com.keepconnect.pro.engine.SubscriptionAndVipManager
import com.keepconnect.pro.engine.TunnelOrchestrator
import com.keepconnect.pro.engine.VpnIdentityCloakEngine
import com.keepconnect.pro.engine.WindowsPushNotificationManager
import com.keepconnect.pro.model.AppLanguage
import com.keepconnect.pro.model.ConnectionMode
import com.keepconnect.pro.model.ConnectionStatus
import com.keepconnect.pro.model.DesktopTab
import com.keepconnect.pro.model.ThemeMode
import com.keepconnect.pro.platform.AppLogger
import com.keepconnect.pro.platform.AppPaths
import com.keepconnect.pro.platform.DesktopPrefs
import com.keepconnect.pro.platform.WindowsSystemIntegration
import com.keepconnect.pro.storage.AppRepository
import com.keepconnect.pro.ui.components.AetherBrandIcon
import com.keepconnect.pro.ui.components.ConnectHubBrandIcon
import com.keepconnect.pro.ui.components.DesktopToastHost
import com.keepconnect.pro.ui.components.DesktopToastManager
import com.keepconnect.pro.ui.components.DnsTunnelBrandIcon
import com.keepconnect.pro.ui.components.DogLogBrandIcon
import com.keepconnect.pro.ui.components.OpenVpnBrandIcon
import com.keepconnect.pro.ui.components.SculptedButton
import com.keepconnect.pro.ui.screens.AboutScreen
import com.keepconnect.pro.ui.screens.AetherStudioScreen
import com.keepconnect.pro.ui.screens.BackupRestoreScreen
import com.keepconnect.pro.ui.screens.CoresScreen
import com.keepconnect.pro.ui.screens.DashboardScreen
import com.keepconnect.pro.ui.screens.DnsTunnelStudioScreen
import com.keepconnect.pro.ui.screens.FreeHubScreen
import com.keepconnect.pro.ui.screens.GameBoosterScreen
import com.keepconnect.pro.ui.screens.IdentityCloakScreen
import com.keepconnect.pro.ui.screens.LogsScreen
import com.keepconnect.pro.ui.screens.OpenVpnStudioScreen
import com.keepconnect.pro.ui.screens.ScannerStudioScreen
import com.keepconnect.pro.ui.screens.ServersScreen
import com.keepconnect.pro.ui.screens.SettingsDesktopScreen
import com.keepconnect.pro.ui.screens.SniSpoofingScreen
import com.keepconnect.pro.ui.screens.SpeedTestScreen
import com.keepconnect.pro.ui.theme.KeepConnectDesktopTheme
import com.keepconnect.pro.ui.theme.KeepDesktopBackdrop
import com.keepconnect.pro.ui.theme.LocalKeepPalette
import com.keepconnect.pro.ui.theme.tr
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.net.URI
import javax.imageio.ImageIO
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

fun main(args: Array<String>) {
    AppPaths.ensureBundledAssetsExtracted()
    AppPaths.cleanOldTempAndLogFiles(AppRepository.settings.value.autoCleanOldLogsDays)
    // Scrub any orphaned OpenVPN credential temp file left by a prior crash/power loss
    runCatching {
        val orphanAuth = java.io.File(AppPaths.configsDir, "ovpn_auth.tmp")
        if (orphanAuth.isFile) {
            orphanAuth.writeBytes(ByteArray(orphanAuth.length().coerceIn(64L, 65536L).toInt()))
            orphanAuth.delete()
        }
    }
    WindowsSystemIntegration.recoverOrphanedKillSwitchOnStartup()
    WindowsSystemIntegration.recoverOrphanedSystemProxyOnStartup()
    VpnIdentityCloakEngine.recoverOrphanedCloakOnStartup()
    AppLogger.success("App", "KeepConnect Pro Windows v1.1.4 initialized (Data: ${AppPaths.appDataDir.absolutePath})")

    Runtime.getRuntime().addShutdownHook(Thread {
        WindowsPushNotificationManager.stopBackgroundPolling()
        TunnelOrchestrator.shutdownSynchronouslyOnExit()
    })

    val startMinimized = args.any { it.equals("--minimized", ignoreCase = true) }

    application {
        val settings by AppRepository.settings.collectAsState()
        val live by TunnelOrchestrator.liveState.collectAsState()
        var isWindowOpen by remember { mutableStateOf(!startMinimized) }
        var showCloseConfirmDialog by remember { mutableStateOf(false) }
        var isAwtMinimized by remember { mutableStateOf(false) }
        var activeTab by remember { mutableStateOf(DesktopTab.DASHBOARD) }
        val trayState = rememberTrayState()

        LaunchedEffect(Unit) {
            TunnelOrchestrator.refreshDirectIspInfoAsync()
            WindowsPushNotificationManager.setOnNewMessageListener { msg ->
                DesktopToastManager.show("🔔 ${msg.title}: ${msg.body.lineSequence().firstOrNull().orEmpty()}")
                runCatching {
                    trayState.sendNotification(Notification(msg.title, msg.body, Notification.Type.Info))
                }
            }
            WindowsPushNotificationManager.startBackgroundPolling()

            // Seamless single-window auto-action after automatic Administrator restart (Full TUN / OpenVPN / GameBoost / SNI)
            val pending = WindowsSystemIntegration.consumePendingAdminAction()
            if (pending.isNotBlank() && WindowsSystemIntegration.isRunningAsAdmin()) {
                when {
                    pending == "mode_tun" -> {
                        AppRepository.updateSettings { it.copy(connectionMode = ConnectionMode.TUN_VPN) }
                        DesktopToastManager.show("Full TUN VPN mode ready ✓")
                    }
                    pending.startsWith("connect_tun:") -> {
                        val srvId = pending.removePrefix("connect_tun:").trim()
                        AppRepository.updateSettings { it.copy(connectionMode = ConnectionMode.TUN_VPN) }
                        val srv = AppRepository.servers.value.firstOrNull { it.id == srvId } ?: AppRepository.getSelectedServer()
                        if (srv != null) TunnelOrchestrator.connect(srv)
                    }
                    pending.startsWith("connect_ovpn:") -> {
                        val srvId = pending.removePrefix("connect_ovpn:").trim()
                        activeTab = DesktopTab.OPENVPN
                        val srv = AppRepository.servers.value.firstOrNull { it.id == srvId }
                        if (srv != null) TunnelOrchestrator.connect(srv)
                    }
                    pending == "game_boost_tab" -> {
                        activeTab = DesktopTab.GAME_BOOSTER
                        DesktopToastManager.show("Game Booster Admin mode ready ✓")
                    }
                    pending.startsWith("game_boost:") -> {
                        val srvId = pending.removePrefix("game_boost:").trim()
                        activeTab = DesktopTab.GAME_BOOSTER
                        val srv = AppRepository.servers.value.firstOrNull { it.id == srvId } ?: AppRepository.getSelectedServer()
                        val procs = com.keepconnect.pro.engine.GamePingBoosterEngine.getSelectedProcessNames()
                        if (srv != null && procs.isNotEmpty()) {
                            TunnelOrchestrator.connectGameBoosterSplitTun(srv, procs)
                        } else {
                            DesktopToastManager.show("Game Booster TUN ready ✓")
                        }
                    }
                    pending == "start_sni" -> {
                        activeTab = DesktopTab.SNI_SPOOFING
                        DesktopToastManager.show("SNI Spoofing ready ✓")
                    }
                    pending == "allow_lan_firewall" -> {
                        activeTab = DesktopTab.SETTINGS
                        val curSet = AppRepository.settings.value
                        val ports = listOf(curSet.lanSharePort, curSet.localSocksPort, curSet.localHttpPort)
                            .filter { it in 1024..65535 }.distinct()
                        val (fwOk, fwMsg) = WindowsSystemIntegration.ensureLanShareFirewallRule(ports)
                        AppRepository.updateSettings { it.copy(lanShareEnabled = true) }
                        TunnelOrchestrator.syncLanShareServer(AppRepository.settings.value)
                        com.keepconnect.pro.engine.LanShareProxyServer.refreshFirewallStatus(curSet.lanSharePort)
                        DesktopToastManager.show(fwMsg, error = !fwOk)
                    }
                }
            }

            if (settings.lanShareEnabled && !com.keepconnect.pro.engine.LanShareProxyServer.isRunning) {
                TunnelOrchestrator.syncLanShareServer(settings)
            }

            if (settings.autoUpdateSubsOnStart) {
                val subs = AppRepository.subscriptions.value.filter { it.enabled }
                subs.forEach { sub ->
                    runCatching { SubscriptionAndVipManager.refreshSubscription(sub, 0) }
                }
            }
        }

        val appIconPainter = remember {
            runCatching {
                val stream = object {}.javaClass.getResourceAsStream("/app_icon.png")
                if (stream != null) BitmapPainter(ImageIO.read(stream).toComposeImageBitmap()) else null
            }.getOrNull()
        }

        val windowState = rememberWindowState(
            size = DpSize(1280.dp, 820.dp),
            position = WindowPosition(Alignment.Center)
        )

        // Native Windows System Tray Icon & Context Menu
        if (appIconPainter != null) {
            Tray(
                state = trayState,
                icon = appIconPainter,
                tooltip = buildString {
                    append("KeepConnect Pro — ")
                    append(if (live.status == ConnectionStatus.CONNECTED) "Connected (${live.activeServer?.name ?: ""})" else "Disconnected")
                },
                onAction = { isWindowOpen = true },
                menu = {
                    Item(if (isWindowOpen) "Hide Window" else "Open KeepConnect Pro") {
                        isWindowOpen = !isWindowOpen
                    }
                    Separator()
                    Item(if (live.status == ConnectionStatus.CONNECTED) "Disconnect VPN" else "Quick Connect") {
                        TunnelOrchestrator.toggleConnection()
                    }
                    Item("Switch to Next Server") {
                        TunnelOrchestrator.switchToNextServer()
                    }
                    Separator()
                    Item("Mode: Windows System Proxy") {
                        AppRepository.updateSettings { it.copy(connectionMode = ConnectionMode.SYSTEM_PROXY) }
                    }
                    Item("Mode: Full TUN VPN (Admin)") {
                        AppRepository.updateSettings { it.copy(connectionMode = ConnectionMode.TUN_VPN) }
                    }
                    Item("Mode: Local Proxy Port Only") {
                        AppRepository.updateSettings { it.copy(connectionMode = ConnectionMode.PROXY_ONLY) }
                    }
                    Separator()
                    Item("Quit KeepConnect Pro") {
                        TunnelOrchestrator.shutdownSynchronouslyOnExit()
                        exitApplication()
                    }
                }
            )
        }

        if (isWindowOpen) {
            val isEffectivelyMinimized = windowState.isMinimized || isAwtMinimized
            Window(
                onCloseRequest = {
                    val skipPrompt = DesktopPrefs.getBoolean("close_confirm_skip", false)
                    if (skipPrompt) {
                        val action = DesktopPrefs.getString("close_default_action", if (settings.minimizeToTray) "TRAY" else "EXIT")
                        if (action.equals("EXIT", ignoreCase = true)) {
                            TunnelOrchestrator.shutdownSynchronouslyOnExit()
                            exitApplication()
                        } else {
                            isWindowOpen = false
                        }
                    } else {
                        showCloseConfirmDialog = true
                    }
                },
                state = windowState,
                title = when {
                    isEffectivelyMinimized -> "KeepConnect Pro ${AppUpdaterManager.APP_VERSION_NAME} • Minimized"
                    live.status == ConnectionStatus.CONNECTED -> "KeepConnect Pro ${AppUpdaterManager.APP_VERSION_NAME} • Connected (${live.activeEngineName})"
                    else -> "KeepConnect Pro ${AppUpdaterManager.APP_VERSION_NAME}"
                },
                icon = appIconPainter,
                onKeyEvent = { ev ->
                    if (ev.type == KeyEventType.KeyDown && ev.isCtrlPressed) {
                        when (ev.key) {
                            Key.V -> {
                                val clipText = runCatching {
                                    Toolkit.getDefaultToolkit().systemClipboard
                                        .getData(DataFlavor.stringFlavor) as? String
                                }.getOrNull().orEmpty()
                                if (clipText.contains("://") || clipText.trim().startsWith("{")) {
                                    val count = AppRepository.importConfigsFromText(clipText, "Clipboard")
                                    if (count > 0) {
                                        DesktopToastManager.show("Imported $count server(s) via Ctrl+V")
                                        return@Window true
                                    }
                                }
                                false
                            }
                            Key.S -> if (ev.isShiftPressed) {
                                val decoded = com.keepconnect.pro.platform.GeoAndQrUtils.scanQrFromScreen()
                                if (!decoded.isNullOrBlank()) {
                                    val count = AppRepository.importConfigsFromText(decoded, "Screen QR")
                                    DesktopToastManager.show(
                                        if (count > 0) "Imported $count config(s) from Screen QR!" else "QR found on screen, but not a valid VPN config",
                                        error = count == 0
                                    )
                                } else {
                                    DesktopToastManager.show("No QR code visible on screen", error = true)
                                }
                                true
                            } else false
                            Key.One -> { activeTab = DesktopTab.DASHBOARD; true }
                            Key.Two -> { activeTab = DesktopTab.SERVERS; true }
                            Key.Three -> { activeTab = DesktopTab.FREE_HUB; true }
                            Key.Four -> { activeTab = DesktopTab.AETHER_STUDIO; true }
                            Key.Five -> { activeTab = DesktopTab.DNS_TUNNEL; true }
                            Key.Six -> { activeTab = DesktopTab.SNI_SPOOFING; true }
                            Key.Seven -> { activeTab = DesktopTab.GAME_BOOSTER; true }
                            Key.Eight -> { activeTab = DesktopTab.SCANNERS; true }
                            Key.Nine -> { activeTab = DesktopTab.CORES; true }
                            Key.Zero -> { activeTab = DesktopTab.LOGS; true }
                            else -> false
                        }
                    } else false
                }
            ) {
                window.minimumSize = java.awt.Dimension(1020, 680)
                val visible = !isEffectivelyMinimized

                androidx.compose.runtime.DisposableEffect(window) {
                    val listener = java.awt.event.WindowStateListener { ev ->
                        val minNow = (ev.newState and java.awt.Frame.ICONIFIED) != 0
                        isAwtMinimized = minNow
                        WindowsSystemIntegration.applyThemedWindowChrome(
                            awtWindow = window,
                            themeMode = AppRepository.settings.value.themeMode,
                            isConnected = TunnelOrchestrator.liveState.value.status == ConnectionStatus.CONNECTED,
                            isMinimized = minNow
                        )
                    }
                    window.addWindowStateListener(listener)
                    onDispose { window.removeWindowStateListener(listener) }
                }

                LaunchedEffect(settings.themeMode, live.status, isEffectivelyMinimized) {
                    WindowsSystemIntegration.applyThemedWindowChrome(
                        awtWindow = window,
                        themeMode = settings.themeMode,
                        isConnected = live.status == ConnectionStatus.CONNECTED,
                        isMinimized = isEffectivelyMinimized
                    )
                }

                KeepConnectDesktopTheme(
                    themeMode = settings.themeMode,
                    language = settings.language,
                    windowVisible = visible
                ) {
                    KeepDesktopBackdrop(isConnected = live.status == ConnectionStatus.CONNECTED) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .then(
                                    if (isEffectivelyMinimized) {
                                        Modifier.background(Color(0x55F59E0B))
                                    } else Modifier
                                )
                        ) {
                        Row(modifier = Modifier.fillMaxSize()) {
                            DesktopNavigationSidebar(
                                activeTab = activeTab,
                                appIconPainter = appIconPainter,
                                onSelectTab = { activeTab = it }
                            )
                            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                when (activeTab) {
                                    DesktopTab.DASHBOARD -> DashboardScreen()
                                    DesktopTab.SERVERS -> ServersScreen()
                                    DesktopTab.FREE_HUB -> FreeHubScreen()
                                    DesktopTab.AETHER_STUDIO -> AetherStudioScreen()
                                    DesktopTab.DNS_TUNNEL -> DnsTunnelStudioScreen()
                                    DesktopTab.OPENVPN -> OpenVpnStudioScreen()
                                    DesktopTab.SNI_SPOOFING -> SniSpoofingScreen()
                                    DesktopTab.GAME_BOOSTER -> GameBoosterScreen()
                                    DesktopTab.IDENTITY_CLOAK -> IdentityCloakScreen()
                                    DesktopTab.SPEED_TEST -> SpeedTestScreen()
                                    DesktopTab.SCANNERS -> ScannerStudioScreen()
                                    DesktopTab.SETTINGS -> SettingsDesktopScreen()
                                    DesktopTab.BACKUP_RESTORE -> BackupRestoreScreen()
                                    DesktopTab.CORES -> CoresScreen()
                                    DesktopTab.LOGS -> LogsScreen()
                                    DesktopTab.ABOUT -> AboutScreen()
                                }
                                DesktopToastHost(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(18.dp)
                                )
                            }
                        }

                        if (showCloseConfirmDialog) {
                            val pDialog = LocalKeepPalette.current
                            val connectedNow = live.status == ConnectionStatus.CONNECTED
                            var dontAskAgain by remember { mutableStateOf(false) }
                            AlertDialog(
                                onDismissRequest = { showCloseConfirmDialog = false },
                                title = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        if (appIconPainter != null) {
                                            Image(
                                                painter = appIconPainter,
                                                contentDescription = null,
                                                modifier = Modifier.size(30.dp).clip(RoundedCornerShape(7.dp))
                                            )
                                        }
                                        Text(
                                            text = tr("بستن KeepConnect Pro؟", "Close KeepConnect Pro?"),
                                            fontWeight = FontWeight.Black,
                                            fontSize = 16.sp
                                        )
                                    }
                                },
                                text = {
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Text(
                                            text = if (connectedNow) {
                                                tr(
                                                    "اتصال VPN هم‌اکنون فعال است (${live.activeEngineName}). می‌خواهید برنامه کنار ساعت ویندوز (Tray) باز بماند یا کاملاً قطع و بسته شود؟",
                                                    "VPN is currently connected (${live.activeEngineName}). Do you want to minimize to Windows System Tray or disconnect & exit completely?"
                                                )
                                            } else {
                                                tr(
                                                    "آیا مطمئن هستید که می‌خواهید برنامه KeepConnect Pro را ببندید؟",
                                                    "Are you sure you want to close KeepConnect Pro?"
                                                )
                                            },
                                            fontSize = 12.5.sp
                                        )
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(9.dp))
                                                .clickable { dontAskAgain = !dontAskAgain }
                                                .padding(vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Checkbox(
                                                checked = dontAskAgain,
                                                onCheckedChange = { dontAskAgain = it },
                                                colors = CheckboxDefaults.colors(checkedColor = pDialog.accentCyan),
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Text(
                                                text = tr("دیگر پرسیده نشود (این انتخاب ذخیره شود)", "Don't ask again (remember my choice)"),
                                                color = pDialog.textMuted,
                                                fontSize = 11.8.sp,
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                            SculptedButton(
                                                text = tr("انتقال به Tray", "Minimize to Tray"),
                                                height = 36.dp,
                                                colorStart = pDialog.accentCyan,
                                                colorEnd = Color(0xFF0284C7),
                                                modifier = Modifier.weight(1f),
                                                onClick = {
                                                    if (dontAskAgain) {
                                                        DesktopPrefs.putBoolean("close_confirm_skip", true)
                                                        DesktopPrefs.putString("close_default_action", "TRAY")
                                                    }
                                                    showCloseConfirmDialog = false
                                                    isWindowOpen = false
                                                }
                                            )
                                            SculptedButton(
                                                text = tr("خروج کامل", "Exit & Disconnect"),
                                                height = 36.dp,
                                                colorStart = pDialog.danger,
                                                colorEnd = Color(0xFFB91C1C),
                                                modifier = Modifier.weight(1f),
                                                onClick = {
                                                    if (dontAskAgain) {
                                                        DesktopPrefs.putBoolean("close_confirm_skip", true)
                                                        DesktopPrefs.putString("close_default_action", "EXIT")
                                                    }
                                                    showCloseConfirmDialog = false
                                                    TunnelOrchestrator.shutdownSynchronouslyOnExit()
                                                    exitApplication()
                                                }
                                            )
                                        }
                                    }
                                },
                                confirmButton = {},
                                dismissButton = {
                                    TextButton(onClick = { showCloseConfirmDialog = false }) {
                                        Text(tr("انصراف", "Cancel"))
                                    }
                                }
                            )
                        }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopNavigationSidebar(
    activeTab: DesktopTab,
    appIconPainter: BitmapPainter?,
    onSelectTab: (DesktopTab) -> Unit
) {
    val p = LocalKeepPalette.current
    val settings by AppRepository.settings.collectAsState()
    val live by TunnelOrchestrator.liveState.collectAsState()
    val pushMessages by WindowsPushNotificationManager.messages.collectAsState()
    val unreadPush by WindowsPushNotificationManager.unreadCount.collectAsState()
    val scope = rememberCoroutineScope()
    var showPushDialog by remember { mutableStateOf(false) }
    var isRefreshingPush by remember { mutableStateOf(false) }
    val isAdmin = remember { WindowsSystemIntegration.isRunningAsAdmin() }

    Column(
        modifier = Modifier
            .width(236.dp)
            .fillMaxHeight()
            .background(p.sidebarBg)
            .border(width = 0.8.dp, color = p.cardBorder.copy(alpha = 0.5f))
            .padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Clean Borderless Brand Header (No card box or background behind KeepConnect Pro)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(38.dp)
                ) {
                    if (appIconPainter != null) {
                        Image(
                            painter = appIconPainter,
                            contentDescription = "KeepConnect Pro Logo",
                            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp))
                        )
                    } else {
                        MiniFlowerLogo(modifier = Modifier.size(34.dp))
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "KeepConnect Pro",
                        color = p.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1
                    )
                    Text(
                        text = AppUpdaterManager.APP_VERSION_NAME,
                        color = p.accentCyan,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }
                Box {
                    IconButton(
                        onClick = {
                            showPushDialog = true
                            WindowsPushNotificationManager.markAllAsRead()
                        },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Notifications,
                            contentDescription = "Notifications",
                            tint = if (unreadPush > 0) p.accentGold else p.textMuted,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    if (unreadPush > 0) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(15.dp)
                                .clip(CircleShape)
                                .background(p.danger)
                        ) {
                            Text(
                                text = unreadPush.coerceAtMost(9).toString(),
                                color = Color.White,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(6.dp))

            SidebarNavItem(
                title = tr("داشبورد اتصال", "Connect Hub"),
                customIcon = { ConnectHubBrandIcon(size = 21.dp) },
                accent = p.emerald,
                selected = activeTab == DesktopTab.DASHBOARD,
                onClick = { onSelectTab(DesktopTab.DASHBOARD) }
            )
            SidebarNavItem(
                title = tr("سرورها و اشتراک‌ها", "Servers & Subs"),
                icon = Icons.Rounded.Dns,
                accent = p.accentCyan,
                selected = activeTab == DesktopTab.SERVERS,
                onClick = { onSelectTab(DesktopTab.SERVERS) }
            )
            SidebarNavItem(
                title = tr("کانفیگ‌یاب و VPN رایگان", "Free Finder & VPN"),
                icon = Icons.Rounded.AutoAwesome,
                accent = Color(0xFFFF7139),
                selected = activeTab == DesktopTab.FREE_HUB,
                onClick = { onSelectTab(DesktopTab.FREE_HUB) }
            )
            SidebarNavItem(
                title = tr("هسته Aether (MASQUE)", "Aether Studio"),
                customIcon = { AetherBrandIcon(size = 20.dp) },
                accent = p.accentCyan,
                selected = activeTab == DesktopTab.AETHER_STUDIO,
                onClick = { onSelectTab(DesktopTab.AETHER_STUDIO) }
            )
            SidebarNavItem(
                title = tr("تانل DNS (White/Master/Vay)", "DNS Tunnel Studio"),
                customIcon = { DnsTunnelBrandIcon(size = 20.dp) },
                accent = p.emerald,
                selected = activeTab == DesktopTab.DNS_TUNNEL,
                onClick = { onSelectTab(DesktopTab.DNS_TUNNEL) }
            )
            SidebarNavItem(
                title = tr("OpenVPN (تونل و گیمینگ)", "OpenVPN Studio"),
                customIcon = { OpenVpnBrandIcon(size = 20.dp) },
                accent = Color(0xFFEA580C),
                selected = activeTab == DesktopTab.OPENVPN,
                onClick = { onSelectTab(DesktopTab.OPENVPN) }
            )
            SidebarNavItem(
                title = "SNI Spoofing",
                icon = Icons.Rounded.Masks,
                accent = p.accentGold,
                selected = activeTab == DesktopTab.SNI_SPOOFING,
                onClick = { onSelectTab(DesktopTab.SNI_SPOOFING) }
            )
            SidebarNavItem(
                title = tr("کاهش پینگ بازی", "Game Booster"),
                icon = Icons.Rounded.SportsEsports,
                accent = Color(0xFFEC4899),
                selected = activeTab == DesktopTab.GAME_BOOSTER,
                onClick = { onSelectTab(DesktopTab.GAME_BOOSTER) }
            )
            SidebarNavItem(
                title = tr("ضد نشتی هویت (ساعت/GPS)", "Identity Cloak"),
                icon = Icons.Rounded.AutoFixHigh,
                accent = p.emerald,
                selected = activeTab == DesktopTab.IDENTITY_CLOAK,
                onClick = { onSelectTab(DesktopTab.IDENTITY_CLOAK) }
            )
            SidebarNavItem(
                title = tr("تست سرعت", "Speed Test"),
                icon = Icons.Rounded.Speed,
                accent = p.accentCyan,
                selected = activeTab == DesktopTab.SPEED_TEST,
                onClick = { onSelectTab(DesktopTab.SPEED_TEST) }
            )
            SidebarNavItem(
                title = tr("استودیو اسکنر", "Scanner Studio"),
                icon = Icons.Rounded.Radar,
                accent = p.accentAmethyst,
                selected = activeTab == DesktopTab.SCANNERS,
                onClick = { onSelectTab(DesktopTab.SCANNERS) }
            )

            // Exact requested bottom navigation order: Settings -> Backup & Restore -> Check for Update -> DogLog -> About
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .height(1.dp)
                    .background(p.cardBorder.copy(alpha = 0.45f))
            )

            SidebarNavItem(
                title = tr("تنظیمات", "Settings"),
                icon = Icons.Rounded.Settings,
                accent = p.accentGold,
                selected = activeTab == DesktopTab.SETTINGS,
                onClick = { onSelectTab(DesktopTab.SETTINGS) }
            )
            SidebarNavItem(
                title = tr("پشتیبان و بازیابی", "Backup & Restore"),
                icon = Icons.Rounded.Backup,
                accent = p.emerald,
                selected = activeTab == DesktopTab.BACKUP_RESTORE,
                onClick = { onSelectTab(DesktopTab.BACKUP_RESTORE) }
            )
            SidebarNavItem(
                title = "Check for Update",
                icon = Icons.Rounded.SystemUpdateAlt,
                accent = p.accentCyan,
                selected = activeTab == DesktopTab.CORES,
                onClick = { onSelectTab(DesktopTab.CORES) }
            )
            SidebarNavItem(
                title = "DogLog",
                customIcon = { DogLogBrandIcon(size = 21.dp) },
                accent = p.accentGold,
                selected = activeTab == DesktopTab.LOGS,
                onClick = { onSelectTab(DesktopTab.LOGS) }
            )
            SidebarNavItem(
                title = tr("درباره برنامه", "About"),
                icon = Icons.Rounded.Info,
                accent = p.accentCyan,
                selected = activeTab == DesktopTab.ABOUT,
                onClick = { onSelectTab(DesktopTab.ABOUT) }
            )
        }

        // Modern Redesigned Live Connection Status Card + Quick Theme & Language Toggles
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val connected = live.status == ConnectionStatus.CONNECTED
            val connecting = live.status == ConnectionStatus.CONNECTING || live.status == ConnectionStatus.DISCONNECTING
            val hasError = live.status == ConnectionStatus.ERROR
            val statusColor = when {
                connected -> p.emerald
                connecting -> p.accentGold
                hasError -> p.danger
                else -> p.textMuted
            }
            val effectiveMode = if (connected || connecting) live.activeMode else settings.connectionMode
            val modeBadgeText = when (effectiveMode) {
                ConnectionMode.TUN_VPN -> tr("Full TUN", "Full TUN")
                ConnectionMode.SYSTEM_PROXY -> tr("System Proxy", "System Proxy")
                ConnectionMode.PROXY_ONLY -> tr("Local Proxy", "Local Proxy")
            }
            val modeBadgeColor = when (effectiveMode) {
                ConnectionMode.TUN_VPN -> p.accentAmethyst
                ConnectionMode.SYSTEM_PROXY -> p.accentCyan
                ConnectionMode.PROXY_ONLY -> p.accentGold
            }
            val statusHeadline = when {
                connected -> tr("متصل", "Connected")
                connecting -> tr("در حال اتصال...", "Connecting...")
                hasError -> tr("خطا در اتصال", "Error")
                else -> tr("آفلاین", "Disconnected")
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(
                                statusColor.copy(alpha = if (connected) 0.16f else 0.08f),
                                p.wellBg.copy(alpha = 0.92f)
                            )
                        )
                    )
                    .border(
                        width = 1.dp,
                        color = if (connected) p.emerald.copy(alpha = 0.62f) else p.cardBorder.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(14.dp)
                    )
                    .clickable { onSelectTab(DesktopTab.DASHBOARD) }
                    .padding(horizontal = 11.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(14.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(statusColor.copy(alpha = if (connected || connecting) 0.30f else 0.14f))
                            )
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(statusColor)
                            )
                        }
                        Text(
                            text = statusHeadline,
                            color = if (connected) p.emerald else if (connecting) p.accentGold else if (hasError) p.danger else p.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(modeBadgeColor.copy(alpha = 0.16f))
                            .border(0.75.dp, modeBadgeColor.copy(alpha = 0.50f), RoundedCornerShape(7.dp))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = modeBadgeText,
                            color = modeBadgeColor,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (connected) live.activeEngineName else tr("آماده اتصال", "Ready to connect"),
                        color = p.textMuted,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1
                    )
                    if (connected && live.liveLatencyMs > 0) {
                        Text(
                            text = "${live.liveLatencyMs} ms",
                            color = if (live.liveLatencyMs < 300) p.emerald else p.accentGold,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                IconButton(onClick = {
                    val nextTheme = when (settings.themeMode) {
                        ThemeMode.AURORA_3D -> ThemeMode.DARK
                        ThemeMode.DARK -> ThemeMode.LIGHT
                        ThemeMode.LIGHT -> ThemeMode.AURORA_3D
                    }
                    AppRepository.updateSettings { it.copy(themeMode = nextTheme) }
                }) {
                    val ic = when (settings.themeMode) {
                        ThemeMode.AURORA_3D -> Icons.Rounded.Hub
                        ThemeMode.DARK -> Icons.Rounded.DarkMode
                        ThemeMode.LIGHT -> Icons.Rounded.LightMode
                    }
                    Icon(ic, contentDescription = "Switch Theme", tint = p.accentGold, modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = {
                    val nextLang = if (settings.language == AppLanguage.FA) AppLanguage.EN else AppLanguage.FA
                    AppRepository.updateSettings { it.copy(language = nextLang) }
                }) {
                    Icon(Icons.Rounded.Translate, contentDescription = "Switch Language", tint = p.accentCyan, modifier = Modifier.size(20.dp))
                }
            }
        }
    }

    if (showPushDialog) {
        AlertDialog(
            onDismissRequest = {
                WindowsPushNotificationManager.dismissCheckedNotifications()
                showPushDialog = false
            },
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Notifications, contentDescription = null, tint = p.accentGold)
                        Text(tr("اعلانات و اطلاعیه‌های KeepConnect", "KeepConnect Announcements"), fontWeight = FontWeight.Black, fontSize = 15.sp)
                    }
                    IconButton(
                        onClick = {
                            if (!isRefreshingPush) {
                                isRefreshingPush = true
                                scope.launch {
                                    val port = if (TunnelOrchestrator.isConnected) live.localSocksPort else 0
                                    val isFaNow = settings.language == AppLanguage.FA
                                    val res = WindowsPushNotificationManager.pollNow(port, isFaNow)
                                    isRefreshingPush = false
                                    DesktopToastManager.show(
                                        if (res.isNotEmpty()) {
                                            if (isFaNow) "${res.size} اعلان جدید دریافت شد" else "Received ${res.size} new notification(s)"
                                        } else {
                                            if (isFaNow) "اعلان جدیدی وجود ندارد" else "No new notifications"
                                        }
                                    )
                                }
                            }
                        },
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", tint = p.accentCyan, modifier = Modifier.size(18.dp))
                    }
                }
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (pushMessages.isEmpty()) {
                        Text(
                            text = tr("اعلان جدیدی وجود ندارد. تمام پیام‌ها بررسی شده‌اند.", "No new notifications. You're all caught up!"),
                            color = p.textMuted,
                            fontSize = 12.sp
                        )
                    } else {
                        pushMessages.forEach { msg ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(p.wellBg)
                                    .border(0.8.dp, p.accentGold.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(msg.title, color = p.accentGold, fontSize = 13.5.sp, fontWeight = FontWeight.Black)
                                Text(msg.body, color = p.textPrimary, fontSize = 12.sp)
                                if (msg.sentAt.isNotBlank()) {
                                    Text(msg.sentAt, color = p.textMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                                }
                                if (msg.actionUrl.startsWith("https://", true)) {
                                    TextButton(onClick = {
                                        runCatching { Desktop.getDesktop().browse(URI(msg.actionUrl)) }
                                    }) {
                                        Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(msg.actionUrl, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    WindowsPushNotificationManager.dismissCheckedNotifications()
                    showPushDialog = false
                }) { Text(tr("متوجه شدم و بستن", "Got it & Close")) }
            }
        )
    }
}

@Composable
private fun SidebarNavItem(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    accent: Color = LocalKeepPalette.current.accentCyan,
    icon: ImageVector? = null,
    customIcon: (@Composable () -> Unit)? = null
) {
    val p = LocalKeepPalette.current
    val shape = RoundedCornerShape(13.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                if (selected) Brush.horizontalGradient(listOf(accent.copy(alpha = 0.24f), p.accentAmethyst.copy(alpha = 0.14f)))
                else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
            )
            .border(
                width = if (selected) 1.dp else 0.dp,
                color = if (selected) accent.copy(alpha = 0.68f) else Color.Transparent,
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (customIcon != null) {
            customIcon()
        } else if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) accent else accent.copy(alpha = 0.72f),
                modifier = Modifier.size(19.dp)
            )
        }
        Text(
            text = title,
            color = if (selected) p.textPrimary else p.textMuted,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}

@Composable
private fun MiniFlowerLogo(modifier: Modifier = Modifier) {
    val p = LocalKeepPalette.current
    Canvas(modifier = modifier) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val outer = size.minDimension * 0.47f
        val r = outer * 0.36f
        // 3D sculpted crystal dome base
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color(0xFF3C2880), Color(0xFF170D36), Color(0xFF070412)),
                center = Offset(c.x - outer * 0.25f, c.y - outer * 0.25f),
                radius = outer * 1.35f
            ),
            radius = outer,
            center = c
        )
        val clipP = Path().apply {
            addOval(androidx.compose.ui.geometry.Rect(c.x - outer * 0.9f, c.y - outer * 0.9f, c.x + outer * 0.9f, c.y + outer * 0.9f))
        }
        clipPath(clipP) {
            val shadowOff = Offset(0.8.dp.toPx(), 1.0.dp.toPx())
            val st = Stroke(0.95.dp.toPx())
            drawCircle(Color.Black.copy(0.48f), radius = r, center = c + shadowOff, style = st)
            drawCircle(p.accentGold, radius = r, center = c, style = st)
            for (i in 0 until 6) {
                val a = i * (PI / 3.0)
                val pt = Offset(c.x + (r * cos(a)).toFloat(), c.y + (r * sin(a)).toFloat())
                drawCircle(Color.Black.copy(0.35f), radius = r, center = pt + shadowOff, style = st)
                drawCircle(
                    color = if (i % 2 == 0) p.accentCyan else p.accentGold,
                    radius = r,
                    center = pt,
                    style = st
                )
            }
            // Glass dome specular highlight
            drawOval(
                brush = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.34f), Color.Transparent)),
                topLeft = Offset(c.x - outer * 0.65f, c.y - outer * 0.88f),
                size = Size(outer * 1.3f, outer * 0.72f)
            )
        }
        drawCircle(
            brush = Brush.sweepGradient(listOf(p.accentGold, p.accentCyan, p.accentAmethyst, p.accentGold), center = c),
            radius = outer,
            center = c,
            style = Stroke(1.6.dp.toPx())
        )
    }
}
