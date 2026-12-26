package com.keepconnect.pro.ui.screens

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.keepconnect.pro.engine.SubscriptionAndVipManager
import com.keepconnect.pro.engine.TunnelOrchestrator
import com.keepconnect.pro.model.ServerNode
import com.keepconnect.pro.platform.GeoAndQrUtils
import com.keepconnect.pro.scanner.DiscoveredFreeConfig
import com.keepconnect.pro.scanner.FinderScanDepth
import com.keepconnect.pro.scanner.FreeConfigFinder
import com.keepconnect.pro.storage.AppRepository
import com.keepconnect.pro.ui.components.AetherBrandIcon
import com.keepconnect.pro.ui.components.CountryFlagIcon
import com.keepconnect.pro.ui.components.DesktopToastManager
import com.keepconnect.pro.ui.components.DnsTunnelBrandIcon
import com.keepconnect.pro.ui.components.FirefoxBrandIcon
import com.keepconnect.pro.ui.components.OpenVpnBrandIcon
import com.keepconnect.pro.ui.components.OperaBrandIcon
import com.keepconnect.pro.ui.components.ProtocolBadge
import com.keepconnect.pro.ui.components.Sculpted3DCard
import com.keepconnect.pro.ui.components.SculptedButton
import com.keepconnect.pro.ui.components.SculptedChip
import com.keepconnect.pro.ui.components.SculptedWell
import com.keepconnect.pro.ui.components.SectionHeaderRow
import com.keepconnect.pro.ui.components.SectionIconBadge
import com.keepconnect.pro.ui.components.ServerlessAntiDpiIcon
import com.keepconnect.pro.ui.theme.LocalKeepPalette
import com.keepconnect.pro.ui.theme.tr
import kotlinx.coroutines.launch

