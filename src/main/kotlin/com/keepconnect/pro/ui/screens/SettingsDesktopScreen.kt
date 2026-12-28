package com.keepconnect.pro.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.AltRoute
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.keepconnect.pro.engine.LanShareProxyServer
import com.keepconnect.pro.engine.TunnelOrchestrator
import com.keepconnect.pro.model.AppLanguage
import com.keepconnect.pro.model.ConnectionMode
import com.keepconnect.pro.model.CoreEngineChoice
import com.keepconnect.pro.model.ThemeMode
import com.keepconnect.pro.platform.AppPaths
import com.keepconnect.pro.platform.WindowsSystemIntegration
import com.keepconnect.pro.storage.AppRepository
import com.keepconnect.pro.ui.components.DesktopToastManager
import com.keepconnect.pro.ui.components.QrCodePreviewBox
import com.keepconnect.pro.ui.components.Sculpted3DCard
import com.keepconnect.pro.ui.components.SculptedButton
import com.keepconnect.pro.ui.components.SculptedChip
import com.keepconnect.pro.ui.components.SculptedSettingRow
import com.keepconnect.pro.ui.components.SectionHeaderRow
import com.keepconnect.pro.ui.theme.LocalKeepPalette
import com.keepconnect.pro.ui.theme.tr
import java.awt.Desktop

