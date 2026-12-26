package com.keepconnect.pro.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.TrackChanges
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TravelExplore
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.keepconnect.pro.engine.TunnelOrchestrator
import com.keepconnect.pro.scanner.CleanIpResult
import com.keepconnect.pro.scanner.CleanIpScanner
import com.keepconnect.pro.scanner.DnsBenchmarkItem
import com.keepconnect.pro.scanner.NetworkDiagnosticTools
import com.keepconnect.pro.scanner.PingAndSpeedTester
import com.keepconnect.pro.scanner.PortScanItem
import com.keepconnect.pro.scanner.PrivacyAuditResult
import com.keepconnect.pro.scanner.SniRealityResult
import com.keepconnect.pro.scanner.SniRealityScanner
import com.keepconnect.pro.scanner.SpeedTestPhase
import com.keepconnect.pro.scanner.TlsDeepInspectResult
import com.keepconnect.pro.scanner.WhoisGeoResult
import com.keepconnect.pro.storage.AppRepository
import com.keepconnect.pro.ui.components.DesktopToastManager
import com.keepconnect.pro.ui.components.Sculpted3DCard
import com.keepconnect.pro.ui.components.SculptedButton
import com.keepconnect.pro.ui.components.SculptedChip
import com.keepconnect.pro.ui.components.SculptedWell
import com.keepconnect.pro.ui.components.SectionHeaderRow
import com.keepconnect.pro.ui.components.SpeedometerGauge3D
import com.keepconnect.pro.ui.theme.LocalKeepPalette
import com.keepconnect.pro.ui.theme.tr
import kotlinx.coroutines.launch

@Composable
fun ScannerStudioScreen() {
    val p = LocalKeepPalette.current
    var activeTool by remember { mutableStateOf(0) }
    val tabs = listOf(
        Triple(tr("تست سرعت Pro", "SpeedTest Pro"), Icons.Rounded.Speed, p.accentCyan),
        Triple(tr("اسکنر آی‌پی تمیز", "Clean IP Scanner"), Icons.Rounded.Radar, p.emerald),
        Triple(tr("اسکنر SNI / Reality", "SNI & Reality"), Icons.Rounded.TrackChanges, p.accentGold),
        Triple(tr("DNS و نشت حریم", "DNS & Leak Audit"), Icons.Rounded.Dns, p.accentAmethyst),
        Triple(tr("بازرس TLS و پورت", "TLS & Ports"), Icons.Rounded.Lan, p.accentCyan),
        Triple(tr("Whois و GeoIP", "Deep Whois"), Icons.Rounded.TravelExplore, p.accentGold)
    )

    Column(
        modifier = Modifier.fillMaxSize().padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Sculpted3DCard(accent = tabs[activeTool].third, padding = PaddingValues(14.dp)) {
            SectionHeaderRow(
                title = tr("استودیو اسکنر و ابزارهای تست شبکه", "Scanner Studio & Network Diagnostics"),
                subtitle = tabs[activeTool].first,
                icon = tabs[activeTool].second,
                accent = tabs[activeTool].third
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                tabs.forEachIndexed { idx, (label, _, accentCol) ->
                    SculptedChip(
                        label = label,
                        selected = activeTool == idx,
                        accent = accentCol,
                        onClick = { activeTool = idx }
                    )
                }
            }
        }

        when (activeTool) {
            0 -> SpeedTestTab()
            1 -> CleanIpTab()
            2 -> SniScannerTab()
            3 -> DnsLeakTab()
            4 -> TlsPortTab()
            else -> WhoisTab()
        }
    }
}

