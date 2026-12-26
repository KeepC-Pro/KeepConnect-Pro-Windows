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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.keepconnect.pro.engine.AppUpdaterManager
import com.keepconnect.pro.engine.CoreBinaryStatus
import com.keepconnect.pro.engine.GeoDataSource
import com.keepconnect.pro.engine.TunnelOrchestrator
import com.keepconnect.pro.engine.WindowsNativeCoreManager
import com.keepconnect.pro.model.AppLanguage
import com.keepconnect.pro.platform.AppPaths
import com.keepconnect.pro.platform.GeoAndQrUtils
import com.keepconnect.pro.storage.AppRepository
import com.keepconnect.pro.ui.components.DesktopToastManager
import com.keepconnect.pro.ui.components.DnsTunnelBrandIcon
import com.keepconnect.pro.ui.components.Sculpted3DCard
import com.keepconnect.pro.ui.components.SculptedButton
import com.keepconnect.pro.ui.components.SectionHeaderRow
import com.keepconnect.pro.ui.components.SectionIconBadge
import com.keepconnect.pro.ui.theme.LocalKeepPalette
import com.keepconnect.pro.ui.theme.tr
import kotlinx.coroutines.launch
import java.awt.Desktop
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.system.exitProcess

@Composable
fun CoresScreen() {
    val p = LocalKeepPalette.current
    val scope = rememberCoroutineScope()
    val coresMap by WindowsNativeCoreManager.cores.collectAsState()
    val geoDb by WindowsNativeCoreManager.geoDb.collectAsState()
    val live by TunnelOrchestrator.liveState.collectAsState()
    val updater by AppUpdaterManager.state.collectAsState()
    val settings by AppRepository.settings.collectAsState()
    var isUpdatingAll by remember { mutableStateOf(false) }

    val primaryKeys = listOf("xray", "singbox", "openvpn", "aether", "sni-spoofing", "v2fly", "warp")
    val dnsKeys = listOf("stormdns", "masterdns", "vaydns", "slipstream", "dnstt")

    val primaryCores = primaryKeys.mapNotNull { coresMap[it] }
    val dnsCores = dnsKeys.mapNotNull { coresMap[it] }
    val installedCount = coresMap.values.count { it.installed }
    val primaryInstalled = primaryCores.count { it.installed }
    val dnsInstalled = dnsCores.count { it.installed }
    val pageScroll = rememberScrollState()

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(pageScroll)
                .padding(start = 18.dp, top = 18.dp, bottom = 18.dp, end = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
        // ==================== HEADER CARD: CHECKUPDATE ====================
        Sculpted3DCard(accent = p.accentCyan, padding = PaddingValues(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SectionIconBadge(
                        icon = Icons.Rounded.SystemUpdateAlt,
                        accent = p.accentCyan,
                        size = 40.dp,
                        iconSize = 22.dp
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            text = tr("Check for Update — مرکز آپدیت برنامه و هسته‌ها", "Check for Update — App & Native Cores"),
                            color = p.textPrimary,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StatusLedPill(
                                label = tr(
                                    "$installedCount از ${coresMap.size} آماده",
                                    "$installedCount / ${coresMap.size} Ready"
                                ),
                                ledColor = if (installedCount > 0) p.emerald else p.accentGold,
                                active = installedCount > 0
                            )
                            StatusLedPill(
                                label = "App ${AppUpdaterManager.APP_VERSION_NAME}",
                                ledColor = if (updater.updateInfo?.hasUpdate == true) p.accentGold else p.accentCyan,
                                active = true
                            )
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SculptedButton(
                        text = tr("آپدیت برنامه", "Check App"),
                        icon = Icons.Rounded.SystemUpdateAlt,
                        loading = updater.isChecking,
                        height = 36.dp,
                        colorStart = p.accentAmethyst,
                        colorEnd = Color(0xFF6366F1),
                        onClick = {
                            if (!updater.isChecking) {
                                scope.launch {
                                    val port = if (TunnelOrchestrator.isConnected) live.localSocksPort else 0
                                    val info = AppUpdaterManager.checkForUpdate(
                                        AppUpdaterManager.getConfiguredVpsUpdateUrl(),
                                        port
                                    )
                                    DesktopToastManager.show(
                                        if (settings.language == AppLanguage.FA) info.messageFa else info.messageEn,
                                        error = !info.hasUpdate && info.messageEn.contains("fail", true)
                                    )
                                }
                            }
                        }
                    )
                    SculptedButton(
                        text = tr("بررسی و آپدیت هسته‌ها", "Check & Update Cores"),
                        icon = Icons.Rounded.Download,
                        loading = isUpdatingAll,
                        height = 36.dp,
                        colorStart = p.emerald,
                        colorEnd = p.accentCyan,
                        onClick = {
                            if (!isUpdatingAll) {
                                isUpdatingAll = true
                                scope.launch {
                                    val port = if (TunnelOrchestrator.isConnected) live.localSocksPort else 0
                                    val targets = coresMap.values.filter { it.installed }.map { it.key }
                                    var okCount = 0
                                    for (k in targets) {
                                        if (WindowsNativeCoreManager.installOrUpdateCore(k, port)) okCount++
                                    }
                                    isUpdatingAll = false
                                    val upCount = WindowsNativeCoreManager.cores.value.values.count { it.upToDate }
                                    DesktopToastManager.show("Checked ${targets.size} core(s) — $upCount Up to Date ✓ ($okCount OK)")
                                }
                            }
                        }
                    )
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(p.wellBg)
                            .border(0.9.dp, p.cardBorder.copy(0.6f), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        IconButton(
                            onClick = {
                                WindowsNativeCoreManager.refreshInstalledStatuses()
                                DesktopToastManager.show("Refreshed CheckUpdate statuses")
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", tint = p.accentCyan, modifier = Modifier.size(18.dp))
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(p.wellBg)
                            .border(0.9.dp, p.cardBorder.copy(0.6f), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        IconButton(
                            onClick = { runCatching { Desktop.getDesktop().open(AppPaths.coresDir) } },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = "Open Folder", tint = p.accentGold, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            // Optional boxed App Update Banner when a newer version is available or downloading
            val updateInfo = updater.updateInfo
            if (updateInfo != null && (updateInfo.hasUpdate || updater.isDownloading || updater.downloadedFile != null)) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(p.emerald.copy(alpha = 0.11f))
                        .border(1.dp, p.emerald.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f).padding(end = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        LedDot(color = p.emerald, glow = true)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = if (settings.language == AppLanguage.FA) updateInfo.messageFa else updateInfo.messageEn,
                                color = p.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (updater.isDownloading) {
                                Text(
                                    text = "${updater.progressPercent}% • ${GeoAndQrUtils.formatBytes(updater.downloadedBytes)}" +
                                        if (updater.totalBytes > 0L) " / ${GeoAndQrUtils.formatBytes(updater.totalBytes)}" else "",
                                    color = p.accentCyan,
                                    fontSize = 10.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    val readyFile = updater.downloadedFile
                    if (readyFile != null && readyFile.isFile) {
                        SculptedButton(
                            text = tr("نصب و ری‌استارت", "Install & Restart"),
                            icon = Icons.Rounded.RestartAlt,
                            height = 34.dp,
                            colorStart = p.emerald,
                            colorEnd = p.accentCyan,
                            onClick = {
                                val (ok, msg) = AppUpdaterManager.launchUpdateInstaller(readyFile)
                                DesktopToastManager.show(msg, error = !ok)
                                if (ok) {
                                    TunnelOrchestrator.shutdownSynchronouslyOnExit()
                                    exitProcess(0)
                                }
                            }
                        )
                    } else if (updateInfo.hasUpdate && updateInfo.downloadUrl.isNotBlank()) {
                        SculptedButton(
                            text = tr("دانلود نسخه جدید", "Download Update"),
                            icon = Icons.Rounded.Download,
                            loading = updater.isDownloading,
                            height = 34.dp,
                            colorStart = p.emerald,
                            colorEnd = p.accentCyan,
                            onClick = {
                                scope.launch {
                                    val port = if (TunnelOrchestrator.isConnected) live.localSocksPort else 0
                                    val (file, msg) = AppUpdaterManager.downloadUpdatePackage(updateInfo, port)
                                    DesktopToastManager.show(msg, error = file == null)
                                }
                            }
                        )
                    }
                }
                if (updater.isDownloading) {
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { updater.progressPercent / 100f },
                        color = p.emerald,
                        trackColor = p.cardBorder.copy(0.3f),
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp))
                    )
                }
            }
        }

        // ==================== DEDICATED GEOIP & GEOSITE DATABASE MANAGER ====================
        Sculpted3DCard(accent = p.accentGold, padding = PaddingValues(14.dp)) {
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
                    SectionIconBadge(icon = Icons.Rounded.Public, accent = p.accentGold, size = 34.dp, iconSize = 18.dp)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = tr("دیتابیس GeoIP و GeoSite (مسیریابی ایران، LAN و حذف تبلیغات)", "GeoIP & GeoSite Database Manager (Iran Bypass, LAN & Ad-Block)"),
                            color = p.textPrimary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = geoDb.statusNote.ifBlank {
                                tr(
                                    "همگام‌سازی خودکار با Xray، V2Fly و Rule-Set های باینری Sing-box (.srs)",
                                    "Auto-synced with Xray-core, V2Fly & Sing-box 1.14 local binary rule-sets (.srs)"
                                )
                            },
                            color = p.textMuted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatusLedPill(
                        label = if (geoDb.xraySynced && geoDb.v2flySynced) tr("همگام‌سازی: Xray + V2Fly", "Synced: Xray + V2Fly") else tr("نیاز به همگام‌سازی", "Needs Sync"),
                        ledColor = if (geoDb.xraySynced && geoDb.v2flySynced) p.emerald else p.accentGold,
                        active = geoDb.xraySynced
                    )
                    SculptedButton(
                        text = tr("پوشه Geo", "Assets"),
                        icon = Icons.Rounded.FolderOpen,
                        height = 32.dp,
                        colorStart = p.accentAmethyst,
                        colorEnd = Color(0xFF6366F1),
                        onClick = { runCatching { Desktop.getDesktop().open(AppPaths.assetsDir) } }
                    )
                    SculptedButton(
                        text = tr("آپدیت کامل GeoDB", "Update All GeoDB"),
                        icon = Icons.Rounded.Download,
                        height = 32.dp,
                        loading = geoDb.isUpdating,
                        colorStart = p.accentGold,
                        colorEnd = Color(0xFFD97706),
                        onClick = {
                            if (!geoDb.isUpdating) {
                                scope.launch {
                                    val port = if (TunnelOrchestrator.isConnected) live.localSocksPort else 0
                                    val (ok, msg) = WindowsNativeCoreManager.updateGeoDatabase("all", geoDb.source, port)
                                    DesktopToastManager.show(msg, error = !ok)
                                }
                            }
                        }
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // Source selector chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = tr("منبع دیتابیس:", "Database Source:"),
                    color = p.textMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                GeoDataSource.entries.forEach { src ->
                    val selected = geoDb.source == src
                    val chipColor = if (selected) p.accentGold else p.cardBorder
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) p.accentGold.copy(alpha = 0.16f) else p.wellBg)
                            .border(0.9.dp, chipColor.copy(alpha = if (selected) 0.7f else 0.45f), RoundedCornerShape(8.dp))
                            .clickable(enabled = !geoDb.isUpdating) {
                                WindowsNativeCoreManager.selectGeoDataSource(src)
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = if (settings.language == AppLanguage.FA) src.labelFa else src.labelEn,
                            color = if (selected) p.accentGold else p.textMuted,
                            fontSize = 10.8.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // 3 framed Geo database cards: GeoIP, GeoSite, Sing-box SRS
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GeoDatabaseTileCard(
                    title = "GeoIP (geoip.dat)",
                    subtitle = tr("آی‌پی‌های ایران (geoip:ir) و شبکه خصوصی", "Iran IPs (geoip:ir) & Private LAN ranges"),
                    ready = geoDb.geoIpReady,
                    upToDate = geoDb.geoIpUpToDate,
                    sizeText = if (geoDb.geoIpReady) GeoAndQrUtils.formatBytes(geoDb.geoIpBytes) else "Missing",
                    updatedText = formatGeoTimestamp(geoDb.geoIpUpdatedMs),
                    accent = p.accentCyan,
                    loading = geoDb.isUpdating,
                    modifier = Modifier.weight(1f),
                    onUpdate = {
                        scope.launch {
                            val port = if (TunnelOrchestrator.isConnected) live.localSocksPort else 0
                            val (ok, msg) = WindowsNativeCoreManager.updateGeoDatabase("geoip", geoDb.source, port)
                            DesktopToastManager.show(msg, error = !ok)
                        }
                    }
                )
                GeoDatabaseTileCard(
                    title = "GeoSite (geosite.dat)",
                    subtitle = tr("دامنه‌های ایران (category-ir) و تبلیغات", "Iran domains (category-ir) & Ad-Block"),
                    ready = geoDb.geoSiteReady,
                    upToDate = geoDb.geoSiteUpToDate,
                    sizeText = if (geoDb.geoSiteReady) GeoAndQrUtils.formatBytes(geoDb.geoSiteBytes) else "Missing",
                    updatedText = formatGeoTimestamp(geoDb.geoSiteUpdatedMs),
                    accent = p.emerald,
                    loading = geoDb.isUpdating,
                    modifier = Modifier.weight(1f),
                    onUpdate = {
                        scope.launch {
                            val port = if (TunnelOrchestrator.isConnected) live.localSocksPort else 0
                            val (ok, msg) = WindowsNativeCoreManager.updateGeoDatabase("geosite", geoDb.source, port)
                            DesktopToastManager.show(msg, error = !ok)
                        }
                    }
                )
                GeoDatabaseTileCard(
                    title = "Sing-box Rule-Sets (.srs)",
                    subtitle = tr("قوانین باینری TUN: geoip-ir • geosite-ir • ads", "TUN Binary SRS: geoip-ir • geosite-ir • ads"),
                    ready = geoDb.singBoxSrsReadyCount == geoDb.singBoxSrsTotalCount,
                    upToDate = geoDb.srsUpToDate,
                    sizeText = "${geoDb.singBoxSrsReadyCount}/${geoDb.singBoxSrsTotalCount} • ${GeoAndQrUtils.formatBytes(geoDb.singBoxSrsBytes)}",
                    updatedText = formatGeoTimestamp(geoDb.singBoxSrsUpdatedMs),
                    accent = p.accentAmethyst,
                    loading = geoDb.isUpdating,
                    modifier = Modifier.weight(1f),
                    onUpdate = {
                        scope.launch {
                            val port = if (TunnelOrchestrator.isConnected) live.localSocksPort else 0
                            val (ok, msg) = WindowsNativeCoreManager.updateGeoDatabase("geosrs", geoDb.source, port)
                            DesktopToastManager.show(msg, error = !ok)
                        }
                    }
                )
            }

            if (geoDb.isUpdating) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { (geoDb.progressPercent / 100f).coerceIn(0f, 1f) },
                    color = p.accentGold,
                    trackColor = p.cardBorder.copy(0.3f),
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp))
                )
            }
        }

        // ==================== TWO-COLUMN BOXED CORES GRID ====================
        Row(
            modifier = Modifier.fillMaxWidth().height(520.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Left: Primary VPN, Anti-DPI & Routing Cores
            Sculpted3DCard(
                accent = p.accentCyan,
                modifier = Modifier.weight(1f).fillMaxSize()
            ) {
                SectionHeaderRow(
                    title = tr("هسته‌های اصلی VPN، Anti-DPI و Geo", "Core VPN, Anti-DPI & Geo Engines"),
                    icon = Icons.Rounded.Memory,
                    accent = p.accentCyan,
                    trailing = {
                        StatusLedPill(
                            label = "$primaryInstalled / ${primaryCores.size}",
                            ledColor = if (primaryInstalled == primaryCores.size) p.emerald else p.accentCyan,
                            active = primaryInstalled > 0
                        )
                    }
                )
                Spacer(Modifier.height(10.dp))
                val leftScroll = rememberScrollState()
                Box(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier.fillMaxSize().verticalScroll(leftScroll).padding(end = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        primaryCores.forEach { core ->
                            CoreBinaryRowCard(
                                core = core,
                                categoryTag = coreCategoryTag(core.key)
                            ) {
                                scope.launch {
                                    val port = if (TunnelOrchestrator.isConnected) live.localSocksPort else 0
                                    val ok = WindowsNativeCoreManager.installOrUpdateCore(core.key, port)
                                    val refreshed = WindowsNativeCoreManager.cores.value[core.key]
                                    val note = refreshed?.statusNote.orEmpty()
                                    DesktopToastManager.show(
                                        when {
                                            ok && note.contains("Up to Date", ignoreCase = true) -> "${core.title}: $note"
                                            ok -> "${core.title} updated successfully!"
                                            else -> "Failed checking/updating ${core.title}"
                                        },
                                        error = !ok
                                    )
                                }
                            }
                        }
                    }
                    VerticalScrollbar(
                        adapter = rememberScrollbarAdapter(leftScroll),
                        modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                    )
                }
            }

            // Right: DNS Tunnel Engines (WhiteDNS / StormDNS / MasterDNS / VayDNS / Slipstream / DNSTT)
            Sculpted3DCard(
                accent = p.emerald,
                modifier = Modifier.weight(1f).fillMaxSize()
            ) {
                SectionHeaderRow(
                    title = tr("هسته‌های تانل DNS (White • Master • Vay • SlipNet)", "DNS Tunnel Engines (White • Master • Vay • SlipNet)"),
                    accent = p.emerald,
                    customIcon = { DnsTunnelBrandIcon(size = 32.dp) },
                    trailing = {
                        StatusLedPill(
                            label = "$dnsInstalled / ${dnsCores.size}",
                            ledColor = if (dnsInstalled == dnsCores.size) p.emerald else p.accentGold,
                            active = dnsInstalled > 0
                        )
                    }
                )
                Spacer(Modifier.height(10.dp))
                val rightScroll = rememberScrollState()
                Box(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier.fillMaxSize().verticalScroll(rightScroll).padding(end = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        dnsCores.forEach { core ->
                            CoreBinaryRowCard(
                                core = core,
                                categoryTag = "DNS"
                            ) {
                                scope.launch {
                                    val port = if (TunnelOrchestrator.isConnected) live.localSocksPort else 0
                                    val ok = WindowsNativeCoreManager.installOrUpdateCore(core.key, port)
                                    val refreshed = WindowsNativeCoreManager.cores.value[core.key]
                                    val note = refreshed?.statusNote.orEmpty()
                                    DesktopToastManager.show(
                                        when {
                                            ok && note.contains("Up to Date", ignoreCase = true) -> "${core.title}: $note"
                                            ok -> "${core.title} updated successfully!"
                                            else -> "Failed checking/updating ${core.title}"
                                        },
                                        error = !ok
                                    )
                                }
                            }
                        }
                    }
                    VerticalScrollbar(
                        adapter = rememberScrollbarAdapter(rightScroll),
                        modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                    )
                }
            }
        }
        }
        VerticalScrollbar(
            adapter = rememberScrollbarAdapter(pageScroll),
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 4.dp, top = 12.dp, bottom = 12.dp)
        )
    }
}

