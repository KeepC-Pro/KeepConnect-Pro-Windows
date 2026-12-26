package com.keepconnect.pro.ui.components

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.keepconnect.pro.model.ServerNode
import com.keepconnect.pro.parser.ConfigParser
import com.keepconnect.pro.parser.ParsedConfig
import com.keepconnect.pro.ui.theme.LocalKeepPalette
import com.keepconnect.pro.ui.theme.tr

/**
 * Full Protocol-Aware Pro Config Editor for Windows Desktop.
 * Supports complete visual field editing for:
 * - VLESS / VMess / Trojan / Shadowsocks (Name, Address, Port, UUID/Password, Encryption, Flow,
 *   Transport: Network/Host/Path/HeaderType/ServiceName/Mode/FinalMask,
 *   TLS/Reality: Security/SNI/Fingerprint/ALPN/TLS ECH Config List/AllowInsecure/PBK/SID/SPX)
 * - Hysteria2 & TUIC v5 (Password, Up/Down Mbps, Obfs, Port Hopping, Congestion Control, UDP Relay, SNI, ALPN, ECH, AllowInsecure)
 * - WireGuard & AmneziaWG (Keys, Local Address, MTU, KeepAlive, Reserved, Jc/Jmin/Jmax/S1/S2/H1..H4)
 * - DNS Tunnels (StormDNS / WhiteDNS / MasterDnsVPN / VayDNS / SlipNet / Slipstream / DNSTT)
 * - Aether / WARP / MASQUE / Psiphon / Tor
 * - SSH / SOCKS5 / HTTP / OpenVPN (.ovpn)
 * Plus an optional synchronized Raw URI / JSON tab.
 */
