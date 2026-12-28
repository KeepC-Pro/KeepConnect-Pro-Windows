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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import com.keepconnect.pro.engine.AetherEngine
import com.keepconnect.pro.engine.TunnelOrchestrator
import com.keepconnect.pro.model.ServerNode
import com.keepconnect.pro.parser.ParsedConfig
import com.keepconnect.pro.storage.AppRepository
import com.keepconnect.pro.ui.components.CountryFlagIcon
import com.keepconnect.pro.ui.components.DesktopToastManager
import com.keepconnect.pro.ui.components.PsiphonBrandIcon
import com.keepconnect.pro.ui.components.Sculpted3DCard
import com.keepconnect.pro.ui.components.SculptedButton
import com.keepconnect.pro.ui.components.SculptedChip
import com.keepconnect.pro.ui.components.SculptedWell
import com.keepconnect.pro.ui.theme.LocalKeepPalette
import com.keepconnect.pro.ui.theme.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class PsiphonConnectProfile(
    val id: String,
    val titleEn: String,
    val titleFa: String,
    val descEn: String,
    val descFa: String,
    val badge: String
) {
    CONDUIT(
        id = "conduit",
        titleEn = "Conduit Relay (Anti-DPI)",
        titleFa = "حالت Conduit Relay (ضد فیلترینگ)",
        descEn = "Routes through Psiphon Conduit / Inproxy + CDN fronting relays to defeat heavy ISP DPI blocks",
        descFa = "عبور هوشمند از رله‌های Conduit / Inproxy و CDN سایفون برای دور زدن محدودیت‌های شدید شبکه",
        badge = "CONDUIT"
    ),
    CONDUIT_WARP(
        id = "conduit_warp",
        titleEn = "Conduit ➔ WARP Double-Hop",
        titleFa = "دو لایه Conduit ➔ WARP",
        descEn = "Psiphon Conduit handles initial handshake, then tunnels Cloudflare WARP inside for clean global IP",
        descFa = "سایفون Conduit عبور اولیه را انجام می‌دهد و ترافیک را به WARP می‌رساند (سرعت و پایداری عالی)",
        badge = "2-HOP"
    ),
    CDN_FRONTING(
        id = "cdn",
        titleEn = "CDN Fronting (Meek / Edge)",
        titleFa = "دامین‌فرانتینگ CDN (Cloudflare/Fastly)",
        descEn = "Disguises Psiphon tunnel strictly behind clean Cloudflare, Fastly, CloudFront or Akamai edge IPs",
        descFa = "مخفی‌سازی کامل اتصال سایفون پشت آی‌پی‌های تمیز Cloudflare، Fastly و Akamai",
        badge = "CDN"
    ),
    DIRECT_RSA(
        id = "direct",
        titleEn = "Direct RSA Servers (SSH/OSSH)",
        titleFa = "مستقیم RSA (سریع‌ترین حالت)",
        descEn = "Connects straight to RSA-verified Psiphon direct servers with lowest latency when ISP allows",
        descFa = "اتصال مستقیم به سرورهای امضاشده RSA سایفون با کمترین پینگ ممکن",
        badge = "DIRECT"
    )
}

