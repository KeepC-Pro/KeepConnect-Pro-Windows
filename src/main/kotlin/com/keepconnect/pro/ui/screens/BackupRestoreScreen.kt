package com.keepconnect.pro.ui.screens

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.keepconnect.pro.platform.AppPaths
import com.keepconnect.pro.platform.GeoAndQrUtils
import com.keepconnect.pro.storage.AppRepository
import com.keepconnect.pro.storage.BackupPreviewResult
import com.keepconnect.pro.storage.BackupRestoreManager
import com.keepconnect.pro.storage.BackupSnapshotInfo
import com.keepconnect.pro.storage.RestoreMode
import com.keepconnect.pro.ui.components.DesktopToastManager
import com.keepconnect.pro.ui.components.Sculpted3DCard
import com.keepconnect.pro.ui.components.SculptedButton
import com.keepconnect.pro.ui.components.SculptedChip
import com.keepconnect.pro.ui.components.SculptedWell
import com.keepconnect.pro.ui.components.SectionHeaderRow
import com.keepconnect.pro.ui.theme.LocalKeepPalette
import com.keepconnect.pro.ui.theme.tr
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BackupRestoreScreen() {
    val p = LocalKeepPalette.current
    val servers by AppRepository.servers.collectAsState()
    val subs by AppRepository.subscriptions.collectAsState()
    val scrollState = rememberScrollState()
    val dateFmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US) }

    val exportableServerCount = remember(servers) { servers.count { !it.isExportProtected } }
    val protectedServerCount = remember(servers) { servers.count { it.isExportProtected } }

    // Export options
    var includeServers by remember { mutableStateOf(true) }
    var includeSubs by remember { mutableStateOf(true) }
    var includeSettings by remember { mutableStateOf(true) }
    var exportPassword by remember { mutableStateOf("") }

    // Import / Restore state
    var selectedRestoreFile by remember { mutableStateOf<File?>(null) }
    var restorePassword by remember { mutableStateOf("") }
    var restoreMode by remember { mutableStateOf(RestoreMode.MERGE) }
    var restoreSettingsFlag by remember { mutableStateOf(true) }
    var preview by remember { mutableStateOf<BackupPreviewResult?>(null) }

    // Local snapshots
    var snapshots by remember { mutableStateOf<List<BackupSnapshotInfo>>(BackupRestoreManager.listLocalSnapshots()) }

    fun refreshSnapshots() {
        snapshots = BackupRestoreManager.listLocalSnapshots()
    }

    fun inspectFile(f: File, pass: String) {
        selectedRestoreFile = f
        preview = BackupRestoreManager.inspectBackupFile(f, pass)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // ==================== HEADER SUMMARY ====================
            Sculpted3DCard(accent = p.accentCyan, padding = PaddingValues(16.dp)) {
                SectionHeaderRow(
                    title = tr("پشتیبان‌گیری و بازیابی (Backup & Restore)", "Backup & Restore Center"),
                    subtitle = tr(
                        "ذخیره و بازیابی کامل سرورهای شخصی، اشتراک‌ها و تمام تنظیمات برنامه با رمزنگاری اختیاری AES-256-GCM",
                        "Export & restore your personal servers, subscriptions, and all app settings with optional AES-256-GCM encryption"
                    ),
                    icon = Icons.Rounded.Backup,
                    accent = p.accentCyan,
                    trailing = {
                        SculptedButton(
                            text = tr("پوشه بکاپ‌ها", "Open Backups Folder"),
                            icon = Icons.Rounded.FolderOpen,
                            height = 36.dp,
                            colorStart = p.accentGold,
                            colorEnd = Color(0xFFD97706),
                            onClick = { runCatching { Desktop.getDesktop().open(AppPaths.backupsDir) } }
                        )
                    }
                )
            }

            // ==================== TWO-COLUMN EXPORT & RESTORE ====================
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // LEFT: EXPORT / CREATE BACKUP
                Sculpted3DCard(accent = p.emerald, modifier = Modifier.weight(1f), padding = PaddingValues(16.dp)) {
                    SectionHeaderRow(
                        title = tr("ایجاد نسخه پشتیبان (Backup)", "Create & Export Backup"),
                        subtitle = tr("خروجی فایل .kpcbackup یا اسنپ‌شات سریع محلی", "Export .kpcbackup file or save an instant local snapshot"),
                        icon = Icons.Rounded.FileUpload,
                        accent = p.emerald
                    )
                    Spacer(Modifier.height(12.dp))

                    // Live data inventory
                    SculptedWell(padding = PaddingValues(12.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            BackupToggleRow(
                                label = tr(
                                    "سرورهای کاربری ($exportableServerCount سرور قابل بکاپ)",
                                    "User Servers ($exportableServerCount exportable)"
                                ),
                                checked = includeServers,
                                onCheckedChange = { includeServers = it }
                            )
                            if (protectedServerCount > 0) {
                                Text(
                                    text = tr(
                                        "• $protectedServerCount کانفیگ رایگان محافظت‌شده جهت حفظ امنیت در فایل خروجی قرار نمی‌گیرند.",
                                        "• $protectedServerCount protected free config(s) are excluded for security."
                                    ),
                                    color = p.textMuted,
                                    fontSize = 10.5.sp,
                                    modifier = Modifier.padding(start = 32.dp)
                                )
                            }
                            BackupToggleRow(
                                label = tr("لینک‌های اشتراک (${subs.size} اشتراک)", "Subscriptions (${subs.size} links)"),
                                checked = includeSubs,
                                onCheckedChange = { includeSubs = it }
                            )
                            BackupToggleRow(
                                label = tr("تمام تنظیمات برنامه، DNS، Fragment و روتینگ", "All App Settings, DNS, Fragment & Routing"),
                                checked = includeSettings,
                                onCheckedChange = { includeSettings = it }
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    OutlinedTextField(
                        value = exportPassword,
                        onValueChange = { exportPassword = it },
                        label = { Text(tr("رمز عبور رمزنگاری AES-256 (اختیاری)", "AES-256 Encryption Password (Optional)"), fontSize = 11.5.sp) },
                        placeholder = { Text(tr("خالی = بکاپ JSON استاندارد", "Leave empty for standard JSON backup"), fontSize = 11.sp) },
                        leadingIcon = {
                            Icon(
                                if (exportPassword.isNotBlank()) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                                contentDescription = null,
                                tint = if (exportPassword.isNotBlank()) p.emerald else p.textMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(14.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        SculptedButton(
                            text = tr("ذخیره فایل بکاپ...", "Export to File..."),
                            icon = Icons.Rounded.Save,
                            height = 40.dp,
                            colorStart = p.emerald,
                            colorEnd = Color(0xFF059669),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val fd = FileDialog(null as Frame?, "Save KeepConnect Pro Backup", FileDialog.SAVE)
                                val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                                fd.file = "KeepConnectPro_Backup_$stamp.kpcbackup"
                                fd.isVisible = true
                                val dir = fd.directory
                                val name = fd.file
                                if (dir != null && name != null) {
                                    val target = File(dir, if (name.endsWith(".kpcbackup", true) || name.endsWith(".json", true)) name else "$name.kpcbackup")
                                    val res = BackupRestoreManager.exportToFile(
                                        targetFile = target,
                                        password = exportPassword,
                                        includeServers = includeServers,
                                        includeSubscriptions = includeSubs,
                                        includeSettings = includeSettings
                                    )
                                    DesktopToastManager.show(res.message, error = !res.ok)
                                }
                            }
                        )
                        SculptedButton(
                            text = tr("اسنپ‌شات سریع محلی", "Quick Snapshot"),
                            icon = Icons.Rounded.Backup,
                            height = 40.dp,
                            colorStart = p.accentCyan,
                            colorEnd = Color(0xFF0284C7),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val res = BackupRestoreManager.createLocalSnapshot("manual", exportPassword)
                                refreshSnapshots()
                                DesktopToastManager.show(res.message, error = !res.ok)
                            }
                        )
                    }
                }

                // RIGHT: IMPORT / RESTORE BACKUP
                Sculpted3DCard(accent = p.accentAmethyst, modifier = Modifier.weight(1f), padding = PaddingValues(16.dp)) {
                    SectionHeaderRow(
                        title = tr("بازیابی از نسخه پشتیبان (Restore)", "Import & Restore Backup"),
                        subtitle = tr("انتخاب فایل .kpcbackup یا .json همراه با پیش‌نمایش قبل از اعمال", "Pick a .kpcbackup / .json file with live preview before applying"),
                        icon = Icons.Rounded.FileDownload,
                        accent = p.accentAmethyst
                    )
                    Spacer(Modifier.height(12.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        SculptedButton(
                            text = tr("انتخاب فایل بکاپ...", "Browse Backup File..."),
                            icon = Icons.Rounded.FolderOpen,
                            height = 38.dp,
                            colorStart = p.accentAmethyst,
                            colorEnd = Color(0xFF4F46E5),
                            onClick = {
                                val fd = FileDialog(null as Frame?, "Select KeepConnect Pro Backup", FileDialog.LOAD)
                                fd.isVisible = true
                                val dir = fd.directory
                                val name = fd.file
                                if (dir != null && name != null) {
                                    inspectFile(File(dir, name), restorePassword)
                                }
                            }
                        )
                        Text(
                            text = selectedRestoreFile?.name ?: tr("هیچ فایلی انتخاب نشده", "No file selected"),
                            color = if (selectedRestoreFile != null) p.textPrimary else p.textMuted,
                            fontSize = 11.5.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = restorePassword,
                            onValueChange = {
                                restorePassword = it
                                selectedRestoreFile?.let { f -> inspectFile(f, it) }
                            },
                            label = { Text(tr("رمز عبور فایل (در صورت رمزنگاری)", "Backup Password (if encrypted)"), fontSize = 11.sp) },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    // Restore Mode Toggle + Restore Settings checkbox
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SculptedChip(
                                label = tr("ادغام با فعلی (Merge)", "Merge"),
                                selected = restoreMode == RestoreMode.MERGE,
                                accent = p.emerald,
                                onClick = { restoreMode = RestoreMode.MERGE }
                            )
                            SculptedChip(
                                label = tr("جایگزینی کامل (Replace)", "Replace All"),
                                selected = restoreMode == RestoreMode.REPLACE,
                                accent = p.accentGold,
                                onClick = { restoreMode = RestoreMode.REPLACE }
                            )
                        }
                        BackupToggleRow(
                            label = tr("بازیابی تنظیمات", "Restore Settings"),
                            checked = restoreSettingsFlag,
                            onCheckedChange = { restoreSettingsFlag = it }
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    // Live Preview Box
                    val pv = preview
                    if (pv != null) {
                        SculptedWell(padding = PaddingValues(11.dp)) {
                            if (pv.ok) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = p.emerald, modifier = Modifier.size(16.dp))
                                        Text(
                                            text = tr("فایل بکاپ معتبر و آماده بازیابی است", "Valid Backup Ready to Restore"),
                                            color = p.emerald,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Text(
                                        text = "Servers: ${pv.serverCount}  •  Subs: ${pv.subscriptionCount}  •  Settings: ${if (pv.hasSettings) "Yes" else "No"}  •  ${if (pv.isEncrypted) "AES-256" else "JSON"}",
                                        color = p.textPrimary,
                                        fontSize = 11.2.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                    Text(
                                        text = "Created: ${dateFmt.format(Date(pv.createdAtMs))}  •  v${pv.appVersion}",
                                        color = p.textMuted,
                                        fontSize = 10.5.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            } else {
                                Text(
                                    text = pv.error,
                                    color = if (pv.needsPassword) p.accentGold else p.danger,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }

                    SculptedButton(
                        text = tr("شروع بازیابی اکنون (با بکاپ ایمنی خودکار)", "Restore Now (Auto Safety Snapshot)"),
                        icon = Icons.Rounded.Restore,
                        height = 40.dp,
                        colorStart = p.accentAmethyst,
                        colorEnd = p.accentCyan,
                        enabled = selectedRestoreFile != null && preview?.ok == true,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            val f = selectedRestoreFile ?: return@SculptedButton
                            val res = BackupRestoreManager.restoreFromFile(
                                file = f,
                                password = restorePassword,
                                mode = restoreMode,
                                restoreSettings = restoreSettingsFlag,
                                createSafetySnapshot = true
                            )
                            refreshSnapshots()
                            DesktopToastManager.show(res.message, error = !res.ok)
                        }
                    )
                }
            }

            // ==================== LOCAL QUICK SNAPSHOTS ====================
            Sculpted3DCard(accent = p.accentGold, padding = PaddingValues(16.dp)) {
                SectionHeaderRow(
                    title = tr("اسنپ‌شات‌های محلی ذخیره‌شده (${snapshots.size})", "Local Quick Snapshots (${snapshots.size})"),
                    subtitle = tr(
                        "بکاپ‌های خودکار قبل از بازیابی و اسنپ‌شات‌های دستی ذخیره شده در حافظه سیستم",
                        "Automatic pre-restore safety backups & manual snapshots stored locally"
                    ),
                    icon = Icons.Rounded.History,
                    accent = p.accentGold,
                    trailing = {
                        IconButton(onClick = { refreshSnapshots() }) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", tint = p.accentCyan)
                        }
                    }
                )
                Spacer(Modifier.height(10.dp))

                if (snapshots.isEmpty()) {
                    SculptedWell(padding = PaddingValues(14.dp)) {
                        Text(
                            text = tr("هنوز اسنپ‌شات محلی ساخته نشده است. دکمه «اسنپ‌شات سریع محلی» را بزنید.", "No local snapshots yet. Click 'Quick Snapshot' above to create one."),
                            color = p.textMuted,
                            fontSize = 12.sp
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        snapshots.forEach { snap ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(p.wellBg)
                                    .border(0.8.dp, p.cardBorder.copy(0.45f), RoundedCornerShape(11.dp))
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (snap.isEncrypted) Icons.Rounded.Lock else Icons.Rounded.Backup,
                                    contentDescription = null,
                                    tint = if (snap.isEncrypted) p.accentGold else p.accentCyan,
                                    modifier = Modifier.size(19.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = snap.name,
                                        color = p.textPrimary,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${dateFmt.format(Date(snap.modifiedMs))}  •  ${GeoAndQrUtils.formatBytes(snap.sizeBytes)}  •  ${if (snap.isEncrypted) "AES-256 Encrypted" else "Standard JSON"}",
                                        color = p.textMuted,
                                        fontSize = 10.5.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                                SculptedButton(
                                    text = tr("بارگذاری", "Load"),
                                    icon = Icons.Rounded.Restore,
                                    height = 32.dp,
                                    colorStart = p.emerald,
                                    colorEnd = Color(0xFF059669),
                                    onClick = {
                                        inspectFile(snap.file, restorePassword)
                                        DesktopToastManager.show("Loaded ${snap.name} into Restore preview")
                                    }
                                )
                                IconButton(
                                    onClick = {
                                        if (BackupRestoreManager.deleteLocalSnapshot(snap.file)) {
                                            if (selectedRestoreFile == snap.file) {
                                                selectedRestoreFile = null
                                                preview = null
                                            }
                                            refreshSnapshots()
                                            DesktopToastManager.show("Deleted snapshot ${snap.name}")
                                        }
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = p.danger, modifier = Modifier.size(17.dp))
                                }
                            }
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
private fun BackupToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val p = LocalKeepPalette.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = CheckboxDefaults.colors(checkedColor = p.emerald),
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = label,
            color = p.textPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        )
    }
}