@Composable
fun ProConfigEditorDialog(
    server: ServerNode,
    onDismiss: () -> Unit,
    onSave: (ServerNode) -> Unit
) {
    val p = LocalKeepPalette.current
    val initialParsed = remember(server.id, server.rawConfig) {
        ConfigParser.parse(server.rawConfig) ?: ParsedConfig(
            protocol = server.protocol.lowercase().ifBlank { "vless" },
            name = server.name,
            server = server.address,
            port = server.port
        )
    }

    val proto = remember(initialParsed) { initialParsed.protocol.lowercase().trim() }
    var rawTab by remember { mutableStateOf(false) }

    // Core Identity
    var name by remember { mutableStateOf(server.name.ifBlank { initialParsed.name }) }
    var groupName by remember { mutableStateOf(server.groupName.ifBlank { "Default" }) }
    var address by remember { mutableStateOf(initialParsed.server.ifBlank { server.address }) }
    var portText by remember { mutableStateOf(initialParsed.port.toString()) }
    var uuid by remember { mutableStateOf(initialParsed.uuid) }
    var encryption by remember { mutableStateOf(initialParsed.encryption) }
    var flow by remember { mutableStateOf(initialParsed.flow) }

    // Transport (V2Ray / Xray / Sing-box)
    var networkType by remember { mutableStateOf(initialParsed.networkType.ifBlank { "tcp" }) }
    var host by remember { mutableStateOf(initialParsed.host) }
    var path by remember { mutableStateOf(initialParsed.path) }
    var tcpHeaderType by remember { mutableStateOf(initialParsed.tcpHeaderType.ifBlank { "none" }) }
    var serviceName by remember { mutableStateOf(initialParsed.serviceName) }
    var mode by remember { mutableStateOf(initialParsed.mode) }
    var finalMaskJson by remember { mutableStateOf(initialParsed.finalMaskJson) }

    // TLS / Reality / Security
    var security by remember { mutableStateOf(initialParsed.security.ifBlank { "none" }) }
    var sni by remember { mutableStateOf(initialParsed.sni) }
    var fingerPrint by remember { mutableStateOf(initialParsed.fingerPrint) }
    var alpn by remember { mutableStateOf(initialParsed.alpn) }
    var echConfigList by remember { mutableStateOf(initialParsed.ech) }
    var allowInsecure by remember { mutableStateOf(initialParsed.allowInsecure) }
    var publicKey by remember { mutableStateOf(initialParsed.publicKey) }
    var shortId by remember { mutableStateOf(initialParsed.shortId) }
    var spiderX by remember { mutableStateOf(initialParsed.spiderX) }

    // Hysteria2 / TUIC
    var hy2Obfs by remember { mutableStateOf(initialParsed.hy2Obfs) }
    var hy2ObfsPassword by remember { mutableStateOf(initialParsed.hy2ObfsPassword) }
    var hy2PortHopping by remember { mutableStateOf(initialParsed.hy2PortHopping) }
    var hy2UpText by remember { mutableStateOf(initialParsed.hy2UpMbps.toString()) }
    var hy2DownText by remember { mutableStateOf(initialParsed.hy2DownMbps.toString()) }

    // WireGuard / AmneziaWG
    var wgLocalAddress by remember { mutableStateOf(initialParsed.wgLocalAddress) }
    var wgPresharedKey by remember { mutableStateOf(initialParsed.wgPresharedKey) }
    var wgReserved by remember { mutableStateOf(initialParsed.wgReserved) }
    var wgMtuText by remember { mutableStateOf(initialParsed.wgMtu.toString()) }
    var wgKeepAliveText by remember { mutableStateOf(initialParsed.wgKeepAlive.toString()) }
    var awgJcText by remember { mutableStateOf(initialParsed.awgJc.toString()) }
    var awgJminText by remember { mutableStateOf(initialParsed.awgJmin.toString()) }
    var awgJmaxText by remember { mutableStateOf(initialParsed.awgJmax.toString()) }
    var awgS1Text by remember { mutableStateOf(initialParsed.awgS1.toString()) }
    var awgS2Text by remember { mutableStateOf(initialParsed.awgS2.toString()) }
    var awgH1Text by remember { mutableStateOf(initialParsed.awgH1.toString()) }
    var awgH2Text by remember { mutableStateOf(initialParsed.awgH2.toString()) }
    var awgH3Text by remember { mutableStateOf(initialParsed.awgH3.toString()) }
    var awgH4Text by remember { mutableStateOf(initialParsed.awgH4.toString()) }

    // Aether
    var aetherScanMode by remember { mutableStateOf(initialParsed.aetherScanMode) }
    var aetherIpVersion by remember { mutableStateOf(initialParsed.aetherIpVersion) }
    var aetherFragment by remember { mutableStateOf(initialParsed.aetherFragment) }
    var aetherFragSize by remember { mutableStateOf(initialParsed.aetherFragmentSize) }
    var aetherFragDelay by remember { mutableStateOf(initialParsed.aetherFragmentDelay) }
    var aetherEch by remember { mutableStateOf(initialParsed.aetherEch) }
    var aetherEchDns by remember { mutableStateOf(initialParsed.aetherEchDns) }
    var aetherEchDomain by remember { mutableStateOf(initialParsed.aetherEchDomain) }

    // OpenVPN & Raw fallback
    var ovpnRaw by remember { mutableStateOf(initialParsed.ovpnRawProfile) }
    var rawText by remember { mutableStateOf(server.rawConfig) }

    fun buildUpdatedParsed(): ParsedConfig {
        val portNum = portText.trim().toIntOrNull()?.coerceIn(1, 65535) ?: initialParsed.port
        return initialParsed.copy(
            name = name.trim(),
            server = address.trim(),
            port = portNum,
            uuid = uuid.trim(),
            encryption = encryption.trim().ifBlank { "none" },
            flow = flow.trim(),
            networkType = networkType.trim().lowercase().ifBlank { "tcp" },
            security = security.trim().lowercase().ifBlank { "none" },
            path = path.trim(),
            host = host.trim(),
            sni = sni.trim(),
            alpn = alpn.trim(),
            fingerPrint = fingerPrint.trim(),
            allowInsecure = allowInsecure,
            publicKey = publicKey.trim(),
            shortId = shortId.trim(),
            spiderX = spiderX.trim(),
            serviceName = serviceName.trim(),
            mode = mode.trim(),
            ech = echConfigList.trim(),
            tcpHeaderType = tcpHeaderType.trim().ifBlank { "none" },
            finalMaskJson = finalMaskJson.trim(),
            hy2Obfs = hy2Obfs.trim(),
            hy2ObfsPassword = hy2ObfsPassword.trim(),
            hy2PortHopping = hy2PortHopping.trim(),
            hy2UpMbps = hy2UpText.trim().toIntOrNull()?.coerceAtLeast(1) ?: initialParsed.hy2UpMbps,
            hy2DownMbps = hy2DownText.trim().toIntOrNull()?.coerceAtLeast(1) ?: initialParsed.hy2DownMbps,
            wgLocalAddress = wgLocalAddress.trim(),
            wgPresharedKey = wgPresharedKey.trim(),
            wgReserved = wgReserved.trim(),
            wgMtu = wgMtuText.trim().toIntOrNull()?.coerceIn(1280, 1500) ?: initialParsed.wgMtu,
            wgKeepAlive = wgKeepAliveText.trim().toIntOrNull()?.coerceIn(0, 300) ?: initialParsed.wgKeepAlive,
            awgJc = awgJcText.trim().toIntOrNull()?.coerceAtLeast(0) ?: 0,
            awgJmin = awgJminText.trim().toIntOrNull()?.coerceAtLeast(0) ?: 0,
            awgJmax = awgJmaxText.trim().toIntOrNull()?.coerceAtLeast(0) ?: 0,
            awgS1 = awgS1Text.trim().toIntOrNull()?.coerceAtLeast(0) ?: 0,
            awgS2 = awgS2Text.trim().toIntOrNull()?.coerceAtLeast(0) ?: 0,
            awgH1 = awgH1Text.trim().toLongOrNull() ?: 1L,
            awgH2 = awgH2Text.trim().toLongOrNull() ?: 2L,
            awgH3 = awgH3Text.trim().toLongOrNull() ?: 3L,
            awgH4 = awgH4Text.trim().toLongOrNull() ?: 4L,
            aetherScanMode = aetherScanMode.trim(),
            aetherIpVersion = aetherIpVersion.trim(),
            aetherFragment = aetherFragment,
            aetherFragmentSize = aetherFragSize.trim(),
            aetherFragmentDelay = aetherFragDelay.trim(),
            aetherEch = aetherEch,
            aetherEchDns = aetherEchDns.trim(),
            aetherEchDomain = aetherEchDomain.trim(),
            ovpnRawProfile = ovpnRaw,
            rawJsonConfig = if (initialParsed.rawJsonConfig.isNotBlank() && !rawTab) initialParsed.rawJsonConfig else ""
        )
    }

    val isV2RayFamily = proto in setOf("vless", "vmess", "trojan", "shadowsocks", "ss")
    val isHy2OrTuic = proto in setOf("hysteria2", "hy2", "tuic", "tuicv5")
    val isWireGuard = proto in setOf("wireguard", "wg", "amneziawg", "awg")
    val isDnsTunnel = proto in setOf("stormdns", "storm", "sdns", "cottendns", "whitedns", "soar", "masterdns", "masterdnsvpn", "mdns", "vaydns", "slipnet", "slipnet-enc", "slipstream", "dnstt", "dnst", "slowdns", "noizdns", "dns")
    val isAether = proto in setOf("aether", "gool", "tor-only", "aether-tor", "warp-tor", "masque", "masque-h2", "masque-http2", "warp-masque", "warp", "warp-psiphon", "psiphon", "cfon", "oblivion", "psiphon-only")
    val isOpenVpn = proto in setOf("openvpn", "ovpn")
    val isSshOrProxy = proto in setOf("ssh", "socks", "socks5", "http")

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .width(860.dp)
                .height(720.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(p.cardTop)
                .border(1.2.dp, p.accentCyan.copy(alpha = 0.55f), RoundedCornerShape(18.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ==================== HEADER ====================
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    SectionIconBadge(icon = Icons.Rounded.Edit, accent = p.accentCyan, size = 36.dp, iconSize = 19.dp)
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = tr("ویرایشگر کامل کانفیگ", "Pro Config Editor"),
                                color = p.textPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Black
                            )
                            ProtocolBadge(proto.uppercase())
                        }
                        Text(
                            text = tr("ویرایش تمامی پارامترهای پروتکل، Transport، TLS، ECH و FinalMask", "Edit all protocol, Transport, TLS, ECH, Reality & FinalMask parameters"),
                            color = p.textMuted,
                            fontSize = 11.sp
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    SculptedChip(
                        label = tr("فیلدهای کامل", "Structured"),
                        selected = !rawTab,
                        accent = p.accentCyan,
                        onClick = { rawTab = false }
                    )
                    SculptedChip(
                        label = tr("متن خام URI / JSON", "Raw URI / JSON"),
                        selected = rawTab,
                        accent = p.accentAmethyst,
                        onClick = {
                            if (!rawTab) {
                                rawText = buildUpdatedParsed().toUriString()
                            }
                            rawTab = true
                        }
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = p.textMuted)
                    }
                }
            }

            // ==================== SCROLLABLE EDITOR BODY ====================
            val scrollState = rememberScrollState()
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .padding(end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (rawTab) {
                        EditorSectionCard(title = tr("ویرایش مستقیم لینک / JSON", "Raw URI / JSON Editor"), accent = p.accentAmethyst) {
                            EditorTextField(
                                value = name,
                                onValueChange = { name = it },
                                label = tr("نام نمایشی (Name / Remark)", "Display Name / Remark")
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = rawText,
                                onValueChange = { rawText = it },
                                label = { Text("URI / JSON / WireGuard / .ovpn", fontSize = 11.5.sp) },
                                minLines = 12,
                                maxLines = 22,
                                textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = p.textPrimary),
                                shape = RoundedCornerShape(10.dp),
                                colors = editorFieldColors(),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    } else {
                        // ---------- 1. CORE IDENTITY (ALL PROTOCOLS) ----------
                        EditorSectionCard(title = tr("مشخصات اصلی سرور (Identity & Endpoint)", "Basic Server & Credentials"), accent = p.accentCyan) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                EditorTextField(
                                    value = name,
                                    onValueChange = { name = it },
                                    label = tr("نام سرور (Name / Remark)", "Config Name / Remark"),
                                    modifier = Modifier.weight(1.3f)
                                )
                                EditorTextField(
                                    value = groupName,
                                    onValueChange = { groupName = it },
                                    label = tr("گروه (Group)", "Group"),
                                    modifier = Modifier.weight(0.7f)
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                EditorTextField(
                                    value = address,
                                    onValueChange = { address = it },
                                    label = tr("آدرس سرور (Address / Host / IP)", "Address (Host / IP)"),
                                    mono = true,
                                    modifier = Modifier.weight(1.5f)
                                )
                                EditorTextField(
                                    value = portText,
                                    onValueChange = { portText = it.filter { c -> c.isDigit() } },
                                    label = tr("پورت (Port)", "Port"),
                                    mono = true,
                                    modifier = Modifier.weight(0.5f)
                                )
                            }

                            if (isV2RayFamily) {
                                EditorTextField(
                                    value = uuid,
                                    onValueChange = { uuid = it },
                                    label = when (proto) {
                                        "trojan", "shadowsocks", "ss" -> tr("رمز عبور (Password)", "Password")
                                        else -> "UUID (ID)"
                                    },
                                    mono = true
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    EditorTextField(
                                        value = encryption,
                                        onValueChange = { encryption = it },
                                        label = tr("رمزنگاری (Encryption / Method)", "Encryption / Cipher Method"),
                                        mono = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (proto == "vless") {
                                        EditorTextField(
                                            value = flow,
                                            onValueChange = { flow = it },
                                            label = "Flow (e.g. xtls-rprx-vision)",
                                            mono = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                                val encPresets = when (proto) {
                                    "vless" -> listOf("none")
                                    "vmess" -> listOf("auto", "aes-128-gcm", "chacha20-poly1305", "none", "zero")
                                    "shadowsocks", "ss" -> listOf("chacha20-ietf-poly1305", "aes-256-gcm", "aes-128-gcm", "2022-blake3-aes-128-gcm", "2022-blake3-aes-256-gcm", "2022-blake3-chacha20-poly1305")
                                    else -> listOf("none")
                                }
                                if (encPresets.size > 1 || proto == "vless") {
                                    EditorPresetRow(
                                        label = tr("پیشنهاد Encryption:", "Encryption presets:"),
                                        options = encPresets,
                                        selected = encryption,
                                        onSelect = { encryption = it }
                                    )
                                }
                                if (proto == "vless") {
                                    EditorPresetRow(
                                        label = "Flow:",
                                        options = listOf("", "xtls-rprx-vision", "xtls-rprx-vision-udp443"),
                                        displayOf = { it.ifBlank { "none" } },
                                        selected = flow,
                                        onSelect = { flow = it }
                                    )
                                }
                            }

                            if (isHy2OrTuic) {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    EditorTextField(
                                        value = uuid,
                                        onValueChange = { uuid = it },
                                        label = if (proto.startsWith("tuic")) "UUID" else tr("رمز عبور (Auth Password)", "Auth Password"),
                                        mono = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (proto.startsWith("tuic")) {
                                        EditorTextField(
                                            value = hy2ObfsPassword,
                                            onValueChange = { hy2ObfsPassword = it },
                                            label = tr("رمز عبور TUIC (Password)", "TUIC Password"),
                                            mono = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }

                            if (isWireGuard) {
                                EditorTextField(value = uuid, onValueChange = { uuid = it }, label = "Private Key", mono = true)
                                EditorTextField(value = publicKey, onValueChange = { publicKey = it }, label = "Peer Public Key", mono = true)
                                EditorTextField(value = wgPresharedKey, onValueChange = { wgPresharedKey = it }, label = "Preshared Key (Optional)", mono = true)
                            }

                            if (isDnsTunnel) {
                                EditorTextField(
                                    value = publicKey.ifBlank { uuid },
                                    onValueChange = { publicKey = it; uuid = it },
                                    label = tr("کلید عمومی / رمزنگاری (Public / Encryption Key)", "Public Key / Encryption Key"),
                                    mono = true
                                )
                            }

                            if (isSshOrProxy) {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    EditorTextField(value = uuid, onValueChange = { uuid = it }, label = tr("نام کاربری (Username)", "Username"), mono = true, modifier = Modifier.weight(1f))
                                    EditorTextField(value = encryption.takeUnless { it == "none" }.orEmpty(), onValueChange = { encryption = it }, label = tr("رمز عبور (Password)", "Password"), mono = true, modifier = Modifier.weight(1f))
                                }
                                if (proto == "ssh") {
                                    EditorTextField(value = publicKey, onValueChange = { publicKey = it }, label = tr("کلید خصوصی SSH (اختیاری)", "SSH Private Key (Optional)"), mono = true)
                                }
                            }
                        }

                        // ---------- 2. V2RAY / XRAY TRANSPORT & FINALMASK ----------
                        if (isV2RayFamily && proto != "shadowsocks" && proto != "ss") {
                            EditorSectionCard(title = tr("تنظیمات انتقال (Transport: Host • Path • FinalMask)", "Transport Settings (Network • Host • Path • FinalMask)"), accent = p.accentGold) {
                                EditorPresetRow(
                                    label = tr("نوع انتقال (Network):", "Network Type:"),
                                    options = listOf("tcp", "ws", "grpc", "httpupgrade", "xhttp", "splithttp", "h2", "kcp"),
                                    selected = networkType,
                                    onSelect = { networkType = it }
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    EditorTextField(
                                        value = host,
                                        onValueChange = { host = it },
                                        label = "Host (HTTP / WS / XHTTP / HTTPUpgrade)",
                                        mono = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    EditorTextField(
                                        value = path,
                                        onValueChange = { path = it },
                                        label = "Path (e.g. /ws?ed=2560)",
                                        mono = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    EditorTextField(
                                        value = serviceName,
                                        onValueChange = { serviceName = it },
                                        label = "Service Name (gRPC)",
                                        mono = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    EditorTextField(
                                        value = mode,
                                        onValueChange = { mode = it },
                                        label = "Mode (XHTTP: auto / packet-up / stream-up | gRPC: gun / multi)",
                                        mono = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                EditorPresetRow(
                                    label = "Header Type:",
                                    options = listOf("none", "http", "srtp", "utp", "wechat-video", "dtls", "wireguard"),
                                    selected = tcpHeaderType,
                                    onSelect = { tcpHeaderType = it }
                                )
                                OutlinedTextField(
                                    value = finalMaskJson,
                                    onValueChange = { finalMaskJson = it },
                                    label = { Text("FinalMask JSON (Xray 26.x streamSettings.finalmask — Optional)", fontSize = 11.sp) },
                                    placeholder = { Text("""{"tcp":[{"type":"header-http"}]}""", fontSize = 11.sp, fontFamily = FontFamily.Monospace) },
                                    minLines = 2,
                                    maxLines = 4,
                                    textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.5.sp, color = p.textPrimary),
                                    shape = RoundedCornerShape(10.dp),
                                    colors = editorFieldColors(),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            // ---------- 3. TLS / REALITY / ECH / ALLOW INSECURE ----------
                            EditorSectionCard(title = tr("تنظیمات TLS / Reality (SNI • Fingerprint • ECH • AllowInsecure)", "TLS & Reality Settings (SNI • Fingerprint • ECH Config List • AllowInsecure)"), accent = p.emerald) {
                                EditorPresetRow(
                                    label = "Security:",
                                    options = listOf("none", "tls", "reality"),
                                    selected = security,
                                    onSelect = { security = it }
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    EditorTextField(
                                        value = sni,
                                        onValueChange = { sni = it },
                                        label = "SNI (Server Name)",
                                        mono = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    EditorTextField(
                                        value = fingerPrint,
                                        onValueChange = { fingerPrint = it },
                                        label = "uTLS Fingerprint (fp)",
                                        mono = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                EditorPresetRow(
                                    label = "Fingerprint:",
                                    options = listOf("chrome", "firefox", "safari", "ios", "android", "edge", "360", "qq", "random", "randomized"),
                                    selected = fingerPrint,
                                    onSelect = { fingerPrint = it }
                                )
                                EditorTextField(
                                    value = alpn,
                                    onValueChange = { alpn = it },
                                    label = "ALPN (comma-separated, e.g. h2,http/1.1 or http/1.1)",
                                    mono = true
                                )
                                EditorPresetRow(
                                    label = "ALPN:",
                                    options = listOf("", "h2,http/1.1", "http/1.1", "h2", "h3"),
                                    displayOf = { it.ifBlank { "Auto" } },
                                    selected = alpn,
                                    onSelect = { alpn = it }
                                )
                                OutlinedTextField(
                                    value = echConfigList,
                                    onValueChange = { echConfigList = it },
                                    label = { Text("TLS ECH Config List (echConfigList — Base64 or DNS domain)", fontSize = 11.sp) },
                                    placeholder = { Text("e.g. cloudflare-ech.com or Base64 ECH config list", fontSize = 11.sp) },
                                    minLines = 2,
                                    maxLines = 3,
                                    textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.5.sp, color = p.textPrimary),
                                    shape = RoundedCornerShape(10.dp),
                                    colors = editorFieldColors(),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                EditorSwitchRow(
                                    title = tr("Allow Insecure (پذیرش گواهی نامعتبر / AllowSNI)", "Allow Insecure (Skip TLS Cert Verification)"),
                                    checked = allowInsecure,
                                    onCheckedChange = { allowInsecure = it }
                                )
                                if (security.equals("reality", ignoreCase = true)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                        EditorTextField(value = publicKey, onValueChange = { publicKey = it }, label = "Reality Public Key (pbk)", mono = true, modifier = Modifier.weight(1.2f))
                                        EditorTextField(value = shortId, onValueChange = { shortId = it }, label = "Short ID (sid)", mono = true, modifier = Modifier.weight(0.5f))
                                        EditorTextField(value = spiderX, onValueChange = { spiderX = it }, label = "SpiderX (spx)", mono = true, modifier = Modifier.weight(0.5f))
                                    }
                                }
                            }
                        }

                        // ---------- HYSTERIA2 / TUIC SPECIFIC ----------
                        if (isHy2OrTuic) {
                            EditorSectionCard(title = tr("تنظیمات Hysteria2 / TUIC و TLS", "Hysteria2 / TUIC & TLS Settings"), accent = p.emerald) {
                                if (proto.startsWith("hy")) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                        EditorTextField(value = hy2UpText, onValueChange = { hy2UpText = it.filter { c -> c.isDigit() } }, label = "Upload Mbps", mono = true, modifier = Modifier.weight(1f))
                                        EditorTextField(value = hy2DownText, onValueChange = { hy2DownText = it.filter { c -> c.isDigit() } }, label = "Download Mbps", mono = true, modifier = Modifier.weight(1f))
                                        EditorTextField(value = hy2PortHopping, onValueChange = { hy2PortHopping = it }, label = "Port Hopping (mport)", mono = true, modifier = Modifier.weight(1f))
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                        EditorTextField(value = hy2Obfs, onValueChange = { hy2Obfs = it }, label = "Obfs (none / salamander)", mono = true, modifier = Modifier.weight(0.8f))
                                        EditorTextField(value = hy2ObfsPassword, onValueChange = { hy2ObfsPassword = it }, label = "Obfs Password", mono = true, modifier = Modifier.weight(1.2f))
                                    }
                                } else {
                                    EditorPresetRow(label = "Congestion Control:", options = listOf("bbr", "cubic", "new_reno"), selected = mode.ifBlank { "bbr" }, onSelect = { mode = it })
                                    EditorPresetRow(label = "UDP Relay Mode:", options = listOf("native", "quic"), selected = serviceName.ifBlank { "native" }, onSelect = { serviceName = it })
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    EditorTextField(value = sni, onValueChange = { sni = it }, label = "SNI (Server Name)", mono = true, modifier = Modifier.weight(1f))
                                    EditorTextField(value = alpn, onValueChange = { alpn = it }, label = "ALPN (e.g. h3)", mono = true, modifier = Modifier.weight(1f))
                                }
                                EditorTextField(value = echConfigList, onValueChange = { echConfigList = it }, label = "TLS ECH Config List", mono = true)
                                EditorSwitchRow(title = tr("Allow Insecure (پذیرش گواهی نامعتبر)", "Allow Insecure"), checked = allowInsecure, onCheckedChange = { allowInsecure = it })
                            }
                        }

                        // ---------- WIREGUARD / AMNEZIAWG SPECIFIC ----------
                        if (isWireGuard) {
                            EditorSectionCard(title = tr("تنظیمات رابط WireGuard و مبهم‌سازی AmneziaWG", "WireGuard Interface & AmneziaWG Obfuscation"), accent = p.accentAmethyst) {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    EditorTextField(value = wgLocalAddress, onValueChange = { wgLocalAddress = it }, label = "Local Address (IPv4/IPv6)", mono = true, modifier = Modifier.weight(1.3f))
                                    EditorTextField(value = wgMtuText, onValueChange = { wgMtuText = it.filter { c -> c.isDigit() } }, label = "MTU", mono = true, modifier = Modifier.weight(0.5f))
                                    EditorTextField(value = wgKeepAliveText, onValueChange = { wgKeepAliveText = it.filter { c -> c.isDigit() } }, label = "KeepAlive", mono = true, modifier = Modifier.weight(0.5f))
                                }
                                EditorTextField(value = wgReserved, onValueChange = { wgReserved = it }, label = "Reserved Bytes (e.g. 0,0,0)", mono = true)
                                Text(tr("پارامترهای ضد فیلتر AmneziaWG (برای WireGuard عادی Jc=0 بگذارید):", "AmneziaWG Junk/Header Parameters (leave Jc=0 for standard WireGuard):"), color = p.textMuted, fontSize = 11.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    EditorTextField(value = awgJcText, onValueChange = { awgJcText = it.filter { c -> c.isDigit() } }, label = "Jc", mono = true, modifier = Modifier.weight(1f))
                                    EditorTextField(value = awgJminText, onValueChange = { awgJminText = it.filter { c -> c.isDigit() } }, label = "Jmin", mono = true, modifier = Modifier.weight(1f))
                                    EditorTextField(value = awgJmaxText, onValueChange = { awgJmaxText = it.filter { c -> c.isDigit() } }, label = "Jmax", mono = true, modifier = Modifier.weight(1f))
                                    EditorTextField(value = awgS1Text, onValueChange = { awgS1Text = it.filter { c -> c.isDigit() } }, label = "S1", mono = true, modifier = Modifier.weight(1f))
                                    EditorTextField(value = awgS2Text, onValueChange = { awgS2Text = it.filter { c -> c.isDigit() } }, label = "S2", mono = true, modifier = Modifier.weight(1f))
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    EditorTextField(value = awgH1Text, onValueChange = { awgH1Text = it.filter { c -> c.isDigit() } }, label = "H1", mono = true, modifier = Modifier.weight(1f))
                                    EditorTextField(value = awgH2Text, onValueChange = { awgH2Text = it.filter { c -> c.isDigit() } }, label = "H2", mono = true, modifier = Modifier.weight(1f))
                                    EditorTextField(value = awgH3Text, onValueChange = { awgH3Text = it.filter { c -> c.isDigit() } }, label = "H3", mono = true, modifier = Modifier.weight(1f))
                                    EditorTextField(value = awgH4Text, onValueChange = { awgH4Text = it.filter { c -> c.isDigit() } }, label = "H4", mono = true, modifier = Modifier.weight(1f))
                                }
                            }
                        }

                        // ---------- DNS TUNNELS SPECIFIC ----------
                        if (isDnsTunnel) {
                            EditorSectionCard(title = tr("تنظیمات تانل DNS (WhiteDNS • StormDNS • MasterDNS • VayDNS • SlipNet)", "DNS Tunnel Parameters"), accent = p.emerald) {
                                EditorTextField(value = host, onValueChange = { host = it }, label = tr("Resolverها (مثلاً 8.8.8.8:53,1.1.1.1:53 یا آدرس DoH)", "DNS Resolvers (comma-separated)"), mono = true)
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    EditorTextField(value = encryption, onValueChange = { encryption = it }, label = tr("سطح رمزنگاری (0..5)", "Encryption Method (0..5)"), mono = true, modifier = Modifier.weight(1f))
                                    EditorTextField(value = serviceName, onValueChange = { serviceName = it }, label = "Record Type (ns / txt / cname)", mono = true, modifier = Modifier.weight(1f))
                                    EditorTextField(value = mode, onValueChange = { mode = it }, label = "Transport (udp / doh / dot)", mono = true, modifier = Modifier.weight(1f))
                                }
                                EditorPresetRow(label = "Mode:", options = listOf("udp", "doh", "dot"), selected = mode.ifBlank { "udp" }, onSelect = { mode = it })
                                EditorPresetRow(label = "Query Type:", options = listOf("ns", "txt", "cname", "a"), selected = serviceName.ifBlank { "ns" }, onSelect = { serviceName = it })
                            }
                        }

                        // ---------- AETHER / WARP / MASQUE SPECIFIC ----------
                        if (isAether) {
                            EditorSectionCard(title = tr("تنظیمات Aether / MASQUE / WARP", "Aether / MASQUE / WARP Parameters"), accent = p.accentCyan) {
                                EditorPresetRow(label = "Mode:", options = listOf("masque", "masque-h2", "wg", "wiw", "mim", "gool", "psiphon", "tor"), selected = mode.ifBlank { "masque" }, onSelect = { mode = it })
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    EditorTextField(value = uuid, onValueChange = { uuid = it }, label = "License / Private Key", mono = true, modifier = Modifier.weight(1f))
                                    EditorTextField(value = spiderX, onValueChange = { spiderX = it }, label = "Country Code (e.g. DE, US)", mono = true, modifier = Modifier.weight(0.5f))
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    EditorTextField(value = sni, onValueChange = { sni = it }, label = "SNI", mono = true, modifier = Modifier.weight(1f))
                                    EditorTextField(value = fingerPrint, onValueChange = { fingerPrint = it }, label = "Fingerprint", mono = true, modifier = Modifier.weight(1f))
                                    EditorTextField(value = alpn, onValueChange = { alpn = it }, label = "ALPN", mono = true, modifier = Modifier.weight(0.7f))
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    EditorTextField(value = aetherScanMode, onValueChange = { aetherScanMode = it }, label = "Scan Mode (Fast / Normal / Deep)", mono = true, modifier = Modifier.weight(1f))
                                    EditorTextField(value = aetherIpVersion, onValueChange = { aetherIpVersion = it }, label = "IP Version (IPv4 / IPv6)", mono = true, modifier = Modifier.weight(1f))
                                }
                                EditorSwitchRow(title = "TLS Fragment", checked = aetherFragment, onCheckedChange = { aetherFragment = it })
                                if (aetherFragment) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                        EditorTextField(value = aetherFragSize, onValueChange = { aetherFragSize = it }, label = "Fragment Size (e.g. 10-20)", mono = true, modifier = Modifier.weight(1f))
                                        EditorTextField(value = aetherFragDelay, onValueChange = { aetherFragDelay = it }, label = "Fragment Delay (e.g. 10-20)", mono = true, modifier = Modifier.weight(1f))
                                    }
                                }
                                EditorSwitchRow(title = "ECH (Encrypted Client Hello)", checked = aetherEch, onCheckedChange = { aetherEch = it })
                                if (aetherEch) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                        EditorTextField(value = aetherEchDns, onValueChange = { aetherEchDns = it }, label = "ECH DNS", mono = true, modifier = Modifier.weight(1f))
                                        EditorTextField(value = aetherEchDomain, onValueChange = { aetherEchDomain = it }, label = "ECH Domain", mono = true, modifier = Modifier.weight(1f))
                                    }
                                }
                                EditorTextField(value = finalMaskJson, onValueChange = { finalMaskJson = it }, label = "FinalMask JSON (Optional)", mono = true)
                            }
                        }

                        // ---------- OPENVPN SPECIFIC ----------
                        if (isOpenVpn) {
                            EditorSectionCard(title = tr("پروفایل OpenVPN (.ovpn)", "OpenVPN Profile (.ovpn)"), accent = Color(0xFFEA580C)) {
                                OutlinedTextField(
                                    value = ovpnRaw.ifBlank { server.rawConfig },
                                    onValueChange = { ovpnRaw = it },
                                    label = { Text(".ovpn Profile Text", fontSize = 11.sp) },
                                    minLines = 10,
                                    maxLines = 18,
                                    textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.5.sp, color = p.textPrimary),
                                    shape = RoundedCornerShape(10.dp),
                                    colors = editorFieldColors(),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
                VerticalScrollbar(
                    adapter = rememberScrollbarAdapter(scrollState),
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                )
            }

            // ==================== FOOTER ACTIONS ====================
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SculptedButton(
                    text = tr("انصراف", "Cancel"),
                    icon = Icons.Rounded.Close,
                    height = 36.dp,
                    colorStart = Color(0xFF475569),
                    colorEnd = Color(0xFF334155),
                    onClick = onDismiss
                )
                Spacer(Modifier.width(10.dp))
                SculptedButton(
                    text = tr("ذخیره تغییرات کانفیگ", "Save Config Changes"),
                    icon = Icons.Rounded.Save,
                    height = 36.dp,
                    colorStart = p.emerald,
                    colorEnd = p.accentCyan,
                    onClick = {
                        if (rawTab) {
                            val parsed = ConfigParser.parse(rawText.trim())
                            if (parsed != null) {
                                onSave(
                                    server.copy(
                                        name = name.trim().ifBlank { parsed.name.ifBlank { server.name } },
                                        address = parsed.server,
                                        port = parsed.port,
                                        protocol = parsed.protocol.uppercase(),
                                        groupName = groupName.trim().ifBlank { server.groupName },
                                        rawConfig = rawText.trim()
                                    )
                                )
                            } else {
                                DesktopToastManager.show("Invalid raw config syntax", error = true)
                            }
                        } else {
                            if (address.isBlank() && !isOpenVpn && !isAether) {
                                DesktopToastManager.show("Server address cannot be empty", error = true)
                                return@SculptedButton
                            }
                            val updatedParsed = buildUpdatedParsed()
                            val rebuiltRaw = updatedParsed.toUriString()
                            onSave(
                                server.copy(
                                    name = name.trim().ifBlank { updatedParsed.name.ifBlank { server.name } },
                                    address = updatedParsed.server.ifBlank { server.address },
                                    port = updatedParsed.port,
                                    protocol = updatedParsed.protocol.uppercase(),
                                    groupName = groupName.trim().ifBlank { "Default" },
                                    rawConfig = rebuiltRaw
                                )
                            )
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun EditorSectionCard(
    title: String,
    accent: Color,
    content: @Composable () -> Unit
) {
    val p = LocalKeepPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .background(p.wellBg)
            .border(0.9.dp, accent.copy(alpha = 0.42f), RoundedCornerShape(13.dp))
            .padding(13.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Text(
            text = title,
            color = accent,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.ExtraBold
        )
        content()
    }
}

@Composable
private fun EditorTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    mono: Boolean = false,
    modifier: Modifier = Modifier.fillMaxWidth()
) {
    val p = LocalKeepPalette.current
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, fontSize = 11.sp) },
        singleLine = true,
        textStyle = androidx.compose.ui.text.TextStyle(
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
            fontSize = 12.sp,
            color = p.textPrimary
        ),
        shape = RoundedCornerShape(10.dp),
        colors = editorFieldColors(),
        modifier = modifier
    )
}

@Composable
private fun EditorPresetRow(
    label: String,
    options: List<String>,
    selected: String,
    displayOf: (String) -> String = { it },
    onSelect: (String) -> Unit
) {
    val p = LocalKeepPalette.current
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(label, color = p.textMuted, fontSize = 10.8.sp, fontWeight = FontWeight.SemiBold)
        options.forEach { opt ->
            SculptedChip(
                label = displayOf(opt),
                selected = selected.equals(opt, ignoreCase = true),
                accent = p.accentCyan,
                onClick = { onSelect(opt) }
            )
        }
    }
}

@Composable
private fun EditorSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val p = LocalKeepPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(p.cardBottom.copy(alpha = 0.55f))
            .border(0.75.dp, p.cardBorder.copy(alpha = 0.45f), RoundedCornerShape(9.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = p.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = p.emerald, checkedTrackColor = p.emerald.copy(alpha = 0.35f))
        )
    }
}

@Composable
private fun editorFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = LocalKeepPalette.current.accentCyan,
    unfocusedBorderColor = LocalKeepPalette.current.cardBorder.copy(alpha = 0.65f),
    focusedTextColor = LocalKeepPalette.current.textPrimary,
    unfocusedTextColor = LocalKeepPalette.current.textPrimary
)
