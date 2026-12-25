package com.keepconnect.pro.ui.screens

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.keepconnect.pro.engine.AetherEngine
import com.keepconnect.pro.engine.AetherKeyIdentity
import com.keepconnect.pro.engine.AetherScanOptions
import com.keepconnect.pro.engine.AetherWarpKeyRequest
import com.keepconnect.pro.engine.TunnelOrchestrator
import com.keepconnect.pro.engine.WindowsNativeCoreManager
import com.keepconnect.pro.model.ConnectionStatus
import com.keepconnect.pro.model.ServerNode
import com.keepconnect.pro.parser.ParsedConfig
import com.keepconnect.pro.storage.AppRepository
import com.keepconnect.pro.ui.components.AetherBrandIcon
import com.keepconnect.pro.ui.components.DesktopToastManager
import com.keepconnect.pro.ui.components.Sculpted3DCard
import com.keepconnect.pro.ui.components.SculptedButton
import com.keepconnect.pro.ui.components.SculptedChip
import com.keepconnect.pro.ui.components.SculptedWell
import com.keepconnect.pro.ui.theme.LocalKeepPalette
import com.keepconnect.pro.ui.theme.tr
import kotlinx.coroutines.launch

@Composable
fun AetherStudioScreen() {
    val p = LocalKeepPalette.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val cores by WindowsNativeCoreManager.cores.collectAsState()
    val live by TunnelOrchestrator.liveState.collectAsState()
    val aetherRt by AetherEngine.runtimeState.collectAsState()
    val aetherCore = cores["aether"]
    val isAetherInstalled = aetherCore?.installed == true || AetherEngine.isBinaryInstalled()

    // Sub-tab: 0 = Core & Scanner, 1 = Keys / TLS / ECH, 2 = Psiphon & Tor Overlays, 3 = CLI & Console
    var activeSubTab by remember { mutableIntStateOf(0) }

    // Core & Endpoint Form State
    val savedOpts = remember { AetherEngine.getSavedScanOptions() }
    var profileName by remember { mutableStateOf("Aether • MASQUE H3") }
    var coreMode by remember { mutableStateOf("masque") }
    var ipVersion by remember { mutableStateOf(savedOpts.ipVersion) }
    var scanMode by remember { mutableStateOf(savedOpts.scanMode) }
    var obscurity by remember { mutableStateOf(savedOpts.obscurity) }
    var serverHost by remember { mutableStateOf("") }
    var serverPort by remember { mutableStateOf("") }
    var innerEndpoint by remember { mutableStateOf("") }
    var exitLoc by remember { mutableStateOf("") }
    var tunnelDns by remember { mutableStateOf("") }
    var opener by remember { mutableStateOf("auto") }
    var handshakeVia by remember { mutableStateOf("") }
    var nat64 by remember { mutableStateOf("") }

    // Keys, TLS, Fragment, ECH & Zero Trust
    var sni by remember { mutableStateOf("www.cloudflare.com") }
    var fingerprint by remember { mutableStateOf("chrome") }
    var fragmentEnabled by remember { mutableStateOf(true) }
    var fragmentSize by remember { mutableStateOf("2-5") }
    var fragmentDelay by remember { mutableStateOf("5-15") }
    var echEnabled by remember { mutableStateOf(false) }
    var echDns by remember { mutableStateOf("") }
    var echDomain by remember { mutableStateOf("cloudflare-ech.com") }
    var teamOrg by remember { mutableStateOf("") }
    var teamToken by remember { mutableStateOf("") }
    var teamId by remember { mutableStateOf("") }
    var teamSecret by remember { mutableStateOf("") }

    // Identity Registration State
    var identityStatuses by remember { mutableStateOf(AetherEngine.readIdentityStatuses()) }
    var selectedKeyId by remember { mutableStateOf(AetherKeyIdentity.ALL) }
    var apiAddrInput by remember { mutableStateOf("Default") }
    var apiSniInput by remember { mutableStateOf("Default") }
    var apiHostInput by remember { mutableStateOf("Default") }
    var fragApiHello by remember { mutableStateOf(true) }
    var useProxyReg by remember { mutableStateOf(true) }
    var echApiReq by remember { mutableStateOf(false) }
    var isRegistering by remember { mutableStateOf(false) }
    var regLog by remember { mutableStateOf("") }
    var isTestingEch by remember { mutableStateOf(false) }

    // Overlay: Psiphon & Tor
    var overlayMode by remember { mutableStateOf("off") }
    var psiphonCountry by remember { mutableStateOf("DE") }
    var psiphonTransport by remember { mutableStateOf("auto") }
    var psiphonTactics by remember { mutableStateOf("auto") }
    var psiphonBundled by remember { mutableStateOf(true) }
    var psiphonCdnLists by remember { mutableStateOf<Set<String>>(emptySet()) }
    var psiphonFrontingIps by remember { mutableStateOf("") }
    var psiphonCdnSni by remember { mutableStateOf("") }
    var torBridgeMode by remember { mutableStateOf("auto") }
    var torRelays by remember { mutableStateOf("auto") }
    var torRelayPorts by remember { mutableStateOf("web") }
    var torCountry by remember { mutableStateOf("ir") }
    var torDirectSecs by remember { mutableIntStateOf(0) }
    var torBridgeLines by remember { mutableStateOf("") }
    var customCommand by remember { mutableStateOf("") }

    // Live Scanner / Benchmark States
    var isFastScanning by remember { mutableStateOf(false) }
    var isDeepScanning by remember { mutableStateOf(false) }
    var isTunnelTesting by remember { mutableStateOf(false) }
    var isScanningCdn by remember { mutableStateOf(false) }
    var isFetchingMoat by remember { mutableStateOf(false) }
    var scanTested by remember { mutableIntStateOf(0) }
    var scanTotal by remember { mutableIntStateOf(0) }
    var scanFound by remember { mutableIntStateOf(0) }
    var topEndpoints by remember { mutableStateOf<List<Pair<String, Long>>>(emptyList()) }
    var statusBanner by remember { mutableStateOf("") }

    DisposableEffect(Unit) {
        onDispose { AetherEngine.cancelEndpointScan() }
    }

    fun buildParsedSnapshot(): ParsedConfig {
        val cleanHost = serverHost.trim().removeSurrounding("[", "]").ifBlank { "auto" }
        val cleanPort = if (cleanHost == "auto") 0 else (serverPort.toIntOrNull()?.takeIf { it in 1..65535 } ?: if (coreMode in setOf("wg", "wiw")) 2408 else 443)
        val psiModeStr = when (overlayMode) {
            "psiphon-only" -> "psiphon-only"
            "psiphon-reverse", "psi-masque-tor" -> "psiphon-reverse"
            "psiphon-chain", "tor-masque-psi" -> if (coreMode == "wg" && overlayMode == "psiphon-chain") "warp-psiphon" else "masque-psiphon"
            else -> "off"
        }
        val torModeStr = when (overlayMode) {
            "tor", "psi-masque-tor" -> "tor"
            "tor-reverse", "tor-masque-psi" -> "tor-reverse"
            "tor-only" -> "tor-only"
            else -> "off"
        }
        return ParsedConfig(
            protocol = "aether",
            name = profileName.trim().ifBlank { "Aether • ${coreMode.uppercase()}" },
            server = cleanHost,
            port = cleanPort,
            mode = coreMode,
            sni = sni.trim().ifBlank { "www.cloudflare.com" },
            fingerPrint = fingerprint,
            spiderX = psiphonCountry,
            aetherIpVersion = ipVersion,
            aetherScanMode = scanMode,
            aetherObscurity = obscurity,
            aetherInnerEndpoint = innerEndpoint.trim(),
            aetherFragment = fragmentEnabled,
            aetherFragmentSize = fragmentSize.trim(),
            aetherFragmentDelay = fragmentDelay.trim(),
            aetherEch = echEnabled,
            aetherEchDns = echDns.trim(),
            aetherEchDomain = echDomain.trim(),
            aetherExitLoc = exitLoc.trim().uppercase(),
            aetherDns = tunnelDns.trim(),
            aetherOpener = opener,
            aetherHandshakeVia = handshakeVia.trim().uppercase(),
            aetherNat64 = nat64.trim(),
            aetherTeamOrg = teamOrg.trim(),
            aetherTeamToken = teamToken.trim(),
            aetherTeamId = teamId.trim(),
            aetherTeamSecret = teamSecret.trim(),
            aetherCommand = customCommand.trim(),
            aetherPsiphonMode = psiModeStr,
            aetherPsiphonTransport = psiphonTransport,
            aetherPsiphonTactics = psiphonTactics,
            aetherPsiphonBundled = psiphonBundled,
            aetherPsiphonFrontingIps = psiphonFrontingIps.trim(),
            aetherPsiphonCdnLists = psiphonCdnLists.joinToString(","),
            aetherPsiphonCdnSni = psiphonCdnSni.trim(),
            aetherTorMode = torModeStr,
            aetherTorBridgeMode = torBridgeMode,
            aetherTorRelays = torRelays,
            aetherTorRelayPorts = torRelayPorts,
            aetherTorCountry = torCountry,
            aetherTorDirectSecs = torDirectSecs,
            aetherTorBridges = torBridgeLines.trim()
        )
    }

    fun toServerNode(cfg: ParsedConfig): ServerNode = ServerNode(
        name = cfg.name,
        address = cfg.server,
        port = cfg.port,
        protocol = "AETHER",
        rawConfig = cfg.toUriString(),
        groupName = "Aether Studio",
        countryCode = cfg.aetherExitLoc.take(2).ifBlank { cfg.spiderX.take(2).ifBlank { "DE" } }
    )

    Column(
        modifier = Modifier.fillMaxSize().padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ==================== TOP HERO HEADER ====================
        Sculpted3DCard(accent = p.accentCyan, padding = PaddingValues(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AetherBrandIcon(size = 34.dp)
                        Text(
                            text = tr("استودیو هسته Aether (نسخه بومی ویندوز x64)", "Aether Core Studio (Native Windows x64)"),
                            color = p.textPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Black
                        )
                        Text(
                            text = if (isAetherInstalled) (aetherCore?.version ?: "v2.5.0") else tr("نصب نشده", "Not Installed"),
                            color = if (isAetherInstalled) p.emerald else p.accentGold,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = statusBanner.ifBlank {
                            tr(
                                "MASQUE H2/H3 • WARP UDP • دوهاپ WIW/MIM/Gool • ثبت هویت --register • اسکن عمیق • فرگمنت/ECH • لایه Psiphon & Tor",
                                "MASQUE H2/H3 • WARP UDP • 2-Hop WIW/MIM/Gool • Native --register • Deep Scan • Fragment/ECH • Psiphon & Tor Overlays"
                            )
                        },
                        color = if (statusBanner.isNotBlank()) p.accentCyan else p.textMuted,
                        fontSize = 11.2.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!isAetherInstalled) {
                        SculptedButton(
                            text = tr("نصب aether.exe", "Install Aether"),
                            icon = Icons.Rounded.Download,
                            height = 36.dp,
                            loading = aetherCore?.isDownloading == true,
                            colorStart = p.accentGold,
                            colorEnd = Color(0xFFD97706),
                            onClick = {
                                scope.launch {
                                    val port = if (TunnelOrchestrator.isConnected) live.localSocksPort else 0
                                    val ok = WindowsNativeCoreManager.installOrUpdateCore("aether", port)
                                    statusBanner = if (ok) "Installed CluvexStudio/Aether Windows x64 successfully!" else "Failed installing Aether core"
                                    DesktopToastManager.show(statusBanner, error = !ok)
                                }
                            }
                        )
                    }
                    SculptedButton(
                        text = tr("ذخیره پروفایل", "Save Profile"),
                        icon = Icons.Rounded.BookmarkAdd,
                        height = 36.dp,
                        colorStart = p.accentAmethyst,
                        colorEnd = Color(0xFF4F46E5),
                        onClick = {
                            val node = toServerNode(buildParsedSnapshot())
                            AppRepository.addOrUpdateServer(node)
                            DesktopToastManager.show("Saved '${node.name}' to Servers")
                        }
                    )
                    SculptedButton(
                        text = if (live.status == ConnectionStatus.CONNECTED && aetherRt.running) tr("قطع Aether", "Disconnect") else tr("اتصال فوری Aether", "Connect Aether"),
                        icon = if (live.status == ConnectionStatus.CONNECTED && aetherRt.running) Icons.Rounded.Stop else Icons.Rounded.Bolt,
                        height = 36.dp,
                        colorStart = if (live.status == ConnectionStatus.CONNECTED && aetherRt.running) p.danger else p.emerald,
                        colorEnd = if (live.status == ConnectionStatus.CONNECTED && aetherRt.running) Color(0xFFB91C1C) else p.accentCyan,
                        onClick = {
                            if (live.status == ConnectionStatus.CONNECTED && aetherRt.running) {
                                TunnelOrchestrator.disconnect()
                            } else {
                                val node = toServerNode(buildParsedSnapshot())
                                AppRepository.addOrUpdateServer(node)
                                TunnelOrchestrator.connect(node)
                            }
                        }
                    )
                }
            }
            if (aetherCore?.isDownloading == true) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { aetherCore.progressPercent / 100f },
                    color = p.accentCyan,
                    trackColor = p.wellBg,
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp))
                )
            }
        }

        // ==================== SUB-TAB BAR ====================
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                Triple(0, Icons.Rounded.Radar, tr("۱. هسته، Endpoint و اسکنر دوگانه", "1. Core, Endpoint & Dual Scanner")),
                Triple(1, Icons.Rounded.Key, tr("۲. کلیدها (--register)، TLS، فرگمنت و ECH", "2. Identities (--register), TLS & ECH")),
                Triple(2, Icons.Rounded.Layers, tr("۳. لایه سایفون و تور (Psiphon / Tor)", "3. Psiphon & Tor Overlays")),
                Triple(3, Icons.Rounded.Terminal, tr("۴. پیش‌نمایش CLI و کنسول زنده Aether", "4. CLI Preview & Live Console"))
            ).forEach { (idx, ic, label) ->
                val sel = activeSubTab == idx
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(11.dp))
                        .background(if (sel) p.accentCyan.copy(alpha = 0.2f) else p.wellBg)
                        .border(1.dp, if (sel) p.accentCyan else p.cardBorder.copy(0.45f), RoundedCornerShape(11.dp))
                        .clickable { activeSubTab = idx }
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(ic, contentDescription = null, tint = if (sel) p.accentCyan else p.textMuted, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(label, color = if (sel) p.textPrimary else p.textMuted, fontSize = 11.5.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        // ==================== TAB BODY ====================
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (activeSubTab) {
                // ==================== SUB-TAB 0: CORE, ENDPOINT & DUAL SCANNER ====================
                0 -> Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Column(
                        modifier = Modifier.weight(1.05f).fillMaxHeight().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Sculpted3DCard(accent = p.accentCyan) {
                            Text(tr("پروتکل هسته Aether (۶ حالت بومی)", "Aether Core Protocol (6 Native Modes)"), color = p.textPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Black)
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = profileName,
                                onValueChange = { profileName = it },
                                label = { Text(tr("نام پروفایل", "Profile Name"), fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            AetherEngine.CORE_MODES.chunked(3).forEach { rowModes ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    rowModes.forEach { (mKey, title, sub) ->
                                        val sel = coreMode == mKey
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(if (sel) p.accentCyan.copy(alpha = 0.2f) else p.wellBg)
                                                .border(1.dp, if (sel) p.accentCyan else p.cardBorder.copy(0.45f), RoundedCornerShape(10.dp))
                                                .clickable {
                                                    coreMode = mKey
                                                    profileName = "Aether • $title"
                                                }
                                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                        ) {
                                            Text(title, color = if (sel) p.textPrimary else p.textMuted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                            Text(sub, color = if (sel) p.accentCyan else p.textMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                                        }
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                            }
                        }

                        Sculpted3DCard(accent = p.accentGold) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(tr("تنظیمات Endpoint، دوهاپ و مسیریابی", "Endpoint, 2-Hop & Routing Options"), color = p.textPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Black)
                                SculptedChip(
                                    label = tr("حالت Auto (بدون IP)", "Auto Endpoint"),
                                    selected = serverHost.isBlank(),
                                    onClick = { serverHost = ""; serverPort = ""; innerEndpoint = "" }
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                AetherEngine.IP_VERSIONS.forEach { iv ->
                                    SculptedChip(label = iv, selected = ipVersion == iv, onClick = { ipVersion = iv })
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = serverHost,
                                    onValueChange = { serverHost = it.trim().removeSurrounding("[", "]") },
                                    label = { Text(tr("IPv4/IPv6 (خالی = خودکار)", "Outer IP (blank = Auto)"), fontSize = 11.sp) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = serverPort,
                                    onValueChange = { serverPort = it.filter(Char::isDigit).take(5) },
                                    label = { Text("Port", fontSize = 11.sp) },
                                    singleLine = true,
                                    modifier = Modifier.width(96.dp)
                                )
                            }
                            if (coreMode in setOf("wiw", "mim", "gool")) {
                                Spacer(Modifier.height(6.dp))
                                OutlinedTextField(
                                    value = innerEndpoint,
                                    onValueChange = { innerEndpoint = it },
                                    label = { Text(tr("Inner Endpoint (هاپ دوم • مثال 162.159.193.5:2408)", "Inner Endpoint (Hop 2)"), fontSize = 11.sp) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (coreMode == "masque") {
                                Spacer(Modifier.height(8.dp))
                                Text(tr("بازکننده HTTP/3 (--opener) و Handshake-Via:", "HTTP/3 Opener & Handshake-Via:"), color = p.textMuted, fontSize = 11.sp)
                                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    AetherEngine.OPENER_MODES.forEach { op ->
                                        SculptedChip(label = op.uppercase(), selected = opener == op, onClick = { opener = op })
                                    }
                                    listOf("" to "Via:Off", "DE" to "Via:DE", "NL" to "Via:NL", "US" to "Via:US").forEach { (cc, lbl) ->
                                        SculptedChip(label = lbl, selected = handshakeVia == cc, onClick = { handshakeVia = cc })
                                    }
                                }
                            }
                            if (coreMode == "gool") {
                                Spacer(Modifier.height(8.dp))
                                Text("NAT64 (--nat64):", color = p.textMuted, fontSize = 11.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    AetherEngine.NAT64_PRESETS.forEach { (v, lbl) ->
                                        SculptedChip(label = lbl, selected = nat64 == v, onClick = { nat64 = v })
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = exitLoc,
                                    onValueChange = { exitLoc = it.uppercase() },
                                    label = { Text("--exit-loc (e.g. !IR,DE)", fontSize = 11.sp) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = tunnelDns,
                                    onValueChange = { tunnelDns = it },
                                    label = { Text("--dns (e.g. 1.1.1.1)", fontSize = 11.sp) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    // RIGHT: DUAL SCANNER & REAL TUNNEL DELAY TESTER
                    Column(
                        modifier = Modifier.weight(0.95f).fillMaxHeight().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Sculpted3DCard(accent = p.emerald) {
                            Text(tr("اسکنر دوگانه Endpoint و تست واقعی تونل", "Dual Endpoint Scanner & Real Tunnel Tester"), color = p.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Black)
                            Spacer(Modifier.height(8.dp))
                            Text(tr("دقت اسکن (--scan):", "Scan Precision (--scan):"), color = p.textMuted, fontSize = 11.sp)
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                AetherEngine.SCAN_MODES.forEach { sm ->
                                    SculptedChip(label = sm, selected = scanMode == sm, onClick = { scanMode = sm })
                                }
                            }
                            if (coreMode in setOf("wg", "wiw", "masque")) {
                                Spacer(Modifier.height(8.dp))
                                Text(tr("مبهم‌سازی پکت UDP (--noize):", "UDP Obfuscation (--noize):"), color = p.textMuted, fontSize = 11.sp)
                                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    AetherEngine.OBSCURITY_MODES.forEach { ob ->
                                        SculptedChip(label = ob, selected = obscurity == ob, onClick = { obscurity = ob })
                                    }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            if (isFastScanning || isDeepScanning) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = if (isDeepScanning) statusBanner.ifBlank { "Running aether.exe deep scan..." } else "Scanning $scanTested / $scanTotal • Hits: $scanFound",
                                        color = p.accentCyan,
                                        fontSize = 11.5.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                    SculptedButton(
                                        text = tr("توقف", "Stop"),
                                        icon = Icons.Rounded.Stop,
                                        height = 30.dp,
                                        colorStart = p.danger,
                                        colorEnd = Color(0xFFB91C1C),
                                        onClick = { AetherEngine.cancelEndpointScan() }
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                if (isFastScanning && scanTotal > 0) {
                                    LinearProgressIndicator(progress = { (scanTested.toFloat() / scanTotal.toFloat()).coerceIn(0f, 1f) }, color = p.emerald, trackColor = p.wellBg, modifier = Modifier.fillMaxWidth().height(5.dp))
                                } else {
                                    LinearProgressIndicator(color = p.accentCyan, trackColor = p.wellBg, modifier = Modifier.fillMaxWidth().height(5.dp))
                                }
                            } else {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SculptedButton(
                                        text = tr("اسکن سریع کلودفلر", "Fast Endpoint Scan"),
                                        icon = Icons.Rounded.Radar,
                                        height = 38.dp,
                                        colorStart = p.emerald,
                                        colorEnd = Color(0xFF059669),
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            isFastScanning = true; scanTested = 0; scanTotal = 48; scanFound = 0
                                            val isH2 = coreMode !in setOf("wg", "wiw")
                                            scope.launch {
                                                val res = AetherEngine.scanCloudflareEndpoints(
                                                    options = AetherScanOptions(scanMode, obscurity, ipVersion),
                                                    isH2OrMasque = isH2,
                                                    sni = sni.ifBlank { "www.cloudflare.com" }
                                                ) { t, tot, f -> scanTested = t; scanTotal = tot; scanFound = f }
                                                isFastScanning = false
                                                topEndpoints = res.topEndpoints
                                                if (res.rttMs > 0) {
                                                    serverHost = res.ip
                                                    serverPort = res.port.toString()
                                                }
                                                statusBanner = res.message
                                                DesktopToastManager.show(res.message, error = res.rttMs <= 0)
                                            }
                                        }
                                    )
                                    SculptedButton(
                                        text = tr("اسکن عمیق aether.exe", "Core Deep Scan"),
                                        icon = Icons.Rounded.VerifiedUser,
                                        height = 38.dp,
                                        colorStart = p.accentCyan,
                                        colorEnd = Color(0xFF0284C7),
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            isDeepScanning = true
                                            val snap = buildParsedSnapshot()
                                            scope.launch {
                                                val res = AetherEngine.scanWithNativeCore(snap) { line -> statusBanner = line.take(90) }
                                                isDeepScanning = false
                                                if (res.success && res.outerEndpoint.isNotBlank()) {
                                                    serverHost = res.outerEndpoint.substringBeforeLast(":").removeSurrounding("[", "]")
                                                    serverPort = res.outerEndpoint.substringAfterLast(":")
                                                    if (res.innerEndpoint.isNotBlank()) innerEndpoint = res.innerEndpoint
                                                    if (res.switchedSni.isNotBlank()) sni = res.switchedSni
                                                }
                                                statusBanner = res.message
                                                DesktopToastManager.show(res.message, error = !res.success)
                                            }
                                        }
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                SculptedButton(
                                    text = if (isTunnelTesting) tr("در حال تست واقعی داخل تونل...", "Measuring Real Tunnel HTTP 204...") else tr("تست پینگ واقعی داخل تونل (HTTP 204)", "Real Tunnel Delay Test (HTTP 204)"),
                                    icon = Icons.Rounded.Speed,
                                    height = 36.dp,
                                    loading = isTunnelTesting,
                                    colorStart = p.accentAmethyst,
                                    colorEnd = Color(0xFF4F46E5),
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {
                                        isTunnelTesting = true
                                        val snap = buildParsedSnapshot()
                                        scope.launch {
                                            val (ms, msg) = AetherEngine.measureRealTunnelPing(snap)
                                            isTunnelTesting = false
                                            statusBanner = msg
                                            DesktopToastManager.show(msg, error = ms <= 0)
                                        }
                                    }
                                )
                            }

                            if (topEndpoints.isNotEmpty()) {
                                Spacer(Modifier.height(10.dp))
                                Text(tr("بهترین Endpointهای یافت‌شده (کلیک برای انتخاب):", "Top Verified Endpoints (click to select):"), color = p.textMuted, fontSize = 11.sp)
                                Spacer(Modifier.height(6.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    topEndpoints.take(8).forEach { (ep, rtt) ->
                                        val h = ep.substringBeforeLast(":").removeSurrounding("[", "]")
                                        val prt = ep.substringAfterLast(":")
                                        val sel = serverHost == h && serverPort == prt
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(if (sel) p.emerald.copy(alpha = 0.16f) else p.wellBg)
                                                .border(0.8.dp, if (sel) p.emerald else p.cardBorder.copy(0.4f), RoundedCornerShape(8.dp))
                                                .clickable { serverHost = h; serverPort = prt; DesktopToastManager.show("Selected $ep") }
                                                .padding(horizontal = 10.dp, vertical = 6.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(ep, color = p.textPrimary, fontSize = 12.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                                            Text("${rtt} ms", color = p.emerald, fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // ==================== SUB-TAB 1: IDENTITIES (--register), TLS, FRAGMENT & ECH ====================
                1 -> Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Column(
                        modifier = Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Sculpted3DCard(accent = p.accentCyan) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(tr("هویت‌های واقعی هسته Aether (--register)", "Aether Core Identities (--register)"), color = p.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Black)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    SculptedButton(
                                        text = tr("بروزرسانی", "Refresh"),
                                        icon = Icons.Rounded.Refresh,
                                        height = 30.dp,
                                        onClick = { identityStatuses = AetherEngine.readIdentityStatuses() }
                                    )
                                    SculptedButton(
                                        text = tr("پاکسازی", "Clear"),
                                        icon = Icons.Rounded.DeleteSweep,
                                        height = 30.dp,
                                        colorStart = p.danger,
                                        colorEnd = Color(0xFFB91C1C),
                                        onClick = {
                                            statusBanner = AetherEngine.clearIdentities()
                                            identityStatuses = AetherEngine.readIdentityStatuses()
                                            DesktopToastManager.show(statusBanner)
                                        }
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                identityStatuses.forEach { st ->
                                    SculptedChip(
                                        label = (if (st.present) "✓ ${st.label}" else "○ ${st.label}") + if (st.ipv4.isNotBlank()) " (${st.ipv4})" else "",
                                        selected = st.present,
                                        onClick = {}
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                AetherKeyIdentity.entries.forEach { idItem ->
                                    SculptedChip(label = idItem.label, selected = selectedKeyId == idItem, onClick = { selectedKeyId = idItem })
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(value = apiAddrInput, onValueChange = { apiAddrInput = it }, label = { Text("API Address", fontSize = 10.5.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(value = apiSniInput, onValueChange = { apiSniInput = it }, label = { Text("API SNI", fontSize = 10.5.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(value = apiHostInput, onValueChange = { apiHostInput = it }, label = { Text("API Host", fontSize = 10.5.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(tr("فرگمنت ClientHello در ثبت کلید", "Fragment API ClientHello"), color = p.textPrimary, fontSize = 12.sp)
                                Switch(checked = fragApiHello, onCheckedChange = { fragApiHello = it })
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(tr("ثبت از طریق پروکسی فعال (--upstream)", "Register via Active VPN/Proxy"), color = p.textPrimary, fontSize = 12.sp)
                                Switch(checked = useProxyReg, onCheckedChange = { useProxyReg = it })
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(tr("الزام ECH برای API (--ech auto)", "Require ECH for API"), color = p.textPrimary, fontSize = 12.sp)
                                Switch(checked = echApiReq, onCheckedChange = { echApiReq = it })
                            }
                            if (regLog.isNotBlank()) {
                                Text(regLog, color = p.accentCyan, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace, maxLines = 2)
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SculptedButton(
                                    text = tr("ثبت هویت ${selectedKeyId.label} (--register)", "Register ${selectedKeyId.label} (--register)"),
                                    icon = Icons.Rounded.Key,
                                    height = 38.dp,
                                    loading = isRegistering,
                                    colorStart = p.emerald,
                                    colorEnd = p.accentCyan,
                                    modifier = Modifier.weight(1.2f),
                                    onClick = {
                                        isRegistering = true
                                        val req = AetherWarpKeyRequest(
                                            identity = selectedKeyId, apiAddress = apiAddrInput, apiSni = apiSniInput,
                                            apiHost = apiHostInput, fragmentClientHello = fragApiHello, fragmentSize = fragmentSize,
                                            fragmentDelay = fragmentDelay, echEnabled = echApiReq, echDns = echDns,
                                            echDomain = echDomain, fingerprint = fingerprint, useActiveProxyUpstream = useProxyReg
                                        )
                                        scope.launch {
                                            val port = if (TunnelOrchestrator.isConnected) live.localSocksPort else 0
                                            val res = AetherEngine.registerIdentityNative(req, port) { line -> regLog = line.take(90) }
                                            isRegistering = false
                                            identityStatuses = AetherEngine.readIdentityStatuses()
                                            statusBanner = res.summary
                                            DesktopToastManager.show(res.summary, error = !res.success)
                                        }
                                    }
                                )
                                SculptedButton(
                                    text = tr("تولید کلید WARP مستقیم", "Direct WARP Key"),
                                    icon = Icons.Rounded.AutoFixHigh,
                                    height = 38.dp,
                                    colorStart = p.accentAmethyst,
                                    colorEnd = Color(0xFF4F46E5),
                                    modifier = Modifier.weight(0.8f),
                                    onClick = {
                                        scope.launch {
                                            val port = if (TunnelOrchestrator.isConnected) live.localSocksPort else 0
                                            val acc = AetherEngine.fetchWarpCredentialsDirect(AetherWarpKeyRequest(useActiveProxyUpstream = useProxyReg), port)
                                            statusBanner = acc.statusMessage
                                            if (acc.isOnlineRegistered) {
                                                clipboard.setText(AnnotatedString("PrivateKey=${acc.privateKey}\nReserved=${acc.reservedBytes}\nIP=${acc.tunnelAddresses}"))
                                            }
                                            DesktopToastManager.show(acc.statusMessage, error = !acc.isOnlineRegistered)
                                        }
                                    }
                                )
                            }
                        }

                        Sculpted3DCard(accent = p.accentGold) {
                            Text(tr("حساب Cloudflare Zero Trust / WARP Team (اختیاری)", "Cloudflare Zero Trust / WARP Team (Optional)"), color = p.textPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Black)
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(value = teamOrg, onValueChange = { teamOrg = it }, label = { Text("--team <org>", fontSize = 10.5.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(value = teamToken, onValueChange = { teamToken = it }, label = { Text("--access-token (JWT)", fontSize = 10.5.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(value = teamId, onValueChange = { teamId = it }, label = { Text("--access-id", fontSize = 10.5.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(value = teamSecret, onValueChange = { teamSecret = it }, label = { Text("--access-secret", fontSize = 10.5.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                            }
                        }
                    }

                    // RIGHT: SNI, BORINGSSL FINGERPRINTS, FRAGMENT & ECH
                    Column(
                        modifier = Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Sculpted3DCard(accent = p.accentAmethyst) {
                            Text(tr("MASQUE SNI، اثرانگشت BoringSSL، فرگمنت و ECH", "MASQUE SNI, BoringSSL Fingerprint, Fragment & ECH"), color = p.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Black)
                            Spacer(Modifier.height(8.dp))
                            val activeSnis = AetherEngine.parseExtraMasqueSnis(sni)
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                SculptedChip(label = "auto", selected = sni.trim().equals("auto", true), onClick = { sni = "auto" })
                                AetherEngine.MASQUE_SNI_PRESETS.forEach { preset ->
                                    val isSel = activeSnis.any { it.equals(preset, true) }
                                    SculptedChip(
                                        label = preset,
                                        selected = isSel,
                                        onClick = {
                                            val next = if (isSel) activeSnis.filterNot { it.equals(preset, true) } else (activeSnis + preset).distinct()
                                            sni = next.joinToString(", ")
                                        }
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            OutlinedTextField(value = sni, onValueChange = { sni = it }, label = { Text("--masque-sni (auto or comma list)", fontSize = 11.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(8.dp))
                            Text(tr("اثر انگشت TLS (BoringSSL):", "TLS ClientHello Fingerprint (BoringSSL):"), color = p.textMuted, fontSize = 11.sp)
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                AetherEngine.FINGERPRINT_PRESETS.forEach { fp ->
                                    SculptedChip(label = fp, selected = fingerprint == fp, onClick = { fingerprint = fp })
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(tr("فرگمنت ClientHello (--fragment)", "Fragment ClientHello (--fragment)"), color = p.textPrimary, fontSize = 12.sp)
                                Switch(checked = fragmentEnabled, onCheckedChange = { fragmentEnabled = it })
                            }
                            if (fragmentEnabled) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(value = fragmentSize, onValueChange = { fragmentSize = it }, label = { Text("--fragment-size (2-5)", fontSize = 10.5.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                                    OutlinedTextField(value = fragmentDelay, onValueChange = { fragmentDelay = it }, label = { Text("--fragment-delay ms (5-15)", fontSize = 10.5.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(tr("رمزنگاری SNI با ECH (--ech auto)", "Encrypted Client Hello (--ech auto)"), color = p.textPrimary, fontSize = 12.sp)
                                Switch(checked = echEnabled, onCheckedChange = { echEnabled = it })
                            }
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                AetherEngine.ECH_DOMAIN_OPTIONS.forEach { dom ->
                                    SculptedChip(label = dom, selected = echDomain == dom, onClick = { echDomain = dom })
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(value = echDns, onValueChange = { echDns = it }, label = { Text("--ech-dns (optional)", fontSize = 10.5.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                                SculptedButton(
                                    text = tr("تست زنده ECH", "Probe ECH"),
                                    icon = Icons.Rounded.Shield,
                                    height = 38.dp,
                                    loading = isTestingEch,
                                    onClick = {
                                        isTestingEch = true
                                        scope.launch {
                                            val b64 = AetherEngine.fetchEchConfigBase64(echDomain)
                                            isTestingEch = false
                                            statusBanner = if (!b64.isNullOrBlank()) "ECH Type-65 verified for $echDomain (${b64.length} chars)" else "ECH Type-65 query failed for $echDomain"
                                            DesktopToastManager.show(statusBanner, error = b64.isNullOrBlank())
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                // ==================== SUB-TAB 2: PSIPHON & TOR OVERLAYS ====================
                2 -> Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Column(
                        modifier = Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Sculpted3DCard(accent = p.accentCyan) {
                            Text(tr("لایه مکمل (Psiphon & Tor Overlay Routing)", "Overlay Routing Mode (Psiphon / Tor / Nested)"), color = p.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Black)
                            Spacer(Modifier.height(8.dp))
                            listOf(
                                "off" to tr("مستقیم (Off)", "Direct (Off)"),
                                "psiphon-chain" to "Aether ➔ Psiphon",
                                "psiphon-reverse" to "Psiphon ➔ MASQUE",
                                "psiphon-only" to "Psiphon-Only",
                                "tor" to "Aether ➔ Tor",
                                "tor-reverse" to "Tor ➔ MASQUE",
                                "tor-only" to "Tor-Only",
                                "psi-masque-tor" to "Psi ➔ M ➔ Tor",
                                "tor-masque-psi" to "Tor ➔ M ➔ Psi"
                            ).chunked(3).forEach { rowOv ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    rowOv.forEach { (k, lbl) ->
                                        SculptedChip(label = lbl, selected = overlayMode == k, onClick = { overlayMode = k })
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                            }
                        }

                        Sculpted3DCard(accent = p.accentGold) {
                            Text(tr("تنظیمات و ابزارهای Psiphon", "Psiphon Overlay & Fronting Tools"), color = p.textPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Black)
                            Spacer(Modifier.height(8.dp))
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                AetherEngine.PSIPHON_REGIONS.forEach { (cc, lbl) ->
                                    SculptedChip(label = lbl, selected = psiphonCountry == cc, onClick = { psiphonCountry = cc })
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("auto", "cdn", "direct").forEach { m ->
                                    SculptedChip(label = "Mode:${m.uppercase()}", selected = psiphonTransport == m, onClick = { psiphonTransport = m })
                                }
                                AetherEngine.PSIPHON_TACTICS_MODES.forEach { t ->
                                    SculptedChip(label = "Tactics:${t.uppercase()}", selected = psiphonTactics == t, onClick = { psiphonTactics = t })
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(tr("استفاده از لیست سرورهای داخلی امضاشده (RSA)", "Use RSA-Verified Bundled Server List"), color = p.textPrimary, fontSize = 12.sp)
                                Switch(checked = psiphonBundled, onCheckedChange = { psiphonBundled = it })
                            }
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                AetherEngine.PSIPHON_CDN_SETS.forEach { (k, lbl) ->
                                    val chk = k in psiphonCdnLists
                                    SculptedChip(label = lbl, selected = chk, onClick = {
                                        psiphonCdnLists = if (chk) psiphonCdnLists - k else psiphonCdnLists + k
                                    })
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(value = psiphonFrontingIps, onValueChange = { psiphonFrontingIps = it }, label = { Text("--psiphon-cdn-ips", fontSize = 10.5.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(value = psiphonCdnSni, onValueChange = { psiphonCdnSni = it }, label = { Text("--psiphon-cdn-sni", fontSize = 10.5.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SculptedButton(
                                    text = tr("اسکن آی‌پی CDN", "Scan CDN IPs"),
                                    icon = Icons.Rounded.Radar,
                                    height = 34.dp,
                                    loading = isScanningCdn,
                                    onClick = {
                                        isScanningCdn = true
                                        scope.launch {
                                            val (ips, msg) = AetherEngine.scanPsiphonCdnFrontingIps()
                                            isScanningCdn = false
                                            if (ips.isNotEmpty()) psiphonFrontingIps = ips.joinToString(", ")
                                            statusBanner = msg
                                            DesktopToastManager.show(msg, error = ips.isEmpty())
                                        }
                                    }
                                )
                                SculptedButton(
                                    text = tr("بررسی لیست RSA", "Verify Server List"),
                                    icon = Icons.Rounded.VerifiedUser,
                                    height = 34.dp,
                                    colorStart = p.emerald,
                                    colorEnd = Color(0xFF059669),
                                    onClick = {
                                        val f = AetherEngine.unpackBundledPsiphonServerList()
                                        val ok = f != null && f.isFile
                                        statusBanner = if (ok) "RSA-verified psiphon-servers.txt ready (${f.length() / 1024} KB)" else "Bundled psiphon_servers.dat verification failed"
                                        DesktopToastManager.show(statusBanner, error = !ok)
                                    }
                                )
                                SculptedButton(
                                    text = tr("پاکسازی کش", "Clear Cache"),
                                    icon = Icons.Rounded.DeleteSweep,
                                    height = 34.dp,
                                    colorStart = p.danger,
                                    colorEnd = Color(0xFFB91C1C),
                                    onClick = {
                                        statusBanner = AetherEngine.clearPsiphonCache()
                                        DesktopToastManager.show(statusBanner)
                                    }
                                )
                            }
                        }
                    }

                    // RIGHT: TOR BRIDGES & CIRCUMVENTION TOOLS
                    Column(
                        modifier = Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Sculpted3DCard(accent = p.accentAmethyst) {
                            Text(tr("پل‌ها و دورزدن فیلترینگ Tor (Arti / Moat / Snowflake)", "Tor Bridges & Circumvention (Arti / Moat / Snowflake)"), color = p.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Black)
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("auto" to "Auto", "always" to "Bridges First", "off" to "Direct Only", "custom" to "Custom").forEach { (k, lbl) ->
                                    SculptedChip(label = lbl, selected = torBridgeMode == k, onClick = { torBridgeMode = k })
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("auto" to "Relays:Auto", "only" to "Relays Only", "off" to "BridgeDB").forEach { (k, lbl) ->
                                    SculptedChip(label = lbl, selected = torRelays == k, onClick = { torRelays = k })
                                }
                                listOf("web" to "Ports:Web", "any" to "Ports:Any").forEach { (k, lbl) ->
                                    SculptedChip(label = lbl, selected = torRelayPorts == k, onClick = { torRelayPorts = k })
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                AetherEngine.TOR_COUNTRIES.forEach { (cc, lbl) ->
                                    SculptedChip(label = "Country:$lbl", selected = torCountry == cc, onClick = { torCountry = cc })
                                }
                                AetherEngine.TOR_DIRECT_SECS_OPTIONS.forEach { (s, lbl) ->
                                    SculptedChip(label = "Direct:$lbl", selected = torDirectSecs == s, onClick = { torDirectSecs = s })
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            val parsedBridges = remember(torBridgeLines) { AetherEngine.parseAndValidateTorBridges(torBridgeLines) }
                            Text(parsedBridges.badgeText(false), color = if (parsedBridges.total > 0) p.emerald else p.textMuted, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SculptedButton(
                                    text = tr("دریافت پل زنده Moat", "Fetch Tor Moat"),
                                    icon = Icons.Rounded.Download,
                                    height = 34.dp,
                                    loading = isFetchingMoat,
                                    colorStart = p.emerald,
                                    colorEnd = p.accentCyan,
                                    onClick = {
                                        isFetchingMoat = true
                                        scope.launch {
                                            val port = if (TunnelOrchestrator.isConnected) live.localSocksPort else 0
                                            val (lines, msg) = AetherEngine.fetchTorMoatBridges(torCountry.ifBlank { "ir" }, port)
                                            isFetchingMoat = false
                                            if (lines.isNotEmpty()) {
                                                torBridgeLines = lines.joinToString("\n")
                                                torBridgeMode = "custom"
                                            }
                                            statusBanner = msg
                                            DesktopToastManager.show(msg, error = lines.isEmpty())
                                        }
                                    }
                                )
                                SculptedButton(
                                    text = "+ Snowflake",
                                    icon = Icons.Rounded.AutoFixHigh,
                                    height = 34.dp,
                                    onClick = {
                                        val merged = (AetherEngine.parseAndValidateTorBridges(torBridgeLines).cleanLines + AetherEngine.BUILTIN_SNOWFLAKE_BRIDGES).distinct()
                                        torBridgeLines = merged.joinToString("\n")
                                        torBridgeMode = "custom"
                                        DesktopToastManager.show("Added official Tor Snowflake bridges")
                                    }
                                )
                                SculptedButton(
                                    text = tr("پاکسازی کش Tor", "Clear Tor Cache"),
                                    icon = Icons.Rounded.DeleteSweep,
                                    height = 34.dp,
                                    colorStart = p.danger,
                                    colorEnd = Color(0xFFB91C1C),
                                    onClick = {
                                        statusBanner = AetherEngine.clearTorCache()
                                        DesktopToastManager.show(statusBanner)
                                    }
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = torBridgeLines,
                                onValueChange = { torBridgeLines = it },
                                label = { Text("Custom Tor Bridges (obfs4 / snowflake / webtunnel — 1 per line)", fontSize = 10.5.sp) },
                                minLines = 5,
                                maxLines = 8,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                // ==================== SUB-TAB 3: CLI PREVIEW, CUSTOM CMD & LIVE CONSOLE ====================
                3 -> Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val snap = buildParsedSnapshot()
                    val previewCmd = AetherEngine.previewCliCommand(snap)
                    Sculpted3DCard(accent = p.accentCyan) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(tr("پیش‌نمایش دستور اجرایی Aether CLI", "Live Aether CLI Command Preview"), color = p.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Black)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SculptedButton(
                                    text = tr("کپی CLI", "Copy CLI"),
                                    icon = Icons.Rounded.ContentCopy,
                                    height = 32.dp,
                                    onClick = {
                                        clipboard.setText(AnnotatedString(previewCmd))
                                        DesktopToastManager.show("Copied Aether CLI command")
                                    }
                                )
                                SculptedButton(
                                    text = tr("کپی لینک aether://", "Copy aether:// URI"),
                                    icon = Icons.Rounded.ContentCopy,
                                    height = 32.dp,
                                    colorStart = p.accentAmethyst,
                                    colorEnd = Color(0xFF4F46E5),
                                    onClick = {
                                        clipboard.setText(AnnotatedString(snap.toUriString()))
                                        DesktopToastManager.show("Copied compatible aether:// URI (works on Android & Windows)")
                                    }
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        SculptedWell(padding = PaddingValues(10.dp)) {
                            Text(previewCmd, color = p.accentCyan, fontSize = 11.5.sp, fontFamily = FontFamily.Monospace)
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = customCommand,
                            onValueChange = { customCommand = it },
                            label = { Text(tr("دستور سفارشی CLI (اختیاری • جایگزین فلگ‌های بالا)", "Custom CLI Override (optional — overrides flags above)"), fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Sculpted3DCard(accent = p.emerald, modifier = Modifier.weight(1f)) {
                        Text(tr("کنسول زنده هسته Aether", "Live Aether Core Console"), color = p.textPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Black)
                        Spacer(Modifier.height(8.dp))
                        SculptedWell(modifier = Modifier.weight(1f).fillMaxWidth(), padding = PaddingValues(10.dp)) {
                            Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                val lines = aetherRt.lastLogs
                                if (lines.isEmpty()) {
                                    Text(tr("هنوز لاگی از هسته Aether ثبت نشده است. روی «اتصال فوری Aether» یا یکی از ابزارهای اسکن کلیک کنید.", "No Aether runtime logs yet. Connect or run a scan/register tool."), color = p.textMuted, fontSize = 11.5.sp)
                                } else {
                                    lines.forEach { line ->
                                        Text(line, color = p.textPrimary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
