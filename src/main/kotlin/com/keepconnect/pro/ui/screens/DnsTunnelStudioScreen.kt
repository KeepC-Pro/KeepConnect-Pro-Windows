package com.keepconnect.pro.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Verified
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
import com.keepconnect.pro.engine.DeepDnsNode
import com.keepconnect.pro.engine.DnsTunnelEngine
import com.keepconnect.pro.engine.TunnelOrchestrator
import com.keepconnect.pro.engine.WindowsNativeCoreManager
import com.keepconnect.pro.model.ServerNode
import com.keepconnect.pro.parser.ConfigParser
import com.keepconnect.pro.parser.ParsedConfig
import com.keepconnect.pro.storage.AppRepository
import com.keepconnect.pro.ui.components.DesktopToastManager
import com.keepconnect.pro.ui.components.DnsTunnelBrandIcon
import com.keepconnect.pro.ui.components.ProtocolBadge
import com.keepconnect.pro.ui.components.Sculpted3DCard
import com.keepconnect.pro.ui.components.SculptedButton
import com.keepconnect.pro.ui.components.SculptedChip
import com.keepconnect.pro.ui.components.SculptedWell
import com.keepconnect.pro.ui.components.SectionHeaderRow
import com.keepconnect.pro.ui.theme.LocalKeepPalette
import com.keepconnect.pro.ui.theme.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DnsTunnelStudioScreen() {
    val p = LocalKeepPalette.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    val cores by WindowsNativeCoreManager.cores.collectAsState()
    val live by TunnelOrchestrator.liveState.collectAsState()
    val dnsLive by DnsTunnelEngine.runtimeState.collectAsState()

    var selectedProto by remember { mutableStateOf("stormdns") }
    var profileName by remember { mutableStateOf("WhiteDNS / StormDNS Tunnel") }
    var tunnelDomain by remember { mutableStateOf("") }
    var encryptionKey by remember { mutableStateOf("") }
    var encryptionCode by remember { mutableStateOf("1") }
    var resolversText by remember { mutableStateOf("8.8.8.8:53,1.1.1.1:53") }
    var recordType by remember { mutableStateOf("ns") }
    var transportMode by remember { mutableStateOf("udp") }

    var nsCheckResult by remember { mutableStateOf("") }
    var isCheckingNs by remember { mutableStateOf(false) }

    var scanScope by remember { mutableStateOf("Deep") }
    var customScanInput by remember { mutableStateOf("") }
    var isScanningDns by remember { mutableStateOf(false) }
    var scanProgressText by remember { mutableStateOf("") }
    var scanProgress by remember { mutableStateOf(0f) }
    var scannedNodes by remember { mutableStateOf<List<DeepDnsNode>>(emptyList()) }
    var scanSummaryMsg by remember { mutableStateOf("") }

    val coreKey = DnsTunnelEngine.resolveCoreKeyForProtocol(selectedProto)
    val coreStatus = cores[coreKey]

    fun buildCurrentParsedConfig(): ParsedConfig = ParsedConfig(
        protocol = selectedProto,
        name = profileName.trim().ifBlank { "${selectedProto.uppercase()}-${tunnelDomain.trim()}" },
        server = DnsTunnelEngine.cleanTunnelDomain(tunnelDomain),
        port = 53,
        uuid = encryptionKey.trim().ifBlank { "none" },
        publicKey = encryptionKey.trim(),
        host = resolversText.trim().ifBlank { "8.8.8.8:53,1.1.1.1:53" },
        encryption = encryptionCode,
        serviceName = recordType,
        mode = transportMode
    )

    val protoTabs = listOf(
        "stormdns" to "WhiteDNS / StormDNS",
        "masterdns" to "MasterDNS",
        "vaydns" to "VayDNS / SlipNet",
        "slipstream" to "Slipstream (QUIC)",
        "dnstt" to "DNSTT / SlowDNS"
    )

    val encOptions = listOf(
        "0" to "0: NONE",
        "1" to "1: XOR",
        "2" to "2: ChaCha20",
        "3" to "3: AES-128",
        "4" to "4: AES-192",
        "5" to "5: AES-256"
    )

    Row(
        modifier = Modifier.fillMaxSize().padding(18.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // ==================== LEFT COLUMN: PROTOCOL BUILDER & CORE CONTROL ====================
        Column(
            modifier = Modifier
                .weight(1.08f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Sculpted3DCard(accent = p.emerald) {
                SectionHeaderRow(
                    title = tr("استودیو تانل DNS (WhiteDNS • MasterDNS • VayDNS • SlipNet)", "DNS Tunnel Studio (WhiteDNS • MasterDNS • VayDNS • SlipNet)"),
                    subtitle = if (dnsLive.isRunning) dnsLive.lastStatus else tr("هسته‌های بومی ویندوز ۶۴ بیتی با پشتیبانی System Proxy و TUN", "Native Windows x64 engines with System Proxy & Full TUN support"),
                    accent = p.emerald,
                    customIcon = { DnsTunnelBrandIcon(size = 36.dp) },
                    trailing = {
                        SculptedButton(
                            text = tr("ورود از کلیپ‌بورد", "Paste Config"),
                            icon = Icons.Rounded.ContentPaste,
                            height = 34.dp,
                            onClick = {
                                val raw = clipboard.getText()?.text.orEmpty().trim()
                                val parsed = ConfigParser.parse(raw)
                                if (parsed != null && DnsTunnelEngine.isDnsTunnelProtocol(parsed.protocol)) {
                                    selectedProto = parsed.protocol.lowercase()
                                    profileName = parsed.name
                                    tunnelDomain = parsed.server
                                    encryptionKey = parsed.publicKey.ifBlank { parsed.uuid.takeUnless { it == "none" }.orEmpty() }
                                    encryptionCode = DnsTunnelEngine.normalizeEncryptionCode(parsed.encryption).toString()
                                    resolversText = parsed.host.ifBlank { "8.8.8.8:53,1.1.1.1:53" }
                                    recordType = parsed.serviceName.ifBlank { if (selectedProto in setOf("stormdns", "masterdns")) "ns" else "txt" }
                                    transportMode = parsed.mode.ifBlank { "udp" }
                                    DesktopToastManager.show("Loaded ${parsed.protocol.uppercase()} config into studio")
                                } else {
                                    DesktopToastManager.show("Clipboard does not contain a WhiteDNS/StormDNS/MasterDNS/VayDNS/SlipNet/DNSTT config", error = true)
                                }
                            }
                        )
                    }
                )

                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    protoTabs.forEach { (key, title) ->
                        SculptedChip(
                            label = title,
                            selected = selectedProto == key,
                            accent = p.emerald,
                            onClick = {
                                selectedProto = key
                                if (recordType.isBlank() || recordType in setOf("ns", "txt")) {
                                    recordType = if (key in setOf("stormdns", "masterdns")) "ns" else "txt"
                                }
                                if (profileName.contains("Tunnel") || profileName.isBlank()) {
                                    profileName = "$title Tunnel"
                                }
                            }
                        )
                    }
                }

                // Core binary readiness row
                if (coreStatus != null) {
                    Spacer(Modifier.height(10.dp))
                    SculptedWell(padding = PaddingValues(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(coreStatus.title, color = p.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                                    Text(
                                        text = if (coreStatus.installed) coreStatus.version else tr("نصب نشده", "Not Installed"),
                                        color = if (coreStatus.installed) p.emerald else p.accentGold,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                if (coreStatus.statusNote.isNotBlank()) {
                                    Text(coreStatus.statusNote, color = p.accentCyan, fontSize = 10.5.sp)
                                }
                            }
                            SculptedButton(
                                text = if (coreStatus.installed) tr("آپدیت هسته", "Update Core") else tr("نصب هسته", "Install Core"),
                                icon = Icons.Rounded.Download,
                                loading = coreStatus.isDownloading,
                                height = 32.dp,
                                colorStart = if (coreStatus.installed) p.accentAmethyst else p.emerald,
                                colorEnd = p.accentCyan,
                                onClick = {
                                    scope.launch {
                                        val port = if (TunnelOrchestrator.isConnected) live.localSocksPort else 0
                                        val ok = WindowsNativeCoreManager.installOrUpdateCore(coreStatus.key, port)
                                        DesktopToastManager.show(
                                            if (ok) "${coreStatus.title} ready!" else "Failed installing ${coreStatus.title}",
                                            error = !ok
                                        )
                                    }
                                }
                            )
                        }
                        if (coreStatus.isDownloading) {
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { coreStatus.progressPercent / 100f },
                                color = p.emerald,
                                trackColor = p.cardBorder.copy(0.3f),
                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp))
                            )
                        }
                    }
                }
            }

            // Tunnel Configuration Form
            Sculpted3DCard(accent = p.accentCyan) {
                SectionHeaderRow(
                    title = tr("پیکربندی تانل DNS", "DNS Tunnel Configuration"),
                    icon = Icons.Rounded.Tune,
                    accent = p.accentCyan
                )
                Spacer(Modifier.height(10.dp))

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = profileName,
                        onValueChange = { profileName = it },
                        label = { Text(tr("نام پروفایل", "Profile Name")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = tunnelDomain,
                            onValueChange = { tunnelDomain = it },
                            label = { Text(tr("دامنه NS تانل (مثلاً t.example.com)", "Delegated NS Tunnel Domain (e.g. t.example.com)")) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        SculptedButton(
                            text = tr("بررسی NS", "Check NS"),
                            icon = Icons.Rounded.Verified,
                            loading = isCheckingNs,
                            height = 44.dp,
                            colorStart = p.accentGold,
                            colorEnd = Color(0xFFD97706),
                            onClick = {
                                if (tunnelDomain.isBlank()) {
                                    DesktopToastManager.show("Enter tunnel domain first", error = true)
                                } else {
                                    isCheckingNs = true
                                    scope.launch {
                                        val res = withContext(Dispatchers.IO) {
                                            DnsTunnelEngine.checkCloudflareNsRecord(tunnelDomain)
                                        }
                                        nsCheckResult = res
                                        isCheckingNs = false
                                    }
                                }
                            }
                        )
                    }
                    if (nsCheckResult.isNotBlank()) {
                        Text(nsCheckResult, color = if (nsCheckResult.startsWith("✓")) p.emerald else p.danger, fontSize = 11.5.sp)
                    }

                    OutlinedTextField(
                        value = encryptionKey,
                        onValueChange = { encryptionKey = it },
                        label = {
                            Text(
                                when (selectedProto) {
                                    "stormdns", "masterdns" -> tr("کلید رمزنگاری (ENCRYPTION_KEY / mkey)", "Encryption Key (ENCRYPTION_KEY / mkey)")
                                    "slipstream" -> tr("مسیر گواهی یا پین Slipstream (اختیاری)", "Slipstream Cert Path / Pin (optional)")
                                    else -> tr("کلید عمومی سرور ۶۴ کاراکتری Hex (-pubkey)", "Server Public Key 64-hex (-pubkey)")
                                }
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = resolversText,
                        onValueChange = { resolversText = it },
                        label = { Text(tr("ریسالوِرها (جداشده با کاما یا لینک DoH/DoT)", "DNS Resolvers (comma-separated ip:53 or DoH/DoT URL)")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Encryption selector for StormDNS / MasterDNS
                    if (selectedProto in setOf("stormdns", "masterdns")) {
                        Text(tr("الگوریتم رمزنگاری بسته:", "Packet Encryption Method:"), color = p.textMuted, fontSize = 11.5.sp)
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            encOptions.forEach { (code, label) ->
                                SculptedChip(
                                    label = label,
                                    selected = encryptionCode == code,
                                    accent = p.accentGold,
                                    onClick = { encryptionCode = code }
                                )
                            }
                        }
                    }

                    // Transport & Record Type
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(tr("انتقال:", "Transport:"), color = p.textMuted, fontSize = 11.sp)
                            Spacer(Modifier.height(4.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("udp", "doh", "dot").forEach { tm ->
                                    SculptedChip(tm.uppercase(), transportMode == tm, { transportMode = tm }, accent = p.accentCyan)
                                }
                            }
                        }
                        Column(modifier = Modifier.weight(1.2f)) {
                            Text(tr("نوع رکورد DNS:", "DNS Record Type:"), color = p.textMuted, fontSize = 11.sp)
                            Spacer(Modifier.height(4.dp))
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf("ns", "txt", "cname", "srv", "null").forEach { rt ->
                                    SculptedChip(rt.uppercase(), recordType == rt, { recordType = rt }, accent = p.accentAmethyst)
                                }
                            }
                        }
                    }

                    // Action Buttons
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SculptedButton(
                            text = tr("اتصال فوری", "Connect Now"),
                            icon = Icons.Rounded.PlayArrow,
                            colorStart = p.emerald,
                            colorEnd = Color(0xFF059669),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val cfg = buildCurrentParsedConfig()
                                val v = DnsTunnelEngine.validateDnsTunnelConfig(cfg)
                                if (!v.isValid) {
                                    DesktopToastManager.show(v.errors.first(), error = true)
                                    return@SculptedButton
                                }
                                val uri = cfg.toUriString()
                                val node = ServerNode(
                                    name = cfg.name,
                                    address = cfg.server,
                                    port = cfg.port,
                                    protocol = cfg.protocol.uppercase(),
                                    rawConfig = uri,
                                    groupName = "DNS Tunnel"
                                )
                                AppRepository.addOrUpdateServer(node)
                                TunnelOrchestrator.connect(node)
                            }
                        )
                        SculptedButton(
                            text = tr("ذخیره در سرورها", "Save Profile"),
                            icon = Icons.Rounded.Add,
                            colorStart = p.accentCyan,
                            colorEnd = p.accentAmethyst,
                            onClick = {
                                val cfg = buildCurrentParsedConfig()
                                val v = DnsTunnelEngine.validateDnsTunnelConfig(cfg)
                                if (!v.isValid) {
                                    DesktopToastManager.show(v.errors.first(), error = true)
                                    return@SculptedButton
                                }
                                val node = ServerNode(
                                    name = cfg.name,
                                    address = cfg.server,
                                    port = cfg.port,
                                    protocol = cfg.protocol.uppercase(),
                                    rawConfig = cfg.toUriString(),
                                    groupName = "DNS Tunnel"
                                )
                                AppRepository.addOrUpdateServer(node)
                                DesktopToastManager.show("Saved ${cfg.name} to Servers")
                            }
                        )
                        SculptedButton(
                            text = tr("کپی لینک", "Copy URI"),
                            icon = Icons.Rounded.ContentCopy,
                            colorStart = Color(0xFF475569),
                            colorEnd = Color(0xFF334155),
                            onClick = {
                                val cfg = buildCurrentParsedConfig()
                                clipboard.setText(AnnotatedString(cfg.toUriString()))
                                DesktopToastManager.show("Copied ${cfg.protocol}:// URI")
                            }
                        )
                    }
                }
            }
        }

        // ==================== RIGHT COLUMN: DEEP 3-STAGE DNS RESOLVER SCANNER ====================
        Sculpted3DCard(
            accent = p.accentGold,
            modifier = Modifier.weight(0.92f).fillMaxHeight()
        ) {
            SectionHeaderRow(
                title = tr("اسکنر عمیق ریسالوِرهای DNS (ضد Poisoning)", "Deep Anti-Poisoning DNS Resolver Scanner"),
                subtitle = scanSummaryMsg.ifBlank { tr("تست ۳ مرحله‌ای سلامت DNS و فوروارد واقعی ساب‌دامین تانل", "3-stage clean DNS check + live tunnel subdomain forwarding test") },
                icon = Icons.Rounded.Radar,
                accent = p.accentGold,
                trailing = {
                    SculptedButton(
                        text = if (isScanningDns) tr("توقف", "Stop") else tr("شروع اسکن", "Scan DNS"),
                        icon = if (isScanningDns) Icons.Rounded.Stop else Icons.Rounded.Radar,
                        colorStart = if (isScanningDns) p.danger else p.accentGold,
                        colorEnd = if (isScanningDns) Color(0xFFB91C1C) else Color(0xFFD97706),
                        height = 36.dp,
                        onClick = {
                            if (isScanningDns) {
                                DnsTunnelEngine.cancelDeepDnsScan()
                                isScanningDns = false
                            } else {
                                isScanningDns = true
                                scanProgress = 0.05f
                                scannedNodes = emptyList()
                                scanSummaryMsg = ""
                                scope.launch {
                                    val cfg = buildCurrentParsedConfig()
                                    val summary = withContext(Dispatchers.IO) {
                                        DnsTunnelEngine.scanDeepDnsTunnelResolvers(
                                            config = cfg,
                                            scanScope = scanScope,
                                            customCandidates = customScanInput
                                        ) { done, total, found ->
                                            scanProgress = if (total > 0) done.toFloat() / total else 0f
                                            scanProgressText = "$done/$total tested • $found clean"
                                        }
                                    }
                                    scannedNodes = summary.nodes
                                    scanSummaryMsg = summary.summaryMessage
                                    isScanningDns = false
                                    scanProgress = 1f
                                }
                            }
                        }
                    )
                }
            )

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf("Fast", "Deep", "Custom").forEach { sc ->
                    SculptedChip(sc, scanScope == sc, { scanScope = sc }, accent = p.accentGold)
                }
                Spacer(Modifier.weight(1f))
                if (scannedNodes.isNotEmpty()) {
                    SculptedButton(
                        text = tr("اعمال ۶ تای برتر", "Apply Top 6"),
                        icon = Icons.Rounded.CheckCircle,
                        height = 32.dp,
                        colorStart = p.emerald,
                        colorEnd = p.accentCyan,
                        onClick = {
                            resolversText = scannedNodes.take(6).joinToString(",") { it.endpoint }
                            DesktopToastManager.show("Applied top 6 clean DNS resolvers")
                        }
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            OutlinedTextField(
                value = customScanInput,
                onValueChange = { customScanInput = it },
                label = { Text(tr("آی‌پی یا رنج CIDR دلخواه (اختیاری، مثلاً 178.22.122.0/24)", "Custom Resolver IPs / CIDR (optional)")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            if (isScanningDns) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { scanProgress },
                    color = p.accentGold,
                    trackColor = p.wellBg,
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp))
                )
                if (scanProgressText.isNotBlank()) {
                    Text(scanProgressText, color = p.accentCyan, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                }
            }

            Spacer(Modifier.height(10.dp))

            SculptedWell(modifier = Modifier.weight(1f).fillMaxWidth(), padding = PaddingValues(8.dp)) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(scannedNodes, key = { it.endpoint }) { node ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(p.cardSelectedTop)
                                .border(0.7.dp, p.cardBorder.copy(0.45f), RoundedCornerShape(10.dp))
                                .clickable {
                                    val existing = DnsTunnelEngine.parseResolverEntries(resolversText).toMutableList()
                                    if (!existing.contains(node.endpoint)) existing.add(0, node.endpoint)
                                    resolversText = existing.take(6).joinToString(",")
                                    DesktopToastManager.show("Added ${node.endpoint} to resolvers")
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                ProtocolBadge(node.statusTag)
                                Text(node.endpoint, color = p.textPrimary, fontSize = 12.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "${node.rttMs} ms",
                                    color = if (node.rttMs < 120) p.emerald else p.accentGold,
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (node.lossRate == 0f) "0% loss" else "33% loss",
                                    color = if (node.lossRate == 0f) p.emerald else p.accentGold,
                                    fontSize = 10.5.sp,
                                    modifier = Modifier.width(56.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
