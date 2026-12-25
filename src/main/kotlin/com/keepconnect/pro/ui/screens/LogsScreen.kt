package com.keepconnect.pro.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.keepconnect.pro.platform.AppLogger
import com.keepconnect.pro.platform.AppPaths
import com.keepconnect.pro.platform.LogLevel
import com.keepconnect.pro.ui.components.DesktopToastManager
import com.keepconnect.pro.ui.components.Sculpted3DCard
import com.keepconnect.pro.ui.components.SculptedButton
import com.keepconnect.pro.ui.components.SculptedChip
import com.keepconnect.pro.ui.components.SculptedWell
import com.keepconnect.pro.ui.components.SectionIconBadge
import com.keepconnect.pro.ui.theme.LocalKeepPalette
import com.keepconnect.pro.ui.theme.tr
import java.awt.Desktop

@Composable
fun LogsScreen() {
    val p = LocalKeepPalette.current
    val clipboard = LocalClipboardManager.current
    val logs by AppLogger.entries.collectAsState()

    var searchQuery by remember { mutableStateOf("") }
    var levelFilter by remember { mutableStateOf<LogLevel?>(null) }
    var autoScroll by remember { mutableStateOf(true) }
    val listState = rememberLazyListState()

    val filteredLogs = remember(logs, searchQuery, levelFilter) {
        val q = searchQuery.trim().lowercase()
        logs.filter { entry ->
            val levelOk = levelFilter == null || entry.level == levelFilter
            val queryOk = q.isEmpty() ||
                entry.tag.lowercase().contains(q) ||
                entry.message.lowercase().contains(q)
            levelOk && queryOk
        }
    }

    LaunchedEffect(filteredLogs.size, autoScroll) {
        if (autoScroll && filteredLogs.isNotEmpty()) {
            listState.scrollToItem(filteredLogs.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Toolbar Card
        Sculpted3DCard(accent = p.accentAmethyst, padding = PaddingValues(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SectionIconBadge(icon = Icons.AutoMirrored.Rounded.Article, accent = p.accentAmethyst, size = 36.dp, iconSize = 20.dp)
                    Column {
                        Text(
                            text = tr("گزارش‌ها و لاگ زنده برنامه", "Live Application & Core Logs"),
                            color = p.textPrimary,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Black
                        )
                        Text(
                            text = tr(
                                "نمایش ${filteredLogs.size} از ${logs.size} رویداد ثبت‌شده",
                                "Showing ${filteredLogs.size} of ${logs.size} log entries"
                            ),
                            color = p.textMuted,
                            fontSize = 11.5.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SculptedButton(
                        text = tr("کپی لاگ‌ها", "Copy Logs"),
                        icon = Icons.Rounded.ContentCopy,
                        height = 36.dp,
                        onClick = {
                            val txt = filteredLogs.joinToString("\n") { it.formattedLine() }
                            clipboard.setText(AnnotatedString(txt))
                            DesktopToastManager.show("Copied ${filteredLogs.size} log lines")
                        }
                    )
                    SculptedButton(
                        text = tr("پوشه لاگ", "Open Log Folder"),
                        icon = Icons.Rounded.FolderOpen,
                        height = 36.dp,
                        colorStart = p.accentGold,
                        colorEnd = Color(0xFFD97706),
                        onClick = { runCatching { Desktop.getDesktop().open(AppPaths.logsDir) } }
                    )
                    SculptedButton(
                        text = tr("پاکسازی", "Clear"),
                        icon = Icons.Rounded.DeleteSweep,
                        height = 36.dp,
                        colorStart = p.danger,
                        colorEnd = Color(0xFFB91C1C),
                        onClick = {
                            AppLogger.clear()
                            DesktopToastManager.show("Logs cleared")
                        }
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(tr("جستجو در لاگ‌ها...", "Filter logs by tag or message..."), fontSize = 12.sp) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.width(280.dp)
                )
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SculptedChip("ALL", levelFilter == null, { levelFilter = null })
                    SculptedChip("CORE", levelFilter == LogLevel.CORE, { levelFilter = LogLevel.CORE }, accent = p.accentCyan)
                    SculptedChip("INFO", levelFilter == LogLevel.INFO, { levelFilter = LogLevel.INFO })
                    SculptedChip("SUCCESS", levelFilter == LogLevel.SUCCESS, { levelFilter = LogLevel.SUCCESS }, accent = p.emerald)
                    SculptedChip("WARN", levelFilter == LogLevel.WARN, { levelFilter = LogLevel.WARN }, accent = p.accentGold)
                    SculptedChip("ERROR", levelFilter == LogLevel.ERROR, { levelFilter = LogLevel.ERROR }, accent = p.danger)
                }
                SculptedChip(
                    label = tr("اسکرول خودکار", "Auto-Scroll"),
                    selected = autoScroll,
                    accent = p.emerald,
                    onClick = { autoScroll = !autoScroll }
                )
            }
        }

        // Full-Screen Live Log Viewer
        Sculpted3DCard(
            accent = p.accentAmethyst,
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            SculptedWell(
                modifier = Modifier.fillMaxSize(),
                padding = PaddingValues(12.dp)
            ) {
                if (filteredLogs.isEmpty()) {
                    Text(
                        text = tr("هیچ لاگی با این فیلتر یافت نشد.", "No log entries match the current filter."),
                        color = p.textMuted,
                        fontSize = 12.5.sp
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        items(filteredLogs, key = { it.id }) { entry ->
                            val col = when (entry.level) {
                                LogLevel.SUCCESS -> p.emerald
                                LogLevel.WARN -> p.accentGold
                                LogLevel.ERROR -> p.danger
                                LogLevel.CORE -> p.accentCyan
                                LogLevel.INFO -> p.textPrimary
                            }
                            Text(
                                text = entry.formattedLine(),
                                color = col,
                                fontSize = 11.5.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }
        }
    }
}