private fun formatGeoTimestamp(ms: Long): String {
    if (ms <= 0L) return "—"
    return runCatching { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(ms)) }.getOrDefault("—")
}

@Composable
private fun GeoDatabaseTileCard(
    title: String,
    subtitle: String,
    ready: Boolean,
    upToDate: Boolean,
    sizeText: String,
    updatedText: String,
    accent: Color,
    loading: Boolean,
    modifier: Modifier = Modifier,
    onUpdate: () -> Unit
) {
    val p = LocalKeepPalette.current
    val led = if (ready) p.emerald else p.accentGold
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(p.wellBg)
            .border(0.9.dp, (if (ready) accent else p.accentGold).copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(led))
                Text(title, color = p.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                text = sizeText,
                color = if (ready) accent else p.accentGold,
                fontSize = 10.5.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold
            )
        }
        Text(subtitle, color = p.textMuted, fontSize = 10.2.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = updatedText,
                color = p.textMuted,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace
            )
            SculptedButton(
                text = when {
                    upToDate && ready -> tr("به‌روز (Up to Date)", "Up to Date")
                    ready -> tr("آپدیت", "Update")
                    else -> tr("دانلود", "Download")
                },
                icon = if (upToDate && ready) Icons.Rounded.CheckCircle else Icons.Rounded.Download,
                height = 28.dp,
                loading = loading,
                colorStart = when {
                    upToDate && ready -> p.emerald
                    ready -> accent
                    else -> p.accentGold
                },
                colorEnd = if (ready) p.emerald else Color(0xFFD97706),
                onClick = onUpdate
            )
        }
    }
}

