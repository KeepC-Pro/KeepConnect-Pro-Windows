package com.keepconnect.pro.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.keepconnect.pro.engine.AppUpdaterManager
import com.keepconnect.pro.platform.AppPaths
import com.keepconnect.pro.platform.WindowsSystemIntegration
import com.keepconnect.pro.ui.components.DesktopToastManager
import com.keepconnect.pro.ui.components.Sculpted3DCard
import com.keepconnect.pro.ui.components.SculptedButton
import com.keepconnect.pro.ui.components.SectionHeaderRow
import com.keepconnect.pro.ui.theme.LocalKeepPalette
import com.keepconnect.pro.ui.theme.tr
import java.awt.Desktop
import java.net.URI
import javax.imageio.ImageIO

@Composable
fun AboutScreen() {
    val p = LocalKeepPalette.current
    val scrollState = rememberScrollState()
    val isAdmin = remember { WindowsSystemIntegration.isRunningAsAdmin() }
    val lanIp = remember { WindowsSystemIntegration.detectLanIpv4Addresses().firstOrNull() ?: "127.0.0.1" }
    val osName = remember { "${System.getProperty("os.name")} (${System.getProperty("os.arch")})" }
    val jvmInfo = remember { "JVM ${System.getProperty("java.version")} • Compose Desktop + Skiko" }

    val logoPainter = remember {
        runCatching {
            val stream = object {}.javaClass.getResourceAsStream("/app_icon.png")
            if (stream != null) BitmapPainter(ImageIO.read(stream).toComposeImageBitmap()) else null
        }.getOrNull()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // ==================== HERO BRAND CARD ====================
            Sculpted3DCard(accent = p.accentCyan, padding = PaddingValues(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(88.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(Brush.radialGradient(listOf(p.accentCyan.copy(0.24f), p.cardBottom)))
                            .border(1.3.dp, p.accentCyan.copy(0.55f), RoundedCornerShape(22.dp))
                            .padding(4.dp)
                    ) {
                        if (logoPainter != null) {
                            Image(
                                painter = logoPainter,
                                contentDescription = "KeepConnect Pro Logo",
                                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp))
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "KeepConnect Pro",
                                color = p.textPrimary,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Black
                            )
                            AboutStatusPill(
                                label = "${AppUpdaterManager.APP_VERSION_NAME} • Build ${AppUpdaterManager.APP_VERSION_CODE}",
                                color = p.emerald
                            )
                            AboutStatusPill(
                                label = "Windows x64",
                                color = p.accentCyan
                            )
                        }
                        Text(
                            text = tr(
                                "مجموعه پیشرفته و چند‌هسته‌ای VPN، ضد فیلتر DPI، تانل DNS، کاهش پینگ گیمینگ و ابزارهای تشخیص شبکه برای ویندوز",
                                "Multi-Core Anti-Censorship VPN, DPI Bypass, DNS Tunneling, Gaming Ping Booster & Network Suite for Windows"
                            ),
                            color = p.textMuted,
                            fontSize = 12.5.sp
                        )
                        Spacer(Modifier.height(2.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SculptedButton(
                                text = "GitHub",
                                icon = Icons.Rounded.OpenInBrowser,
                                height = 34.dp,
                                colorStart = p.accentAmethyst,
                                colorEnd = Color(0xFF6366F1),
                                onClick = {
                                    runCatching { Desktop.getDesktop().browse(URI("https://github.com/KeepC-Pro/KeepConnect-Pro")) }
                                        .onFailure { DesktopToastManager.show("Could not open browser", error = true) }
                                }
                            )
                            SculptedButton(
                                text = tr("پوشه داده‌ها", "Data Folder"),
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

            // ==================== TWO-COLUMN DETAILS ====================
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // LEFT: Built-In Engines & Protocols
                Sculpted3DCard(accent = p.emerald, modifier = Modifier.weight(1.1f)) {
                    SectionHeaderRow(
                        title = tr("هسته‌ها و فناوری‌های یکپارچه", "Integrated Engines & Protocols"),
                        icon = Icons.Rounded.Memory,
                        accent = p.emerald
                    )
                    Spacer(Modifier.height(10.dp))
                    val features = listOf(
                        "Xray-core 26.x" to tr("VLESS • Reality • XHTTP • VMess • Trojan • Shadowsocks • Fragment • Mux • FakeDNS", "VLESS • Reality • XHTTP • VMess • Trojan • Shadowsocks • Fragment • Mux • FakeDNS"),
                        "Sing-box 1.14 + Wintun" to tr("تونل سراسری ویندوز (TUN) • Hysteria2 • TUIC v5 • WireGuard Endpoints • Per-Game Split", "Full-System Windows TUN • Hysteria2 • TUIC v5 • WireGuard Endpoints • Per-Game Split"),
                        "OpenVPN 2.6 + Wintun" to tr("تونلینگ مجزا + حالت گیمینگ کم‌پینگ (MTU 1360 • Fast-IO • Split Regions)", "Standalone Tunneling + Low-Latency Gaming Mode (MTU 1360 • Fast-IO • Split Regions)"),
                        "Aether MASQUE v2.5" to tr("MASQUE H2/H3 • WARP • WIW/MIM/Gool • ECH • Psiphon & Tor Bridge", "MASQUE H2/H3 • WARP • WIW/MIM/Gool • ECH • Psiphon & Tor Bridge"),
                        "5x Native DNS Tunnels" to "StormDNS / WhiteDNS • MasterDnsVPN • VayDNS / SlipNet • Slipstream Rust • DNSTT",
                        "Zero-Config Free VPNs" to "Firefox Free VPN (Fastly H2/H1 • 50GB) • Opera Free VPN • Serverless Anti-DPI",
                        "SNI-Spoofing + WinDivert64" to tr("دور زدن DPI با بسته Fake ClientHello و تکه‌تکه کردن SNI در سطح کرنل", "Kernel-level WinDivert64 Fake ClientHello & uTLS SNI-Spoofing DPI bypass"),
                        "Zero-Leak WFP Kill Switch" to tr("فایروال ضدنشت ویندوز با بازیابی خودکار و DoH Shield", "Windows Filtering Platform zero-leak firewall lock + DoH Shield")
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        features.forEach { (title, desc) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(p.wellBg)
                                    .border(0.8.dp, p.cardBorder.copy(0.5f), RoundedCornerShape(11.dp))
                                    .padding(horizontal = 11.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(9.dp)
                            ) {
                                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(p.emerald))
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(title, color = p.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                                    Text(desc, color = p.textMuted, fontSize = 10.8.sp)
                                }
                            }
                        }
                    }
                }

                // RIGHT: System Environment, Shortcuts & License
                Column(modifier = Modifier.weight(0.9f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Sculpted3DCard(accent = p.accentCyan) {
                        SectionHeaderRow(
                            title = tr("اطلاعات سیستم و محیط اجرا", "System & Runtime Info"),
                            icon = Icons.Rounded.Info,
                            accent = p.accentCyan
                        )
                        Spacer(Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            AboutInfoRow(tr("نسخه برنامه", "App Version"), "${AppUpdaterManager.APP_VERSION_NAME} (Build ${AppUpdaterManager.APP_VERSION_CODE})")
                            AboutInfoRow(tr("سیستم‌عامل", "Operating System"), osName)
                            AboutInfoRow(tr("موتور گرافیکی", "Runtime"), jvmInfo)
                            AboutInfoRow(tr("سطح دسترسی", "Privileges"), if (isAdmin) "Administrator (TUN & WFP Ready)" else "Standard User")
                            AboutInfoRow(tr("آی‌پی شبکه محلی", "Local LAN IPv4"), lanIp)
                            AboutInfoRow(tr("مسیر داده‌ها", "Data Directory"), AppPaths.appDataDir.absolutePath)
                        }
                    }

                    Sculpted3DCard(accent = p.accentAmethyst) {
                        SectionHeaderRow(
                            title = tr("کلیدهای میانبر سریع", "Keyboard Shortcuts"),
                            icon = Icons.Rounded.Keyboard,
                            accent = p.accentAmethyst
                        )
                        Spacer(Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            AboutInfoRow("Ctrl + V", tr("ورود آنی کانفیگ از کلیپ‌بورد", "Instant Import from Clipboard"))
                            AboutInfoRow("Ctrl + Shift + S", tr("اسکن آنی کد QR روی صفحه‌نمایش", "Instant Screen QR Code Scanner"))
                            AboutInfoRow("Ctrl + 1 .. 0", tr("جابه‌جایی سریع بین بخش‌های برنامه", "Quick Switch Between Screens"))
                        }
                    }

                    Sculpted3DCard(accent = p.accentGold) {
                        SectionHeaderRow(
                            title = tr("مجوز و توسعه", "License & Credits"),
                            icon = Icons.Rounded.Verified,
                            accent = p.accentGold
                        )
                        Spacer(Modifier.height(8.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(p.wellBg)
                                .border(0.8.dp, p.cardBorder.copy(0.5f), RoundedCornerShape(10.dp))
                                .padding(10.dp)
                        ) {
                            Text(
                                text = tr(
                                    "توسعه‌یافته تحت مجوز متن‌باز GPL-3.0 برای پروژه KeepConnect Pro Windows.\nطراحی‌شده برای پایداری، سرعت بالا، عبور از محدودیت‌های شبکه و حریم خصوصی کامل.",
                                    "Released under the GPL-3.0 Open-Source License for KeepConnect Pro Windows.\nEngineered for speed, reliability, anti-DPI resilience, and zero-leak privacy."
                                ),
                                color = p.textMuted,
                                fontSize = 11.2.sp,
                                lineHeight = 17.sp
                            )
                        }
                    }
                }
            }
        }

        VerticalScrollbar(
            adapter = rememberScrollbarAdapter(scrollState),
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 3.dp, top = 8.dp, bottom = 8.dp)
        )
    }
}

@Composable
private fun AboutStatusPill(label: String, color: Color) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(color.copy(alpha = 0.14f))
            .border(0.85.dp, color.copy(alpha = 0.55f), RoundedCornerShape(9.dp))
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(modifier = Modifier.size(6.5.dp).clip(CircleShape).background(color))
        Text(
            text = label,
            color = color,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
private fun AboutInfoRow(label: String, value: String) {
    val p = LocalKeepPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(p.wellBg)
            .border(0.75.dp, p.cardBorder.copy(0.45f), RoundedCornerShape(9.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = p.textMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Text(value, color = p.textPrimary, fontSize = 11.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
    }
}
