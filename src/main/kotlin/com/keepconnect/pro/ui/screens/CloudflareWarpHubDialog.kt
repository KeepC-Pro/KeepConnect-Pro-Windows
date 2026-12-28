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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.keepconnect.pro.engine.AetherEngine
import com.keepconnect.pro.engine.AetherKeyIdentity
import com.keepconnect.pro.engine.AetherScanOptions
import com.keepconnect.pro.engine.AetherWarpKeyRequest
import com.keepconnect.pro.engine.TunnelOrchestrator
import com.keepconnect.pro.model.ServerNode
import com.keepconnect.pro.parser.ParsedConfig
import com.keepconnect.pro.storage.AppRepository
import com.keepconnect.pro.ui.components.CloudflareWarpBrandIcon
import com.keepconnect.pro.ui.components.CountryFlagIcon
import com.keepconnect.pro.ui.components.DesktopToastManager
import com.keepconnect.pro.ui.components.Sculpted3DCard
import com.keepconnect.pro.ui.components.SculptedButton
import com.keepconnect.pro.ui.components.SculptedChip
import com.keepconnect.pro.ui.components.SculptedWell
import com.keepconnect.pro.ui.theme.LocalKeepPalette
import com.keepconnect.pro.ui.theme.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class WarpFreeMode(
    val id: String,
    val titleEn: String,
    val titleFa: String,
    val descEn: String,
    val descFa: String,
    val badge: String,
    val isTcpH2: Boolean
) {
    WARP_TURBO_WG(
        id = "wg",
        titleEn = "WARP Turbo (WireGuard + Noise)",
        titleFa = "WARP توربو (WireGuard ضد فیلتر)",
        descEn = "Ultra-fast Cloudflare 1.1.1.1 Anycast UDP with built-in Noise/AmneziaWG packet obfuscation",
        descFa = "پرسرعت‌ترین حالت Cloudflare 1.1.1.1 با پوشاننده ضد DPI برای استریم، دانلود و پینگ پایین",
        badge = "TURBO UDP",
        isTcpH2 = false
    ),
    WARP_IN_WARP(
        id = "wiw",
        titleEn = "WARP-in-WARP (2-Hop Unblock)",
        titleFa = "دو لایه WARP-in-WARP (رفع تحریم)",
        descEn = "Double-hop Cloudflare tunnel that hides your Iran IP and unlocks ChatGPT, Gemini & global apps",
        descFa = "اتصال دوپله‌ای WARP برای تغییر کامل آی‌پی و باز کردن سرویس‌های تحریمی با سرعت بالا",
        badge = "2-HOP",
        isTcpH2 = false
    ),
    WARP_H2_TCP(
        id = "masque-h2",
        titleEn = "WARP over HTTPS/H2 (Anti-UDP Block)",
        titleFa = "WARP روی HTTPS/H2 (ضد مسدودی UDP)",
        descEn = "Carries Cloudflare WARP over standard TLS 443 HTTP/2 when your ISP throttles or blocks UDP",
        descFa = "عبور ترافیک WARP از پورت استاندارد 443 HTTPS برای زمان‌هایی که ISP پورت‌های UDP را می‌بندد",
        badge = "TCP H2",
        isTcpH2 = true
    ),
    WARP_PSIPHON(
        id = "warp-psiphon",
        titleEn = "WARP + Psiphon (Multi-Country)",
        titleFa = "WARP + سایفون (انتخاب کشور)",
        descEn = "Combines Cloudflare WARP high-speed backbone with selectable Psiphon exit country",
        descFa = "ترکیب سرعت شبکه کلادفلر با انتخاب دقیق کشور خروجی (آلمان، هلند، آمریکا و...)",
        badge = "GEO EXIT",
        isTcpH2 = false
    )
}

