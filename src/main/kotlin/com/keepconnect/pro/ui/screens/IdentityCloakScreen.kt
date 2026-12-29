package com.keepconnect.pro.ui.screens

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GpsOff
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.keepconnect.pro.engine.TunnelOrchestrator
import com.keepconnect.pro.engine.VpnIdentityCloakEngine
import com.keepconnect.pro.model.ConnectionMode
import com.keepconnect.pro.model.ConnectionStatus
import com.keepconnect.pro.ui.components.CountryFlagIcon
import com.keepconnect.pro.ui.components.DesktopToastManager
import com.keepconnect.pro.ui.components.DraggableHorizontalRow
import com.keepconnect.pro.ui.components.Sculpted3DCard
import com.keepconnect.pro.ui.components.SculptedButton
import com.keepconnect.pro.ui.components.SculptedSettingRow
import com.keepconnect.pro.ui.components.SculptedWell
import com.keepconnect.pro.ui.components.SectionHeaderRow
import com.keepconnect.pro.ui.components.SectionIconBadge
import com.keepconnect.pro.ui.theme.LocalKeepPalette
import com.keepconnect.pro.ui.theme.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun IdentityCloakScreen() {
    val p = LocalKeepPalette.current
    val scope = rememberCoroutineScope()
    val cloakSettings by VpnIdentityCloakEngine.settings.collectAsState()
    val cloakState by VpnIdentityCloakEngine.liveState.collectAsState()
    val live by TunnelOrchestrator.liveState.collectAsState()

    val connected = live.status == ConnectionStatus.CONNECTED
    val exitCountry = live.exitCountryCode.ifBlank { cloakState.targetCountryCode.ifBlank { "DE" } }
    var manualCountry by remember(exitCountry) { mutableStateOf(exitCountry) }
    var isBusy by remember { mutableStateOf(false) }
    val scrollState = rememberScrollState()

    val featuredCountries = remember {
        listOf("DE", "NL", "US", "GB", "FR", "CH", "AT", "SE", "FI", "CA", "JP", "SG", "TR", "AE", "AU")
            .mapNotNull { VpnIdentityCloakEngine.COUNTRY_PROFILES[it] }
    }

    LaunchedEffect(live.exitCountryCode, connected) {
        withContext(Dispatchers.IO) {
            VpnIdentityCloakEngine.refreshAuditState(live.exitCountryCode, connected)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(start = 18.dp, top = 18.dp, bottom = 18.dp, end = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // ==================== 1. HEADER & LIVE ANTI-LEAK CAMOUFLAGE SCORE ====================
            val scoreColor = when {
                cloakState.stealthScore >= 85 -> p.emerald
                cloakState.stealthScore >= 50 -> p.accentGold
                else -> p.danger
            }

            Sculpted3DCard(accent = if (cloakState.isCloakActive) p.emerald else p.accentAmethyst) {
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
                        SectionIconBadge(
                            icon = Icons.Rounded.AutoFixHigh,
                            accent = if (cloakState.isCloakActive) p.emerald else p.accentAmethyst,
                            size = 42.dp,
                            iconSize = 23.dp
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = tr("همگام‌سازی هویت VPN (ساعت، منطقه، GPS و مرورگر ضدنشتی)", "VPN Identity Cloak — Timezone, Region, GPS & Browser Camouflage"),
                                color = p.textPrimary,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.Black
                            )
                            Text(
                                text = cloakState.statusMessage.ifBlank {
                                    tr(
                                        "با اتصال VPN، ساعت ویندوز، منطقه (Region/GeoID) و حسگر GPS به صورت خودکار هم‌رنگ کشور VPN می‌شوند و هنگام قطع اتصال برمی‌گردند.",
                                        "Automatically aligns Windows Timezone, Region GeoID & blocks GPS sensors to match your VPN exit country — auto-restores on disconnect."
                                    )
                                },
                                color = if (cloakState.isCloakActive) p.emerald else p.textMuted,
                                fontSize = 11.2.sp
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(scoreColor.copy(alpha = 0.16f))
                                .border(1.dp, scoreColor.copy(0.6f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = tr("امتیاز اختفا: ${cloakState.stealthScore}%", "Stealth Score: ${cloakState.stealthScore}%"),
                                color = scoreColor,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Black
                            )
                        }
                        SculptedButton(
                            text = tr("بررسی", "Audit"),
                            icon = Icons.Rounded.Refresh,
                            height = 34.dp,
                            colorStart = p.accentCyan,
                            colorEnd = Color(0xFF0284C7),
                            onClick = {
                                scope.launch {
                                    withContext(Dispatchers.IO) { VpnIdentityCloakEngine.refreshAuditState(live.exitCountryCode, connected) }
                                    DesktopToastManager.show("Refreshed Windows Identity Anti-Leak Audit")
                                }
                            }
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { (cloakState.stealthScore / 100f).coerceIn(0f, 1f) },
                    color = scoreColor,
                    trackColor = p.wellBg,
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp))
                )

                Spacer(Modifier.height(12.dp))

                // 4 Live Anti-Leak Audit Tiles (Exit Country, Timezone, Region GeoID, GPS Sensor)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AuditStatusTile(
                        title = tr("کشور خروجی VPN", "VPN Exit Country"),
                        value = if (connected && live.exitCountryCode.isNotBlank()) "${live.exitCountryCode} • ${live.exitLocation}" else tr("آفلاین (هدف: $manualCountry)", "Offline (Target: $manualCountry)"),
                        matched = connected && live.exitCountryCode.isNotBlank(),
                        accent = p.accentCyan,
                        modifier = Modifier.weight(1f)
                    )
                    AuditStatusTile(
                        title = tr("ساعت و منطقه زمانی ویندوز", "Windows Timezone"),
                        value = cloakState.currentWindowsTz.ifBlank { "--" },
                        matched = cloakState.timezoneMatched,
                        accent = p.emerald,
                        modifier = Modifier.weight(1.2f)
                    )
                    AuditStatusTile(
                        title = tr("منطقه سیستم (Region)", "Windows Region"),
                        value = cloakState.currentWindowsRegion.ifBlank { "--" },
                        matched = cloakState.regionMatched,
                        accent = p.accentAmethyst,
                        modifier = Modifier.weight(0.85f)
                    )
                    AuditStatusTile(
                        title = tr("حسگر موقعیت / GPS", "Windows GPS / Location"),
                        value = if (cloakState.currentGpsBlocked) tr("مسدود (امن ✓)", "Blocked (Safe ✓)") else tr("باز (خطر لو رفتن)", "Allowed (Exposed)"),
                        matched = cloakState.currentGpsBlocked,
                        accent = p.accentGold,
                        modifier = Modifier.weight(0.95f)
                    )
                }
            }

            // ==================== 2. AUTOMATION SWITCHES + ONE-CLICK APPLY / RESTORE ====================
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Sculpted3DCard(accent = p.emerald, modifier = Modifier.weight(1.05f)) {
                    SectionHeaderRow(
                        title = tr("تنظیمات همگام‌سازی خودکار هنگام اتصال", "Automatic Cloak on VPN Connect"),
                        icon = Icons.Rounded.Schedule,
                        accent = p.emerald
                    )
                    Spacer(Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SculptedSettingRow(
                            title = tr("فعال‌سازی خودکار همگام‌سازی با اتصال VPN", "Auto-Cloak Windows Identity on VPN Connect"),
                            subtitle = tr("بلافاصله پس از اتصال، ساعت و منطقه و GPS با کشور سرور هم‌رنگ می‌شوند", "Automatically matches Timezone, Region & blocks GPS whenever VPN connects"),
                            checked = cloakSettings.autoCloakOnConnect,
                            onCheckedChange = { v -> VpnIdentityCloakEngine.updateSettings { it.copy(autoCloakOnConnect = v) } }
                        )
                        SculptedSettingRow(
                            title = tr("همگام‌سازی ساعت و منطقه زمانی ویندوز (Timezone)", "Sync Windows Timezone (tzutil)"),
                            subtitle = tr("تغییر دقیق منطقه زمانی ویندوز مطابق کشور خروجی VPN", "Aligns Windows clock & JS Timezone offset to VPN exit country"),
                            checked = cloakSettings.syncWindowsTimezone,
                            onCheckedChange = { v -> VpnIdentityCloakEngine.updateSettings { it.copy(syncWindowsTimezone = v) } }
                        )
                        SculptedSettingRow(
                            title = tr("تغییر منطقه سیستم ویندوز (Region / Home GeoID)", "Sync Windows Home Region (GeoID)"),
                            subtitle = tr("تطبیق Region ویندوز (بدون نیاز به ری‌استارت) با کشور VPN", "Updates HKCU Windows Geo Nation/Name to match VPN exit country"),
                            checked = cloakSettings.syncWindowsRegion,
                            onCheckedChange = { v -> VpnIdentityCloakEngine.updateSettings { it.copy(syncWindowsRegion = v) } }
                        )
                        SculptedSettingRow(
                            title = tr("مسدودسازی کامل GPS و Location ویندوز", "Block Windows Location / GPS Sensor"),
                            subtitle = tr("جلوگیری از دسترسی مرورگرها و برنامه‌ها به موقعیت مکانی Wi-Fi / GPS", "Sets Windows Location consent to Deny while VPN is active"),
                            checked = cloakSettings.blockWindowsGpsLocation,
                            onCheckedChange = { v -> VpnIdentityCloakEngine.updateSettings { it.copy(blockWindowsGpsLocation = v) } }
                        )
                        SculptedSettingRow(
                            title = tr("بازگردانی خودکار هنگام قطع VPN یا بستن برنامه", "Auto-Restore Original Identity on Disconnect / Exit"),
                            subtitle = tr("برگرداندن ساعت، منطقه و GPS اصلی شما پس از قطع اتصال یا ری‌استارت سیستم", "Crash-safe backup automatically restores your real Windows settings"),
                            checked = cloakSettings.autoRestoreOnDisconnect,
                            onCheckedChange = { v -> VpnIdentityCloakEngine.updateSettings { it.copy(autoRestoreOnDisconnect = v) } }
                        )
                    }
                }

                // Right Card: Manual Country Match + Stealth Zero-Leak Browser Launcher
                Column(modifier = Modifier.weight(0.95f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Sculpted3DCard(accent = p.accentCyan) {
                        SectionHeaderRow(
                            title = tr("اعمال فوری هم‌رنگ‌سازی (Apply / Restore)", "Instant Apply & Restore"),
                            icon = Icons.Rounded.Public,
                            accent = p.accentCyan
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = tr("انتخاب کشور هدف (به‌صورت خودکار روی کشور VPN تنظیم می‌شود):", "Target Country (defaults to active VPN Exit Country):"),
                            color = p.textMuted,
                            fontSize = 11.2.sp
                        )
                        Spacer(Modifier.height(8.dp))
                        DraggableHorizontalRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            featuredCountries.forEach { prof ->
                                val isSel = manualCountry == prof.countryCode
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(if (isSel) p.accentCyan.copy(0.20f) else p.wellBg)
                                        .border(1.dp, if (isSel) p.accentCyan else p.cardBorder.copy(0.45f), RoundedCornerShape(9.dp))
                                        .clickable { manualCountry = prof.countryCode }
                                        .padding(horizontal = 9.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    CountryFlagIcon(countryCode = prof.countryCode, width = 20.dp, height = 14.dp, cornerRadius = 3.dp)
                                    Text(
                                        text = "${prof.countryCode} (${prof.utcOffset})",
                                        color = if (isSel) p.accentCyan else p.textPrimary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        val pickedProf = VpnIdentityCloakEngine.COUNTRY_PROFILES[manualCountry]
                        if (pickedProf != null) {
                            Spacer(Modifier.height(10.dp))
                            SculptedWell(padding = PaddingValues(10.dp)) {
                                Text(
                                    text = "${pickedProf.countryName} (${pickedProf.countryCode}) • ${pickedProf.ianaTz}",
                                    color = p.textPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Win TZ: ${pickedProf.windowsTzId}  •  GeoID: ${pickedProf.geoNationId}  •  Lang: ${pickedProf.localeTag}",
                                    color = p.accentCyan,
                                    fontSize = 10.5.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SculptedButton(
                                text = tr("هم‌رنگ‌سازی با $manualCountry", "Cloak to $manualCountry"),
                                icon = Icons.Rounded.GpsOff,
                                loading = isBusy,
                                colorStart = p.emerald,
                                colorEnd = p.accentCyan,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    if (!isBusy) {
                                        isBusy = true
                                        scope.launch {
                                            val (ok, msg) = withContext(Dispatchers.IO) {
                                                VpnIdentityCloakEngine.applyCloakForCountry(manualCountry)
                                            }
                                            isBusy = false
                                            DesktopToastManager.show(msg, error = !ok)
                                        }
                                    }
                                }
                            )
                            SculptedButton(
                                text = tr("بازگردانی حالت اصلی", "Restore Original"),
                                icon = Icons.Rounded.Restore,
                                colorStart = Color(0xFF64748B),
                                colorEnd = Color(0xFF475569),
                                onClick = {
                                    scope.launch {
                                        val (ok, msg) = withContext(Dispatchers.IO) {
                                            VpnIdentityCloakEngine.restoreOriginalIdentity()
                                        }
                                        DesktopToastManager.show(msg, error = !ok)
                                    }
                                }
                            )
                        }
                    }

                    // Zero-Leak Stealth Browser Card
                    Sculpted3DCard(accent = p.accentGold) {
                        SectionHeaderRow(
                            title = tr("مرورگر ضدنشتی ایزوله (WebRTC + TZ + زبان)", "Zero-Leak Stealth Browser Launcher"),
                            subtitle = tr("باز کردن پروفایل جداگانه Chrome/Edge/Brave بدون نشتی WebRTC و با ساعت و زبان کشور VPN", "Isolated Chrome/Edge/Brave profile with WebRTC UDP leak blocked + exact exit TZ & --lang"),
                            icon = Icons.Rounded.Language,
                            accent = p.accentGold
                        )
                        Spacer(Modifier.height(10.dp))
                        SculptedButton(
                            text = tr("اجرای مرورگر ایزوله ضدنشتی ($manualCountry)", "Launch Stealth Browser ($manualCountry)"),
                            icon = Icons.Rounded.OpenInBrowser,
                            colorStart = p.accentGold,
                            colorEnd = Color(0xFFD97706),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                scope.launch {
                                    val isTun = live.activeMode == ConnectionMode.TUN_VPN
                                    val socksPort = if (connected) live.localSocksPort else 0
                                    val (ok, msg) = withContext(Dispatchers.IO) {
                                        VpnIdentityCloakEngine.launchStealthBrowser(manualCountry, socksPort, isTun)
                                    }
                                    DesktopToastManager.show(msg, error = !ok)
                                }
                            }
                        )
                    }
                }
            }
        }
        VerticalScrollbar(
            adapter = rememberScrollbarAdapter(scrollState),
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 4.dp, top = 12.dp, bottom = 12.dp)
        )
    }
}

@Composable
private fun AuditStatusTile(
    title: String,
    value: String,
    matched: Boolean,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val p = LocalKeepPalette.current
    val badgeCol = if (matched) p.emerald else p.accentGold
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (matched) p.emerald.copy(alpha = 0.08f) else p.wellBg)
            .border(0.9.dp, (if (matched) p.emerald else accent).copy(alpha = 0.48f), RoundedCornerShape(12.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, color = p.textMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(
                imageVector = if (matched) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                contentDescription = null,
                tint = badgeCol,
                modifier = Modifier.size(14.dp)
            )
        }
        Text(
            text = value,
            color = p.textPrimary,
            fontSize = 11.5.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Black,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
