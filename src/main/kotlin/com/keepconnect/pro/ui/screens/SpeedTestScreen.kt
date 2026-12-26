package com.keepconnect.pro.ui.screens

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.keepconnect.pro.engine.TunnelOrchestrator
import com.keepconnect.pro.model.ConnectionStatus
import com.keepconnect.pro.scanner.PingAndSpeedTester
import com.keepconnect.pro.scanner.SpeedTestPhase
import com.keepconnect.pro.ui.components.CountryFlagIcon
import com.keepconnect.pro.ui.components.DesktopToastManager
import com.keepconnect.pro.ui.components.Sculpted3DCard
import com.keepconnect.pro.ui.components.SculptedButton
import com.keepconnect.pro.ui.components.SculptedChip
import com.keepconnect.pro.ui.components.SculptedWell
import com.keepconnect.pro.ui.components.SectionHeaderRow
import com.keepconnect.pro.ui.components.SpeedometerGauge3D
import com.keepconnect.pro.ui.theme.LocalKeepPalette
import com.keepconnect.pro.ui.theme.tr
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SpeedTestScreen() {
    val p = LocalKeepPalette.current
    val scope = rememberCoroutineScope()
    val state by PingAndSpeedTester.speedState.collectAsState()
    val history by PingAndSpeedTester.speedHistory.collectAsState()
    val live by TunnelOrchestrator.liveState.collectAsState()
    val directIsp by TunnelOrchestrator.directIsp.collectAsState()

    var viaTunnel by remember { mutableStateOf(true) }
    val scrollState = rememberScrollState()
    val isConnected = live.status == ConnectionStatus.CONNECTED
    val running = state.phase in setOf(SpeedTestPhase.PING, SpeedTestPhase.DOWNLOAD, SpeedTestPhase.UPLOAD)
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    val directFallbackMsg = tr("VPN متصل نیست — تست روی اینترنت مستقیم اجرا می‌شود", "VPN not connected — running on Direct ISP")

    val activeRouteLabel = if (viaTunnel && isConnected) {
        live.activeServer?.name ?: live.exitLocation.ifBlank { "Active VPN Tunnel" }
    } else {
        directIsp.directIsp.ifBlank { tr("اینترنت مستقیم (بدون VPN)", "Direct ISP Connection") }
    }
    val activeRouteCc = if (viaTunnel && isConnected) {
        live.exitCountryCode.ifBlank { live.activeServer?.countryCode.orEmpty() }
    } else {
        directIsp.directCountryCode
    }
    val activeRouteIp = if (viaTunnel && isConnected) {
        live.exitIp.ifBlank { "127.0.0.1:${live.localSocksPort}" }
    } else {
        directIsp.directIp.ifBlank { "--" }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // ==================== TOP CONTROL HEADER ====================
            Sculpted3DCard(accent = p.accentCyan, padding = PaddingValues(16.dp)) {
                SectionHeaderRow(
                    title = tr("تست سرعت حرفه‌ای شبکه (Speed Test Pro)", "Speed Test Pro — Multi-Stream Benchmark"),
                    subtitle = tr(
                        "اندازه‌گیری دقیق پینگ، جیتر، سرعت دانلود ۴-کاناله و آپلود ۲-کاناله از طریق تونل VPN یا اینترنت مستقیم",
                        "Authentic 4-stream Download, 2-stream Upload, Ping & Jitter benchmark over VPN Tunnel or Direct ISP"
                    ),
                    icon = Icons.Rounded.Speed,
                    accent = p.accentCyan,
                    trailing = {
                        SculptedButton(
                            text = if (running) tr("توقف تست", "Stop Test") else tr("شروع تست سرعت", "Start Speed Test"),
                            icon = if (running) Icons.Rounded.Stop else Icons.Rounded.Speed,
                            height = 40.dp,
                            colorStart = if (running) p.danger else p.accentCyan,
                            colorEnd = if (running) Color(0xFFB91C1C) else p.emerald,
                            onClick = {
                                if (running) {
                                    PingAndSpeedTester.cancelSpeedTest()
                                } else {
                                    if (viaTunnel && !TunnelOrchestrator.isConnected) {
                                        DesktopToastManager.show(directFallbackMsg)
                                    }
                                    scope.launch {
                                        val port = if (TunnelOrchestrator.isConnected) live.localSocksPort else 0
                                        PingAndSpeedTester.runSpeedTest(viaTunnel = viaTunnel, activeSocksPort = port)
                                    }
                                }
                            }
                        )
                    }
                )

                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SculptedChip(
                            label = tr("از طریق تونل VPN", "Via VPN Tunnel"),
                            selected = viaTunnel,
                            accent = p.emerald,
                            onClick = { viaTunnel = true }
                        )
                        SculptedChip(
                            label = tr("اینترنت مستقیم (ISP)", "Direct ISP"),
                            selected = !viaTunnel,
                            accent = p.accentGold,
                            onClick = { viaTunnel = false }
                        )
                    }

                    // Active Route / ISP Badge with Real Country Flag
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(p.wellBg)
                            .border(0.85.dp, p.cardBorder.copy(0.6f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (viaTunnel && isConnected) p.emerald else p.accentGold)
                        )
                        CountryFlagIcon(countryCode = activeRouteCc, width = 20.dp, height = 14.dp, cornerRadius = 3.dp)
                        Text(
                            text = activeRouteLabel,
                            color = p.textPrimary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = activeRouteIp,
                            color = p.accentCyan,
                            fontSize = 10.8.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }

            // ==================== MAIN GAUGE + LIVE METRICS + WAVEFORM ====================
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // LEFT: 3D Speedometer + Grade Pill + Progress
                Sculpted3DCard(
                    accent = when (state.phase) {
                        SpeedTestPhase.DOWNLOAD -> p.accentCyan
                        SpeedTestPhase.UPLOAD -> p.accentAmethyst
                        SpeedTestPhase.DONE -> p.emerald
                        SpeedTestPhase.ERROR -> p.danger
                        else -> p.accentCyan
                    },
                    modifier = Modifier.weight(1.05f),
                    padding = PaddingValues(18.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        SpeedometerGauge3D(
                            mbps = if (state.phase == SpeedTestPhase.UPLOAD) state.uploadMbps else state.currentMbps,
                            label = when (state.phase) {
                                SpeedTestPhase.PING -> "PING"
                                SpeedTestPhase.DOWNLOAD -> "DOWNLOAD"
                                SpeedTestPhase.UPLOAD -> "UPLOAD"
                                SpeedTestPhase.DONE -> "GRADE ${state.grade}"
                                SpeedTestPhase.ERROR -> "ERROR"
                                SpeedTestPhase.IDLE -> "READY"
                            }
                        )

                        LinearProgressIndicator(
                            progress = { state.progress },
                            color = when (state.phase) {
                                SpeedTestPhase.UPLOAD -> p.accentAmethyst
                                SpeedTestPhase.DONE -> p.emerald
                                SpeedTestPhase.ERROR -> p.danger
                                else -> p.accentCyan
                            },
                            trackColor = p.wellBg,
                            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = state.message.ifBlank { tr("آماده برای شروع تست سرعت", "Ready to run multi-stream speed test") },
                                color = if (state.phase == SpeedTestPhase.ERROR) p.danger else p.textMuted,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                            if (state.grade != "-") {
                                val gradeCol = when (state.grade) {
                                    "S+", "A" -> p.emerald
                                    "B" -> p.accentCyan
                                    "C" -> p.accentGold
                                    else -> p.danger
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(gradeCol.copy(alpha = 0.16f))
                                        .border(0.9.dp, gradeCol.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = "GRADE ${state.grade}",
                                        color = gradeCol,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Black,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }
                        }
                    }
                }

                // RIGHT: 4 KPI Metric Cards + Live Speed Curve
                Column(
                    modifier = Modifier.weight(0.95f),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        SpeedKpiTile(
                            title = tr("پینگ (Ping)", "Ping"),
                            value = if (state.pingMs > 0) "${state.pingMs}" else "--",
                            unit = "ms",
                            icon = Icons.Rounded.NetworkCheck,
                            accent = p.emerald,
                            modifier = Modifier.weight(1f)
                        )
                        SpeedKpiTile(
                            title = tr("جیتر (Jitter)", "Jitter"),
                            value = if (state.jitterMs >= 0) "${state.jitterMs}" else "--",
                            unit = "ms",
                            icon = Icons.Rounded.Timer,
                            accent = p.accentGold,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        SpeedKpiTile(
                            title = tr("سرعت دانلود (4x)", "Download (4x)"),
                            value = String.format(Locale.US, "%.2f", state.downloadMbps),
                            unit = "Mbps",
                            icon = Icons.Rounded.ArrowDownward,
                            accent = p.accentCyan,
                            modifier = Modifier.weight(1f)
                        )
                        SpeedKpiTile(
                            title = tr("سرعت آپلود (2x)", "Upload (2x)"),
                            value = String.format(Locale.US, "%.2f", state.uploadMbps),
                            unit = "Mbps",
                            icon = Icons.Rounded.ArrowUpward,
                            accent = p.accentAmethyst,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Real-Time Throughput Curve Card
                    Sculpted3DCard(accent = p.accentCyan, padding = PaddingValues(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                Icon(Icons.Rounded.ShowChart, contentDescription = null, tint = p.accentCyan, modifier = Modifier.size(16.dp))
                                Text(
                                    text = tr("نمودار زنده پایداری سرعت", "Live Throughput Stability Curve"),
                                    color = p.textPrimary,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            val peak = state.speedSamples.maxOrNull() ?: 0.0
                            Text(
                                text = "Peak: ${String.format(Locale.US, "%.1f", peak)} Mbps",
                                color = p.accentCyan,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        SpeedWaveformCanvas(
                            samples = state.speedSamples,
                            accent = p.accentCyan,
                            gridColor = p.cardBorder.copy(alpha = 0.35f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(108.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(p.wellBg)
                                .border(0.75.dp, p.cardBorder.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                .padding(8.dp)
                        )
                    }
                }
            }

            // ==================== SPEED TEST HISTORY ====================
            Sculpted3DCard(accent = p.accentAmethyst, padding = PaddingValues(16.dp)) {
                SectionHeaderRow(
                    title = tr("تاریخچه تست‌های سرعت (${history.size})", "Recent Speed Test History (${history.size})"),
                    icon = Icons.Rounded.History,
                    accent = p.accentAmethyst,
                    trailing = {
                        if (history.isNotEmpty()) {
                            SculptedButton(
                                text = tr("پاکسازی", "Clear"),
                                icon = Icons.Rounded.DeleteSweep,
                                height = 32.dp,
                                colorStart = p.danger,
                                colorEnd = Color(0xFFB91C1C),
                                onClick = { PingAndSpeedTester.clearSpeedHistory() }
                            )
                        }
                    }
                )
                Spacer(Modifier.height(10.dp))
                if (history.isEmpty()) {
                    SculptedWell(padding = PaddingValues(14.dp)) {
                        Text(
                            text = tr(
                                "هنوز تست سرعتی ثبت نشده است. برای مقایسه سرعت تونل VPN و اینترنت مستقیم، تست را اجرا کنید.",
                                "No speed tests recorded yet. Run a test to compare VPN Tunnel vs Direct ISP throughput."
                            ),
                            color = p.textMuted,
                            fontSize = 12.sp
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        history.forEach { item ->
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
                                CountryFlagIcon(countryCode = item.countryCode, width = 24.dp, height = 17.dp, cornerRadius = 4.dp)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.serverLabel,
                                        color = p.textPrimary,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${timeFmt.format(Date(item.timestampMs))}  •  ${if (item.viaTunnel) "VPN Tunnel" else "Direct ISP"}",
                                        color = p.textMuted,
                                        fontSize = 10.5.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                                Text(
                                    text = "Ping ${item.pingMs}ms",
                                    color = p.emerald,
                                    fontSize = 11.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.width(86.dp)
                                )
                                Text(
                                    text = "↓ ${String.format(Locale.US, "%.1f", item.downloadMbps)} Mbps",
                                    color = p.accentCyan,
                                    fontSize = 11.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.width(104.dp)
                                )
                                Text(
                                    text = "↑ ${String.format(Locale.US, "%.1f", item.uploadMbps)} Mbps",
                                    color = p.accentAmethyst,
                                    fontSize = 11.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.width(98.dp)
                                )
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .width(38.dp)
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(p.emerald.copy(0.16f))
                                        .padding(vertical = 3.dp)
                                ) {
                                    Text(item.grade, color = p.emerald, fontSize = 11.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Monospace)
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
private fun SpeedKpiTile(
    title: String,
    value: String,
    unit: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val p = LocalKeepPalette.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Brush.verticalGradient(listOf(accent.copy(alpha = 0.14f), p.wellBg)))
            .border(0.95.dp, accent.copy(alpha = 0.48f), RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
            Text(title, color = p.textMuted, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                text = value,
                color = accent,
                fontSize = 23.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Black
            )
            Text(
                text = unit,
                color = p.textMuted,
                fontSize = 11.5.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(bottom = 3.dp)
            )
        }
    }
}

@Composable
private fun SpeedWaveformCanvas(
    samples: List<Double>,
    accent: Color,
    gridColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        // Horizontal reference lines
        for (i in 1..3) {
            val y = h * (i / 4f)
            drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
        }
        if (samples.size < 2) return@Canvas
        val maxVal = (samples.maxOrNull() ?: 1.0).coerceAtLeast(1.0) * 1.15
        val stepX = w / (samples.size - 1).coerceAtLeast(1)

        val linePath = Path()
        val fillPath = Path()
        samples.forEachIndexed { idx, v ->
            val x = idx * stepX
            val y = h - ((v / maxVal).toFloat().coerceIn(0f, 1f) * (h - 6f)) - 3f
            if (idx == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, h)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
        }
        fillPath.lineTo(w, h)
        fillPath.close()

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(listOf(accent.copy(alpha = 0.34f), Color.Transparent))
        )
        drawPath(
            path = linePath,
            color = accent,
            style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}