@Composable
fun PsiphonHubDialog(onDismiss: () -> Unit) {
    val p = LocalKeepPalette.current
    val scope = rememberCoroutineScope()
    val psiRed = Color(0xFFDC2626)

    var selectedMode by remember { mutableStateOf(PsiphonConnectProfile.CONDUIT) }
    var selectedRegion by remember { mutableStateOf("AL") } // AL = Auto Best
    var tacticsMode by remember { mutableStateOf("on") }
    var useBundledRsa by remember { mutableStateOf(true) }
    var selectedCdnSets by remember { mutableStateOf(setOf("cloudflare", "fastly", "curated-fronting")) }
    var frontingIps by remember { mutableStateOf("") }
    var cdnSni by remember { mutableStateOf("") }

    var isScanningCdn by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf("") }

    val bundledCount = remember {
        runCatching {
            AetherEngine.unpackBundledPsiphonServerList()?.readLines()?.count { it.isNotBlank() } ?: 0
        }.getOrDefault(0)
    }
    val hasCore = remember { AetherEngine.isBinaryInstalled() }

    val regionItems = remember {
        listOf("AL" to "Auto Best (Fastest)") + AetherEngine.PSIPHON_REGIONS
    }

    fun buildNode(): ServerNode {
        val regLabel = if (selectedRegion == "AL") "Auto" else selectedRegion
        val cdnCsv = selectedCdnSets.joinToString(",")
        val cfg = when (selectedMode) {
            PsiphonConnectProfile.CONDUIT -> ParsedConfig(
                protocol = "psiphon-only",
                name = "Psiphon Conduit • $regLabel",
                server = "auto",
                port = 0,
                spiderX = selectedRegion,
                aetherPsiphonMode = "psiphon-only",
                aetherPsiphonTransport = "conduit",
                aetherPsiphonTactics = tacticsMode,
                aetherPsiphonBundled = useBundledRsa,
                aetherPsiphonCdnLists = cdnCsv,
                aetherPsiphonFrontingIps = frontingIps.trim(),
                aetherPsiphonCdnSni = cdnSni.trim()
            )
            PsiphonConnectProfile.CONDUIT_WARP -> ParsedConfig(
                protocol = "aether",
                name = "Psiphon Conduit ➔ WARP • $regLabel",
                server = "auto",
                port = 0,
                mode = "masque-h2",
                sni = "www.cloudflare.com",
                fingerPrint = "chrome",
                aetherFragment = true,
                spiderX = selectedRegion,
                aetherPsiphonMode = "psiphon-reverse",
                aetherPsiphonTransport = "conduit",
                aetherPsiphonTactics = tacticsMode,
                aetherPsiphonBundled = useBundledRsa,
                aetherPsiphonCdnLists = cdnCsv,
                aetherPsiphonFrontingIps = frontingIps.trim(),
                aetherPsiphonCdnSni = cdnSni.trim()
            )
            PsiphonConnectProfile.CDN_FRONTING -> ParsedConfig(
                protocol = "psiphon-only",
                name = "Psiphon CDN Fronting • $regLabel",
                server = "auto",
                port = 0,
                spiderX = selectedRegion,
                aetherPsiphonMode = "psiphon-only",
                aetherPsiphonTransport = "cdn",
                aetherPsiphonTactics = tacticsMode,
                aetherPsiphonBundled = useBundledRsa,
                aetherPsiphonCdnLists = cdnCsv.ifBlank { "cloudflare,fastly" },
                aetherPsiphonFrontingIps = frontingIps.trim(),
                aetherPsiphonCdnSni = cdnSni.trim()
            )
            PsiphonConnectProfile.DIRECT_RSA -> ParsedConfig(
                protocol = "psiphon-only",
                name = "Psiphon Direct • $regLabel",
                server = "auto",
                port = 0,
                spiderX = selectedRegion,
                aetherPsiphonMode = "psiphon-only",
                aetherPsiphonTransport = "direct",
                aetherPsiphonTactics = tacticsMode,
                aetherPsiphonBundled = useBundledRsa
            )
        }
        return ServerNode(
            name = cfg.name,
            address = "auto",
            port = 0,
            protocol = "PSIPHON",
            rawConfig = cfg.toUriString(),
            groupName = "Built-in Free",
            countryCode = if (selectedRegion == "AL") "DE" else selectedRegion,
            isVipLocked = true
        )
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            modifier = Modifier
                .fillMaxSize(0.88f)
                .clip(RoundedCornerShape(18.dp))
                .background(p.sidebarBg)
                .border(1.2.dp, psiRed.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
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
                        PsiphonBrandIcon(size = 40.dp)
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = tr("سایفون رایگان (حالت Conduit و انتخاب لوکیشن)", "Psiphon Free VPN (Conduit Mode & Global Locations)"),
                                    color = p.textPrimary,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Black
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(psiRed.copy(alpha = 0.18f))
                                        .border(0.8.dp, psiRed.copy(0.6f), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 7.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = selectedMode.badge,
                                        color = psiRed,
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Black
                                    )
                                }
                            }
                            Text(
                                text = statusMsg.ifBlank {
                                    tr(
                                        "لیست سرورهای RSA: $bundledCount سرور آماده • هسته: ${if (hasCore) "نصب‌شده" else "دانلود خودکار"} • رایگان و نامحدود",
                                        "RSA Server List: $bundledCount verified nodes • Core: ${if (hasCore) "Installed" else "Auto-Download"} • Free & Unlimited"
                                    )
                                },
                                color = if (statusMsg.isNotBlank()) p.accentCyan else p.textMuted,
                                fontSize = 11.5.sp
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = p.textPrimary)
                    }
                }

                // Scrollable Studio Content
                Column(
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 1. Mode Selection (Conduit Relay, Conduit->WARP, CDN Fronting, Direct)
                    Sculpted3DCard(accent = psiRed, padding = PaddingValues(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Router, contentDescription = null, tint = psiRed, modifier = Modifier.size(18.dp))
                            Text(
                                text = tr("۱. انتخاب حالت اتصال سایفون (Conduit / CDN / Direct)", "1. Psiphon Connection Mode (Conduit / CDN / Direct)"),
                                color = p.textPrimary,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        val rows = PsiphonConnectProfile.entries.chunked(2)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            rows.forEach { pair ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    pair.forEach { prof ->
                                        val isSel = selectedMode == prof
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(if (isSel) psiRed.copy(alpha = 0.16f) else p.wellBg)
                                                .border(
                                                    width = if (isSel) 1.25.dp else 0.75.dp,
                                                    color = if (isSel) psiRed else p.cardBorder.copy(0.5f),
                                                    shape = RoundedCornerShape(12.dp)
                                                )
                                                .clickable { selectedMode = prof }
                                                .padding(11.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = tr(prof.titleFa, prof.titleEn),
                                                    color = if (isSel) p.textPrimary else p.textPrimary.copy(0.88f),
                                                    fontSize = 12.2.sp,
                                                    fontWeight = FontWeight.Black,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = prof.badge,
                                                    color = if (isSel) psiRed else p.textMuted,
                                                    fontSize = 9.5.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                            Text(
                                                text = tr(prof.descFa, prof.descEn),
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

                    // 2. Exit Location / Country Selector with Real Online Flags
                    Sculpted3DCard(accent = p.accentCyan, padding = PaddingValues(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Public, contentDescription = null, tint = p.accentCyan, modifier = Modifier.size(18.dp))
                            Text(
                                text = tr("۲. انتخاب کشور و لوکیشن خروجی (Location Picker)", "2. Exit Location & Country Selector"),
                                color = p.textPrimary,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        val regRows = regionItems.chunked(4)
                        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            regRows.forEach { row ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                    row.forEach { (code, label) ->
                                        val isSel = selectedRegion == code
                                        Row(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(if (isSel) p.accentCyan.copy(alpha = 0.20f) else p.wellBg)
                                                .border(
                                                    width = if (isSel) 1.2.dp else 0.75.dp,
                                                    color = if (isSel) p.accentCyan else p.cardBorder.copy(0.45f),
                                                    shape = RoundedCornerShape(10.dp)
                                                )
                                                .clickable { selectedRegion = code }
                                                .padding(horizontal = 9.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                                        ) {
                                            if (code == "AL") {
                                                Icon(Icons.Rounded.Public, contentDescription = null, tint = p.emerald, modifier = Modifier.size(18.dp))
                                            } else {
                                                CountryFlagIcon(countryCode = code, width = 22.dp, height = 16.dp, cornerRadius = 3.dp)
                                            }
                                            Text(
                                                text = if (code == "AL") tr("بهترین (خودکار)", "Auto Best") else label,
                                                color = if (isSel) p.accentCyan else p.textPrimary,
                                                fontSize = 11.2.sp,
                                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }
                    }

                    // 3. Conduit / CDN Fronting & Anti-DPI Tuning
                    Sculpted3DCard(accent = p.accentGold, padding = PaddingValues(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Rounded.Tune, contentDescription = null, tint = p.accentGold, modifier = Modifier.size(18.dp))
                                Text(
                                    text = tr("۳. ابزارهای Conduit، دامین‌فرانتینگ و تاکتیک‌ها", "3. Conduit CDN Fronting & Tactics Toolkit"),
                                    color = p.textPrimary,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Black
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SculptedButton(
                                    text = tr("اسکن IP تمیز CDN", "Scan Clean CDN IPs"),
                                    icon = Icons.Rounded.Radar,
                                    height = 32.dp,
                                    loading = isScanningCdn,
                                    colorStart = p.emerald,
                                    colorEnd = p.accentCyan,
                                    onClick = {
                                        if (!isScanningCdn) {
                                            isScanningCdn = true
                                            scope.launch {
                                                val (ips, msg) = AetherEngine.scanPsiphonCdnFrontingIps(28)
                                                if (ips.isNotEmpty()) frontingIps = ips.take(4).joinToString(",")
                                                statusMsg = msg
                                                isScanningCdn = false
                                                DesktopToastManager.show(msg, error = ips.isEmpty())
                                            }
                                        }
                                    }
                                )
                                SculptedButton(
                                    text = tr("پاکسازی کش سایفون", "Clear Cache"),
                                    icon = Icons.Rounded.CleaningServices,
                                    height = 32.dp,
                                    colorStart = Color(0xFF64748B),
                                    colorEnd = Color(0xFF475569),
                                    onClick = {
                                        scope.launch {
                                            val msg = withContext(Dispatchers.IO) { AetherEngine.clearPsiphonCache() }
                                            statusMsg = msg
                                            DesktopToastManager.show(msg)
                                        }
                                    }
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        Text(tr("شبکه‌های CDN برای Conduit / Fronting:", "CDN Fronting Networks:"), color = p.textMuted, fontSize = 11.sp)
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AetherEngine.PSIPHON_CDN_SETS.forEach { (key, label) ->
                                val active = key in selectedCdnSets
                                SculptedChip(
                                    label = label,
                                    selected = active,
                                    accent = p.accentGold,
                                    onClick = {
                                        selectedCdnSets = if (active) selectedCdnSets - key else selectedCdnSets + key
                                    }
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = frontingIps,
                                onValueChange = { frontingIps = it },
                                label = { Text(tr("آی‌پی‌های تمیز CDN (اختیاری - جداشده با ویرگول)", "Clean Fronting IPs (optional, comma-separated)"), fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1.2f)
                            )
                            OutlinedTextField(
                                value = cdnSni,
                                onValueChange = { cdnSni = it },
                                label = { Text(tr("SNI سفارشی CDN (اختیاری)", "Custom CDN SNI (optional)"), fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(0.8f)
                            )
                        }

                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(tr("تاکتیک‌های ضدسانسور (Tactics):", "Psiphon Tactics:"), color = p.textMuted, fontSize = 11.5.sp)
                                AetherEngine.PSIPHON_TACTICS_MODES.forEach { t ->
                                    SculptedChip(
                                        label = t.uppercase(),
                                        selected = tacticsMode == t,
                                        accent = p.accentCyan,
                                        onClick = { tacticsMode = t }
                                    )
                                }
                            }
                            SculptedWell(padding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(tr("لیست سرور RSA داخلی ($bundledCount)", "Bundled RSA List ($bundledCount)"), color = p.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                    Switch(checked = useBundledRsa, onCheckedChange = { useBundledRsa = it })
                                }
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
                            DesktopToastManager.show("Saved ${node.name} to Servers")
                        }
                    )
                    SculptedButton(
                        text = tr("اتصال فوری سایفون (${selectedMode.badge} • ${if (selectedRegion == "AL") "Auto" else selectedRegion})", "Connect Psiphon (${selectedMode.badge} • ${if (selectedRegion == "AL") "Auto" else selectedRegion})"),
                        icon = Icons.Rounded.RocketLaunch,
                        height = 42.dp,
                        colorStart = psiRed,
                        colorEnd = Color(0xFFF97316),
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