private fun coreCategoryTag(key: String): String = when (key) {
    "xray", "v2fly" -> "CORE"
    "singbox" -> "TUN"
    "openvpn" -> "OVPN"
    "aether" -> "MASQUE"
    "sni-spoofing" -> "DPI"
    "warp" -> "WARP"
    "geodata" -> "GEO"
    else -> "x64"
}

@Composable
private fun LedDot(
    color: Color,
    glow: Boolean,
    sizeDp: Int = 9
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size((sizeDp + 6).dp)
    ) {
        if (glow) {
            Box(
                modifier = Modifier
                    .size((sizeDp + 6).dp)
                    .clip(CircleShape)
                    .background(color.copy(alpha = 0.24f))
            )
        }
        Box(
            modifier = Modifier
                .size(sizeDp.dp)
                .clip(CircleShape)
                .background(color)
        )
    }
}

@Composable
private fun StatusLedPill(
    label: String,
    ledColor: Color,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    val p = LocalKeepPalette.current
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) ledColor.copy(alpha = 0.13f) else p.wellBg)
            .border(
                width = 0.9.dp,
                color = if (active) ledColor.copy(alpha = 0.58f) else p.cardBorder.copy(alpha = 0.55f),
                shape = RoundedCornerShape(10.dp)
            )
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        LedDot(color = ledColor, glow = active, sizeDp = 7)
        Text(
            text = label,
            color = if (active) ledColor else p.textMuted,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun CoreBinaryRowCard(
    core: CoreBinaryStatus,
    categoryTag: String,
    onInstallClick: () -> Unit
) {
    val p = LocalKeepPalette.current
    val statusColor = when {
        core.isDownloading -> p.accentCyan
        core.installed -> p.emerald
        else -> p.accentGold
    }
    val statusText = when {
        core.isDownloading -> tr("در حال دانلود ${core.progressPercent}%", "Downloading ${core.progressPercent}%")
        core.installed -> core.version
        else -> tr("نصب نشده", "Not Installed")
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (core.installed) p.emerald.copy(alpha = 0.06f) else p.wellBg)
            .border(
                width = 1.dp,
                color = when {
                    core.isDownloading -> p.accentCyan.copy(alpha = 0.72f)
                    core.installed -> p.emerald.copy(alpha = 0.42f)
                    else -> p.cardBorder.copy(alpha = 0.55f)
                },
                shape = RoundedCornerShape(14.dp)
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Top Row: LED + Title + Category Tag + Action Button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f).padding(end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LedDot(color = statusColor, glow = core.installed || core.isDownloading, sizeDp = 9)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = core.title,
                            color = p.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(p.cardTop.copy(alpha = 0.9f))
                                .border(0.8.dp, p.cardBorder.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = categoryTag,
                                color = p.textMuted,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.ExtraBold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }

                    // Boxed Status Pill (Offline System Proxy + LED style)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusLedPill(
                            label = statusText,
                            ledColor = statusColor,
                            active = core.installed || core.isDownloading
                        )
                        if (core.statusNote.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(p.accentCyan.copy(alpha = 0.12f))
                                    .border(0.8.dp, p.accentCyan.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = core.statusNote,
                                    color = p.accentCyan,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            SculptedButton(
                text = when {
                    core.upToDate && core.installed -> tr("به‌روز (Up to Date)", "Up to Date")
                    core.installed -> tr("آپدیت", "Update")
                    else -> tr("نصب", "Install")
                },
                icon = if (core.upToDate && core.installed) Icons.Rounded.CheckCircle else Icons.Rounded.Download,
                height = 36.dp,
                loading = core.isDownloading,
                colorStart = when {
                    core.upToDate && core.installed -> p.emerald
                    core.installed -> p.accentAmethyst
                    else -> p.emerald
                },
                colorEnd = when {
                    core.upToDate && core.installed -> Color(0xFF059669)
                    core.installed -> Color(0xFF6366F1)
                    else -> p.accentCyan
                },
                modifier = Modifier.widthIn(min = 122.dp),
                onClick = onInstallClick
            )
        }

        // Boxed Description Well (neat framing for all text)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(9.dp))
                .background(p.cardBottom.copy(alpha = 0.55f))
                .border(0.75.dp, p.cardBorder.copy(alpha = 0.4f), RoundedCornerShape(9.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Text(
                text = core.description,
                color = p.textMuted,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (core.isDownloading) {
            LinearProgressIndicator(
                progress = { core.progressPercent / 100f },
                color = p.accentCyan,
                trackColor = p.cardBorder.copy(0.3f),
                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp))
            )
        }
    }
}