@Composable
fun SettingsDesktopScreen() {
    val p = LocalKeepPalette.current
    val clipboard = LocalClipboardManager.current
    val s by AppRepository.settings.collectAsState()

    var mtuText by remember(s.mtuSize) { mutableStateOf(s.mtuSize.toString()) }
    var socksPortText by remember(s.localSocksPort) { mutableStateOf(s.localSocksPort.toString()) }
    var httpPortText by remember(s.localHttpPort) { mutableStateOf(s.localHttpPort.toString()) }
    var lanPortText by remember(s.lanSharePort) { mutableStateOf(s.lanSharePort.toString()) }
    var muxConcText by remember(s.muxConcurrency) { mutableStateOf(s.muxConcurrency.toString()) }
    var remoteDnsText by remember(s.remoteDns) { mutableStateOf(s.remoteDns) }
    var domesticDnsText by remember(s.domesticDns) { mutableStateOf(s.domesticDns) }
    var fragLenText by remember(s.fragmentLength) { mutableStateOf(s.fragmentLength) }
    var fragIntText by remember(s.fragmentInterval) { mutableStateOf(s.fragmentInterval) }
    var customDirectText by remember(s.customDirectRules) { mutableStateOf(s.customDirectRules) }
    var customProxyText by remember(s.customProxyRules) { mutableStateOf(s.customProxyRules) }
    var customBlockText by remember(s.customBlockRules) { mutableStateOf(s.customBlockRules) }
    var customSubUaText by remember(s.customSubscriptionUserAgent) { mutableStateOf(s.customSubscriptionUserAgent) }
    var showCustomRules by remember { mutableStateOf(false) }

    var lanRunning by remember { mutableStateOf(LanShareProxyServer.isRunning) }
    var ksActive by remember { mutableStateOf(WindowsSystemIntegration.isKillSwitchActive) }
    val isAdmin = remember { WindowsSystemIntegration.isRunningAsAdmin() }
    val lanIps = remember { WindowsSystemIntegration.detectLanIpv4Addresses() }
    val primaryLanIp = lanIps.firstOrNull() ?: "192.168.1.x"

    Row(
        modifier = Modifier.fillMaxSize().padding(18.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // ==================== LEFT COLUMN: 1) VPN SETTINGS  +  2) ROUTING & NETWORK ====================
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. VPN SETTINGS
            Sculpted3DCard(accent = p.accentCyan) {
                SectionHeaderRow(
                    title = tr("تنظیمات VPN (VPN Settings)", "VPN Settings"),
                    subtitle = tr("تنظیمات IPv6، DNS محلی، Fake DNS و MTU رابط شبکه", "IPv6, Local DNS, Fake DNS & Network Interface MTU"),
                    icon = Icons.Rounded.Hub,
                    accent = p.accentCyan
                )
                Spacer(Modifier.height(10.dp))

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SculptedSettingRow(
                        title = tr("فعال‌سازی IPv6 (Enable IPv6)", "Enable IPv6"),
                        subtitle = tr("پشتیبانی از ترافیک دوگانه IPv4 و IPv6 داخل تونل VPN", "Allow IPv6 traffic through capable VPN outbounds & TUN"),
                        checked = s.enableIpv6,
                        onCheckedChange = { v ->
                            AppRepository.updateSettings {
                                it.copy(enableIpv6 = v, preferIpv6 = if (!v) false else it.preferIpv6)
                            }
                        }
                    )
                    SculptedSettingRow(
                        title = tr("اولویت با IPv6 (Prefer IPv6)", "Prefer IPv6"),
                        subtitle = tr("اولویت‌دهی به رزولوشن و مسیرهای IPv6 هنگام فعال بودن IPv6", "Prioritize IPv6 DNS resolution & routing when IPv6 is enabled"),
                        checked = s.preferIpv6,
                        onCheckedChange = { v ->
                            AppRepository.updateSettings {
                                it.copy(enableIpv6 = if (v) true else it.enableIpv6, preferIpv6 = v)
                            }
                        }
                    )
                    SculptedSettingRow(
                        title = tr("DNS محلی هسته (Local DNS)", "Local DNS"),
                        subtitle = tr("مدیریت و رهگیری درخواست‌های DNS از طریق موتور داخلی هسته", "Route and hijack DNS queries cleanly inside the local core engine"),
                        checked = s.enableLocalDns,
                        onCheckedChange = { v -> AppRepository.updateSettings { it.copy(enableLocalDns = v) } }
                    )
                    SculptedSettingRow(
                        title = tr("Fake DNS (پاسخ فوق‌سریع بدون نشت DNS)", "Fake DNS"),
                        subtitle = tr("تخصیص رنج مجازی 198.18.0.0/15 برای حذف کامل تأخیر و نشت DNS", "Assigns virtual 198.18.0.0/15 IPs for instant zero-leak DNS resolution"),
                        checked = s.enableFakeDns,
                        onCheckedChange = { v -> AppRepository.updateSettings { it.copy(enableFakeDns = v) } }
                    )
                }

                Spacer(Modifier.height(12.dp))

                // Manual Network Interface MTU + Presets
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(p.wellBg)
                        .border(0.9.dp, p.cardBorder.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = tr("تنظیم دستی MTU رابط شبکه (Network Interface MTU):", "Network Interface MTU (Manual 1280–1500):"),
                            color = p.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = mtuText,
                                onValueChange = { mtuText = it.filter { c -> c.isDigit() }.take(4) },
                                label = { Text("MTU (1280–1500)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            SculptedButton(
                                text = tr("ذخیره MTU", "Save MTU"),
                                icon = Icons.Rounded.Save,
                                height = 42.dp,
                                colorStart = p.accentCyan,
                                colorEnd = Color(0xFF0284C7),
                                onClick = {
                                    val v = mtuText.toIntOrNull()?.coerceIn(1280, 1500) ?: 1420
                                    mtuText = v.toString()
                                    AppRepository.updateSettings { it.copy(mtuSize = v) }
                                    DesktopToastManager.show("Network Interface MTU set to $v")
                                }
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(1280, 1360, 1420, 1500).forEach { m ->
                                SculptedChip(
                                    label = "MTU $m",
                                    selected = s.mtuSize == m,
                                    accent = p.accentCyan,
                                    onClick = {
                                        mtuText = m.toString()
                                        AppRepository.updateSettings { it.copy(mtuSize = m) }
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // 2. ROUTING & NETWORK (with Real Zero-Leak Kill Switch + LAN / Wi-Fi Share)
            Sculpted3DCard(accent = p.emerald) {
                SectionHeaderRow(
                    title = tr("مسیریابی و شبکه (Routing & Network)", "Routing & Network"),
                    subtitle = tr("مسیریابی هوشمند، Kill Switch ضدنشت، DoH Shield و اشتراک شبکه", "Sniffing, Domestic/LAN Bypass, DoH Shield, Kill Switch & Wi-Fi Share"),
                    icon = Icons.AutoMirrored.Rounded.AltRoute,
                    accent = p.emerald
                )
                Spacer(Modifier.height(10.dp))

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SculptedSettingRow(
                        title = tr("تشخیص هوشمند دامنه (Domain Sniffing)", "Domain Sniffing"),
                        subtitle = tr("خواندن SNI/Host از ترافیک HTTP/TLS برای اعمال دقیق قوانین مسیریابی", "Detects HTTP/TLS SNI domains for accurate routing & bypass rules"),
                        checked = s.enableSniffing,
                        onCheckedChange = { v -> AppRepository.updateSettings { it.copy(enableSniffing = v) } }
                    )
                    SculptedSettingRow(
                        title = tr("عبور مستقیم سایت‌های داخلی و LAN (Bypass Domestic & LAN)", "Bypass Domestic & LAN"),
                        subtitle = tr("باز شدن مستقیم سایت‌های .ir، بانکی و دستگاه‌های شبکه محلی بدون افت سرعت", "Routes domestic (.ir / geoip:ir) & local LAN subnets directly outside VPN"),
                        checked = s.bypassIran,
                        onCheckedChange = { v -> AppRepository.updateSettings { it.copy(bypassIran = v) } }
                    )
                    SculptedSettingRow(
                        title = tr("سپر رمزنگاری DNS (DoH Shield)", "DoH Shield"),
                        subtitle = tr("اجبار DNS-over-HTTPS رمزنگاری‌شده برای جلوگیری از مسموم‌سازی و نشت DNS", "Forces encrypted DNS-over-HTTPS queries to defeat ISP DNS poisoning"),
                        checked = s.enableDohShield,
                        onCheckedChange = { v -> AppRepository.updateSettings { it.copy(enableDohShield = v) } }
                    )

                    // Zero-Leak Kill Switch Framed Box with Live LED Pill
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (s.killSwitchEnabled) p.danger.copy(alpha = 0.08f) else p.wellBg)
                            .border(
                                width = 1.dp,
                                color = if (s.killSwitchEnabled) p.danger.copy(alpha = 0.55f) else p.cardBorder.copy(alpha = 0.55f),
                                shape = RoundedCornerShape(12.dp)
                            )
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SculptedSettingRow(
                            title = tr("Kill Switch ضدنشت واقعی (جلوگیری کامل از لو رفتن IP)", "Kill Switch (Zero-Leak Firewall Protection)"),
                            subtitle = if (isAdmin) {
                                tr("قفل فایروال ویندوز (WFP) هنگام اتصال — در صورت قطعی ناگهانی، هیچ پکتی بیرون نمی‌رود", "WFP Firewall outbound lock while active — blocks all traffic if VPN drops")
                            } else {
                                tr("محافظت سطح پروکسی فعال است (برای قفل فایروال کرنل، برنامه را با Admin اجرا کنید)", "Proxy blackhole guard active (Run as Admin for kernel WFP Firewall lock)")
                            },
                            checked = s.killSwitchEnabled,
                            onCheckedChange = { v ->
                                AppRepository.updateSettings { it.copy(killSwitchEnabled = v) }
                                if (!v) {
                                    WindowsSystemIntegration.disengageKillSwitch()
                                    ksActive = false
                                    DesktopToastManager.show("Kill Switch disabled & firewall restored")
                                } else if (TunnelOrchestrator.isConnected) {
                                    val srvIp = TunnelOrchestrator.liveState.value.activeServer?.address.orEmpty()
                                    val (ok, msg) = WindowsSystemIntegration.engageKillSwitch(
                                        allowedServerIps = listOfNotNull(srvIp.takeIf { it.isNotBlank() }),
                                        allowLan = s.bypassIran || s.lanShareEnabled
                                    )
                                    ksActive = WindowsSystemIntegration.isKillSwitchActive
                                    DesktopToastManager.show(msg, error = !ok)
                                } else {
                                    DesktopToastManager.show("Kill Switch armed — will lock automatically upon VPN connect")
                                }
                            }
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(9.dp))
                                    .background((if (ksActive) p.danger else if (s.killSwitchEnabled) p.accentGold else p.textMuted).copy(alpha = 0.14f))
                                    .border(
                                        0.8.dp,
                                        (if (ksActive) p.danger else if (s.killSwitchEnabled) p.accentGold else p.cardBorder).copy(alpha = 0.55f),
                                        RoundedCornerShape(9.dp)
                                    )
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(if (ksActive) p.danger else if (s.killSwitchEnabled) p.accentGold else p.textMuted)
                                )
                                Text(
                                    text = when {
                                        ksActive -> if (isAdmin) "WFP LOCKED" else "PROXY GUARD"
                                        s.killSwitchEnabled -> "ARMED (ON CONNECT)"
                                        else -> "OFF"
                                    },
                                    color = if (ksActive) p.danger else if (s.killSwitchEnabled) p.accentGold else p.textMuted,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Black,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            SculptedButton(
                                text = tr("ریست اضطراری فایروال", "Reset Kill Switch"),
                                icon = Icons.Rounded.RestartAlt,
                                height = 30.dp,
                                colorStart = Color(0xFF475569),
                                colorEnd = Color(0xFF334155),
                                onClick = {
                                    WindowsSystemIntegration.disengageKillSwitch()
                                    ksActive = false
                                    AppRepository.updateSettings { it.copy(killSwitchEnabled = false) }
                                    DesktopToastManager.show("Kill Switch reset — normal Windows network restored")
                                }
                            )
                        }
                    }

                    SculptedSettingRow(
                        title = tr("جابه‌جایی خودکار سرور هنگام قطعی (Auto-Failover)", "Auto-Failover"),
                        subtitle = tr("در صورت قطع شدن ناگهانی هسته، به‌طور خودکار به سرور سالم بعدی متصل می‌شود", "Automatically switches to the next healthy server if the tunnel drops"),
                        checked = s.autoFailover,
                        onCheckedChange = { v -> AppRepository.updateSettings { it.copy(autoFailover = v) } }
                    )
                    SculptedSettingRow(
                        title = tr("اجازه اشتراک در شبکه محلی (Allow LAN Sharing)", "Allow LAN Sharing"),
                        subtitle = tr("باز کردن پورت پروکسی روی 0.0.0.0 برای اتصال دستگاه‌های شبکه داخلی", "Binds local proxy gateway to 0.0.0.0 for LAN devices"),
                        checked = s.lanShareEnabled,
                        onCheckedChange = { v ->
                            if (!v) {
                                LanShareProxyServer.stop()
                                lanRunning = false
                                AppRepository.updateSettings { it.copy(lanShareEnabled = false) }
                            } else {
                                val lp = lanPortText.toIntOrNull()?.coerceIn(1024, 65535) ?: s.lanSharePort
                                val ok = LanShareProxyServer.start(lp, s.localSocksPort, s.localHttpPort)
                                lanRunning = ok
                                AppRepository.updateSettings { it.copy(lanShareEnabled = ok, lanSharePort = lp) }
                                DesktopToastManager.show(
                                    if (ok) "LAN Sharing active on $primaryLanIp:$lp" else "Could not bind LAN port $lp",
                                    error = !ok
                                )
                            }
                        }
                    )
                }

                Spacer(Modifier.height(10.dp))

                // Share Wi-Fi Boxed Panel
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(13.dp))
                        .background(p.accentGold.copy(alpha = 0.07f))
                        .border(0.95.dp, p.accentGold.copy(alpha = 0.48f), RoundedCornerShape(13.dp))
                        .padding(12.dp)
                ) {
                    val activePort = lanPortText.toIntOrNull()?.coerceIn(1024, 65535) ?: s.lanSharePort
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(if (lanRunning) p.emerald else p.accentGold)
                                )
                                Text(
                                    text = tr("اشتراک وای‌فای (Share Wi-Fi Proxy)", "Share Wi-Fi (HTTP + SOCKS5)"),
                                    color = p.textPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Black
                                )
                            }
                            SculptedButton(
                                text = if (lanRunning) tr("توقف", "Stop") else tr("شروع Share Wi-Fi", "Start Share Wi-Fi"),
                                icon = Icons.Rounded.WifiTethering,
                                colorStart = if (lanRunning) p.danger else p.accentGold,
                                colorEnd = if (lanRunning) Color(0xFFB91C1C) else Color(0xFFD97706),
                                height = 32.dp,
                                onClick = {
                                    if (lanRunning) {
                                        LanShareProxyServer.stop()
                                        lanRunning = false
                                        AppRepository.updateSettings { it.copy(lanShareEnabled = false) }
                                    } else {
                                        val ok = LanShareProxyServer.start(activePort, s.localSocksPort, s.localHttpPort)
                                        lanRunning = ok
                                        AppRepository.updateSettings { it.copy(lanShareEnabled = ok, lanSharePort = activePort) }
                                        DesktopToastManager.show(
                                            if (ok) "Wi-Fi Proxy Share active at $primaryLanIp:$activePort" else "Port bind failed",
                                            error = !ok
                                        )
                                    }
                                }
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            QrCodePreviewBox("http://$primaryLanIp:$activePort", size = 104.dp)
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(
                                    text = "$primaryLanIp:$activePort",
                                    color = p.accentGold,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Black,
                                    fontFamily = FontFamily.Monospace
                                )
                                Text(
                                    text = tr(
                                        "در گوشی، تبلت یا کنسول متصل به همین وای‌فای، پروکسی دستی را روی آدرس بالا بگذارید.",
                                        "Set Manual Wi-Fi Proxy on phones, tablets, or consoles on this Wi-Fi to the address above."
                                    ),
                                    color = p.textMuted,
                                    fontSize = 10.8.sp
                                )
                                SculptedButton(
                                    text = tr("کپی آدرس", "Copy Address"),
                                    icon = Icons.Rounded.ContentCopy,
                                    height = 30.dp,
                                    onClick = {
                                        clipboard.setText(AnnotatedString("$primaryLanIp:$activePort"))
                                        DesktopToastManager.show("Copied $primaryLanIp:$activePort")
                                    }
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SculptedChip(
                        label = if (showCustomRules) tr("بستن قوانین مسیریابی سفارشی", "Hide Custom Routing Rules") else tr("قوانین سفارشی Direct / Proxy / Block", "Custom Direct / Proxy / Block Rules"),
                        selected = showCustomRules,
                        accent = p.emerald,
                        onClick = { showCustomRules = !showCustomRules }
                    )
                }
                if (showCustomRules) {
                    Spacer(Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = customDirectText,
                            onValueChange = { customDirectText = it },
                            label = { Text(tr("مستقیم (Direct) — مثلاً digikala.com, 192.168.0.0/16", "Direct Domains / IPs")) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = customProxyText,
                            onValueChange = { customProxyText = it },
                            label = { Text(tr("پروکسی اجباری (Proxy) — مثلاً chatgpt.com", "Force Proxy Domains / IPs")) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = customBlockText,
                            onValueChange = { customBlockText = it },
                            label = { Text(tr("مسدود (Block) — مثلاً ads.example.com", "Blocked Domains / IPs")) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        SculptedButton(
                            text = tr("ذخیره قوانین سفارشی", "Save Custom Rules"),
                            icon = Icons.Rounded.Save,
                            height = 34.dp,
                            colorStart = p.emerald,
                            colorEnd = p.accentCyan,
                            onClick = {
                                AppRepository.updateSettings {
                                    it.copy(
                                        customDirectRules = customDirectText.trim(),
                                        customProxyRules = customProxyText.trim(),
                                        customBlockRules = customBlockText.trim()
                                    )
                                }
                                DesktopToastManager.show("Custom routing rules saved")
                            }
                        )
                    }
                }
            }
        }

        // ==================== RIGHT COLUMN: 3) CORE SETTINGS  +  4) UI SETTINGS ====================
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 3. CORE SETTINGS (Local Proxy, Multiplexing/Mux, QUIC/Mux Handling, Remote & Domestic DNS, Fragment)
            Sculpted3DCard(accent = p.accentAmethyst) {
                SectionHeaderRow(
                    title = tr("تنظیمات هسته (Core Settings)", "Core Settings"),
                    subtitle = tr("پروکسی محلی، Mux، مدیریت QUIC، DNS و Fragment ضد فیلتر (DPI)", "Local Proxy, Multiplexing, QUIC Handling, Remote/Domestic DNS & Fragment"),
                    icon = Icons.Rounded.Memory,
                    accent = p.accentAmethyst
                )
                Spacer(Modifier.height(10.dp))

                // 3a. Local Proxy & Engine
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(p.wellBg)
                        .border(0.9.dp, p.cardBorder.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                        .padding(11.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(tr("پروکسی محلی و حالت اتصال (Local Proxy):", "Local Proxy & Connection Mode:"), color = p.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SculptedChip(tr("پروکسی سیستم", "System Proxy"), s.connectionMode == ConnectionMode.SYSTEM_PROXY, {
                                AppRepository.updateSettings { it.copy(connectionMode = ConnectionMode.SYSTEM_PROXY) }
                            }, accent = p.accentCyan)
                            SculptedChip(tr("VPN سراسری (TUN)", "Full TUN VPN"), s.connectionMode == ConnectionMode.TUN_VPN, {
                                AppRepository.updateSettings { it.copy(connectionMode = ConnectionMode.TUN_VPN) }
                            }, accent = p.accentGold)
                            SculptedChip(tr("فقط پورت محلی", "Proxy Only"), s.connectionMode == ConnectionMode.PROXY_ONLY, {
                                AppRepository.updateSettings { it.copy(connectionMode = ConnectionMode.PROXY_ONLY) }
                            }, accent = p.accentAmethyst)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CoreEngineChoice.entries.forEach { choice ->
                                SculptedChip(choice.key, s.coreEngineChoice == choice, {
                                    AppRepository.updateSettings { it.copy(coreEngineChoice = choice) }
                                }, accent = p.accentAmethyst)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = socksPortText,
                                onValueChange = { socksPortText = it.filter { c -> c.isDigit() }.take(5) },
                                label = { Text("SOCKS5 Port") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = httpPortText,
                                onValueChange = { httpPortText = it.filter { c -> c.isDigit() }.take(5) },
                                label = { Text("HTTP Port") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = lanPortText,
                                onValueChange = { lanPortText = it.filter { c -> c.isDigit() }.take(5) },
                                label = { Text("LAN Port") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // 3b. Multiplexing (Mux) & Handling of QUIC / Mux Tunnel
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SculptedSettingRow(
                        title = tr("مالتی‌پلکسینگ اتصال — Multiplexing (Mux)", "Multiplexing (Mux)"),
                        subtitle = tr("تجمیع چندین اتصال TCP روی یک تونل پایدار برای کاهش تأخیر باز شدن صفحات", "Multiplexes concurrent TCP streams over a single tunnel to lower latency"),
                        checked = s.enableMux,
                        onCheckedChange = { v -> AppRepository.updateSettings { it.copy(enableMux = v) } }
                    )
                    if (s.enableMux) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = muxConcText,
                                onValueChange = { muxConcText = it.filter { c -> c.isDigit() }.take(2) },
                                label = { Text("Mux Concurrency (1–64)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            listOf(4, 8, 16, 32).forEach { c ->
                                SculptedChip(
                                    label = "x$c",
                                    selected = s.muxConcurrency == c,
                                    accent = p.accentAmethyst,
                                    onClick = {
                                        muxConcText = c.toString()
                                        AppRepository.updateSettings { it.copy(muxConcurrency = c) }
                                    }
                                )
                            }
                        }
                    }

                    // Handling of QUIC / Mux Tunnel
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(p.wellBg)
                            .border(0.9.dp, p.cardBorder.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                            .padding(11.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SculptedSettingRow(
                                title = tr("مدیریت تونل QUIC / UDP 443 (Handling of QUIC)", "Handling of QUIC / Mux Tunnel (Block UDP 443)"),
                                subtitle = tr("مسدودسازی QUIC برای افزایش پایداری یوتیوب، کروم و جلوگیری از افت سرعت روی Mux", "Handles QUIC (UDP 443) for stable Chrome/YouTube & clean Mux tunneling"),
                                checked = s.blockQuicUdp443,
                                onCheckedChange = { v -> AppRepository.updateSettings { it.copy(blockQuicUdp443 = v) } }
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(tr("سیاست QUIC در Mux:", "Mux QUIC Policy:"), color = p.textMuted, fontSize = 11.5.sp)
                                listOf(
                                    "reject" to tr("مسدود (Reject)", "Reject"),
                                    "skip" to tr("عبور بدون Mux (Skip)", "Skip"),
                                    "allow" to tr("مجاز (Allow)", "Allow")
                                ).forEach { (key, label) ->
                                    SculptedChip(
                                        label = label,
                                        selected = s.muxQuicPolicy.equals(key, true),
                                        accent = p.accentCyan,
                                        onClick = { AppRepository.updateSettings { it.copy(muxQuicPolicy = key) } }
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // 3c. Remote DNS & Domestic DNS
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(p.wellBg)
                        .border(0.9.dp, p.cardBorder.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                        .padding(11.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(tr("تنظیمات Remote DNS و Domestic DNS:", "Remote DNS & Domestic DNS:"), color = p.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = remoteDnsText,
                                onValueChange = { remoteDnsText = it },
                                label = { Text("Remote DNS / DoH") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = domesticDnsText,
                                onValueChange = { domesticDnsText = it },
                                label = { Text("Domestic DNS") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // 3d. Fragment Settings (Split TLS / TCP packets to bypass DPI)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(p.accentGold.copy(alpha = 0.06f))
                        .border(0.95.dp, p.accentGold.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .padding(11.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SculptedSettingRow(
                            title = tr("تنظیمات Fragment (تکه‌تکه کردن بسته‌های TLS/TCP ضد فیلتر DPI)", "Fragment Settings (Split TLS / TCP packets to bypass DPI)"),
                            subtitle = tr("تقسیم بسته TLS ClientHello / TCP برای دور زدن سیستم بازرسی عمیق بسته (Deep Packet Inspection)", "Splits TLS/TCP handshake packets to evade ISP Deep Packet Inspection (DPI)"),
                            checked = s.enableFragment,
                            onCheckedChange = { v -> AppRepository.updateSettings { it.copy(enableFragment = v) } }
                        )
                        if (s.enableFragment) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(tr("بسته‌ها:", "Packets:"), color = p.textMuted, fontSize = 11.5.sp)
                                listOf("tlshello", "1-3", "1-5").forEach { pkt ->
                                    SculptedChip(
                                        label = pkt,
                                        selected = s.fragmentPackets.equals(pkt, true),
                                        accent = p.accentGold,
                                        onClick = { AppRepository.updateSettings { it.copy(fragmentPackets = pkt) } }
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = fragLenText,
                                    onValueChange = { fragLenText = it },
                                    label = { Text("Length (e.g. 10-20)") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = fragIntText,
                                    onValueChange = { fragIntText = it },
                                    label = { Text("Interval ms (e.g. 10-20)") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                SculptedButton(
                    text = tr("ذخیره کامل تنظیمات هسته (Core Settings)", "Save All Core Settings"),
                    icon = Icons.Rounded.Save,
                    colorStart = p.accentAmethyst,
                    colorEnd = p.accentCyan,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val sp = socksPortText.toIntOrNull()?.coerceIn(1024, 65535) ?: 10808
                        val hp = httpPortText.toIntOrNull()?.coerceIn(1024, 65535) ?: 10809
                        val lp = lanPortText.toIntOrNull()?.coerceIn(1024, 65535) ?: 10890
                        val mc = muxConcText.toIntOrNull()?.coerceIn(1, 64) ?: 8
                        AppRepository.updateSettings {
                            it.copy(
                                localSocksPort = sp,
                                localHttpPort = hp,
                                lanSharePort = lp,
                                muxConcurrency = mc,
                                remoteDns = remoteDnsText.trim().ifBlank { "https://1.1.1.1/dns-query" },
                                domesticDns = domesticDnsText.trim().ifBlank { "178.22.122.100" },
                                fragmentLength = fragLenText.trim().ifBlank { "10-20" },
                                fragmentInterval = fragIntText.trim().ifBlank { "10-20" }
                            )
                        }
                        DesktopToastManager.show("All Core Settings saved")
                    }
                )
            }

            // 4. UI SETTINGS (Theme, Language & Desktop Integration)
            Sculpted3DCard(accent = p.accentGold) {
                SectionHeaderRow(
                    title = tr("تنظیمات رابط کاربری (UI Settings)", "UI Settings"),
                    subtitle = tr("تم گرافیکی پنجره، زبان برنامه و رفتار دسکتاپ ویندوز", "App Theme, Language & Windows Desktop Behavior"),
                    icon = Icons.Rounded.Palette,
                    accent = p.accentGold
                )
                Spacer(Modifier.height(10.dp))

                Text(tr("تم ظاهری برنامه و نوار عنوان ویندوز:", "Theme Palette & Windows Titlebar:"), color = p.textMuted, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SculptedChip("Aurora 3D", s.themeMode == ThemeMode.AURORA_3D, {
                        AppRepository.updateSettings { it.copy(themeMode = ThemeMode.AURORA_3D) }
                    }, accent = p.accentAmethyst)
                    SculptedChip("Midnight Dark", s.themeMode == ThemeMode.DARK, {
                        AppRepository.updateSettings { it.copy(themeMode = ThemeMode.DARK) }
                    }, accent = p.accentCyan)
                    SculptedChip("Clean Light", s.themeMode == ThemeMode.LIGHT, {
                        AppRepository.updateSettings { it.copy(themeMode = ThemeMode.LIGHT) }
                    }, accent = p.accentGold)
                }

                Spacer(Modifier.height(10.dp))
                Text(tr("زبان رابط کاربری (Language):", "Interface Language:"), color = p.textMuted, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SculptedChip("پارسی (RTL)", s.language == AppLanguage.FA, {
                        AppRepository.updateSettings { it.copy(language = AppLanguage.FA) }
                    })
                    SculptedChip("English (LTR)", s.language == AppLanguage.EN, {
                        AppRepository.updateSettings { it.copy(language = AppLanguage.EN) }
                    })
                }

                Spacer(Modifier.height(10.dp))
                var closeSkip by remember { mutableStateOf(com.keepconnect.pro.platform.DesktopPrefs.getBoolean("close_confirm_skip", false)) }
                var closeAction by remember { mutableStateOf(com.keepconnect.pro.platform.DesktopPrefs.getString("close_default_action", "TRAY")) }
                Text(tr("رفتار دکمه بستن پنجره (×):", "Window Close (×) Behavior:"), color = p.textMuted, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SculptedChip(
                        label = tr("همیشه بپرس", "Ask Every Time"),
                        selected = !closeSkip,
                        accent = p.accentGold,
                        onClick = {
                            closeSkip = false
                            com.keepconnect.pro.platform.DesktopPrefs.putBoolean("close_confirm_skip", false)
                        }
                    )
                    SculptedChip(
                        label = tr("انتقال به Tray", "Minimize to Tray"),
                        selected = closeSkip && closeAction.equals("TRAY", true),
                        accent = p.accentCyan,
                        onClick = {
                            closeSkip = true
                            closeAction = "TRAY"
                            com.keepconnect.pro.platform.DesktopPrefs.putBoolean("close_confirm_skip", true)
                            com.keepconnect.pro.platform.DesktopPrefs.putString("close_default_action", "TRAY")
                        }
                    )
                    SculptedChip(
                        label = tr("خروج کامل", "Exit & Disconnect"),
                        selected = closeSkip && closeAction.equals("EXIT", true),
                        accent = p.danger,
                        onClick = {
                            closeSkip = true
                            closeAction = "EXIT"
                            com.keepconnect.pro.platform.DesktopPrefs.putBoolean("close_confirm_skip", true)
                            com.keepconnect.pro.platform.DesktopPrefs.putString("close_default_action", "EXIT")
                        }
                    )
                }

                Spacer(Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SculptedSettingRow(
                        title = tr("انتقال به System Tray هنگام بستن پنجره", "Minimize to Windows System Tray on Close"),
                        subtitle = tr("برنامه کنار ساعت ویندوز با مصرف صفر GPU فعال می‌ماند", "Keeps VPN running silently in taskbar tray with 0% GPU redraws"),
                        checked = s.minimizeToTray,
                        onCheckedChange = { v -> AppRepository.updateSettings { it.copy(minimizeToTray = v) } }
                    )
                    SculptedSettingRow(
                        title = tr("اجرای خودکار با شروع ویندوز", "Launch on Windows Startup"),
                        subtitle = tr("ثبت تمیز در استارتاپ کاربر ویندوز", "Registers clean HKCU Windows Startup entry"),
                        checked = s.startWithWindows,
                        onCheckedChange = { v ->
                            val ok = WindowsSystemIntegration.setLaunchAtStartup(v)
                            AppRepository.updateSettings { it.copy(startWithWindows = ok && v) }
                            DesktopToastManager.show(if (ok) "Startup preference saved" else "Could not update startup key", error = !ok)
                        }
                    )
                    SculptedSettingRow(
                        title = tr("پاکسازی کش DNS ویندوز هنگام قطع اتصال", "Flush Windows DNS Cache on Disconnect"),
                        subtitle = tr("اجرای خودکار ipconfig /flushdns پس از قطع VPN", "Prevents stale DNS entries after disconnecting"),
                        checked = s.flushDnsOnDisconnect,
                        onCheckedChange = { v -> AppRepository.updateSettings { it.copy(flushDnsOnDisconnect = v) } }
                    )
                    SculptedSettingRow(
                        title = tr("آپدیت خودکار اشتراک‌ها هنگام اجرا", "Auto-Update Subscriptions on Startup"),
                        subtitle = tr("به‌روزرسانی خودکار سابسکریپشن‌ها پس از باز شدن برنامه", "Automatically refreshes enabled subscriptions on launch"),
                        checked = s.autoUpdateSubsOnStart,
                        onCheckedChange = { v -> AppRepository.updateSettings { it.copy(autoUpdateSubsOnStart = v) } }
                    )
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = customSubUaText,
                        onValueChange = { customSubUaText = it },
                        label = { Text(tr("User-Agent سفارشی اشتراک (مثلاً KeepConnectPro/1.1.4)", "Custom Subscription User-Agent")) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    SculptedButton(
                        text = tr("ذخیره UA", "Save UA"),
                        icon = Icons.Rounded.Save,
                        height = 42.dp,
                        onClick = {
                            AppRepository.updateSettings { it.copy(customSubscriptionUserAgent = customSubUaText.trim().ifBlank { "KeepConnectPro/1.1.4" }) }
                            DesktopToastManager.show("Subscription User-Agent saved")
                        }
                    )
                }

                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SculptedButton(
                        text = tr("پاکسازی کش DNS الان", "Flush DNS Now"),
                        icon = Icons.Rounded.CleaningServices,
                        height = 34.dp,
                        onClick = {
                            WindowsSystemIntegration.flushWindowsDnsCache()
                            DesktopToastManager.show("Windows DNS cache flushed")
                        }
                    )
                    SculptedButton(
                        text = tr("پوشه داده‌های برنامه", "Open Data Folder"),
                        icon = Icons.Rounded.FolderOpen,
                        height = 34.dp,
                        colorStart = p.accentGold,
                        colorEnd = Color(0xFFD97706),
                        onClick = { runCatching { Desktop.getDesktop().open(AppPaths.appDataDir) } }
                    )
                }
            }
        }
    }
}
