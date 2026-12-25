package com.keepconnect.pro.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Masks
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.keepconnect.pro.engine.SniInjectorMode
import com.keepconnect.pro.engine.SniLiveVerifyResult
import com.keepconnect.pro.engine.SniMatrixCaseResult
import com.keepconnect.pro.engine.SniPreflightResult
import com.keepconnect.pro.engine.SniSpoofingEngine
import com.keepconnect.pro.engine.TunnelOrchestrator
import com.keepconnect.pro.engine.WindowsNativeCoreManager
import com.keepconnect.pro.platform.WindowsSystemIntegration
import com.keepconnect.pro.storage.AppRepository
import com.keepconnect.pro.ui.components.DesktopToastManager
import com.keepconnect.pro.ui.components.Sculpted3DCard
import com.keepconnect.pro.ui.components.SculptedButton
import com.keepconnect.pro.ui.components.SculptedChip
import com.keepconnect.pro.ui.components.SculptedSettingRow
import com.keepconnect.pro.ui.components.SculptedWell
import com.keepconnect.pro.ui.components.SectionIconBadge
import com.keepconnect.pro.ui.theme.LocalKeepPalette
import com.keepconnect.pro.ui.theme.tr
import kotlinx.coroutines.launch

@Composable
fun SniSpoofingScreen() {
    val p = LocalKeepPalette.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    val cfg by SniSpoofingEngine.config.collectAsState()
    val state by SniSpoofingEngine.liveState.collectAsState()
    val logs by SniSpoofingEngine.engineLogs.collectAsState()
    val cores by WindowsNativeCoreManager.cores.collectAsState()
    val tunnelLive by TunnelOrchestrator.liveState.collectAsState()
    val selectedServer = AppRepository.getSelectedServer()

    val isAdmin = remember { WindowsSystemIntegration.isRunningAsAdmin() }
    val sniCoreStatus = cores["sni-spoofing"]
    val nativeReady = sniCoreStatus?.installed == true

    var listenPortText by remember(cfg.listenPort) { mutableStateOf(cfg.listenPort.toString()) }
    var connectText by remember(cfg.connectTarget) { mutableStateOf(cfg.connectTarget) }
    var fakeSniText by remember(cfg.fakeSni) { mutableStateOf(cfg.fakeSni) }
    var repeatText by remember(cfg.fakeRepeat) { mutableStateOf(cfg.fakeRepeat.toString()) }
    var fakeDelayText by remember(cfg.fakeDelayMs) { mutableStateOf(cfg.fakeDelayMs.toString()) }
    var sniChunkText by remember(cfg.sniChunkBytes) { mutableStateOf(cfg.sniChunkBytes.toString()) }
    var fragDelayText by remember(cfg.fragmentDelayMs) { mutableStateOf(cfg.fragmentDelayMs.toString()) }

    var testDomainText by remember { mutableStateOf("one.one.one.one") }
    var preflightBusy by remember { mutableStateOf(false) }
    var preflightRes by remember { mutableStateOf<SniPreflightResult?>(null) }

    var liveVerifyBusy by remember { mutableStateOf(false) }
    var liveVerifyRes by remember { mutableStateOf<SniLiveVerifyResult?>(null) }

    var matrixBusy by remember { mutableStateOf(false) }
    var matrixRows by remember { mutableStateOf<List<SniMatrixCaseResult>>(emptyList()) }

    fun syncInputsToConfig() {
        SniSpoofingEngine.updateConfig {
            it.copy(
                listenPort = listenPortText.toIntOrNull()?.coerceIn(1024, 65535) ?: 40443,
                connectTarget = connectText.trim().ifBlank { "104.19.229.21:443" },
                fakeSni = fakeSniText.trim().ifBlank { "hcaptcha.com" },
                fakeRepeat = repeatText.toIntOrNull()?.coerceIn(1, 10) ?: 1,
                fakeDelayMs = fakeDelayText.toIntOrNull()?.coerceIn(0, 500) ?: 2,
                sniChunkBytes = sniChunkText.toIntOrNull()?.coerceIn(0, 32) ?: 3,
                fragmentDelayMs = fragDelayText.toIntOrNull()?.coerceIn(0, 1000) ?: 50
            )
        }
    }

    Row(
        modifier = Modifier.fillMaxSize().padding(18.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // ==================== LEFT COLUMN: SNI SPOOFING ENGINE CONTROLS ====================
        Column(
            modifier = Modifier
                .weight(1.06f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Status & Native WinDivert Installer Banner
            Sculpted3DCard(
                accent = if (state.isRunning) p.emerald else p.accentGold,
                selected = state.isRunning
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionIconBadge(
                            icon = Icons.Rounded.Masks,
                            accent = if (state.isRunning) p.emerald else p.accentGold,
                            size = 36.dp,
                            iconSize = 20.dp
                        )
                        Column {
                            Text(
                                text = tr("موتور ضد فیلتر SNI Spoofing (Wrong-Seq + uTLS)", "SNI Spoofing Studio (Wrong-Seq + uTLS)"),
                                color = p.textPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Black
                            )
                            Text(
                                text = if (state.isRunning) {
                                    "${state.activeBackend} • ${state.listenAddress} → ${state.connectTarget} (Conns: ${state.totalConnections})"
                                } else {
                                    tr("تزریق ClientHello جعلی با Fake-SNI و تکه‌تکه کردن دقیق SNI (مبتنی بر aleskxyz & patterniha)",
                                        "Injects wrong-seq decoy TLS ClientHello + exact SNI-boundary split (aleskxyz & patterniha)")
                                },
                                color = if (state.isRunning) p.emerald else p.textMuted,
                                fontSize = 11.sp
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!nativeReady) {
                            SculptedButton(
                                text = tr("نصب موتور WinDivert", "Install WinDivert Core"),
                                icon = Icons.Rounded.Download,
                                height = 34.dp,
                                loading = sniCoreStatus?.isDownloading == true,
                                colorStart = p.accentGold,
                                colorEnd = Color(0xFFD97706),
                                onClick = {
                                    scope.launch {
                                        val port = if (TunnelOrchestrator.isConnected) tunnelLive.localSocksPort else 0
                                        val ok = WindowsNativeCoreManager.installOrUpdateCore("sni-spoofing", port)
                                        DesktopToastManager.show(
                                            if (ok) "Installed SNI-Spoofing-Go + WinDivert64!" else "Install failed (check internet or connect proxy first)",
                                            error = !ok
                                        )
                                    }
                                }
                            )
                        }
                        if (!isAdmin && cfg.injectorMode != SniInjectorMode.JVM_SNI_SPLIT) {
                            SculptedButton(
                                text = tr("اجرا با Admin", "Elevate UAC"),
                                icon = Icons.Rounded.AdminPanelSettings,
                                height = 34.dp,
                                colorStart = p.accentAmethyst,
                                colorEnd = Color(0xFF6366F1),
                                onClick = {
                                    val ok = WindowsSystemIntegration.relaunchAsAdmin()
                                    if (!ok) DesktopToastManager.show("Right-click KeepConnectPro.exe -> Run as administrator", error = true)
                                }
                            )
                        }
                    }
                }

                if (sniCoreStatus?.isDownloading == true) {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { sniCoreStatus.progressPercent / 100f },
                        color = p.accentGold,
                        trackColor = p.wellBg,
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp))
                    )
                    Text(sniCoreStatus.statusNote, color = p.accentCyan, fontSize = 11.sp)
                }

                Spacer(Modifier.height(12.dp))

                // Injector Backend Mode Selector
                Text(tr("موتور تزریق پکت (Injector Backend):", "Injector Backend:"), color = p.textMuted, fontSize = 11.5.sp)
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SniInjectorMode.entries.forEach { m ->
                        SculptedChip(
                            label = m.label,
                            selected = cfg.injectorMode == m,
                            accent = if (m == SniInjectorMode.JVM_SNI_SPLIT) p.emerald else p.accentGold,
                            onClick = { SniSpoofingEngine.updateConfig { it.copy(injectorMode = m) } }
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                // Main Start / Stop + One-Click Wrap Selected VPN Server
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SculptedButton(
                        text = if (state.isRunning) tr("توقف SNI Spoofing", "Stop SNI Spoofing") else tr("شروع پراکسی SNI Spoofing", "Start SNI Spoofing Proxy"),
                        icon = if (state.isRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        colorStart = if (state.isRunning) p.danger else p.emerald,
                        colorEnd = if (state.isRunning) Color(0xFFB91C1C) else p.accentCyan,
                        onClick = {
                            if (state.isRunning) {
                                SniSpoofingEngine.stop()
                                DesktopToastManager.show("SNI Spoofing stopped")
                            } else {
                                syncInputsToConfig()
                                val (ok, msg) = SniSpoofingEngine.start()
                                DesktopToastManager.show(msg, error = !ok)
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                    SculptedButton(
                        text = tr("اتصال سرور VPN با SNI-Spoof", "Wrap Selected VPN Server"),
                        icon = Icons.Rounded.RocketLaunch,
                        colorStart = p.accentAmethyst,
                        colorEnd = p.accentGold,
                        onClick = {
                            syncInputsToConfig()
                            val srv = selectedServer
                            if (srv == null) {
                                DesktopToastManager.show("Select a VLESS/VMess/Trojan server first", error = true)
                            } else {
                                TunnelOrchestrator.connectViaSniSpoofing(srv)
                                DesktopToastManager.show("Connecting '${srv.name}' via SNI-Spoofing...")
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 2. Endpoint, Fake-SNI & uTLS Fingerprint Configuration
            Sculpted3DCard(accent = p.accentCyan) {
                Text(tr("تنظیمات مقصد، Fake-SNI و اثرانگشت uTLS", "Target, Decoy Fake-SNI & uTLS Fingerprint"), color = p.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.height(10.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = connectText,
                        onValueChange = { connectText = it },
                        label = { Text(tr("آی‌پی و پورت مقصد (-connect)", "Connect Target (IP:Port)")) },
                        singleLine = true,
                        modifier = Modifier.weight(1.4f)
                    )
                    OutlinedTextField(
                        value = listenPortText,
                        onValueChange = { listenPortText = it.filter { c -> c.isDigit() } },
                        label = { Text(tr("پورت محلی", "Listen Port")) },
                        singleLine = true,
                        modifier = Modifier.weight(0.6f)
                    )
                }

                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SniSpoofingEngine.CONNECT_TARGET_PRESETS.forEach { preset ->
                        SculptedChip(preset, connectText == preset, { connectText = preset; syncInputsToConfig() })
                    }
                    if (selectedServer != null && selectedServer.address.isNotBlank() && !selectedServer.address.equals("auto", true)) {
                        val srvEp = "${selectedServer.address}:${selectedServer.port}"
                        SculptedChip(
                            label = tr("استفاده از سرور انتخابی", "Use Selected (${selectedServer.address})"),
                            selected = connectText == srvEp,
                            accent = p.accentAmethyst,
                            onClick = { connectText = srvEp; syncInputsToConfig() }
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = fakeSniText,
                    onValueChange = { fakeSniText = it },
                    label = { Text(tr("دامنه جعلی Fake-SNI (دامنه آزاد و مجاز برای فریب DPI)", "Decoy Fake-SNI (whitelisted domain seen by DPI)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SniSpoofingEngine.FAKE_SNI_PRESETS.forEach { sni ->
                        SculptedChip(sni, fakeSniText == sni, { fakeSniText = sni; syncInputsToConfig() }, accent = p.accentGold)
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text(tr("اثرانگشت مرورگر (uTLS ClientHello Preset):", "uTLS ClientHello Fingerprint:"), color = p.textMuted, fontSize = 11.5.sp)
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SniSpoofingEngine.UTLS_PRESETS.forEach { preset ->
                        SculptedChip(
                            label = preset,
                            selected = cfg.utlsPreset == preset,
                            accent = p.accentCyan,
                            onClick = { SniSpoofingEngine.updateConfig { it.copy(utlsPreset = preset) } }
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = repeatText,
                        onValueChange = { repeatText = it.filter { c -> c.isDigit() } },
                        label = { Text("Fake Repeat") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = fakeDelayText,
                        onValueChange = { fakeDelayText = it.filter { c -> c.isDigit() } },
                        label = { Text("Fake Delay (ms)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = sniChunkText,
                        onValueChange = { sniChunkText = it.filter { c -> c.isDigit() } },
                        label = { Text("SNI Chunk (B)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = fragDelayText,
                        onValueChange = { fragDelayText = it.filter { c -> c.isDigit() } },
                        label = { Text("Frag Delay (ms)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(Modifier.height(10.dp))
                SculptedSettingRow(
                    title = tr("تکه‌تکه کردن ClientHello واقعی پس از تزریق Fake-SNI", "Fragment Real ClientHello After Fake Injection (-enable-fragment)"),
                    subtitle = tr("بخش SNI بسته واقعی را به تکه‌های sni-chunk بایتی (مثلاً ۳ بایتی) تقسیم می‌کند", "Splits real TLS ClientHello at exact SNI hostname boundaries"),
                    checked = cfg.enableFragment,
                    onCheckedChange = { v -> SniSpoofingEngine.updateConfig { it.copy(enableFragment = v) } }
                )

                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SculptedButton(
                        text = tr("کپی دستور CLI", "Copy CLI"),
                        icon = Icons.Rounded.ContentCopy,
                        height = 32.dp,
                        onClick = {
                            syncInputsToConfig()
                            clipboard.setText(AnnotatedString(SniSpoofingEngine.buildCliCommandPreview()))
                            DesktopToastManager.show("Copied sni-spoofing.exe CLI command")
                        }
                    )
                    SculptedButton(
                        text = "Copy config.ini",
                        icon = Icons.Rounded.ContentCopy,
                        height = 32.dp,
                        colorStart = p.accentAmethyst,
                        colorEnd = Color(0xFF6366F1),
                        onClick = {
                            syncInputsToConfig()
                            clipboard.setText(AnnotatedString(SniSpoofingEngine.buildConfigIni()))
                            DesktopToastManager.show("Copied aleskxyz config.ini")
                        }
                    )
                    SculptedButton(
                        text = "Copy config.json",
                        icon = Icons.Rounded.ContentCopy,
                        height = 32.dp,
                        colorStart = p.accentGold,
                        colorEnd = Color(0xFFD97706),
                        onClick = {
                            syncInputsToConfig()
                            clipboard.setText(AnnotatedString(SniSpoofingEngine.buildPatternihaConfigJson()))
                            DesktopToastManager.show("Copied patterniha config.json")
                        }
                    )
                }
            }
        }

        // ==================== RIGHT COLUMN: REAL-WORLD DIAGNOSTICS & 24-CASE MATRIX ====================
        Column(
            modifier = Modifier
                .weight(0.94f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Preflight Check & Live E2E HTTPS Proxy Test
            Sculpted3DCard(accent = p.emerald) {
                Text(tr("تست واقعی Preflight و اتصال HTTPS زنده از طریق پراکسی", "Real Preflight Check & Live E2E HTTPS Verification"), color = p.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = testDomainText,
                        onValueChange = { testDomainText = it },
                        label = { Text(tr("دامنه تست واقعی (مثلاً one.one.one.one)", "Live Test Domain")) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    SculptedButton(
                        text = tr("بررسی Preflight", "Preflight"),
                        icon = Icons.Rounded.VerifiedUser,
                        loading = preflightBusy,
                        colorStart = p.accentCyan,
                        colorEnd = p.accentTeal,
                        onClick = {
                            syncInputsToConfig()
                            preflightBusy = true
                            scope.launch {
                                preflightRes = SniSpoofingEngine.runPreflightCheck(connectText, fakeSniText)
                                preflightBusy = false
                            }
                        }
                    )
                    SculptedButton(
                        text = tr("تست زنده پراکسی", "Test Live Proxy"),
                        icon = Icons.Rounded.Security,
                        loading = liveVerifyBusy,
                        colorStart = p.emerald,
                        colorEnd = Color(0xFF059669),
                        onClick = {
                            syncInputsToConfig()
                            if (!state.isRunning) {
                                val (ok, msg) = SniSpoofingEngine.start()
                                if (!ok) {
                                    DesktopToastManager.show(msg, error = true)
                                    return@SculptedButton
                                }
                            }
                            liveVerifyBusy = true
                            scope.launch {
                                val c = SniSpoofingEngine.config.value
                                liveVerifyRes = SniSpoofingEngine.verifyLiveHttpsThroughProxy(c.listenHost, c.listenPort, testDomainText)
                                liveVerifyBusy = false
                            }
                        }
                    )
                }

                preflightRes?.let { pf ->
                    Spacer(Modifier.height(8.dp))
                    SculptedWell(padding = PaddingValues(10.dp)) {
                        Text(
                            text = pf.message,
                            color = if (pf.success && pf.ipsMatched) p.emerald else if (pf.success) p.accentGold else p.danger,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (pf.externalIp.isNotBlank()) {
                            Text(
                                text = "External IP: ${pf.externalIp}  •  Direct IP: ${pf.internalIp}  •  Colo: ${pf.colo}  •  ${pf.tlsVersion}",
                                color = p.textMuted,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }

                liveVerifyRes?.let { lv ->
                    Spacer(Modifier.height(8.dp))
                    SculptedWell(padding = PaddingValues(10.dp)) {
                        if (lv.success) {
                            Text(
                                text = "PASS • ${lv.targetDomain} → HTTP ${lv.httpStatus} • ${lv.tlsVersion} • ${lv.rttMs} ms" +
                                    if (lv.colo.isNotBlank()) " • [${lv.colo}]" else "",
                                color = p.emerald,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                            if (lv.preview.isNotBlank()) {
                                Text(
                                    text = lv.preview.replace("\n", " | ").take(140),
                                    color = p.textMuted,
                                    fontSize = 10.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else {
                            Text("FAIL • ${lv.targetDomain}: ${lv.error}", color = p.danger, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // 2. Live Method Test Matrix (24-Case Native WinDivert OR Zero-Admin SNI-Split Matrix)
            Sculpted3DCard(accent = p.accentAmethyst, modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(tr("ماتریس تست خودکار روش‌ها (Method Matrix)", "Automated E2E Method Test Matrix"), color = p.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Black)
                        Text(
                            text = if (isAdmin && nativeReady && cfg.injectorMode != SniInjectorMode.JVM_SNI_SPLIT) {
                                tr("حالت ۲۴ حالته بومی WinDivert (uTLS × Repeat × Fragment)", "Native 24-case WinDivert matrix (uTLS × Repeat × Fragment)")
                            } else {
                                tr("حالت تست زنده Zero-Admin (ماتریس SNI-Chunk × Delay)", "Live Zero-Admin SNI-Chunk × Delay probe matrix")
                            },
                            color = p.textMuted,
                            fontSize = 10.5.sp
                        )
                    }
                    SculptedButton(
                        text = tr("اجرای ماتریس تست", "Run Test Matrix"),
                        icon = Icons.Rounded.GridView,
                        loading = matrixBusy,
                        colorStart = p.accentAmethyst,
                        colorEnd = p.accentCyan,
                        onClick = {
                            if (!matrixBusy) {
                                syncInputsToConfig()
                                matrixBusy = true
                                matrixRows = emptyList()
                                scope.launch {
                                    SniSpoofingEngine.runMethodTestMatrix(SniSpoofingEngine.config.value, testDomainText) { row ->
                                        matrixRows = matrixRows + row
                                    }
                                    matrixBusy = false
                                    val passed = matrixRows.count { it.passed }
                                    DesktopToastManager.show("Matrix complete: $passed / ${matrixRows.size} passed")
                                }
                            }
                        }
                    )
                }

                Spacer(Modifier.height(10.dp))

                LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(matrixRows) { r ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(p.wellBg)
                                .border(0.8.dp, if (r.passed) p.emerald.copy(0.6f) else p.danger.copy(0.45f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = if (r.passed) "PASS" else "FAIL",
                                color = if (r.passed) p.emerald else p.danger,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Black,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.width(42.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${r.utls} • Repeat=${r.fakeRepeat} • Frag=${if (r.enableFragment) "ON(${r.sniChunk}B)" else "OFF"}",
                                    color = p.textPrimary,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                                if (r.detail.isNotBlank()) {
                                    Text(r.detail, color = p.textMuted, fontSize = 10.sp)
                                }
                            }
                            if (r.latencyMs > 0) {
                                Text("${r.latencyMs}ms", color = p.accentCyan, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                            }
                            if (r.passed) {
                                SculptedButton(
                                    text = tr("اعمال", "Apply"),
                                    icon = Icons.Rounded.CheckCircle,
                                    height = 26.dp,
                                    onClick = {
                                        SniSpoofingEngine.updateConfig {
                                            it.copy(
                                                utlsPreset = if (r.utls.startsWith("sni-split")) it.utlsPreset else r.utls,
                                                fakeRepeat = if (r.fakeRepeat > 0) r.fakeRepeat else it.fakeRepeat,
                                                enableFragment = r.enableFragment,
                                                sniChunkBytes = r.sniChunk
                                            )
                                        }
                                        DesktopToastManager.show("Applied passing SNI-Spoofing preset!")
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // 3. Live Engine Logs
            Sculpted3DCard(accent = p.accentCyan, modifier = Modifier.height(175.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("لاگ زنده SNI Spoofing", "SNI Spoofing Live Logs"), color = p.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    IconButton(onClick = { SniSpoofingEngine.clearLogs() }, modifier = Modifier.size(26.dp)) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear", tint = p.danger, modifier = Modifier.size(16.dp))
                    }
                }
                Spacer(Modifier.height(6.dp))
                SculptedWell(modifier = Modifier.fillMaxSize(), padding = PaddingValues(8.dp)) {
                    LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        items(logs.takeLast(50)) { line ->
                            Text(line, color = p.accentCyan, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            }
        }
    }
}
