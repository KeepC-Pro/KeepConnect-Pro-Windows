package com.keepconnect.pro.ui.screens

import androidx.compose.foundation.HorizontalScrollbar
import androidx.compose.foundation.VerticalScrollbar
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ScreenshotMonitor
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.keepconnect.pro.engine.SubscriptionAndVipManager
import com.keepconnect.pro.engine.TunnelOrchestrator
import com.keepconnect.pro.model.ServerNode
import com.keepconnect.pro.model.SubscriptionSource
import com.keepconnect.pro.platform.GeoAndQrUtils
import com.keepconnect.pro.scanner.PingAndSpeedTester
import com.keepconnect.pro.storage.AppRepository
import com.keepconnect.pro.ui.components.DesktopToastManager
import com.keepconnect.pro.ui.components.ProtocolBadge
import com.keepconnect.pro.ui.components.QrCodePreviewBox
import com.keepconnect.pro.ui.components.Sculpted3DCard
import com.keepconnect.pro.ui.components.SculptedButton
import com.keepconnect.pro.ui.components.SculptedChip
import com.keepconnect.pro.ui.components.SculptedWell
import com.keepconnect.pro.ui.components.SectionHeaderRow
import com.keepconnect.pro.ui.components.SectionIconBadge
import com.keepconnect.pro.ui.theme.LocalKeepPalette
import com.keepconnect.pro.ui.theme.tr
import kotlinx.coroutines.launch
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

