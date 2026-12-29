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
import com.keepconnect.pro.ui.components.Sculpted3DCard
import com.keepconnect.pro.ui.components.SculptedButton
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

    val allOrderedKeys = listOf(
        "xray", "singbox", "openvpn", "aether",
        "sni-spoofing", "v2fly", "warp", "stormdns",
        "masterdns", "vaydns", "slipstream", "dnstt"
    )
    val allCores = allOrderedKeys.mapNotNull { coresMap[it] }
    val installedCount = allCores.count { it.installed }
    val pageScroll = rememberScrollState()

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(pageScroll)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            // ==================== 1. COMPACT HEADER: CHECK FOR UPDATE ====================
            Sculpted3DCard(accent = p.accentCyan, padding = PaddingValues(horizontal = 12.dp, vertical = 9.dp)) {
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
                        SectionIconBadge(
                            icon = Icons.Rounded.SystemUpdateAlt,
                            accent = p.accentCyan,
                            size = 34.dp,
                            iconSize = 18.dp
                        )
                        Text(
                            text = tr("Check for Update — برنامه، GeoDB و هسته‌ها", "Check for Update — App, GeoDB & Engines"),
                            color = p.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        StatusLedPill(
                            label = "$installedCount/${allCores.size} Ready",
                            ledColor = if (installedCount > 0) p.accentCyan else p.accentGold,
                            active = installedCount > 0
                        )
                        StatusLedPill(
                            label = "v${AppUpdaterManager.APP_VERSION_NAME}",
                            ledColor = if (updater.updateInfo?.hasUpdate == true) p.accentGold else p.accentAmethyst,
                            active = true
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SculptedButton(
                            text = tr("آپدیت برنامه", "Check App"),
                            icon = Icons.Rounded.SystemUpdateAlt,
                            loading = updater.isChecking,
                            height = 30.dp,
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
                            text = tr("بررسی هسته‌ها", "Update Cores"),
                            icon = Icons.Rounded.Download,
                            loading = isUpdatingAll,
                            height = 30.dp,
                            colorStart = p.accentCyan,
                            colorEnd = Color(0xFF2563EB),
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
                        CompactIconAction(
                            icon = Icons.Rounded.Refresh,
                            tint = p.accentCyan,
                            desc = "Refresh"
                        ) {
                            WindowsNativeCoreManager.refreshInstalledStatuses()
                            DesktopToastManager.show("Refreshed Check for Update statuses")
                        }
                        CompactIconAction(
                            icon = Icons.Rounded.FolderOpen,
                            tint = p.accentGold,
                            desc = "Open Cores Folder"
                        ) {
                            runCatching { Desktop.getDesktop().open(AppPaths.coresDir) }
                        }
                    }
                }

                // Optional boxed App Update Banner when newer version is available or downloading
                val updateInfo = updater.updateInfo
                if (updateInfo != null && (updateInfo.hasUpdate || updater.isDownloading || updater.downloadedFile != null)) {
                    Spacer(Modifier.height(7.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(p.accentCyan.copy(alpha = 0.09f))
                            .border(0.9.dp, p.accentCyan.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LedDot(color = p.accentCyan, glow = true, sizeDp = 7)
                            Text(
                                text = (if (settings.language == AppLanguage.FA) updateInfo.messageFa else updateInfo.messageEn) +
                                    if (updater.isDownloading) " (${updater.progressPercent}%)" else "",
                                color = p.textPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        val readyFile = updater.downloadedFile
                        if (readyFile != null && readyFile.isFile) {
                            SculptedButton(
                                text = tr("نصب و ری‌استارت", "Install & Restart"),
                                icon = Icons.Rounded.RestartAlt,
                                height = 28.dp,
                                colorStart = p.accentCyan,
                                colorEnd = Color(0xFF2563EB),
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
                                text = tr("دانلود نسخه جدید", "Download"),
                                icon = Icons.Rounded.Download,
                                loading = updater.isDownloading,
                                height = 28.dp,
                                colorStart = p.accentCyan,
                                colorEnd = Color(0xFF2563EB),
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
                        Spacer(Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = { updater.progressPercent / 100f },
                            color = p.accentCyan,
                            trackColor = p.cardBorder.copy(0.3f),
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(4.dp))
                        )
                    }
                }
            }

            // ==================== 2. COMPACT GEOIP & GEOSITE DATABASE MANAGER ====================
            Sculpted3DCard(accent = p.accentGold, padding = PaddingValues(horizontal = 12.dp, vertical = 9.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            SectionIconBadge(icon = Icons.Rounded.Public, accent = p.accentGold, size = 28.dp, iconSize = 15.dp)
                            Text(
                                text = tr("دیتابیس GeoIP و GeoSite (ایران، LAN، Ad-Block)", "GeoIP & GeoSite Database (Iran, LAN, Ad-Block)"),
                                color = p.textPrimary,
                                fontSize = 12.2.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            StatusLedPill(
                                label = if (geoDb.xraySynced && geoDb.v2flySynced) "Synced" else "Needs Sync",
                                ledColor = if (geoDb.xraySynced && geoDb.v2flySynced) p.accentCyan else p.accentGold,
                                active = geoDb.xraySynced
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            GeoDataSource.entries.forEach { src ->
                                val selected = geoDb.source == src
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(if (selected) p.accentGold.copy(alpha = 0.16f) else p.wellBg)
                                        .border(
                                            0.85.dp,
                                            (if (selected) p.accentGold else p.cardBorder).copy(alpha = if (selected) 0.7f else 0.45f),
                                            RoundedCornerShape(7.dp)
                                        )
                                        .clickable(enabled = !geoDb.isUpdating) {
                                            WindowsNativeCoreManager.selectGeoDataSource(src)
                                        }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = if (settings.language == AppLanguage.FA) src.labelFa else src.labelEn,
                                        color = if (selected) p.accentGold else p.textMuted,
                                        fontSize = 10.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1
                                    )
                                }
                            }
                            CompactIconAction(
                                icon = Icons.Rounded.FolderOpen,
                                tint = p.accentAmethyst,
                                desc = "Geo Assets"
                            ) {
                                runCatching { Desktop.getDesktop().open(AppPaths.assetsDir) }
                            }
                            SculptedButton(
                                text = tr("آپدیت همه", "Update All"),
                                icon = Icons.Rounded.Download,
                                height = 28.dp,
                                loading = geoDb.isUpdating && geoDb.updatingTarget == "all",
                                enabled = !geoDb.isUpdating,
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

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        GeoDatabaseTileCard(
                            title = "GeoIP (geoip.dat)",
                            subtitle = tr("آی‌پی‌های ایران (geoip:ir) و LAN", "Iran IPs (geoip:ir) & Private LAN"),
                            ready = geoDb.geoIpReady,
                            upToDate = geoDb.geoIpUpToDate,
                            sizeText = if (geoDb.geoIpReady) GeoAndQrUtils.formatBytes(geoDb.geoIpBytes) else "Missing",
                            updatedText = formatGeoTimestamp(geoDb.geoIpUpdatedMs),
                            accent = p.accentCyan,
                            loading = geoDb.isUpdating && (geoDb.updatingTarget == "geoip" || geoDb.updatingTarget == "all"),
                            enabled = !geoDb.isUpdating,
                            modifier = Modifier.weight(1f),
                            onUpdate = {
                                if (!geoDb.isUpdating) {
                                    scope.launch {
                                        val port = if (TunnelOrchestrator.isConnected) live.localSocksPort else 0
                                        val (ok, msg) = WindowsNativeCoreManager.updateGeoDatabase("geoip", geoDb.source, port)
                                        DesktopToastManager.show(msg, error = !ok)
                                    }
                                }
                            }
                        )
                        GeoDatabaseTileCard(
                            title = "GeoSite (geosite.dat)",
                            subtitle = tr("دامنه‌های ایران و Ad-Block", "Iran domains & Ad-Block"),
                            ready = geoDb.geoSiteReady,
                            upToDate = geoDb.geoSiteUpToDate,
                            sizeText = if (geoDb.geoSiteReady) GeoAndQrUtils.formatBytes(geoDb.geoSiteBytes) else "Missing",
                            updatedText = formatGeoTimestamp(geoDb.geoSiteUpdatedMs),
                            accent = Color(0xFF38BDF8),
                            loading = geoDb.isUpdating && (geoDb.updatingTarget == "geosite" || geoDb.updatingTarget == "all"),
                            enabled = !geoDb.isUpdating,
                            modifier = Modifier.weight(1f),
                            onUpdate = {
                                if (!geoDb.isUpdating) {
                                    scope.launch {
                                        val port = if (TunnelOrchestrator.isConnected) live.localSocksPort else 0
                                        val (ok, msg) = WindowsNativeCoreManager.updateGeoDatabase("geosite", geoDb.source, port)
                                        DesktopToastManager.show(msg, error = !ok)
                                    }
                                }
                            }
                        )
                        GeoDatabaseTileCard(
                            title = "Sing-box Rule-Sets (.srs)",
                            subtitle = tr("TUN: geoip-ir • geosite-ir • ads", "TUN SRS: geoip-ir • geosite-ir • ads"),
                            ready = geoDb.singBoxSrsReadyCount == geoDb.singBoxSrsTotalCount,
                            upToDate = geoDb.srsUpToDate,
                            sizeText = "${geoDb.singBoxSrsReadyCount}/${geoDb.singBoxSrsTotalCount} • ${GeoAndQrUtils.formatBytes(geoDb.singBoxSrsBytes)}",
                            updatedText = formatGeoTimestamp(geoDb.singBoxSrsUpdatedMs),
                            accent = p.accentAmethyst,
                            loading = geoDb.isUpdating && (geoDb.updatingTarget == "geosrs" || geoDb.updatingTarget == "all"),
                            enabled = !geoDb.isUpdating,
                            modifier = Modifier.weight(1f),
                            onUpdate = {
                                if (!geoDb.isUpdating) {
                                    scope.launch {
                                        val port = if (TunnelOrchestrator.isConnected) live.localSocksPort else 0
                                        val (ok, msg) = WindowsNativeCoreManager.updateGeoDatabase("geosrs", geoDb.source, port)
                                        DesktopToastManager.show(msg, error = !ok)
                                    }
                                }
                            }
                        )
                    }

                    if (geoDb.isUpdating) {
                        LinearProgressIndicator(
                            progress = { (geoDb.progressPercent / 100f).coerceIn(0f, 1f) },
                            color = p.accentGold,
                            trackColor = p.cardBorder.copy(0.3f),
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(4.dp))
                        )
                    }
                }
            }

            // ==================== 3. UNIFIED ALL-IN-ONE CORES & DNS TUNNEL ENGINES GRID (NO SCROLL NEEDED) ====================
            Sculpted3DCard(accent = p.accentAmethyst, padding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SectionIconBadge(icon = Icons.Rounded.Memory, accent = p.accentAmethyst, size = 28.dp, iconSize = 15.dp)
                            Text(
                                text = tr(
                                    "هسته‌های VPN، ضد فیلتر و تانل DNS (Core VPN • Anti-DPI • DNS Tunnel Engines)",
                                    "Core VPN, Anti-DPI & DNS Tunnel Engines (Unified)"
                                ),
                                color = p.textPrimary,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        StatusLedPill(
                            label = "$installedCount / ${allCores.size} Installed",
                            ledColor = if (installedCount == allCores.size) p.accentCyan else p.accentAmethyst,
                            active = installedCount > 0
                        )
                    }

                    // 3-column × 4-row ultra-clean unified grid so ALL 12 cores fit without scrolling
                    val rows = allCores.chunked(3)
                    rows.forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowItems.forEach { core ->
                                CoreBinaryCompactTile(
                                    core = core,
                                    categoryTag = coreCategoryTag(core.key),
                                    modifier = Modifier.weight(1f)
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
                            repeat(3 - rowItems.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        if (pageScroll.maxValue > 0) {
            VerticalScrollbar(
                adapter = rememberScrollbarAdapter(pageScroll),
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 2.dp, top = 8.dp, bottom = 8.dp)
            )
        }
    }
}

@Composable
private fun CompactIconAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    desc: String,
    onClick: () -> Unit
) {
    val p = LocalKeepPalette.current
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(p.wellBg)
            .border(0.85.dp, p.cardBorder.copy(0.6f), RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center
    ) {
        IconButton(onClick = onClick, modifier = Modifier.size(30.dp)) {
            Icon(icon, contentDescription = desc, tint = tint, modifier = Modifier.size(16.dp))
        }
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
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onUpdate: () -> Unit
) {
    val p = LocalKeepPalette.current
    val led = if (ready) p.emerald else p.accentGold
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(p.wellBg)
            .border(0.85.dp, p.cardBorder.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
            .padding(horizontal = 9.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(led))
                Text(title, color = p.textPrimary, fontSize = 11.2.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                text = sizeText,
                color = if (ready) accent else p.accentGold,
                fontSize = 9.8.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
        Text(subtitle, color = p.textMuted, fontSize = 9.6.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = updatedText,
                color = p.textMuted,
                fontSize = 9.4.sp,
                fontFamily = FontFamily.Monospace
            )
            SculptedButton(
                text = when {
                    upToDate && ready -> tr("به‌روز ✓", "Up to Date")
                    ready -> tr("آپدیت", "Update")
                    else -> tr("دانلود", "Download")
                },
                icon = if (upToDate && ready) Icons.Rounded.CheckCircle else Icons.Rounded.Download,
                height = 25.dp,
                loading = loading,
                enabled = enabled || loading,
                colorStart = when {
                    upToDate && ready -> Color(0xFF1E293B)
                    ready -> accent
                    else -> p.accentGold
                },
                colorEnd = when {
                    upToDate && ready -> Color(0xFF334155)
                    ready -> Color(0xFF2563EB)
                    else -> Color(0xFFD97706)
                },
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
    "stormdns", "masterdns", "vaydns", "slipstream", "dnstt" -> "DNS"
    else -> "x64"
}

private fun coreCategoryColor(key: String): Color = when (key) {
    "xray", "v2fly" -> Color(0xFF38BDF8)
    "singbox" -> Color(0xFF818CF8)
    "openvpn" -> Color(0xFFF59E0B)
    "aether" -> Color(0xFFA78BFA)
    "sni-spoofing" -> Color(0xFFFB7185)
    "warp" -> Color(0xFFF97316)
    "stormdns", "masterdns", "vaydns", "slipstream", "dnstt" -> Color(0xFF2DD4BF)
    else -> Color(0xFF94A3B8)
}

@Composable
private fun LedDot(
    color: Color,
    glow: Boolean,
    sizeDp: Int = 8
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size((sizeDp + 4).dp)
    ) {
        if (glow) {
            Box(
                modifier = Modifier
                    .size((sizeDp + 4).dp)
                    .clip(CircleShape)
                    .background(color.copy(alpha = 0.22f))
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
            .clip(RoundedCornerShape(8.dp))
            .background(p.wellBg)
            .border(
                width = 0.85.dp,
                color = if (active) ledColor.copy(alpha = 0.55f) else p.cardBorder.copy(alpha = 0.55f),
                shape = RoundedCornerShape(8.dp)
            )
            .padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        LedDot(color = ledColor, glow = active, sizeDp = 6)
        Text(
            text = label,
            color = if (active) p.textPrimary else p.textMuted,
            fontSize = 9.8.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Clean, high-contrast neutral slate tile (ZERO green-on-green!) designed to fit all 12 VPN + Anti-DPI + DNS engines
 * cleanly inside a 3x4 grid without vertical scrolling.
 */
@Composable
private fun CoreBinaryCompactTile(
    core: CoreBinaryStatus,
    categoryTag: String,
    modifier: Modifier = Modifier,
    onInstallClick: () -> Unit
) {
    val p = LocalKeepPalette.current
    val tagColor = coreCategoryColor(core.key)
    val ledColor = when {
        core.isDownloading -> p.accentCyan
        core.installed -> p.emerald
        else -> p.accentGold
    }
    val statusText = when {
        core.isDownloading -> "${core.progressPercent}%"
        core.installed -> core.version
        else -> tr("نصب نشده", "Not Installed")
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .background(p.wellBg)
            .border(
                width = 0.9.dp,
                color = when {
                    core.isDownloading -> p.accentCyan.copy(alpha = 0.78f)
                    core.installed -> p.cardBorder.copy(alpha = 0.78f)
                    else -> p.cardBorder.copy(alpha = 0.45f)
                },
                shape = RoundedCornerShape(11.dp)
            )
            .padding(horizontal = 9.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        // Row 1: LED + Title + Colored Category Badge
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f).padding(end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                LedDot(color = ledColor, glow = core.installed || core.isDownloading, sizeDp = 7)
                Text(
                    text = core.title,
                    color = p.textPrimary,
                    fontSize = 11.4.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(tagColor.copy(alpha = 0.14f))
                    .border(0.7.dp, tagColor.copy(alpha = 0.48f), RoundedCornerShape(5.dp))
                    .padding(horizontal = 5.dp, vertical = 1.5.dp)
            ) {
                Text(
                    text = categoryTag,
                    color = tagColor,
                    fontSize = 8.4.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        // Row 2: Compact 1-line description
        Text(
            text = core.description,
            color = p.textMuted,
            fontSize = 9.6.sp,
            lineHeight = 12.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        // Row 3: Version / Note + Crisp Contrast Action Button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                Text(
                    text = statusText,
                    color = if (core.installed) p.accentCyan else p.accentGold,
                    fontSize = 9.6.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (core.statusNote.isNotBlank()) {
                    Text(
                        text = core.statusNote,
                        color = p.textMuted,
                        fontSize = 8.8.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            SculptedButton(
                text = when {
                    core.upToDate && core.installed -> tr("به‌روز ✓", "Up to Date")
                    core.installed -> tr("آپدیت", "Update")
                    else -> tr("نصب", "Install")
                },
                icon = if (core.upToDate && core.installed) Icons.Rounded.CheckCircle else Icons.Rounded.Download,
                height = 25.dp,
                loading = core.isDownloading,
                colorStart = when {
                    core.upToDate && core.installed -> Color(0xFF1E293B)
                    core.installed -> p.accentAmethyst
                    else -> p.accentCyan
                },
                colorEnd = when {
                    core.upToDate && core.installed -> Color(0xFF334155)
                    core.installed -> Color(0xFF4F46E5)
                    else -> Color(0xFF0284C7)
                },
                modifier = Modifier.widthIn(min = 82.dp),
                onClick = onInstallClick
            )
        }

        if (core.isDownloading) {
            LinearProgressIndicator(
                progress = { core.progressPercent / 100f },
                color = p.accentCyan,
                trackColor = p.cardBorder.copy(0.3f),
                modifier = Modifier.fillMaxWidth().height(3.5.dp).clip(RoundedCornerShape(3.dp))
            )
        }
    }
}
