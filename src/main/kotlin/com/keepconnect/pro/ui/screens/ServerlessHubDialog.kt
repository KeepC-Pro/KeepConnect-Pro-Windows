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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.keepconnect.pro.engine.TunnelOrchestrator
import com.keepconnect.pro.model.ServerNode
import com.keepconnect.pro.parser.ParsedConfig
import com.keepconnect.pro.scanner.CleanIpResult
import com.keepconnect.pro.scanner.CleanIpScanner
import com.keepconnect.pro.scanner.DnsCleanResolver
import com.keepconnect.pro.storage.AppRepository
import com.keepconnect.pro.ui.components.DesktopToastManager
import com.keepconnect.pro.ui.components.Sculpted3DCard
import com.keepconnect.pro.ui.components.SculptedButton
import com.keepconnect.pro.ui.components.SculptedChip
import com.keepconnect.pro.ui.components.SculptedWell
import com.keepconnect.pro.ui.components.ServerlessAntiDpiIcon
import com.keepconnect.pro.ui.theme.LocalKeepPalette
import com.keepconnect.pro.ui.theme.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class ServerlessPreset(
    val id: String,
    val titleEn: String,
    val titleFa: String,
    val descEn: String,
    val descFa: String,
    val packetMode: String,
    val length: String,
    val interval: String
)

private val SERVERLESS_PRESETS = listOf(
    ServerlessPreset(
        id = "iran_aggressive",
        titleEn = "Aggressive Iran DPI (2-5B)",
        titleFa = "ضد DPI شدید ایران (۲-۵ بایت)",
        descEn = "Micro-splits TLS ClientHello every 2–5 bytes with 5–15ms jitter to defeat strict SNI inspection",
        descFa = "خرد کردن بسیار ریز TLS ClientHello در بسته‌های ۲ تا ۵ بایتی با فاصله ۵ تا ۱۵ میلی‌ثانیه",
        packetMode = "tlshello",
        length = "2-5",
        interval = "5-15"
    ),
    ServerlessPreset(
        id = "standard",
        titleEn = "Standard TLS Fragment (10-20B)",
        titleFa = "استاندارد TLS Fragment (۱۰-۲۰ بایت)",
        descEn = "Balanced TLS ClientHello fragmentation with smooth browsing & video playback speed",
        descFa = "تکه‌تکه‌سازی متعادل TLS برای سرعت بالا در وب‌گردی، یوتیوب و تلگرام",
        packetMode = "tlshello",
        length = "10-20",
        interval = "10-20"
    ),
    ServerlessPreset(
        id = "fast_balanced",
        titleEn = "High-Speed Balanced (20-50B)",
        titleFa = "پرسرعت و کم‌تاخیر (۲۰-۵۰ بایت)",
        descEn = "Larger fragment windows for lower handshake latency on softer mobile & fiber ISPs",
        descFa = "بسته‌های بزرگ‌تر برای کمترین تاخیر روی اینترنت‌های فیبر و همراه",
        packetMode = "tlshello",
        length = "20-50",
        interval = "5-10"
    ),
    ServerlessPreset(
        id = "packet_1_3",
        titleEn = "Multi-Packet Split (1-3)",
        titleFa = "تقسیم چندبسته‌ای TCP (۱-۳)",
        descEn = "Fragments the first 3 outbound TCP segments for deep stateful DPI bypass",
        descFa = "تکه‌تکه کردن ۳ بسته ابتدایی TCP برای عبور از فیلترینگ‌های پیشرفته",
        packetMode = "1-3",
        length = "8-16",
        interval = "8-15"
    )
)