@Composable
fun ServersScreen() {
    val p = LocalKeepPalette.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    val servers by AppRepository.servers.collectAsState()
    val subs by AppRepository.subscriptions.collectAsState()
    val selectedId by AppRepository.selectedServerId.collectAsState()
    val live by TunnelOrchestrator.liveState.collectAsState()

    var query by remember { mutableStateOf("") }
    var protoFilter by remember { mutableStateOf("ALL") }
    var groupFilter by remember { mutableStateOf("ALL") }
    var isBusy by remember { mutableStateOf(false) }
    var isRealTesting by remember { mutableStateOf(false) }
    var isUpdatingSubs by remember { mutableStateOf(false) }
    var pingProgressText by remember { mutableStateOf("") }
    var pingingNodeIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedSubIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedServerIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showDeleteAllConfirm by remember { mutableStateOf(false) }

    var showManualDialog by remember { mutableStateOf(false) }
    var manualInput by remember { mutableStateOf("") }

    var showSubDialog by remember { mutableStateOf(false) }
    var subTitle by remember { mutableStateOf("") }
    var subUrl by remember { mutableStateOf("") }

    var showDirectFetchDialog by remember { mutableStateOf(false) }
    var directFetchingProto by remember { mutableStateOf<String?>(null) }

    var qrServer by remember { mutableStateOf<ServerNode?>(null) }
    var exportJsonModal by remember { mutableStateOf<Pair<String, String>?>(null) }
    var editingServer by remember { mutableStateOf<ServerNode?>(null) }
    var editName by remember { mutableStateOf("") }
    var editRawConfig by remember { mutableStateOf("") }

    val protocols = listOf("ALL", "VLESS", "VMESS", "TROJAN", "HYSTERIA2", "TUIC", "SHADOWSOCKS", "WIREGUARD", "OPENVPN", "AETHER", "STORMDNS", "MASTERDNS", "VAYDNS", "SLIPSTREAM", "DNSTT", "FIREFOXVPN", "OPERAVPN", "SERVERLESS", "SSH")
    val groups = remember(servers) { listOf("ALL") + servers.map { it.groupName.ifBlank { "Default" } }.distinct() }
    val filtered = remember(servers, query, protoFilter, groupFilter) {
        val q = query.trim().lowercase()
        servers.filter { n ->
            val pOk = protoFilter == "ALL" || n.protocol.equals(protoFilter, ignoreCase = true)
            val gOk = groupFilter == "ALL" || n.groupName.ifBlank { "Default" }.equals(groupFilter, ignoreCase = true)
            val qOk = q.isEmpty() || n.name.lowercase().contains(q) || n.address.lowercase().contains(q) || n.groupName.lowercase().contains(q)
            pOk && gOk && qOk
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Toolbar Card
        Sculpted3DCard(accent = p.accentCyan, padding = PaddingValues(14.dp)) {
            SectionHeaderRow(
                title = tr("مدیریت سرورها و اشتراک‌ها (${servers.size})", "Servers & Subscriptions (${servers.size})"),
                subtitle = tr("ورود کانفیگ، دریافت ۱-کلیک، پینگ ۳۲x موازی و تست واقعی HTTP 204", "Import configs, 1-click fetch, 32x parallel fast ping & real HTTP 204 test"),
                icon = Icons.Rounded.Dns,
                accent = p.accentCyan
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SculptedButton(
                    text = tr("افزودن از کلیپ‌بورد", "Import Clipboard"),
                    icon = Icons.Rounded.ContentPaste,
                    onClick = {
                        val txt = clipboard.getText()?.text.orEmpty()
                        val n = AppRepository.importConfigsFromText(txt, "Clipboard")
                        if (n > 0) DesktopToastManager.show("Imported $n server(s)")
                        else DesktopToastManager.show("Clipboard has no valid VPN URI / JSON", error = true)
                    }
                )
                SculptedButton(
                    text = tr("ورود دستی / JSON", "Manual URI / JSON"),
                    icon = Icons.Rounded.Add,
                    colorStart = p.accentAmethyst,
                    colorEnd = Color(0xFF6366F1),
                    onClick = { showManualDialog = true }
                )
                SculptedButton(
                    text = tr("اسکن QR صفحه نمایش", "Scan Screen QR"),
                    icon = Icons.Rounded.ScreenshotMonitor,
                    colorStart = Color(0xFF06B6D4),
                    colorEnd = Color(0xFF0284C7),
                    onClick = {
                        scope.launch {
                            val decoded = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                GeoAndQrUtils.scanQrFromScreen()
                            }
                            if (!decoded.isNullOrBlank()) {
                                val count = AppRepository.importConfigsFromText(decoded, "Screen QR")
                                if (count > 0) DesktopToastManager.show("Imported $count config(s) from Screen QR!")
                                else DesktopToastManager.show("QR found on screen, but not a valid VPN config", error = true)
                            } else {
                                DesktopToastManager.show("No QR code visible on screen", error = true)
                            }
                        }
                    }
                )
                SculptedButton(
                    text = tr("اسکن تصویر QR", "Import QR Image"),
                    icon = Icons.Rounded.QrCodeScanner,
                    colorStart = Color(0xFF0EA5E9),
                    colorEnd = Color(0xFF0284C7),
                    onClick = {
                        val fd = FileDialog(null as Frame?, "Select QR Code Image", FileDialog.LOAD)
                        fd.isVisible = true
                        if (fd.directory != null && fd.file != null) {
                            val decoded = GeoAndQrUtils.decodeQrFromFile(File(fd.directory, fd.file))
                            if (!decoded.isNullOrBlank()) {
                                val count = AppRepository.importConfigsFromText(decoded, "QR Import")
                                if (count > 0) DesktopToastManager.show("Imported $count config from QR image")
                                else DesktopToastManager.show("QR decoded, but not a valid VPN config", error = true)
                            } else {
                                DesktopToastManager.show("No QR code detected in image", error = true)
                            }
                        }
                    }
                )
                SculptedButton(
                    text = tr("لینک سابسکریپشن", "Add Subscription"),
                    icon = Icons.Rounded.Link,
                    colorStart = p.emerald,
                    colorEnd = Color(0xFF059669),
                    onClick = { showSubDialog = true }
                )
                SculptedButton(
                    text = tr("دریافت ۱-کلیک", "1-Click Fetch"),
                    icon = Icons.Rounded.CloudDownload,
                    colorStart = Color(0xFF14B8A6),
                    colorEnd = Color(0xFF0284C7),
                    onClick = { showDirectFetchDialog = true }
                )
                SculptedButton(
                    text = if (isBusy && pingProgressText.isNotBlank()) pingProgressText else tr("پینگ سریع همه (32x)", "Fast Ping All (32x)"),
                    icon = Icons.Rounded.Speed,
                    loading = isBusy,
                    onClick = {
                        if (!isBusy && !isRealTesting && servers.isNotEmpty()) {
                            isBusy = true
                            pingProgressText = "0/${servers.size}"
                            scope.launch {
                                PingAndSpeedTester.pingAllServersBatch(servers, concurrency = 32) { done, total ->
                                    pingProgressText = "$done/$total"
                                }
                                AppRepository.sortServersByPing()
                                isBusy = false
                                pingProgressText = ""
                                DesktopToastManager.show("Fast-pinged & sorted ${servers.size} servers")
                            }
                        }
                    }
                )
                SculptedButton(
                    text = if (isRealTesting && pingProgressText.isNotBlank()) "Real $pingProgressText" else tr("تست کانکشن واقعی (HTTP 204)", "Real Connection Test"),
                    icon = Icons.Rounded.NetworkCheck,
                    loading = isRealTesting,
                    colorStart = p.emerald,
                    colorEnd = p.accentCyan,
                    onClick = {
                        if (!isBusy && !isRealTesting && filtered.isNotEmpty()) {
                            isRealTesting = true
                            val targets = filtered.toList()
                            pingProgressText = "0/${targets.size}"
                            scope.launch {
                                PingAndSpeedTester.testRealConnectionBatch(targets, concurrency = 6) { done, total ->
                                    pingProgressText = "$done/$total"
                                }
                                AppRepository.sortServersByPing()
                                isRealTesting = false
                                pingProgressText = ""
                                val alive = AppRepository.servers.value.count { it.pingMs > 0 }
                                DesktopToastManager.show("Real HTTP 204 test complete: $alive working server(s)")
                            }
                        }
                    }
                )
                SculptedButton(
                    text = tr("پاکسازی تکراری و خراب", "Clean Dead/Dups"),
                    icon = Icons.Rounded.CleaningServices,
                    colorStart = Color(0xFF64748B),
                    colorEnd = Color(0xFF475569),
                    onClick = {
                        val d1 = AppRepository.deduplicateServers()
                        val d2 = AppRepository.deleteDeadServers()
                        DesktopToastManager.show("Removed $d1 duplicates and $d2 unreachable nodes")
                    }
                )
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(tr("فیلتر سرورها...", "Filter servers..."), fontSize = 12.sp) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.width(260.dp)
                )
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    protocols.forEach { pr ->
                        SculptedChip(
                            label = pr,
                            selected = protoFilter == pr,
                            onClick = { protoFilter = pr }
                        )
                    }
                }
            }
        }

        // Subscriptions Bar (with Select All + Batch Update Selected + Horizontal Scrollbar)
        if (subs.isNotEmpty()) {
            val allSubsSelected = subs.isNotEmpty() && subs.all { selectedSubIds.contains(it.id) }
            val subsScrollState = rememberScrollState()
            Sculpted3DCard(accent = p.emerald, padding = PaddingValues(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(subsScrollState),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                    SectionIconBadge(icon = Icons.Rounded.Link, accent = p.emerald, size = 28.dp, iconSize = 16.dp)
                    Text(tr("اشتراک‌ها (${subs.size}):", "Subscriptions (${subs.size}):"), color = p.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    SculptedChip(
                        label = if (allSubsSelected) tr("لغو انتخاب همه", "Deselect All") else tr("انتخاب همه", "Select All"),
                        selected = allSubsSelected,
                        accent = p.emerald,
                        onClick = {
                            selectedSubIds = if (allSubsSelected) emptySet() else subs.map { it.id }.toSet()
                        }
                    )
                    SculptedButton(
                        text = if (selectedSubIds.isNotEmpty()) {
                            tr("آپدیت انتخاب‌شده‌ها (${selectedSubIds.size})", "Update Selected (${selectedSubIds.size})")
                        } else {
                            tr("آپدیت همه اشتراک‌ها", "Update All Subs")
                        },
                        icon = Icons.Rounded.Refresh,
                        height = 30.dp,
                        loading = isUpdatingSubs,
                        colorStart = p.emerald,
                        colorEnd = p.accentCyan,
                        onClick = {
                            if (!isUpdatingSubs) {
                                isUpdatingSubs = true
                                val targets = if (selectedSubIds.isNotEmpty()) subs.filter { it.id in selectedSubIds } else subs
                                scope.launch {
                                    val port = if (TunnelOrchestrator.isConnected) live.localSocksPort else 0
                                    var okCount = 0
                                    targets.forEach { sItem ->
                                        if (SubscriptionAndVipManager.refreshSubscription(sItem, port).success) okCount++
                                    }
                                    isUpdatingSubs = false
                                    DesktopToastManager.show("Updated $okCount / ${targets.size} subscription(s)")
                                }
                            }
                        }
                    )
                    if (selectedSubIds.isNotEmpty()) {
                        SculptedButton(
                            text = tr("حذف (${selectedSubIds.size})", "Delete (${selectedSubIds.size})"),
                            icon = Icons.Rounded.Delete,
                            height = 30.dp,
                            colorStart = p.danger,
                            colorEnd = Color(0xFFB91C1C),
                            onClick = {
                                val ids = selectedSubIds.toList()
                                ids.forEach { AppRepository.deleteSubscription(it) }
                                selectedSubIds = emptySet()
                                DesktopToastManager.show("Deleted ${ids.size} subscription(s)")
                            }
                        )
                    }
                    subs.forEach { sub ->
                        val isSubChecked = selectedSubIds.contains(sub.id)
                        SculptedWell(padding = PaddingValues(horizontal = 8.dp, vertical = 5.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Checkbox(
                                    checked = isSubChecked,
                                    onCheckedChange = { ck ->
                                        selectedSubIds = if (ck) selectedSubIds + sub.id else selectedSubIds - sub.id
                                    },
                                    colors = CheckboxDefaults.colors(checkedColor = p.emerald),
                                    modifier = Modifier.size(22.dp)
                                )
                                Column {
                                    Text("${sub.title} (${sub.nodeCount})", color = p.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    if (sub.userInfoSummary.isNotBlank()) {
                                        Text(sub.userInfoSummary, color = p.accentGold, fontSize = 10.sp)
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            val port = if (TunnelOrchestrator.isConnected) live.localSocksPort else 0
                                            val res = SubscriptionAndVipManager.refreshSubscription(sub, port)
                                            DesktopToastManager.show(res.message, error = !res.success)
                                        }
                                    },
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", tint = p.accentCyan, modifier = Modifier.size(16.dp))
                                }
                                IconButton(
                                    onClick = {
                                        selectedSubIds = selectedSubIds - sub.id
                                        AppRepository.deleteSubscription(sub.id)
                                    },
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = p.danger, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                    }
                    HorizontalScrollbar(
                        adapter = rememberScrollbarAdapter(subsScrollState),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Server List (with Select All, Delete All, Smooth Horizontal Scrollbars & Click-to-Ping on each row)
        Sculpted3DCard(accent = p.accentAmethyst, modifier = Modifier.weight(1f)) {
            val allFilteredSelected = filtered.isNotEmpty() && filtered.all { selectedServerIds.contains(it.id) }
            val controlsScrollState = rememberScrollState()
            val batchScrollState = rememberScrollState()

            Column(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Row 1: Select All + Groups + Sort (Ping / Name) + Delete All (with HorizontalScrollbar!)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(controlsScrollState),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SculptedChip(
                        label = if (allFilteredSelected) tr("لغو انتخاب همه (${filtered.size})", "Deselect All (${filtered.size})") else tr("انتخاب همه (${filtered.size})", "Select All (${filtered.size})"),
                        selected = allFilteredSelected,
                        accent = p.accentAmethyst,
                        onClick = {
                            selectedServerIds = if (allFilteredSelected) emptySet() else filtered.map { it.id }.toSet()
                        }
                    )
                    // Group Filter Tabs
                    if (groups.size > 2) {
                        groups.forEach { grp ->
                            SculptedChip(
                                label = if (grp == "ALL") tr("همه گروه‌ها", "All Groups") else grp,
                                selected = groupFilter == grp,
                                accent = p.accentCyan,
                                onClick = { groupFilter = grp }
                            )
                        }
                    }
                    // Quick Sorters (Ping & Name only — Sort Proto removed)
                    SculptedChip(
                        label = tr("مرتب: پینگ", "Sort: Ping"),
                        selected = false,
                        accent = p.emerald,
                        onClick = { AppRepository.sortServersByPing(); DesktopToastManager.show("Sorted by ping") }
                    )
                    SculptedChip(
                        label = tr("مرتب: نام", "Sort: Name"),
                        selected = false,
                        accent = p.accentGold,
                        onClick = { AppRepository.sortServersByName(); DesktopToastManager.show("Sorted by name") }
                    )
                    if (filtered.isNotEmpty()) {
                        SculptedButton(
                            text = tr("حذف همه (${filtered.size})", "Delete All (${filtered.size})"),
                            icon = Icons.Rounded.DeleteSweep,
                            height = 30.dp,
                            colorStart = p.danger,
                            colorEnd = Color(0xFF991B1B),
                            onClick = { showDeleteAllConfirm = true }
                        )
                    }
                }
                HorizontalScrollbar(
                    adapter = rememberScrollbarAdapter(controlsScrollState),
                    modifier = Modifier.fillMaxWidth()
                )

                // Row 2: Dedicated Highlighted Selection Actions Bar (ALWAYS visible & horizontally scrollable when items selected!)
                val chosenNodes = filtered.filter { it.id in selectedServerIds }
                if (chosenNodes.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(p.accentAmethyst.copy(alpha = 0.12f))
                            .border(0.9.dp, p.accentAmethyst.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(batchScrollState),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = tr("${chosenNodes.size} مورد انتخاب شد:", "${chosenNodes.size} Selected:"),
                                color = p.textPrimary,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            SculptedButton(
                                text = tr("پینگ انتخاب‌شده (${chosenNodes.size})", "Ping Selected (${chosenNodes.size})"),
                                icon = Icons.Rounded.Speed,
                                height = 30.dp,
                                loading = isBusy,
                                onClick = {
                                    if (!isBusy && chosenNodes.isNotEmpty()) {
                                        isBusy = true
                                        scope.launch {
                                            PingAndSpeedTester.pingAllServersBatch(chosenNodes, concurrency = 32)
                                            AppRepository.sortServersByPing()
                                            isBusy = false
                                            DesktopToastManager.show("Pinged ${chosenNodes.size} selected server(s)")
                                        }
                                    }
                                }
                            )
                            SculptedButton(
                                text = tr("کپی (${chosenNodes.count { !it.isExportProtected }})", "Copy (${chosenNodes.count { !it.isExportProtected }})"),
                                icon = Icons.Rounded.ContentCopy,
                                height = 30.dp,
                                colorStart = p.accentAmethyst,
                                colorEnd = p.accentCyan,
                                onClick = {
                                    val copiable = chosenNodes.filterNot { it.isExportProtected }
                                    if (copiable.isEmpty()) {
                                        DesktopToastManager.show(
                                            "Protected free configs cannot be copied",
                                            error = true
                                        )
                                    } else {
                                        clipboard.setText(AnnotatedString(copiable.joinToString("\n") { it.rawConfig }))
                                        val skipped = chosenNodes.size - copiable.size
                                        val note = if (skipped > 0) " ($skipped protected skipped)" else ""
                                        DesktopToastManager.show("Copied ${copiable.size} server URI(s)$note")
                                    }
                                }
                            )
                            SculptedButton(
                                text = tr("حذف انتخاب‌شده (${chosenNodes.size})", "Delete Selected (${chosenNodes.size})"),
                                icon = Icons.Rounded.Delete,
                                height = 30.dp,
                                colorStart = p.danger,
                                colorEnd = Color(0xFFB91C1C),
                                onClick = {
                                    val count = chosenNodes.size
                                    chosenNodes.forEach { AppRepository.deleteServer(it.id) }
                                    selectedServerIds = emptySet()
                                    DesktopToastManager.show("Deleted $count server(s)")
                                }
                            )
                            SculptedButton(
                                text = tr("حذف همه (${filtered.size})", "Delete All (${filtered.size})"),
                                icon = Icons.Rounded.DeleteSweep,
                                height = 30.dp,
                                colorStart = Color(0xFFDC2626),
                                colorEnd = Color(0xFF7F1D1D),
                                onClick = { showDeleteAllConfirm = true }
                            )
                            SculptedButton(
                                text = tr("لغو انتخاب", "Clear"),
                                icon = Icons.Rounded.Close,
                                height = 30.dp,
                                colorStart = Color(0xFF475569),
                                colorEnd = Color(0xFF334155),
                                onClick = { selectedServerIds = emptySet() }
                            )
                        }
                        HorizontalScrollbar(
                            adapter = rememberScrollbarAdapter(batchScrollState),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
            val serversListState = rememberLazyListState()
            Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = serversListState,
                modifier = Modifier.fillMaxSize().padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filtered, key = { it.id }) { node ->
                    val isSel = node.id == selectedId
                    val isChecked = selectedServerIds.contains(node.id)
                    val isNodePinging = pingingNodeIds.contains(node.id)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isSel) p.cardSelectedTop else p.wellBg)
                            .border(
                                width = if (isSel) 1.2.dp else 0.7.dp,
                                color = if (isSel) p.accentCyan else p.cardBorder.copy(alpha = 0.5f),
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable { AppRepository.selectServer(node.id) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Checkbox(
                            checked = isChecked,
                            onCheckedChange = { ck ->
                                selectedServerIds = if (ck) selectedServerIds + node.id else selectedServerIds - node.id
                            },
                            colors = CheckboxDefaults.colors(checkedColor = p.accentAmethyst),
                            modifier = Modifier.size(22.dp)
                        )
                        Text(GeoAndQrUtils.countryCodeToFlag(node.countryCode), fontSize = 19.sp)
                        ProtocolBadge(node.protocol)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(node.name, color = p.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                if (node.isExportProtected) {
                                    "${tr("کانفیگ محافظت‌شده", "Protected Config")}  •  ${node.groupName}"
                                } else {
                                    "${node.address}:${node.port}  •  ${node.groupName}"
                                },
                                color = p.textMuted,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        val pingCol = when {
                            isNodePinging -> p.accentCyan
                            node.pingMs in 1..180 -> p.emerald
                            node.pingMs in 181..420 -> p.accentGold
                            node.pingMs > 420 -> Color(0xFFF97316)
                            node.pingMs == -2 -> p.danger
                            else -> p.textMuted
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .width(72.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(pingCol.copy(alpha = 0.14f))
                                .border(0.75.dp, pingCol.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                                .clickable(enabled = !isNodePinging) {
                                    pingingNodeIds = pingingNodeIds + node.id
                                    scope.launch {
                                        val isAct = TunnelOrchestrator.isConnected && live.activeServer?.id == node.id
                                        val ms = if (isAct) {
                                            TunnelOrchestrator.retestActiveConnectionLatency().toInt()
                                        } else {
                                            val r = PingAndSpeedTester.pingSingleServer(node)
                                            AppRepository.updateServerPing(node.id, r)
                                            r
                                        }
                                        pingingNodeIds = pingingNodeIds - node.id
                                        DesktopToastManager.show(
                                            if (ms > 0) "${node.name}: ${ms} ms" else "${node.name}: Timeout",
                                            error = ms <= 0
                                        )
                                    }
                                }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = when {
                                    isNodePinging -> "..."
                                    node.pingMs > 0 -> "${node.pingMs} ms"
                                    node.pingMs == -2 -> "Timeout"
                                    else -> "Ping"
                                },
                                color = pingCol,
                                fontSize = 11.5.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        IconButton(
                            onClick = {
                                scope.launch {
                                    DesktopToastManager.show("Testing real connection for ${node.name}...")
                                    val ms = PingAndSpeedTester.testRealConnectionDelay(node)
                                    AppRepository.updateServerPing(node.id, ms)
                                    DesktopToastManager.show(
                                        if (ms > 0) "Real HTTP 204 OK: ${node.name} (${ms}ms)" else "Real connection failed: ${node.name}",
                                        error = ms <= 0
                                    )
                                }
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Rounded.NetworkCheck, contentDescription = "Real Connection Test", tint = p.accentCyan, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { TunnelOrchestrator.connect(node) }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = "Connect", tint = p.emerald, modifier = Modifier.size(20.dp))
                        }
                        if (node.isExportProtected) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(p.accentGold.copy(alpha = 0.14f))
                                    .border(0.75.dp, p.accentGold.copy(alpha = 0.45f), RoundedCornerShape(7.dp))
                                    .clickable {
                                        DesktopToastManager.show(
                                            "Protected free config cannot be copied or exported",
                                            error = true
                                        )
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Icon(Icons.Rounded.Lock, contentDescription = "Protected", tint = p.accentGold, modifier = Modifier.size(13.dp))
                                Text(tr("قفل‌شده", "Locked"), color = p.accentGold, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        } else {
                            IconButton(
                                onClick = {
                                    editingServer = node
                                    editName = node.name
                                    editRawConfig = node.rawConfig
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Rounded.Edit, contentDescription = "Edit", tint = p.accentAmethyst, modifier = Modifier.size(17.dp))
                            }
                            IconButton(
                                onClick = {
                                    val settings = AppRepository.settings.value
                                    val dec = SubscriptionAndVipManager.decryptVipPayload(node.rawConfig)
                                    val parsed = com.keepconnect.pro.parser.ConfigParser.parse(dec)
                                    val jsonText = runCatching {
                                        if (parsed != null && com.keepconnect.pro.parser.SingBoxConfigGenerator.shouldPreferSingBox(parsed)) {
                                            com.keepconnect.pro.parser.SingBoxConfigGenerator.generate(dec, settings)
                                        } else {
                                            com.keepconnect.pro.parser.XrayConfigGenerator.generate(dec, settings)
                                        }
                                    }.getOrElse { "// Direct / Native protocol (${node.protocol}):\n${node.rawConfig}" }
                                    exportJsonModal = node.name to jsonText
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Rounded.Code, contentDescription = "Export Core JSON", tint = p.emerald, modifier = Modifier.size(17.dp))
                            }
                            IconButton(onClick = { qrServer = node }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Rounded.QrCode2, contentDescription = "QR", tint = p.accentGold, modifier = Modifier.size(18.dp))
                            }
                            IconButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(node.rawConfig))
                                    DesktopToastManager.show("Copied config URI")
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy", tint = p.accentCyan, modifier = Modifier.size(17.dp))
                            }
                        }
                        IconButton(onClick = { AppRepository.deleteServer(node.id) }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = p.danger, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
            VerticalScrollbar(
                adapter = rememberScrollbarAdapter(serversListState),
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
            )
            }
        }
    }

    // Manual URI / JSON Import Dialog
    if (showManualDialog) {
        AlertDialog(
            onDismissRequest = { showManualDialog = false },
            title = { Text(tr("افزودن دستی کانفیگ", "Import Config URI / JSON / WireGuard")) },
            text = {
                OutlinedTextField(
                    value = manualInput,
                    onValueChange = { manualInput = it },
                    placeholder = { Text("vless://... | vmess://... | hy2://... | wg://... | vpn://... | JSON") },
                    minLines = 5,
                    maxLines = 9,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val count = AppRepository.importConfigsFromText(manualInput, "Manual")
                    if (count > 0) {
                        DesktopToastManager.show("Imported $count server(s)")
                        manualInput = ""
                        showManualDialog = false
                    } else {
                        DesktopToastManager.show("No valid configs detected", error = true)
                    }
                }) { Text(tr("ذخیره", "Import")) }
            },
            dismissButton = {
                TextButton(onClick = { showManualDialog = false }) { Text(tr("انصراف", "Cancel")) }
            }
        )
    }

    // Subscription Dialog
    if (showSubDialog) {
        AlertDialog(
            onDismissRequest = { showSubDialog = false },
            title = { Text(tr("افزودن لینک سابسکریپشن", "Add Subscription URL")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = subTitle,
                        onValueChange = { subTitle = it },
                        label = { Text(tr("نام اشتراک", "Title")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = subUrl,
                        onValueChange = { subUrl = it },
                        label = { Text("https://...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (subUrl.startsWith("http", ignoreCase = true)) {
                        val sub = SubscriptionSource(title = subTitle.ifBlank { "My Subscription" }, url = subUrl.trim())
                        AppRepository.addOrUpdateSubscription(sub)
                        showSubDialog = false
                        scope.launch {
                            val port = if (TunnelOrchestrator.isConnected) live.localSocksPort else 0
                            val res = SubscriptionAndVipManager.refreshSubscription(sub, port)
                            DesktopToastManager.show(res.message, error = !res.success)
                        }
                        subTitle = ""
                        subUrl = ""
                    } else {
                        DesktopToastManager.show("Enter a valid http(s) URL", error = true)
                    }
                }) { Text(tr("افزودن و آپدیت", "Add & Fetch")) }
            },
            dismissButton = { TextButton(onClick = { showSubDialog = false }) { Text(tr("انصراف", "Cancel")) } }
        )
    }

    // 1-Click Direct Server Fetch Modal (AmneziaWG • StormDNS • VLESS • OpenVPN)
    if (showDirectFetchDialog) {
        fun triggerDirectFetch(protoKey: String) {
            if (directFetchingProto != null) return
            directFetchingProto = protoKey
            scope.launch {
                val port = if (TunnelOrchestrator.isConnected) live.localSocksPort else 0
                val res = SubscriptionAndVipManager.fetchDirectFromDomain(
                    protoKey = protoKey,
                    activeSocksPort = port
                )
                directFetchingProto = null
                DesktopToastManager.show(res.message, error = !res.success)
                if (res.success) showDirectFetchDialog = false
            }
        }

        AlertDialog(
            onDismissRequest = { if (directFetchingProto == null) showDirectFetchDialog = false },
            title = {
                Text(
                    tr("دریافت ۱-کلیک کانفیگ (انتخاب پروتکل)", "1-Click Direct Config Fetch"),
                    fontWeight = FontWeight.Black,
                    fontSize = 16.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp), modifier = Modifier.fillMaxWidth()) {
                    SubscriptionAndVipManager.WORKER_PROTOCOLS.forEach { spec ->
                        SculptedButton(
                            text = if (directFetchingProto == spec.key) "${spec.title}..." else spec.title,
                            icon = Icons.Rounded.CloudDownload,
                            loading = directFetchingProto == spec.key,
                            colorStart = when (spec.key) {
                                "amneziawg" -> p.accentAmethyst
                                "stormdns" -> p.emerald
                                "vless" -> p.accentCyan
                                "openvpn" -> Color(0xFFEA580C)
                                else -> p.accentCyan
                            },
                            colorEnd = Color(0xFF0284C7),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { triggerDirectFetch(spec.key) }
                        )
                    }
                    SculptedButton(
                        text = if (directFetchingProto == "all") tr("در حال دریافت همه...", "Fetching All...") else tr("دریافت همه پروتکل‌ها (All)", "Fetch All Protocols"),
                        icon = Icons.Rounded.CloudDownload,
                        loading = directFetchingProto == "all",
                        colorStart = Color(0xFF10B981),
                        colorEnd = Color(0xFF0D9488),
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { triggerDirectFetch("all") }
                    )
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { if (directFetchingProto == null) showDirectFetchDialog = false }) { Text(tr("بستن", "Close")) }
            }
        )
    }

    // Edit Server Config Modal
    editingServer?.let { srv ->
        AlertDialog(
            onDismissRequest = { editingServer = null },
            title = { Text(tr("ویرایش سرور", "Edit Server Config")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = editName,
                        onValueChange = { editName = it },
                        label = { Text(tr("نام نمایشی سرور", "Display Name")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editRawConfig,
                        onValueChange = { editRawConfig = it },
                        label = { Text(tr("لینک کانفیگ یا JSON", "Raw URI / JSON")) },
                        minLines = 4,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val parsed = com.keepconnect.pro.parser.ConfigParser.parse(editRawConfig.trim())
                    if (parsed != null) {
                        AppRepository.addOrUpdateServer(
                            srv.copy(
                                name = editName.trim().ifBlank { parsed.name.ifBlank { srv.name } },
                                address = parsed.server,
                                port = parsed.port,
                                protocol = parsed.protocol.uppercase(),
                                rawConfig = editRawConfig.trim()
                            )
                        )
                        DesktopToastManager.show("Server updated")
                        editingServer = null
                    } else {
                        DesktopToastManager.show("Invalid config syntax", error = true)
                    }
                }) { Text(tr("ذخیره تغییرات", "Save")) }
            },
            dismissButton = { TextButton(onClick = { editingServer = null }) { Text(tr("انصراف", "Cancel")) } }
        )
    }

    // Export Core JSON Modal (Export Client Configuration)
    exportJsonModal?.let { (srvName, jsonStr) ->
        AlertDialog(
            onDismissRequest = { exportJsonModal = null },
            title = { Text(tr("خروجی JSON هسته — $srvName", "Export Core JSON — $srvName")) },
            text = {
                OutlinedTextField(
                    value = jsonStr,
                    onValueChange = {},
                    readOnly = true,
                    minLines = 10,
                    maxLines = 16,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(jsonStr))
                    DesktopToastManager.show("Copied full core JSON to clipboard")
                    exportJsonModal = null
                }) { Text(tr("کپی JSON", "Copy JSON")) }
            },
            dismissButton = { TextButton(onClick = { exportJsonModal = null }) { Text(tr("بستن", "Close")) } }
        )
    }

    // QR Share Modal
    qrServer?.let { srv ->
        AlertDialog(
            onDismissRequest = { qrServer = null },
            title = { Text(srv.name) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    QrCodePreviewBox(srv.rawConfig, size = 220.dp)
                    Spacer(Modifier.height(10.dp))
                    Text("${srv.protocol} • ${srv.address}:${srv.port}", fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(srv.rawConfig))
                    DesktopToastManager.show("Config copied")
                    qrServer = null
                }) { Text(tr("کپی لینک", "Copy URI")) }
            },
            dismissButton = { TextButton(onClick = { qrServer = null }) { Text(tr("بستن", "Close")) } }
        )
    }

    if (showDeleteAllConfirm) {
        val targetList = filtered.toList()
        AlertDialog(
            onDismissRequest = { showDeleteAllConfirm = false },
            title = { Text(tr("حذف همه سرورهای لیست؟", "Delete All Listed Servers?"), fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    tr(
                        "آیا مطمئن هستید که می‌خواهید ${targetList.size} سرور نمایش‌داده‌شده در این لیست را حذف کنید؟",
                        "Are you sure you want to permanently delete all ${targetList.size} server(s) currently shown in this list?"
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val count = targetList.size
                    targetList.forEach { AppRepository.deleteServer(it.id) }
                    selectedServerIds = emptySet()
                    showDeleteAllConfirm = false
                    DesktopToastManager.show("Deleted all $count server(s)")
                }) {
                    Text(tr("بله، حذف همه", "Yes, Delete All"), color = p.danger, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAllConfirm = false }) { Text(tr("انصراف", "Cancel")) }
            }
        )
    }
}