@Composable
fun FreeHubScreen() {
    val p = LocalKeepPalette.current
    val scope = rememberCoroutineScope()
    val live by TunnelOrchestrator.liveState.collectAsState()

    var selectedProto by remember { mutableStateOf("ALL") }
    var scanDepth by remember { mutableStateOf(FinderScanDepth.STANDARD) }
    var isScanning by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }
    var statusText by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<DiscoveredFreeConfig>>(emptyList()) }
    var showFirefoxDialog by remember { mutableStateOf(false) }
    val pageScrollState = rememberScrollState()
    val resultsListState = rememberLazyListState()

    // Direct 1-Click Server Config Fetch State
    var fetchingProto by remember { mutableStateOf<String?>(null) }

    val bestPing = remember(results) { results.mapNotNull { it.pingMs.takeIf { ms -> ms > 0 } }.minOrNull() }

    fun fetchDirectProtocol(protoKey: String) {
        if (fetchingProto != null) return
        fetchingProto = protoKey
        scope.launch {
            val port = if (TunnelOrchestrator.isConnected) live.localSocksPort else 0
            val res = SubscriptionAndVipManager.fetchDirectFromDomain(
                protoKey = protoKey,
                activeSocksPort = port
            )
            fetchingProto = null
            DesktopToastManager.show(res.message, error = !res.success)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(pageScrollState)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
        // 1. One-Click Direct Config Fetch (AmneziaWG • StormDNS • VLESS • OpenVPN)
        Sculpted3DCard(accent = Color(0xFF14B8A6), padding = PaddingValues(14.dp)) {
            SectionHeaderRow(
                title = tr("دریافت فوری کانفیگ با یک کلیک", "1-Click Direct Config Fetch"),
                subtitle = tr("انتخاب پروتکل و دریافت فوری • AmneziaWG • StormDNS • VLESS • OpenVPN", "Pick protocol for instant fetch • AmneziaWG • StormDNS • VLESS • OpenVPN"),
                icon = Icons.Rounded.CloudDownload,
                accent = Color(0xFF14B8A6),
                trailing = {
                    SculptedButton(
                        text = if (fetchingProto == "all") tr("در حال دریافت...", "Fetching...") else tr("دریافت همه", "Fetch All"),
                        icon = Icons.Rounded.CloudDownload,
                        height = 34.dp,
                        loading = fetchingProto == "all",
                        colorStart = Color(0xFF10B981),
                        colorEnd = Color(0xFF0284C7),
                        onClick = { fetchDirectProtocol("all") }
                    )
                }
            )

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 1. AmneziaWG
                WorkerProtocolTile(
                    title = "AmneziaWG",
                    subtitle = tr("ضد فیلتر WireGuard / AWG", "Obfuscated AmneziaWG"),
                    badge = "AWG",
                    accent = p.accentAmethyst,
                    loading = fetchingProto == "amneziawg",
                    iconContent = { SectionIconBadge(Icons.Rounded.Hub, p.accentAmethyst, size = 34.dp, iconSize = 18.dp) },
                    modifier = Modifier.weight(1f),
                    onClick = { fetchDirectProtocol("amneziawg") }
                )
                // 2. StormDNS
                WorkerProtocolTile(
                    title = "StormDNS",
                    subtitle = tr("تانل DNS پرسرعت", "StormDNS / WhiteDNS"),
                    badge = "DNS",
                    accent = p.emerald,
                    loading = fetchingProto == "stormdns",
                    iconContent = { DnsTunnelBrandIcon(size = 34.dp) },
                    modifier = Modifier.weight(1f),
                    onClick = { fetchDirectProtocol("stormdns") }
                )
                // 3. VLESS
                WorkerProtocolTile(
                    title = "VLESS",
                    subtitle = tr("سرورهای سریع VLESS", "High-Speed VLESS"),
                    badge = "VLESS",
                    accent = p.accentCyan,
                    loading = fetchingProto == "vless",
                    iconContent = { SectionIconBadge(Icons.Rounded.VpnKey, p.accentCyan, size = 34.dp, iconSize = 18.dp) },
                    modifier = Modifier.weight(1f),
                    onClick = { fetchDirectProtocol("vless") }
                )
                // 4. OpenVPN
                WorkerProtocolTile(
                    title = "OpenVPN",
                    subtitle = tr("تونلینگ و گیمینگ (.ovpn)", "Tunneling & Gaming"),
                    badge = "OVPN",
                    accent = Color(0xFFEA580C),
                    loading = fetchingProto == "openvpn",
                    iconContent = { OpenVpnBrandIcon(size = 34.dp) },
                    modifier = Modifier.weight(1f),
                    onClick = { fetchDirectProtocol("openvpn") }
                )
            }
        }

        // 2. Built-in Zero-Config Free VPN Cards (Spacious Balanced 2x2 Grid with Crisp Framed Cards)
        Sculpted3DCard(accent = p.emerald, padding = PaddingValues(14.dp)) {
            SectionHeaderRow(
                title = tr("سرویس‌های VPN رایگان داخلی (اتصال فوری و بدون تنظیمات)", "Built-In Free VPN & Anti-DPI Engines (Zero-Config)"),
                icon = Icons.Rounded.AutoAwesome,
                accent = p.emerald
            )

            Spacer(Modifier.height(10.dp))

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    FreeBuiltinCard(
                        title = "Firefox Free VPN",
                        subtitle = tr("۵۰ گیگ رایگان موزیلا • Fastly HTTP/2 + ضد DPI", "50GB/mo Mozilla IP Protection • Fastly H2"),
                        badge = "FIREFOXVPN",
                        featureTags = listOf("Fastly H1/H2", "50GB/mo", "Mozilla"),
                        buttonLabel = tr("باز کردن پنل فایرفاکس", "Open Firefox VPN"),
                        accent = Color(0xFFFF7139),
                        brandIcon = { FirefoxBrandIcon(size = 38.dp) },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        onConnect = { showFirefoxDialog = true }
                    )
                    FreeBuiltinCard(
                        title = "Opera Free VPN (EU)",
                        subtitle = tr("اتصال فوری بدون هسته خارجی • TLS Fragment", "Zero-binary JVM tunnel • Anti-DPI Fragment"),
                        badge = "OPERAVPN",
                        featureTags = listOf("Zero-Binary", "TLS Fragment", "EU Edge"),
                        buttonLabel = tr("اتصال فوری اروپا", "Connect Europe"),
                        accent = Color(0xFFEF4444),
                        brandIcon = { OperaBrandIcon(size = 38.dp) },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        onConnect = {
                            val node = ServerNode(
                                name = "Opera Free VPN • Europe",
                                address = "auto",
                                port = 443,
                                protocol = "OPERAVPN",
                                rawConfig = "operavpn://auto@auto:443?region=EU&frag=1#Opera%20Free%20VPN%20EU",
                                groupName = "Built-in Free",
                                countryCode = "NL",
                                isVipLocked = true
                            )
                            AppRepository.addOrUpdateServer(node)
                            TunnelOrchestrator.connect(node)
                        }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    FreeBuiltinCard(
                        title = "Aether MASQUE H3",
                        subtitle = tr("هسته بومی Aether v2.5 • QUIC/H3 + Psiphon/Tor", "Native Aether v2.5 • MASQUE H3 + Psiphon/Tor"),
                        badge = "AETHER",
                        featureTags = listOf("MASQUE H3", "WARP UDP", "Psiphon/Tor"),
                        buttonLabel = tr("اتصال فوری Aether", "Connect Aether"),
                        accent = p.accentCyan,
                        brandIcon = { AetherBrandIcon(size = 38.dp) },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        onConnect = {
                            val node = ServerNode(
                                name = "Aether • MASQUE H3 Auto",
                                address = "auto",
                                port = 0,
                                protocol = "AETHER",
                                rawConfig = "aether://auto@auto:0?mode=masque&scan_mode=Fast&ip_ver=IPv4&sni=www.cloudflare.com&fp=chrome&fragment=1#Aether%20MASQUE%20H3",
                                groupName = "Built-in Free",
                                countryCode = "DE",
                                isVipLocked = true
                            )
                            AppRepository.addOrUpdateServer(node)
                            TunnelOrchestrator.connect(node)
                        }
                    )
                    FreeBuiltinCard(
                        title = "Serverless Anti-DPI",
                        subtitle = tr(
                            "عبور مستقیم از فیلترینگ بدون نیاز به سرور خارجی • تکه‌تکه کردن TLS ClientHello و DNS امن DoH",
                            "Direct zero-server censorship bypass • Splits TLS ClientHello packets + encrypted Clean DoH"
                        ),
                        badge = "SERVERLESS",
                        featureTags = listOf("Zero-Server", "TLS Fragment", "Clean DoH"),
                        buttonLabel = tr("اتصال مستقیم Serverless", "Connect Serverless"),
                        accent = p.accentGold,
                        brandIcon = { ServerlessAntiDpiIcon(size = 38.dp) },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        onConnect = {
                            val node = ServerNode(
                                name = "Serverless Anti-DPI • Direct",
                                address = "162.159.135.42",
                                port = 443,
                                protocol = "SERVERLESS",
                                rawConfig = "serverless://anti-dpi@162.159.135.42:443?mode=tlshello&length=10-20&interval=10-20#Serverless%20Anti-DPI",
                                groupName = "Built-in Free",
                                countryCode = "DE",
                                isVipLocked = true
                            )
                            AppRepository.addOrUpdateServer(node)
                            TunnelOrchestrator.connect(node)
                        }
                    )
                }
            }
        }

        // 3. FreeConfig Smart Finder (Deep 42-Source Live Aggregator & Verifier)
        Sculpted3DCard(accent = p.accentAmethyst) {
            SectionHeaderRow(
                title = tr(
                    "کانفیگ‌یاب هوشمند عمیق (${FreeConfigFinder.LIVE_PUBLIC_FEEDS.size} منبع زنده)",
                    "FreeConfig Smart Finder (${FreeConfigFinder.LIVE_PUBLIC_FEEDS.size} Live Sources)"
                ),
                subtitle = statusText.ifBlank {
                    tr("پروتکل و عمق اسکن را انتخاب کنید تا سرورهای سالم Reality، VLESS، Hysteria2، TUIC و WireGuard به‌صورت زنده پیدا شوند", "Pick protocol & scan depth to discover verified low-ping Reality, VLESS, Hysteria2, TUIC & WireGuard configs live")
                },
                icon = Icons.Rounded.TravelExplore,
                accent = p.accentAmethyst,
                trailing = {
                    if (results.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(p.emerald.copy(alpha = 0.16f))
                                .border(0.8.dp, p.emerald.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = "${results.size} OK" + (bestPing?.let { " • #1 ${it}ms" } ?: ""),
                                color = p.emerald,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        SculptedButton(
                            text = tr("افزودن همه (${results.size})", "Import All (${results.size})"),
                            icon = Icons.Rounded.DownloadDone,
                            height = 36.dp,
                            colorStart = p.emerald,
                            colorEnd = Color(0xFF059669),
                            onClick = {
                                results.forEach { AppRepository.addOrUpdateServer(it.toServerNode()) }
                                DesktopToastManager.show("Imported ${results.size} verified configs to Servers")
                            }
                        )
                    }
                    SculptedButton(
                        text = if (isScanning) tr("توقف", "Stop") else tr("جستجوی عمیق زنده", "Deep Scan & Verify"),
                        icon = if (isScanning) Icons.Rounded.Stop else Icons.Rounded.Radar,
                        height = 36.dp,
                        colorStart = if (isScanning) p.danger else p.accentAmethyst,
                        colorEnd = if (isScanning) Color(0xFFB91C1C) else p.accentCyan,
                        onClick = {
                            if (isScanning) {
                                FreeConfigFinder.cancel()
                                isScanning = false
                            } else {
                                isScanning = true
                                progress = 0.05f
                                results = emptyList()
                                scope.launch {
                                    val port = if (TunnelOrchestrator.isConnected) live.localSocksPort else 0
                                    val found = FreeConfigFinder.searchAndVerify(
                                        protocolFilter = selectedProto,
                                        maxTestCandidates = scanDepth.maxCandidates,
                                        concurrency = scanDepth.concurrency,
                                        activeSocksPort = port,
                                        onPartialResult = { partial -> results = partial }
                                    ) { st, pr ->
                                        statusText = st
                                        progress = pr
                                    }
                                    results = found
                                    isScanning = false
                                }
                            }
                        }
                    )
                }
            )

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FreeConfigFinder.PROTOCOL_FILTERS.forEach { pf ->
                        SculptedChip(
                            label = pf,
                            selected = selectedProto == pf,
                            accent = p.accentAmethyst,
                            onClick = { selectedProto = pf }
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FinderScanDepth.entries.forEach { d ->
                        SculptedChip(
                            label = tr(d.labelFa, d.labelEn),
                            selected = scanDepth == d,
                            accent = p.accentCyan,
                            onClick = { scanDepth = d }
                        )
                    }
                }
            }

            if (isScanning) {
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    color = p.accentCyan,
                    trackColor = p.wellBg,
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp))
                )
            }

            Spacer(Modifier.height(10.dp))

            if (results.isEmpty() && !isScanning) {
                SculptedWell(
                    modifier = Modifier.fillMaxWidth().height(210.dp),
                    padding = PaddingValues(16.dp)
                ) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Rounded.TravelExplore,
                                contentDescription = null,
                                tint = p.accentAmethyst.copy(alpha = 0.7f),
                                modifier = Modifier.size(32.dp)
                            )
                            Text(
                                text = tr("آماده جستجوی عمیق از ${FreeConfigFinder.LIVE_PUBLIC_FEEDS.size} منبع زنده", "Ready to Deep-Scan ${FreeConfigFinder.LIVE_PUBLIC_FEEDS.size} Live Sources"),
                                color = p.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = tr(
                                    "دکمه «جستجوی عمیق زنده» را بزنید تا سرورهای Reality، VLESS، Hysteria2، TUIC، Trojan، VMess و WireGuard با ۶۴x موازی‌سازی تست و مرتب شوند.",
                                    "Click 'Deep Scan & Verify' to fetch and benchmark live Reality, VLESS, Hysteria2, TUIC, Trojan, VMess & WireGuard nodes up to 64x parallel."
                                ),
                                color = p.textMuted,
                                fontSize = 11.2.sp
                            )
                        }
                    }
                }
            } else {
                Box(modifier = Modifier.fillMaxWidth().height(420.dp)) {
                    LazyColumn(
                        state = resultsListState,
                        modifier = Modifier.fillMaxSize().padding(end = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(results, key = { it.id }) { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(p.wellBg)
                                    .border(0.8.dp, p.cardBorder.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CountryFlagIcon(countryCode = item.countryCode, width = 25.dp, height = 18.dp, cornerRadius = 4.dp)
                                ProtocolBadge(item.protocol)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.name, color = p.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${item.address}:${item.port} • Source: ${item.sourceName}", color = p.textMuted, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace)
                                }
                                Text(
                                    text = "${item.pingMs} ms",
                                    color = if (item.pingMs < 250) p.emerald else p.accentGold,
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Score ${item.qualityScore}",
                                    color = p.accentCyan,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.width(64.dp)
                                )
                                SculptedButton(
                                    text = tr("اتصال", "Connect"),
                                    icon = Icons.Rounded.PlayArrow,
                                    height = 32.dp,
                                    colorStart = p.emerald,
                                    colorEnd = Color(0xFF059669),
                                    onClick = {
                                        val node = item.toServerNode()
                                        AppRepository.addOrUpdateServer(node)
                                        TunnelOrchestrator.connect(node)
                                    }
                                )
                            }
                        }
                    }
                    VerticalScrollbar(
                        adapter = rememberScrollbarAdapter(resultsListState),
                        modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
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
    if (showFirefoxDialog) {
        FirefoxVpnHubDialog(onDismiss = { showFirefoxDialog = false })
    }
}

@Composable
private fun WorkerProtocolTile(
    title: String,
    subtitle: String,
    badge: String,
    accent: Color,
    loading: Boolean,
    iconContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val p = LocalKeepPalette.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Brush.verticalGradient(listOf(accent.copy(alpha = if (p.isLight) 0.10f else 0.14f), p.wellBg)))
            .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
            .padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            iconContent()
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = title,
                    color = p.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                ProtocolBadge(badge)
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(p.cardBottom.copy(alpha = 0.55f))
                .border(0.75.dp, p.cardBorder.copy(alpha = 0.42f), RoundedCornerShape(8.dp))
                .padding(horizontal = 8.dp, vertical = 5.dp)
        ) {
            Text(
                text = subtitle,
                color = p.textMuted,
                fontSize = 10.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        SculptedButton(
            text = if (loading) tr("در حال دریافت...", "Fetching...") else tr("دریافت ۱-کلیک", "1-Click Fetch"),
            icon = Icons.Rounded.CloudDownload,
            height = 32.dp,
            loading = loading,
            colorStart = accent,
            colorEnd = accent.copy(alpha = 0.78f),
            modifier = Modifier.fillMaxWidth(),
            onClick = onClick
        )
    }
}

@Composable
private fun FreeBuiltinCard(
    title: String,
    subtitle: String,
    badge: String,
    featureTags: List<String>,
    buttonLabel: String,
    accent: Color,
    brandIcon: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    onConnect: () -> Unit
) {
    val p = LocalKeepPalette.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(
                Brush.verticalGradient(
                    listOf(accent.copy(alpha = if (p.isLight) 0.10f else 0.15f), p.wellBg)
                )
            )
            .border(1.1.dp, accent.copy(alpha = 0.58f), RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(11.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(accent.copy(alpha = 0.14f))
                        .border(0.9.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(13.dp))
                ) {
                    brandIcon()
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = title,
                            color = p.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        ProtocolBadge(badge)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        featureTags.forEach { tag ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(accent.copy(alpha = 0.12f))
                                    .border(0.7.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = tag,
                                    color = accent,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(p.cardBottom.copy(alpha = 0.58f))
                    .border(0.8.dp, p.cardBorder.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp)
            ) {
                Text(
                    text = subtitle,
                    color = p.textMuted,
                    fontSize = 11.2.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        SculptedButton(
            text = buttonLabel,
            icon = Icons.Rounded.RocketLaunch,
            height = 35.dp,
            colorStart = accent,
            colorEnd = accent.copy(alpha = 0.78f),
            onClick = onConnect,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