@Composable
fun ServerlessHubDialog(onDismiss: () -> Unit) {
    val p = LocalKeepPalette.current
    val scope = rememberCoroutineScope()

    var selectedPresetId by remember { mutableStateOf("iran_aggressive") }
    var engineMode by remember { mutableStateOf("xray") } // "xray" or "jvm"
    var packetMode by remember { mutableStateOf("tlshello") }
    var fragLength by remember { mutableStateOf("2-5") }
    var fragInterval by remember { mutableStateOf("5-15") }
    var cleanEdgeIp by remember { mutableStateOf("162.159.135.42") }
    var dohResolver by remember { mutableStateOf("https://1.1.1.1/dns-query") }
    var customSni by remember { mutableStateOf("") }

    var isScanningEdge by remember { mutableStateOf(false) }
    var scannedEdges by remember { mutableStateOf<List<CleanIpResult>>(emptyList()) }
    var isTestingLive by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf("") }

    fun applyPreset(pr: ServerlessPreset) {
        selectedPresetId = pr.id
        packetMode = pr.packetMode
        fragLength = pr.length
        fragInterval = pr.interval
    }

    fun buildNode(): ServerNode {
        val cfg = ParsedConfig(
            protocol = "serverless",
            name = "Serverless Anti-DPI • ${if (engineMode == "jvm") "Zero-Bin" else "Xray"} ($fragLength)",
            server = cleanEdgeIp.trim().ifBlank { "162.159.135.42" },
            port = 443,
            mode = packetMode.trim().ifBlank { "tlshello" },
            path = fragLength.trim().ifBlank { "10-20" },
            serviceName = fragInterval.trim().ifBlank { "10-20" },
            host = dohResolver.trim(),
            sni = customSni.trim(),
            dialMode = engineMode
        )
        return ServerNode(
            name = cfg.name,
            address = cfg.server,
            port = 443,
            protocol = "SERVERLESS",
            rawConfig = cfg.toUriString(),
            groupName = "Built-in Free",
            countryCode = "DE",
            isVipLocked = true
        )
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            modifier = Modifier
                .fillMaxSize(0.86f)
                .clip(RoundedCornerShape(18.dp))
                .background(p.sidebarBg)
                .border(1.2.dp, p.accentGold.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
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
                        ServerlessAntiDpiIcon(size = 40.dp)
                        Column {
                            Text(
                                text = tr("استودیو Serverless Anti-DPI (بدون نیاز به سرور خارجی)", "Serverless Anti-DPI Studio (Zero-Server Censorship Bypass)"),
                                color = p.textPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Black
                            )
                            Text(
                                text = statusMsg.ifBlank {
                                    tr(
                                        "تکه‌تکه‌سازی هوشمند TLS ClientHello + حل DNS امن DoH • مستقیم، رایگان و با کمترین پینگ",
                                        "Splits TLS ClientHello + Clean DoH Resolution • Direct, Zero-Server, Ultra-Low Latency"
                                    )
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
                    // 1. DPI Bypass Presets
                    Sculpted3DCard(accent = p.accentGold, padding = PaddingValues(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Bolt, contentDescription = null, tint = p.accentGold, modifier = Modifier.size(18.dp))
                            Text(
                                text = tr("۱. پروفایل‌های آماده عبور از DPI", "1. Ready Anti-DPI Fragment Presets"),
                                color = p.textPrimary,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        val rows = SERVERLESS_PRESETS.chunked(2)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            rows.forEach { pair ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    pair.forEach { pr ->
                                        val isSel = selectedPresetId == pr.id
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(if (isSel) p.accentGold.copy(alpha = 0.16f) else p.wellBg)
                                                .border(
                                                    width = if (isSel) 1.2.dp else 0.75.dp,
                                                    color = if (isSel) p.accentGold else p.cardBorder.copy(0.5f),
                                                    shape = RoundedCornerShape(12.dp)
                                                )
                                                .clickable { applyPreset(pr) }
                                                .padding(11.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = tr(pr.titleFa, pr.titleEn),
                                                    color = p.textPrimary,
                                                    fontSize = 12.2.sp,
                                                    fontWeight = FontWeight.Black,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "${pr.length}B",
                                                    color = p.accentGold,
                                                    fontSize = 10.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                            Text(
                                                text = tr(pr.descFa, pr.descEn),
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
                    }

                    // 2. Engine + Fine-Tune Parameters + DoH
                    Sculpted3DCard(accent = p.accentCyan, padding = PaddingValues(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Rounded.Tune, contentDescription = null, tint = p.accentCyan, modifier = Modifier.size(18.dp))
                                Text(
                                    text = tr("۲. هسته اجرا و تنظیمات دقیق فرگمنت", "2. Execution Engine & Fragment Tuning"),
                                    color = p.textPrimary,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Black
                                )
                            }
                            SculptedButton(
                                text = tr("تست زنده Anti-DPI", "Live Verify Test"),
                                icon = Icons.Rounded.CheckCircle,
                                height = 32.dp,
                                loading = isTestingLive,
                                colorStart = p.emerald,
                                colorEnd = p.accentCyan,
                                onClick = {
                                    if (!isTestingLive) {
                                        isTestingLive = true
                                        scope.launch {
                                            val (ok, msg) = withContext(Dispatchers.IO) {
                                                val t0 = System.nanoTime()
                                                val body = DnsCleanResolver.fetchHttpsFragmentedDirect(
                                                    urlStr = "https://www.cloudflare.com/cdn-cgi/trace",
                                                    timeoutMs = 5500,
                                                    fallbackIps = listOf(cleanEdgeIp.trim().ifBlank { "162.159.135.42" }, "104.16.132.229")
                                                )
                                                val ms = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)
                                                if (!body.isNullOrBlank()) {
                                                    val colo = body.lines().firstOrNull { it.startsWith("colo=") }?.substringAfter("=") ?: "EDGE"
                                                    true to "Anti-DPI Verified ✓ (${ms}ms • Colo: $colo)"
                                                } else {
                                                    false to "Direct fragmented probe timed out — try scanning a clean Edge IP below"
                                                }
                                            }
                                            statusMsg = msg
                                            isTestingLive = false
                                            DesktopToastManager.show(msg, error = !ok)
                                        }
                                    }
                                }
                            )
                        }

                        Spacer(Modifier.height(10.dp))

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SculptedChip(
                                label = tr("هسته Xray Freedom Fragment (سریع‌ترین)", "Xray-core Freedom Fragment (Fastest)"),
                                selected = engineMode == "xray",
                                accent = p.accentCyan,
                                onClick = { engineMode = "xray" }
                            )
                            SculptedChip(
                                label = tr("هسته داخلی JVM بدون فایل اضافی (Zero-Binary)", "Built-in Zero-Binary JVM Anti-DPI"),
                                selected = engineMode == "jvm",
                                accent = p.emerald,
                                onClick = { engineMode = "jvm" }
                            )
                        }

                        Spacer(Modifier.height(10.dp))

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("tlshello", "1-3", "1-5").forEach { pm ->
                                SculptedChip(
                                    label = "Packets: $pm",
                                    selected = packetMode == pm,
                                    accent = p.accentGold,
                                    onClick = { packetMode = pm }
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = fragLength,
                                onValueChange = { fragLength = it },
                                label = { Text(tr("طول بسته (بایت)", "Fragment Length (bytes)"), fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = fragInterval,
                                onValueChange = { fragInterval = it },
                                label = { Text(tr("فاصله زمانی (ms)", "Interval (ms)"), fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = customSni,
                                onValueChange = { customSni = it },
                                label = { Text(tr("SNI سفارشی (اختیاری)", "Custom SNI (optional)"), fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                "https://1.1.1.1/dns-query" to "Cloudflare DoH (1.1.1.1)",
                                "https://8.8.8.8/dns-query" to "Google DoH (8.8.8.8)",
                                "https://9.9.9.9/dns-query" to "Quad9 DoH (9.9.9.9)",
                                "https://dns.adguard-dns.com/dns-query" to "AdGuard DoH"
                            ).forEach { (url, label) ->
                                SculptedChip(
                                    label = label,
                                    selected = dohResolver == url,
                                    accent = p.accentAmethyst,
                                    onClick = { dohResolver = url }
                                )
                            }
                        }
                    }

                    // 3. Clean Edge IP Scanner
                    Sculpted3DCard(accent = p.emerald, padding = PaddingValues(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = tr("۳. اسکنر آی‌پی تمیز Edge برای Serverless", "3. Clean Edge IP Scanner"),
                                    color = p.textPrimary,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Black
                                )
                                Text(
                                    text = tr("آی‌پی فعلی: $cleanEdgeIp:443", "Selected Edge IP: $cleanEdgeIp:443"),
                                    color = p.accentCyan,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            SculptedButton(
                                text = tr("اسکن سریع آی‌پی تمیز", "Scan Clean Edge IPs"),
                                icon = Icons.Rounded.Radar,
                                height = 34.dp,
                                loading = isScanningEdge,
                                colorStart = p.emerald,
                                colorEnd = p.accentCyan,
                                onClick = {
                                    if (!isScanningEdge) {
                                        isScanningEdge = true
                                        scope.launch {
                                            val hits = CleanIpScanner.scanCleanIps(
                                                providerName = "Cloudflare",
                                                port = 443,
                                                candidateCount = 28
                                            ) { _, _, _ -> }
                                            scannedEdges = hits.take(10)
                                            if (hits.isNotEmpty()) {
                                                cleanEdgeIp = hits.first().ip
                                                statusMsg = "Picked fastest Edge IP: ${hits.first().ip} (${hits.first().avgRttMs}ms • ${hits.first().colo})"
                                            } else {
                                                statusMsg = "No clean Edge IPs responded"
                                            }
                                            isScanningEdge = false
                                        }
                                    }
                                }
                            )
                        }

                        if (scannedEdges.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                scannedEdges.forEach { hit ->
                                    SculptedChip(
                                        label = "${hit.ip} • ${hit.avgRttMs}ms (${hit.colo})",
                                        selected = cleanEdgeIp == hit.ip,
                                        accent = p.emerald,
                                        onClick = { cleanEdgeIp = hit.ip }
                                    )
                                }
                            }
                        } else {
                            Spacer(Modifier.height(8.dp))
                            SculptedWell(padding = PaddingValues(10.dp)) {
                                OutlinedTextField(
                                    value = cleanEdgeIp,
                                    onValueChange = { cleanEdgeIp = it },
                                    label = { Text(tr("آی‌پی Edge دلخواه یا اسکن‌شده", "Clean Edge IPv4"), fontSize = 11.sp) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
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
                        text = tr("اتصال فوری Serverless Anti-DPI", "Connect Serverless Anti-DPI Now"),
                        icon = Icons.Rounded.RocketLaunch,
                        height = 42.dp,
                        colorStart = p.accentGold,
                        colorEnd = Color(0xFFD97706),
                        modifier = Modifier.weight(0.58f),
                        onClick = {
                            val node = buildNode()
                            AppRepository.addOrUpdateServer(node)
                            TunnelOrchestrator.connect(node)
                            DesktopToastManager.show("Starting ${node.name}...")
                            onDismiss()
                        }
                    )
                }
            }
        }
    }
}