@Composable
private fun SpeedTestTab() {
    val p = LocalKeepPalette.current
    val scope = rememberCoroutineScope()
    val state by PingAndSpeedTester.speedState.collectAsState()
    val live by TunnelOrchestrator.liveState.collectAsState()
    var viaTunnel by remember { mutableStateOf(true) }

    val running = state.phase in setOf(SpeedTestPhase.PING, SpeedTestPhase.DOWNLOAD, SpeedTestPhase.UPLOAD)

    Sculpted3DCard(accent = p.accentCyan, modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SculptedChip(tr("از طریق تونل VPN", "Via Active Tunnel"), viaTunnel, { viaTunnel = true })
                SculptedChip(tr("اینترنت مستقیم", "Direct ISP"), !viaTunnel, { viaTunnel = false }, accent = p.accentGold)
            }
            SculptedButton(
                text = if (running) tr("توقف تست", "Stop Test") else tr("شروع تست سرعت", "Start SpeedTest"),
                icon = if (running) Icons.Rounded.Stop else Icons.Rounded.Speed,
                colorStart = if (running) p.danger else p.accentCyan,
                colorEnd = if (running) Color(0xFFB91C1C) else p.emerald,
                onClick = {
                    if (running) {
                        PingAndSpeedTester.cancelSpeedTest()
                    } else {
                        scope.launch {
                            val port = if (TunnelOrchestrator.isConnected) live.localSocksPort else 0
                            PingAndSpeedTester.runSpeedTest(viaTunnel = viaTunnel, activeSocksPort = port)
                        }
                    }
                }
            )
        }

        Spacer(Modifier.height(18.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            SpeedometerGauge3D(
                mbps = if (state.phase == SpeedTestPhase.UPLOAD) state.uploadMbps else state.currentMbps,
                label = when (state.phase) {
                    SpeedTestPhase.PING -> "PING"
                    SpeedTestPhase.DOWNLOAD -> "DOWNLOAD"
                    SpeedTestPhase.UPLOAD -> "UPLOAD"
                    SpeedTestPhase.DONE -> "GRADE ${state.grade}"
                    else -> "READY"
                }
            )

            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.width(340.dp)) {
                MetricBox(tr("پینگ (Latency)", "Ping"), if (state.pingMs > 0) "${state.pingMs} ms" else "--", p.emerald)
                MetricBox(tr("جیتر (Jitter)", "Jitter"), if (state.jitterMs >= 0) "${state.jitterMs} ms" else "--", p.accentGold)
                MetricBox(tr("سرعت دانلود", "Download"), String.format(java.util.Locale.US, "%.2f Mbps", state.downloadMbps), p.accentCyan)
                MetricBox(tr("سرعت آپلود", "Upload"), String.format(java.util.Locale.US, "%.2f Mbps", state.uploadMbps), p.accentAmethyst)
            }
        }

        Spacer(Modifier.height(16.dp))
        LinearProgressIndicator(
            progress = { state.progress },
            color = p.accentCyan,
            trackColor = p.wellBg,
            modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp))
        )
        if (state.message.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(state.message, color = p.textMuted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun CleanIpTab() {
    val p = LocalKeepPalette.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val selectedId by AppRepository.selectedServerId.collectAsState()

    var provider by remember { mutableStateOf("Cloudflare") }
    var customCidr by remember { mutableStateOf("") }
    var scanning by remember { mutableStateOf(false) }
    var progressText by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<CleanIpResult>>(emptyList()) }

    Sculpted3DCard(accent = p.emerald, modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CleanIpScanner.PROVIDERS.keys.forEach { prov ->
                    SculptedChip(prov, provider == prov, { provider = prov })
                }
            }
            SculptedButton(
                text = if (scanning) tr("توقف", "Stop") else tr("شروع اسکن آی‌پی تمیز", "Scan Clean IPs"),
                icon = if (scanning) Icons.Rounded.Stop else Icons.Rounded.Radar,
                colorStart = if (scanning) p.danger else p.emerald,
                colorEnd = if (scanning) Color(0xFFB91C1C) else p.accentCyan,
                onClick = {
                    if (scanning) {
                        CleanIpScanner.cancel()
                        scanning = false
                    } else {
                        scanning = true
                        results = emptyList()
                        scope.launch {
                            results = CleanIpScanner.scanCleanIps(provider, customCidr, 443, 64) { d, t, f ->
                                progressText = "$d / $t tested • $f clean found"
                            }
                            scanning = false
                        }
                    }
                }
            )
        }

        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = customCidr,
            onValueChange = { customCidr = it },
            placeholder = { Text(tr("CIDR یا آی‌پی دلخواه (اختیاری، مثلاً 104.16.0.0/16)", "Optional custom CIDR or IPs (e.g. 104.16.0.0/16)"), fontSize = 12.sp) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        if (progressText.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(progressText, color = p.accentCyan, fontSize = 11.5.sp)
        }

        Spacer(Modifier.height(10.dp))

        LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(results, key = { it.ip }) { item ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(p.wellBg)
                        .border(0.8.dp, p.cardBorder.copy(0.5f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(item.ip, color = p.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, modifier = Modifier.width(150.dp))
                    Text("[${item.colo}]", color = p.accentGold, fontSize = 12.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, modifier = Modifier.width(68.dp))
                    Text("${item.avgRttMs} ms", color = p.emerald, fontSize = 12.5.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, modifier = Modifier.width(72.dp))
                    Text("Jitter ${item.jitterMs}ms • Loss ${item.lossPercent}%", color = p.textMuted, fontSize = 11.5.sp, modifier = Modifier.weight(1f))
                    SculptedButton(
                        text = tr("اعمال روی سرور", "Apply to Selected"),
                        icon = Icons.Rounded.CheckCircle,
                        height = 30.dp,
                        onClick = {
                            if (selectedId.isNotBlank() && AppRepository.applyCleanIpToServer(selectedId, item.ip)) {
                                DesktopToastManager.show("Applied ${item.ip} to selected server!")
                            } else {
                                clipboard.setText(AnnotatedString(item.ip))
                                DesktopToastManager.show("Copied Clean IP ${item.ip}")
                            }
                        }
                    )
                    SculptedButton(
                        text = tr("کپی", "Copy"),
                        icon = Icons.Rounded.ContentCopy,
                        height = 30.dp,
                        colorStart = p.accentAmethyst,
                        colorEnd = Color(0xFF6366F1),
                        onClick = {
                            clipboard.setText(AnnotatedString(item.ip))
                            DesktopToastManager.show("Copied ${item.ip}")
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SniScannerTab() {
    val p = LocalKeepPalette.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var preset by remember { mutableStateOf("Reality Top") }
    var customDomains by remember { mutableStateOf("") }
    var scanning by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<SniRealityResult>>(emptyList()) }

    Sculpted3DCard(accent = p.accentGold, modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SniRealityScanner.PRESETS.keys.forEach { k ->
                    SculptedChip(k, preset == k, { preset = k }, accent = p.accentGold)
                }
            }
            SculptedButton(
                text = if (scanning) tr("توقف", "Stop") else tr("اسکن SNI و Reality", "Scan Reality SNIs"),
                icon = if (scanning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                colorStart = if (scanning) p.danger else p.accentGold,
                colorEnd = if (scanning) Color(0xFFB91C1C) else Color(0xFFD97706),
                onClick = {
                    if (scanning) {
                        SniRealityScanner.cancel()
                        scanning = false
                    } else {
                        scanning = true
                        results = emptyList()
                        scope.launch {
                            results = SniRealityScanner.scanDomains(preset, customDomains, 443) { d, t ->
                                status = "Probed $d / $t domains"
                            }
                            scanning = false
                        }
                    }
                }
            )
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = customDomains,
            onValueChange = { customDomains = it },
            placeholder = { Text(tr("دامنه‌های دلخواه با ویرگول (اختیاری)", "Optional custom domains separated by comma"), fontSize = 12.sp) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        if (status.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(status, color = p.accentCyan, fontSize = 11.5.sp)
        }
        Spacer(Modifier.height(10.dp))
        LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(results, key = { it.domain }) { item ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(p.wellBg)
                        .border(0.8.dp, if (item.isIdealReality) p.emerald.copy(0.7f) else p.cardBorder.copy(0.45f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(item.domain, color = p.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "${item.resolvedIp} • ${item.tlsVersion} / ${item.alpn} • CN: ${item.certCn.ifBlank { "-" }}",
                            color = p.textMuted,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Text(
                        text = item.verdict,
                        color = if (item.isIdealReality) p.emerald else if (item.handshakeOk) p.accentGold else p.danger,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (item.rttMs > 0) "${item.rttMs}ms" else "Fail",
                        color = p.accentCyan,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.width(56.dp)
                    )
                    SculptedButton(
                        text = tr("کپی", "Copy"),
                        height = 28.dp,
                        onClick = {
                            clipboard.setText(AnnotatedString(item.domain))
                            DesktopToastManager.show("Copied SNI: ${item.domain}")
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun DnsLeakTab() {
    val p = LocalKeepPalette.current
    val scope = rememberCoroutineScope()
    val live by TunnelOrchestrator.liveState.collectAsState()

    var dnsList by remember { mutableStateOf<List<DnsBenchmarkItem>>(emptyList()) }
    var audit by remember { mutableStateOf<PrivacyAuditResult?>(null) }
    var busy by remember { mutableStateOf(false) }

    Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Sculpted3DCard(accent = p.accentCyan, modifier = Modifier.weight(1f).fillMaxSize()) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(tr("بنچمارک سرورهای DNS", "DNS Resolver Benchmark"), color = p.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                SculptedButton(
                    text = tr("تست DNSها", "Run DNS Test"),
                    loading = busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            dnsList = NetworkDiagnosticTools.benchmarkDnsResolvers()
                            busy = false
                        }
                    }
                )
            }
            Spacer(Modifier.height(10.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(dnsList, key = { it.address }) { d ->
                    SculptedWell(padding = PaddingValues(10.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column {
                                Text(d.name, color = p.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                                Text(d.address, color = p.textMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                            }
                            Text(
                                d.status,
                                color = if (d.rttMs > 0) p.emerald else p.danger,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        Sculpted3DCard(accent = p.accentAmethyst, modifier = Modifier.weight(1f).fillMaxSize()) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(tr("تست نشت IP و مسمومیت DNS", "Privacy & DNS Poisoning Audit"), color = p.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                SculptedButton(
                    text = tr("اجرای ممیزی", "Run Audit"),
                    icon = Icons.Rounded.TrackChanges,
                    colorStart = p.accentAmethyst,
                    colorEnd = Color(0xFF6366F1),
                    loading = busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            val port = if (TunnelOrchestrator.isConnected) live.localSocksPort else 0
                            audit = NetworkDiagnosticTools.runPrivacyAndLeakAudit(port)
                            busy = false
                        }
                    }
                )
            }
            Spacer(Modifier.height(14.dp))
            audit?.let { a ->
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    MetricBox(tr("امتیاز حریم خصوصی", "Privacy Score"), "${a.privacyScore} / 100", if (a.privacyScore >= 80) p.emerald else p.accentGold)
                    MetricBox(tr("آی‌پی مستقیم اینترنت", "Direct ISP IP"), "${a.directIp} (${a.directLocation})", p.textPrimary)
                    MetricBox(tr("آی‌پی خروجی تونل", "Tunnel Exit IP"), "${a.tunnelIp} (${a.tunnelLocation})", if (a.isIpMasked) p.emerald else p.danger)
                    MetricBox(tr("وضعیت مسمومیت DNS", "Local DNS Poisoning"), a.poisonedTestResult, if (a.localDnsPoisoned) p.accentGold else p.emerald)
                }
            } ?: Text(tr("برای بررسی مخفی شدن IP و وضعیت مسمومیت DNS دکمه اجرا را بزنید.", "Click Run Audit to inspect IP masking and local DNS poisoning."), color = p.textMuted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun TlsPortTab() {
    val p = LocalKeepPalette.current
    val scope = rememberCoroutineScope()
    var targetHost by remember { mutableStateOf("www.cloudflare.com") }
    var busy by remember { mutableStateOf(false) }
    var tlsRes by remember { mutableStateOf<TlsDeepInspectResult?>(null) }
    var ports by remember { mutableStateOf<List<PortScanItem>>(emptyList()) }

    Sculpted3DCard(accent = p.accentCyan, modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = targetHost,
                onValueChange = { targetHost = it },
                label = { Text(tr("دامنه یا آی‌پی هدف", "Target Host or IP")) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            SculptedButton(
                text = tr("بررسی TLS و اسکن پورت‌ها", "Inspect TLS & Ports"),
                loading = busy,
                onClick = {
                    busy = true
                    scope.launch {
                        tlsRes = NetworkDiagnosticTools.inspectTls(targetHost, 443)
                        ports = NetworkDiagnosticTools.scanCommonPorts(targetHost)
                        busy = false
                    }
                }
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            SculptedWell(modifier = Modifier.weight(1f).fillMaxSize()) {
                Text("TLS / X.509 Certificate Inspector", color = p.accentCyan, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                tlsRes?.let { r ->
                    if (r.success) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                            Text("Host: ${r.host}:${r.port} (${r.rttMs}ms)", color = p.textPrimary, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                            Text("Protocol: ${r.protocol}  •  ALPN: ${r.alpn.ifBlank { "http/1.1" }}", color = p.emerald, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                            Text("Cipher: ${r.cipherSuite}", color = p.accentGold, fontSize = 11.5.sp, fontFamily = FontFamily.Monospace)
                            Text("Subject: ${r.subject}", color = p.textMuted, fontSize = 11.sp)
                            Text("Issuer: ${r.issuer}", color = p.textMuted, fontSize = 11.sp)
                            Text("Pin: ${r.sha256Pin}", color = p.accentCyan, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace)
                        }
                    } else {
                        Text("Error: ${r.error}", color = p.danger, fontSize = 12.sp)
                    }
                }
            }
            SculptedWell(modifier = Modifier.weight(1f).fillMaxSize()) {
                Text("Common TCP Ports", color = p.accentGold, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(ports, key = { it.port }) { item ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Port ${item.port} (${item.service})", color = p.textPrimary, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                            Text(
                                if (item.open) "OPEN • ${item.rttMs}ms" else "CLOSED",
                                color = if (item.open) p.emerald else p.textMuted,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WhoisTab() {
    val p = LocalKeepPalette.current
    val scope = rememberCoroutineScope()
    val live by TunnelOrchestrator.liveState.collectAsState()
    var query by remember { mutableStateOf("1.1.1.1") }
    var busy by remember { mutableStateOf(false) }
    var res by remember { mutableStateOf<WhoisGeoResult?>(null) }

    Sculpted3DCard(accent = p.accentAmethyst, modifier = Modifier.fillMaxSize()) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(tr("آی‌پی یا دامنه برای استعلام Whois/GeoIP", "IP address or domain")) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            SculptedButton(
                text = tr("استعلام", "Lookup"),
                icon = Icons.Rounded.TravelExplore,
                loading = busy,
                onClick = {
                    busy = true
                    scope.launch {
                        val port = if (TunnelOrchestrator.isConnected) live.localSocksPort else 0
                        res = NetworkDiagnosticTools.lookupWhoisGeo(query, port)
                        busy = false
                    }
                }
            )
        }
        Spacer(Modifier.height(14.dp))
        res?.let { w ->
            if (!w.success) {
                Text(w.error, color = p.danger, fontSize = 13.sp)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    MetricBox("IP Address", w.ip, p.accentCyan)
                    MetricBox("Country & City", "${w.country} — ${w.regionCity}", p.emerald)
                    MetricBox("ISP / Organization", "${w.isp} (${w.org})", p.accentGold)
                    MetricBox("ASN", w.asn.ifBlank { "-" }, p.accentAmethyst)
                    MetricBox("Reverse PTR", w.reversePtr.ifBlank { "-" }, p.textPrimary)
                    MetricBox("Timezone & Coordinates", "${w.timezone} • ${w.coordinates}", p.textMuted)
                }
            }
        }
    }
}

@Composable
private fun MetricBox(label: String, value: String, accent: Color) {
    val p = LocalKeepPalette.current
    SculptedWell(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(11.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = p.textMuted, fontSize = 12.sp)
            Text(value, color = accent, fontSize = 13.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
        }
    }
}