@Composable
fun CloudflareWarpHubDialog(onDismiss: () -> Unit) {
    val p = LocalKeepPalette.current
    val scope = rememberCoroutineScope()
    val live by TunnelOrchestrator.liveState.collectAsState()
    val warpOrange = Color(0xFFF97316)

    var selectedMode by remember { mutableStateOf(WarpFreeMode.WARP_TURBO_WG) }
    var ipVersion by remember { mutableStateOf("IPv4") }
    var obscurity by remember { mutableStateOf("Aggressive") }
    var enableFragment by remember { mutableStateOf(true) }
    var selectedCountry by remember { mutableStateOf("DE") }

    val savedEp = remember { AetherEngine.getLastGoodEndpoint() }
    var pickedEndpoint by remember { mutableStateOf(savedEp?.let { "${it.first}:${it.second}" } ?: "auto") }
    var topEndpoints by remember { mutableStateOf<List<Pair<String, Long>>>(emptyList()) }

    var identities by remember { mutableStateOf(AetherEngine.readIdentityStatuses()) }
    var isScanning by remember { mutableStateOf(false) }
    var scanProgress by remember { mutableStateOf(0f) }
    var isRegistering by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf("") }

    val activeId = identities.firstOrNull { it.present }

    fun buildNode(): ServerNode {
        val (epHost, epPort) = if (pickedEndpoint.isBlank() || pickedEndpoint.equals("auto", true)) {
            "auto" to 0
        } else {
            val h = pickedEndpoint.substringBeforeLast(":")
            val pt = pickedEndpoint.substringAfterLast(":").toIntOrNull() ?: if (selectedMode.isTcpH2) 443 else 2408
            h to pt
        }

        val aetherMode = when (selectedMode) {
            WarpFreeMode.WARP_TURBO_WG -> "wg"
            WarpFreeMode.WARP_IN_WARP -> "wiw"
            WarpFreeMode.WARP_H2_TCP -> "masque-h2"
            WarpFreeMode.WARP_PSIPHON -> "wg"
        }
        val psiMode = if (selectedMode == WarpFreeMode.WARP_PSIPHON) "warp-psiphon" else "off"
        val label = when (selectedMode) {
            WarpFreeMode.WARP_TURBO_WG -> "Cloudflare WARP Turbo"
            WarpFreeMode.WARP_IN_WARP -> "Cloudflare WARP-in-WARP (2-Hop)"
            WarpFreeMode.WARP_H2_TCP -> "Cloudflare WARP HTTPS/H2"
            WarpFreeMode.WARP_PSIPHON -> "Cloudflare WARP • $selectedCountry"
        }

        val cfg = ParsedConfig(
            protocol = "aether",
            name = label,
            server = epHost,
            port = epPort,
            mode = aetherMode,
            sni = "www.cloudflare.com",
            fingerPrint = "chrome",
            aetherScanMode = "Fast",
            aetherIpVersion = ipVersion,
            aetherObscurity = obscurity,
            aetherFragment = enableFragment,
            aetherFragmentSize = "2-5",
            aetherFragmentDelay = "5-15",
            spiderX = if (selectedMode == WarpFreeMode.WARP_PSIPHON) selectedCountry else "DE",
            aetherPsiphonMode = psiMode
        )

        return ServerNode(
            name = label,
            address = epHost,
            port = epPort,
            protocol = "WARP",
            rawConfig = cfg.toUriString(),
            groupName = "Built-in Free",
            countryCode = if (selectedMode == WarpFreeMode.WARP_PSIPHON) selectedCountry else "US",
            isVipLocked = true
        )
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            modifier = Modifier
                .fillMaxSize(0.88f)
                .clip(RoundedCornerShape(18.dp))
                .background(p.sidebarBg)
                .border(1.2.dp, warpOrange.copy(alpha = 0.65f), RoundedCornerShape(18.dp))
                .padding(18.dp)
        ) {
            Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        CloudflareWarpBrandIcon(size = 40.dp)
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = tr("سرویس رایگان و پرسرعت Cloudflare WARP (1.1.1.1 Turbo)", "Cloudflare WARP Free (1.1.1.1 High-Speed Turbo)"),
                                    color = p.textPrimary,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Black
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(warpOrange.copy(alpha = 0.18f))
                                        .border(0.8.dp, warpOrange.copy(0.6f), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 7.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = "FREE • UNLIMITED",
                                        color = warpOrange,
                                        fontSize = 9.5.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Black
                                    )
                                }
                            }
                            Text(
                                text = statusMsg.ifBlank {
                                    if (activeId != null) {
                                        tr(
                                            "هویت رایگان WARP آماده است (${activeId.ipv4.ifBlank { "172.16.0.2" }}) • اندپوینت: $pickedEndpoint",
                                            "Free WARP Identity Ready (${activeId.ipv4.ifBlank { "172.16.0.2" }}) • Endpoint: $pickedEndpoint"
                                        )
                                    } else {
                                        tr(
                                            "۱۰۰٪ رایگان و نامحدود با شبکه جهانی Anycast کلادفلر • ثبت کلید خودکار هنگام اتصال",
                                            "100% Free & Unlimited on Cloudflare Global Anycast • Auto-registers key on connect"
                                        )
                                    }
                                },
                                color = if (statusMsg.isNotBlank()) p.emerald else p.textMuted,
                                fontSize = 11.5.sp
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = p.textPrimary)
                    }
                }

                Column(
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 1. High-Speed WARP Free Mode Picker
                    Sculpted3DCard(accent = warpOrange, padding = PaddingValues(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Bolt, contentDescription = null, tint = warpOrange, modifier = Modifier.size(18.dp))
                            Text(
                                text = tr("۱. انتخاب حالت پرسرعت WARP Free", "1. Select Cloudflare WARP Free Mode"),
                                color = p.textPrimary,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        val rows = WarpFreeMode.entries.chunked(2)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            rows.forEach { pair ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    pair.forEach { m ->
                                        val isSel = selectedMode == m
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(if (isSel) warpOrange.copy(alpha = 0.16f) else p.wellBg)
                                                .border(
                                                    width = if (isSel) 1.25.dp else 0.75.dp,
                                                    color = if (isSel) warpOrange else p.cardBorder.copy(0.5f),
                                                    shape = RoundedCornerShape(12.dp)
                                                )
                                                .clickable { selectedMode = m }
                                                .padding(11.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = tr(m.titleFa, m.titleEn),
                                                    color = p.textPrimary,
                                                    fontSize = 12.2.sp,
                                                    fontWeight = FontWeight.Black,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = m.badge,
                                                    color = if (isSel) warpOrange else p.textMuted,
                                                    fontSize = 9.5.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                            Text(
                                                text = tr(m.descFa, m.descEn),
                                                color = p.textMuted,
                                                fontSize = 10.5.sp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (selectedMode == WarpFreeMode.WARP_PSIPHON) {
                            Spacer(Modifier.height(10.dp))
                            Text(tr("انتخاب کشور خروجی WARP + Psiphon:", "WARP + Psiphon Exit Country:"), color = p.textMuted, fontSize = 11.sp)
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                AetherEngine.PSIPHON_REGIONS.forEach { (cc, name) ->
                                    val isSel = selectedCountry == cc
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(if (isSel) p.accentCyan.copy(0.20f) else p.wellBg)
                                            .border(0.9.dp, if (isSel) p.accentCyan else p.cardBorder.copy(0.45f), RoundedCornerShape(9.dp))
                                            .clickable { selectedCountry = cc }
                                            .padding(horizontal = 9.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        CountryFlagIcon(countryCode = cc, width = 20.dp, height = 14.dp, cornerRadius = 3.dp)
                                        Text(name, color = if (isSel) p.accentCyan else p.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }

                    // 2. Clean Cloudflare Endpoint Scanner + Free Identity Registration
                    Sculpted3DCard(accent = p.emerald, padding = PaddingValues(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = tr("۲. اسکنر سریع آی‌پی تمیز کلادفلر و ثبت کلید رایگان", "2. Clean Cloudflare Endpoint Scanner & Free Key Registration"),
                                    color = p.textPrimary,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Black
                                )
                                Text(
                                    text = "Active Endpoint: $pickedEndpoint",
                                    color = p.accentCyan,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SculptedButton(
                                    text = tr("ثبت کلید رایگان WARP", "Register Free Key"),
                                    icon = Icons.Rounded.Key,
                                    height = 34.dp,
                                    loading = isRegistering,
                                    colorStart = p.accentAmethyst,
                                    colorEnd = p.accentCyan,
                                    onClick = {
                                        if (!isRegistering) {
                                            isRegistering = true
                                            scope.launch {
                                                val port = if (TunnelOrchestrator.isConnected) live.localSocksPort else 0
                                                val res = if (AetherEngine.isBinaryInstalled()) {
                                                    val r = AetherEngine.registerIdentityNative(
                                                        AetherWarpKeyRequest(identity = AetherKeyIdentity.ALL),
                                                        activeSocksPort = port
                                                    )
                                                    r.success to r.summary
                                                } else {
                                                    val acc = AetherEngine.fetchWarpCredentialsDirect(
                                                        AetherWarpKeyRequest(identity = AetherKeyIdentity.WIREGUARD),
                                                        activeSocksPort = port
                                                    )
                                                    acc.isOnlineRegistered to acc.statusMessage
                                                }
                                                identities = withContext(Dispatchers.IO) { AetherEngine.readIdentityStatuses() }
                                                statusMsg = res.second
                                                isRegistering = false
                                                DesktopToastManager.show(res.second, error = !res.first)
                                            }
                                        }
                                    }
                                )
                                SculptedButton(
                                    text = tr("اسکن سریع Endpoint", "Scan Clean Endpoints"),
                                    icon = Icons.Rounded.Radar,
                                    height = 34.dp,
                                    loading = isScanning,
                                    colorStart = p.emerald,
                                    colorEnd = p.accentCyan,
                                    onClick = {
                                        if (!isScanning) {
                                            isScanning = true
                                            scanProgress = 0.05f
                                            scope.launch {
                                                val res = AetherEngine.scanCloudflareEndpoints(
                                                    options = AetherScanOptions(scanMode = "Fast", obscurity = obscurity, ipVersion = ipVersion),
                                                    isH2OrMasque = selectedMode.isTcpH2,
                                                    sni = "www.cloudflare.com",
                                                    maxCandidates = 40
                                                ) { tested, total, _ ->
                                                    scanProgress = (tested.toFloat() / total.coerceAtLeast(1).toFloat()).coerceIn(0.05f, 1f)
                                                }
                                                if (res.topEndpoints.isNotEmpty()) {
                                                    topEndpoints = res.topEndpoints.take(8)
                                                    pickedEndpoint = res.topEndpoints.first().first
                                                    AetherEngine.saveLastGoodEndpoint(res.ip, res.port)
                                                }
                                                statusMsg = res.message
                                                isScanning = false
                                                DesktopToastManager.show(res.message, error = res.topEndpoints.isEmpty())
                                            }
                                        }
                                    }
                                )
                            }
                        }

                        if (isScanning) {
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { scanProgress },
                                color = p.emerald,
                                trackColor = p.wellBg,
                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp))
                            )
                        }

                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            SculptedChip(
                                label = tr("خودکار (Auto Scan)", "Auto Fastest"),
                                selected = pickedEndpoint == "auto",
                                accent = p.accentCyan,
                                onClick = { pickedEndpoint = "auto" }
                            )
                            topEndpoints.forEach { (ep, rtt) ->
                                SculptedChip(
                                    label = "$ep • ${rtt}ms",
                                    selected = pickedEndpoint == ep,
                                    accent = p.emerald,
                                    onClick = { pickedEndpoint = ep }
                                )
                            }
                        }
                    }

                    // 3. Anti-DPI Tuning (Noise, IP Version, Fragment)
                    Sculpted3DCard(accent = p.accentCyan, padding = PaddingValues(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Tune, contentDescription = null, tint = p.accentCyan, modifier = Modifier.size(18.dp))
                            Text(
                                text = tr("۳. تنظیمات ضد DPI و پایداری شبکه", "3. Anti-DPI Obfuscation & Network Stability"),
                                color = p.textPrimary,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("IP:", color = p.textMuted, fontSize = 11.5.sp)
                                AetherEngine.IP_VERSIONS.forEach { ver ->
                                    SculptedChip(ver, ipVersion == ver, { ipVersion = ver }, accent = p.accentCyan)
                                }
                            }
                            SculptedWell(padding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(tr("فرگمنت TLS ضد فیلتر", "TLS Hello Fragment"), color = p.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                    Switch(checked = enableFragment, onCheckedChange = { enableFragment = it })
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(tr("نویز ضد DPI:", "Noise:"), color = p.textMuted, fontSize = 11.5.sp)
                            AetherEngine.OBSCURITY_MODES.forEach { ob ->
                                SculptedChip(ob, obscurity == ob, { obscurity = ob }, accent = warpOrange)
                            }
                        }
                    }
                }

                // Bottom Action Bar
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SculptedButton(
                        text = tr("ذخیره در لیست سرورها", "Save to Servers"),
                        icon = Icons.Rounded.BookmarkAdd,
                        height = 42.dp,
                        colorStart = Color(0xFF475569),
                        colorEnd = Color(0xFF334155),
                        modifier = Modifier.weight(0.42f),
                        onClick = {
                            val node = buildNode()
                            AppRepository.addOrUpdateServer(node)
                            DesktopToastManager.show("Saved ${node.name}")
                        }
                    )
                    SculptedButton(
                        text = tr("اتصال فوری Cloudflare WARP Free", "Connect Cloudflare WARP Free Now"),
                        icon = Icons.Rounded.RocketLaunch,
                        height = 42.dp,
                        colorStart = warpOrange,
                        colorEnd = Color(0xFFEA580C),
                        modifier = Modifier.weight(0.58f),
                        onClick = {
                            val node = buildNode()
                            AppRepository.addOrUpdateServer(node)
                            TunnelOrchestrator.connect(node)
                            DesktopToastManager.show("Connecting ${node.name}...")
                            onDismiss()
                        }
                    )
                }
            }
        }
    }
}
