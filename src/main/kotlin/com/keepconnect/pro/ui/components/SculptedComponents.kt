package com.keepconnect.pro.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.HorizontalScrollbar
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.launch
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.keepconnect.pro.model.ConnectionStatus
import com.keepconnect.pro.platform.GeoAndQrUtils
import com.keepconnect.pro.ui.theme.LocalKeepPalette
import com.keepconnect.pro.ui.theme.LocalWindowVisible
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

object DesktopToastManager {
    var currentMessage by mutableStateOf<String?>(null)
        private set
    var isError by mutableStateOf(false)
        private set
    var seq by mutableStateOf(0)
        private set

    fun show(msg: String, error: Boolean = false) {
        currentMessage = msg
        isError = error
        seq++
    }

    fun clear() {
        currentMessage = null
    }
}

@Composable
fun DesktopToastHost(modifier: Modifier = Modifier) {
    val msg = DesktopToastManager.currentMessage
    val seq = DesktopToastManager.seq
    val isErr = DesktopToastManager.isError
    val p = LocalKeepPalette.current

    LaunchedEffect(seq) {
        if (msg != null) {
            delay(3200)
            if (DesktopToastManager.seq == seq) {
                DesktopToastManager.clear()
            }
        }
    }

    AnimatedVisibility(
        visible = msg != null,
        enter = fadeIn() + slideInVertically { -it },
        exit = fadeOut() + slideOutVertically { -it },
        modifier = modifier
    ) {
        val accent = if (isErr) p.danger else p.accentCyan
        Box(
            modifier = Modifier
                .shadow(14.dp, RoundedCornerShape(14.dp), ambientColor = accent.copy(0.4f), spotColor = Color.Black)
                .clip(RoundedCornerShape(14.dp))
                .background(Brush.horizontalGradient(listOf(p.cardTop, p.cardBottom)))
                .border(1.2.dp, accent.copy(alpha = 0.75f), RoundedCornerShape(14.dp))
                .padding(horizontal = 18.dp, vertical = 12.dp)
        ) {
            Text(
                text = msg.orEmpty(),
                color = p.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
fun Sculpted3DCard(
    modifier: Modifier = Modifier,
    accent: Color = LocalKeepPalette.current.accentCyan,
    selected: Boolean = false,
    cornerRadius: Dp = 18.dp,
    padding: PaddingValues = PaddingValues(16.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val p = LocalKeepPalette.current
    val shape = RoundedCornerShape(cornerRadius)
    val topCol = if (selected) p.cardSelectedTop else p.cardTop
    val botCol = if (selected) p.cardSelectedBottom else p.cardBottom
    val borderBrush = if (selected) {
        Brush.horizontalGradient(listOf(accent.copy(0.85f), p.accentGold.copy(0.75f), accent.copy(0.85f)))
    } else {
        Brush.verticalGradient(listOf(p.specularTop, p.cardBorder.copy(alpha = 0.55f)))
    }

    Box(
        modifier = modifier
            .shadow(
                elevation = if (p.isLight) 6.dp else 14.dp,
                shape = shape,
                ambientColor = accent.copy(alpha = if (selected) 0.35f else 0.14f),
                spotColor = if (p.isLight) Color(0x33334155) else Color(0xBB000000)
            )
            .clip(shape)
            .background(p.cardLip)
            .padding(bottom = 3.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Brush.verticalGradient(listOf(topCol, botCol)))
                .border(width = if (selected) 1.25.dp else 0.9.dp, brush = borderBrush, shape = shape)
                .padding(padding),
            content = content
        )
    }
}

@Composable
fun SculptedWell(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(12.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val p = LocalKeepPalette.current
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(p.wellBg)
            .border(0.8.dp, p.cardBorder.copy(alpha = 0.55f), shape)
            .padding(padding),
        content = content
    )
}

@Composable
fun SculptedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    colorStart: Color = LocalKeepPalette.current.accentCyan,
    colorEnd: Color = LocalKeepPalette.current.accentTeal,
    enabled: Boolean = true,
    loading: Boolean = false,
    height: Dp = 40.dp
) {
    val shape = RoundedCornerShape(12.dp)
    val s = if (enabled) colorStart else colorStart.copy(alpha = 0.4f)
    val e = if (enabled) colorEnd else colorEnd.copy(alpha = 0.4f)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(height)
            .shadow(if (enabled) 8.dp else 1.dp, shape, ambientColor = s.copy(0.45f), spotColor = e.copy(0.5f))
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(s, e)))
            .border(0.9.dp, Color.White.copy(alpha = 0.28f), shape)
            .then(if (enabled && !loading) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = Color.White
                )
            } else if (icon != null) {
                Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(17.dp))
            }
            Text(
                text = text,
                color = Color.White,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Smooth desktop horizontal scrollable row supporting BOTH left-mouse click-and-drag panning
 * and a clean native HorizontalScrollbar whenever content overflows on narrow windows.
 */
@Composable
fun DraggableHorizontalRow(
    modifier: Modifier = Modifier,
    scrollState: ScrollState = rememberScrollState(),
    horizontalArrangement: Arrangement.Horizontal = Arrangement.spacedBy(6.dp),
    verticalAlignment: Alignment.Vertical = Alignment.CenterVertically,
    showScrollbar: Boolean = true,
    content: @Composable RowScope.() -> Unit
) {
    val scope = rememberCoroutineScope()
    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(scrollState)
                .pointerInput(scrollState) {
                    detectHorizontalDragGestures { _, dragAmount ->
                        scope.launch { scrollState.scrollBy(-dragAmount) }
                    }
                },
            horizontalArrangement = horizontalArrangement,
            verticalAlignment = verticalAlignment,
            content = content
        )
        if (showScrollbar && scrollState.maxValue > 0) {
            Spacer(Modifier.height(4.dp))
            HorizontalScrollbar(
                adapter = rememberScrollbarAdapter(scrollState),
                modifier = Modifier.fillMaxWidth().height(7.dp)
            )
        }
    }
}

@Composable
fun SculptedChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    accent: Color = LocalKeepPalette.current.accentCyan,
    modifier: Modifier = Modifier
) {
    val p = LocalKeepPalette.current
    val shape = RoundedCornerShape(10.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(shape)
            .background(
                if (selected) accent.copy(alpha = if (p.isLight) 0.16f else 0.24f)
                else p.wellBg
            )
            .border(
                width = if (selected) 1.1.dp else 0.8.dp,
                color = if (selected) accent.copy(alpha = 0.85f) else p.cardBorder.copy(alpha = 0.55f),
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Text(
            text = label,
            color = if (selected) (if (p.isLight) accent else p.textPrimary) else p.textMuted,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
fun ProtocolBadge(protocol: String, modifier: Modifier = Modifier) {
    val proto = protocol.uppercase().trim()
    val color = when {
        proto.contains("VLESS") -> Color(0xFF22D3EE)
        proto.contains("HYSTERIA") || proto.contains("HY2") -> Color(0xFFA855F7)
        proto.contains("TUIC") -> Color(0xFFEC4899)
        proto.contains("TROJAN") -> Color(0xFFF59E0B)
        proto.contains("VMESS") -> Color(0xFF6366F1)
        proto.contains("PSIPHON") -> Color(0xFFDC2626)
        proto.contains("FIREFOX") -> Color(0xFFFF7139)
        proto.contains("SERVERLESS") || proto.contains("ANTI") -> Color(0xFFFBBF24)
        proto.contains("WIREGUARD") || proto.contains("AWG") || proto.contains("WARP") -> Color(0xFF14B8A6)
        proto.contains("OPENVPN") || proto.contains("OVPN") -> Color(0xFFEA580C)
        proto.contains("SSH") -> Color(0xFFF97316)
        else -> Color(0xFF64748B)
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(7.dp))
            .background(color.copy(alpha = 0.16f))
            .border(0.8.dp, color.copy(alpha = 0.55f), RoundedCornerShape(7.dp))
            .padding(horizontal = 7.dp, vertical = 2.5.dp)
    ) {
        Text(
            text = proto.take(10),
            color = color,
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
fun SculptedSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val p = LocalKeepPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(p.wellBg)
            .border(0.7.dp, p.cardBorder.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = p.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            if (subtitle.isNotBlank()) {
                Text(subtitle, color = p.textMuted, fontSize = 11.sp)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = p.accentCyan,
                uncheckedThumbColor = p.textMuted,
                uncheckedTrackColor = p.cardBorder.copy(alpha = 0.5f)
            )
        )
    }
}

/**
 * Flagship Volumetric 3D Sacred Geometry Flower-of-Life Power Orb for KeepConnect Pro Windows Dashboard.
 * Features a 19-circle (1 + 6 + 12) embossed 3D beveled Flower of Life inside a glass-domed crystal medallion
 * with dual-depth counter-rotating parallax geometry, 3D tilt perspective, metallic bezel, and natural specular lighting.
 */
@Composable
fun FlowerOfLifeHeroMedallion(
    status: ConnectionStatus,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 192.dp
) {
    val p = LocalKeepPalette.current
    val visible = LocalWindowVisible.current
    val isConnected = status == ConnectionStatus.CONNECTED
    val isConnecting = status == ConnectionStatus.CONNECTING || status == ConnectionStatus.DISCONNECTING

    val spinAngle: Float
    val breathe: Float
    val radar: Float
    val tiltPhase: Float
    if (visible) {
        val inf = rememberInfiniteTransition(label = "HeroMedallion3D")
        spinAngle = inf.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = when {
                        isConnecting -> 4800
                        isConnected -> 18_000
                        else -> 36_000
                    },
                    easing = LinearEasing
                ),
                repeatMode = RepeatMode.Restart
            ),
            label = "orbSpin"
        ).value
        breathe = inf.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(if (isConnected) 2200 else 3200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "orbBreathe"
        ).value
        radar = inf.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(2400, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "radar"
        ).value
        tiltPhase = inf.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(9000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "tilt3d"
        ).value
    } else {
        spinAngle = 0f
        breathe = 0.5f
        radar = 0f
        tiltPhase = 0f
    }

    val primaryColor = when (status) {
        ConnectionStatus.CONNECTED -> p.emerald
        ConnectionStatus.CONNECTING, ConnectionStatus.DISCONNECTING -> p.accentGold
        ConnectionStatus.ERROR -> p.danger
        ConnectionStatus.DISCONNECTED -> p.accentCyan
    }
    val secondaryColor = when (status) {
        ConnectionStatus.CONNECTED -> p.accentCyan
        ConnectionStatus.CONNECTING -> p.accentAmethyst
        ConnectionStatus.ERROR -> Color(0xFFF97316)
        else -> p.accentGold
    }
    val goldAccent = p.accentGold

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .clickable(onClick = onClick)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(this.size.width / 2f, this.size.height / 2f)
            val maxR = this.size.minDimension / 2f
            val sphereR = maxR * 0.74f
            val pulseScale = 0.96f + 0.06f * breathe

            // 1. Soft Volumetric Ambient Aura + Grounded 3D Drop Shadow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryColor.copy(alpha = 0.24f + 0.12f * breathe),
                        secondaryColor.copy(alpha = 0.10f),
                        Color.Transparent
                    ),
                    center = c,
                    radius = maxR
                ),
                radius = maxR,
                center = c
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.Black.copy(alpha = if (p.isLight) 0.22f else 0.58f), Color.Transparent),
                    center = Offset(c.x + sphereR * 0.08f, c.y + sphereR * 0.16f),
                    radius = sphereR * 1.12f
                ),
                radius = sphereR * 1.12f,
                center = Offset(c.x + sphereR * 0.08f, c.y + sphereR * 0.16f)
            )

            // 2. Subtle Expanding Signal Wave when active
            if (isConnected || isConnecting) {
                val rr = sphereR + (maxR - sphereR) * radar
                drawCircle(
                    color = primaryColor.copy(alpha = (1f - radar) * 0.45f),
                    radius = rr,
                    center = c,
                    style = Stroke(width = 1.8.dp.toPx())
                )
            }

            // 3. Sculpted 3D Outer Metallic Bezel Ring (Shadow Rim + Brushed Sweep + Specular Edge)
            drawCircle(
                brush = Brush.linearGradient(
                    colors = if (p.isLight) {
                        listOf(Color(0xFFFFFFFF), Color(0xFFCBD5E1), Color(0xFF94A3B8))
                    } else {
                        listOf(Color(0xFF4C3A82), Color(0xFF1A1236), Color(0xFF090616))
                    },
                    start = Offset(c.x - sphereR, c.y - sphereR),
                    end = Offset(c.x + sphereR, c.y + sphereR)
                ),
                radius = sphereR * 1.045f,
                center = c
            )

            // 4. Deep 3D Crystal Sphere Interior (Directional Top-Left Lighting)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = if (p.isLight) {
                        listOf(Color(0xFFFFFFFF), Color(0xFFE6F9F6), Color(0xFFC2DDD9), Color(0xFF9AB8B6))
                    } else {
                        listOf(Color(0xFF33236B), Color(0xFF19103B), Color(0xFF0C0720), Color(0xFF04020B))
                    },
                    center = Offset(c.x - sphereR * 0.28f, c.y - sphereR * 0.30f),
                    radius = sphereR * 1.38f
                ),
                radius = sphereR * 0.96f,
                center = c
            )

            // 5. Clipped Volumetric 3D Flower of Life Sacred Geometry (Dual-Depth Parallax + 3D Embossed Bevel)
            val innerClipR = sphereR * 0.89f
            val sphereClipPath = Path().apply {
                addOval(androidx.compose.ui.geometry.Rect(c.x - innerClipR, c.y - innerClipR, c.x + innerClipR, c.y + innerClipR))
            }

            clipPath(sphereClipPath) {
                // Subtle 3D tilt perspective factor (organic breathing depth without dizzying warp)
                val tiltX = 0.96f + 0.035f * cos(tiltPhase)
                val tiltY = 0.93f + 0.035f * sin(tiltPhase)
                val parallaxShift = Offset((cos(tiltPhase) * 3.2f), (sin(tiltPhase) * 2.6f))

                // 5A. Deep Back Layer (Counter-rotating ghostly outer lattice for true 3D depth)
                withTransform({
                    translate(left = -parallaxShift.x, top = -parallaxShift.y)
                    scale(scaleX = tiltX * 1.06f, scaleY = tiltY * 1.06f, pivot = c)
                    rotate(degrees = -spinAngle * 0.45f, pivot = c)
                }) {
                    val backR = innerClipR * 0.37f
                    val backStroke = Stroke(width = 1.0.dp.toPx())
                    val backColor = secondaryColor.copy(alpha = if (p.isLight) 0.16f else 0.18f)
                    drawCircle(backColor, radius = backR, center = c, style = backStroke)
                    for (i in 0 until 6) {
                        val a = i * (PI / 3.0)
                        drawCircle(
                            backColor,
                            radius = backR,
                            center = Offset(c.x + (backR * cos(a)).toFloat(), c.y + (backR * sin(a)).toFloat()),
                            style = backStroke
                        )
                    }
                }

                // 5B. Primary 19-Circle Volumetric 3D Flower of Life (1 Center + 6 Inner + 12 Outer)
                withTransform({
                    translate(left = parallaxShift.x * 0.6f, top = parallaxShift.y * 0.6f)
                    scale(scaleX = tiltX * pulseScale, scaleY = tiltY * pulseScale, pivot = c)
                    rotate(degrees = spinAngle, pivot = c)
                }) {
                    val petalR = innerClipR * 0.325f
                    val centers = ArrayList<Pair<Offset, Int>>(19)
                    centers.add(c to 0)
                    // Ring 1: 6 Seed-of-Life circles
                    for (i in 0 until 6) {
                        val a = i * (PI / 3.0)
                        centers.add(Offset(c.x + (petalR * cos(a)).toFloat(), c.y + (petalR * sin(a)).toFloat()) to 1)
                    }
                    // Ring 2: 12 Flower-of-Life outer petals (6 vertices at 2R + 6 midpoints at sqrt(3)*R)
                    val sqrt3 = 1.7320508f
                    for (i in 0 until 6) {
                        val aVertex = i * (PI / 3.0)
                        centers.add(Offset(c.x + (2f * petalR * cos(aVertex)).toFloat(), c.y + (2f * petalR * sin(aVertex)).toFloat()) to 2)
                        val aMid = aVertex + (PI / 6.0)
                        centers.add(Offset(c.x + (sqrt3 * petalR * cos(aMid)).toFloat(), c.y + (sqrt3 * petalR * sin(aMid)).toFloat()) to 2)
                    }

                    val shadowOff = Offset(1.5.dp.toPx(), 1.9.dp.toPx())
                    val specOff = Offset(-0.65.dp.toPx(), -0.85.dp.toPx())
                    val shadowStroke = Stroke(width = 2.0.dp.toPx())
                    val glowStroke = Stroke(width = 3.2.dp.toPx())
                    val mainStroke = Stroke(width = 1.35.dp.toPx())
                    val specStroke = Stroke(width = 0.65.dp.toPx())

                    // Pass 1: 3D Embossed Drop Shadows (gives physical raised-gold sculpture depth)
                    for ((pt, ring) in centers) {
                        val sAlpha = when (ring) { 0 -> 0.55f; 1 -> 0.44f; else -> 0.28f }
                        drawCircle(
                            color = Color.Black.copy(alpha = if (p.isLight) sAlpha * 0.4f else sAlpha),
                            radius = petalR,
                            center = pt + shadowOff,
                            style = shadowStroke
                        )
                    }

                    // Pass 2: Soft Volumetric Glow on Center & Ring-1 Vesica Piscis intersections
                    for ((pt, ring) in centers) {
                        if (ring <= 1) {
                            drawCircle(
                                color = primaryColor.copy(alpha = 0.14f + 0.08f * breathe),
                                radius = petalR,
                                center = pt,
                                style = glowStroke
                            )
                        }
                    }

                    // Pass 3: Main Metallic 3D Geometry Strokes (layered depth colors)
                    val ringBrush = Brush.linearGradient(
                        colors = listOf(Color.White.copy(alpha = 0.92f), primaryColor, secondaryColor, goldAccent),
                        start = Offset(c.x - innerClipR, c.y - innerClipR),
                        end = Offset(c.x + innerClipR, c.y + innerClipR)
                    )
                    for ((pt, ring) in centers) {
                        val alpha = when (ring) { 0 -> 0.96f; 1 -> 0.86f; else -> 0.58f }
                        drawCircle(
                            brush = ringBrush,
                            radius = petalR,
                            center = pt,
                            alpha = alpha,
                            style = mainStroke
                        )
                    }

                    // Pass 4: Specular Rim Highlights (top-left light catch on raised 3D rings)
                    for ((pt, ring) in centers) {
                        if (ring <= 1) {
                            drawCircle(
                                color = Color.White.copy(alpha = if (ring == 0) 0.46f else 0.26f),
                                radius = petalR,
                                center = pt + specOff,
                                style = specStroke
                            )
                        }
                    }

                    // Bounding sacred double-ring around the 19-circle Flower
                    drawCircle(
                        brush = ringBrush,
                        radius = innerClipR * 0.94f,
                        center = c,
                        alpha = 0.65f,
                        style = Stroke(width = 1.2.dp.toPx())
                    )
                }

                // 5C. Inner Spherical Vignette (creates authentic convex glass depth)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.Transparent, Color.Transparent, Color.Black.copy(alpha = if (p.isLight) 0.16f else 0.52f)),
                        center = c,
                        radius = innerClipR * 1.05f
                    ),
                    radius = innerClipR,
                    center = c
                )

                // 5D. 3D Convex Glass Dome Specular Highlight (top-left crescent reflection)
                drawOval(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = if (p.isLight) 0.55f else 0.24f),
                            Color.White.copy(alpha = 0.04f),
                            Color.Transparent
                        ),
                        startY = c.y - innerClipR * 0.95f,
                        endY = c.y - innerClipR * 0.05f
                    ),
                    topLeft = Offset(c.x - innerClipR * 0.68f, c.y - innerClipR * 0.92f),
                    size = Size(innerClipR * 1.36f, innerClipR * 0.84f)
                )
            }

            // 6. Luminous 3D Crystal Core Jewel at Center
            val coreR = sphereR * (0.18f + 0.03f * breathe)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White, primaryColor.copy(alpha = 0.90f), secondaryColor.copy(alpha = 0.28f), Color.Transparent),
                    center = Offset(c.x - coreR * 0.18f, c.y - coreR * 0.18f),
                    radius = coreR * 1.6f
                ),
                radius = coreR * 1.5f,
                center = c
            )

            // 7. Outer Glowing Swept Bezel + Precision Degree Ticks
            drawCircle(
                brush = Brush.sweepGradient(
                    colors = listOf(primaryColor, secondaryColor, goldAccent, primaryColor),
                    center = c
                ),
                radius = sphereR * 0.97f,
                center = c,
                style = Stroke(width = 2.6.dp.toPx())
            )
            // Top-left rim light catch on metallic bezel
            drawArc(
                color = Color.White.copy(alpha = 0.52f),
                startAngle = 200f,
                sweepAngle = 78f,
                useCenter = false,
                topLeft = Offset(c.x - sphereR * 0.97f, c.y - sphereR * 0.97f),
                size = Size(sphereR * 1.94f, sphereR * 1.94f),
                style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round)
            )
            for (t in 0 until 12) {
                val ang = (t * 30.0) * (PI / 180.0)
                val r0 = sphereR * 0.89f
                val r1 = sphereR * 0.955f
                drawLine(
                    color = (if (t % 3 == 0) goldAccent else primaryColor).copy(alpha = if (t % 3 == 0) 0.90f else 0.42f),
                    start = Offset(c.x + (cos(ang) * r0).toFloat(), c.y + (sin(ang) * r0).toFloat()),
                    end = Offset(c.x + (cos(ang) * r1).toFloat(), c.y + (sin(ang) * r1).toFloat()),
                    strokeWidth = if (t % 3 == 0) 2.dp.toPx() else 1.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

@Composable
fun LiveTrafficAreaChart(
    downloadHistoryBps: List<Long>,
    uploadHistoryBps: List<Long>,
    modifier: Modifier = Modifier
) {
    val p = LocalKeepPalette.current
    val maxVal = maxOf(
        downloadHistoryBps.maxOrNull() ?: 0L,
        uploadHistoryBps.maxOrNull() ?: 0L,
        64 * 1024L
    ).toFloat()

    Box(modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 4f || h <= 4f) return@Canvas

            // Subtle horizontal grid lines
            for (g in 1..3) {
                val gy = h * (g / 4f)
                drawLine(
                    color = p.cardBorder.copy(alpha = 0.30f),
                    start = Offset(0f, gy),
                    end = Offset(w, gy),
                    strokeWidth = 0.8.dp.toPx()
                )
            }

            fun drawWave(series: List<Long>, lineColor: Color, fillAlpha: Float) {
                if (series.size < 2) return
                val stepX = w / (series.size - 1).toFloat()
                val strokePath = Path()
                val fillPath = Path()

                series.forEachIndexed { idx, v ->
                    val x = idx * stepX
                    val ratio = (v.toFloat() / maxVal).coerceIn(0f, 1f)
                    val y = h - (ratio * (h * 0.86f)) - (h * 0.06f)
                    if (idx == 0) {
                        strokePath.moveTo(x, y)
                        fillPath.moveTo(x, h)
                        fillPath.lineTo(x, y)
                    } else {
                        val prevX = (idx - 1) * stepX
                        val prevRatio = (series[idx - 1].toFloat() / maxVal).coerceIn(0f, 1f)
                        val prevY = h - (prevRatio * (h * 0.86f)) - (h * 0.06f)
                        val midX = (prevX + x) / 2f
                        strokePath.cubicTo(midX, prevY, midX, y, x, y)
                        fillPath.cubicTo(midX, prevY, midX, y, x, y)
                    }
                }
                fillPath.lineTo(w, h)
                fillPath.close()

                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(lineColor.copy(alpha = fillAlpha), Color.Transparent)
                    )
                )
                drawPath(
                    path = strokePath,
                    color = lineColor,
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            drawWave(uploadHistoryBps, p.accentGold, 0.22f)
            drawWave(downloadHistoryBps, p.accentCyan, 0.30f)
        }
        Text(
            text = "Peak ${GeoAndQrUtils.formatSpeed(maxVal.toLong())}",
            color = p.textMuted,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)
        )
    }
}

@Composable
fun SpeedometerGauge3D(
    mbps: Double,
    label: String,
    modifier: Modifier = Modifier
) {
    val p = LocalKeepPalette.current
    val animatedMbps by animateFloatAsState(
        targetValue = mbps.toFloat().coerceIn(0f, 200f),
        animationSpec = spring(stiffness = 120f, dampingRatio = 0.78f),
        label = "speedGauge"
    )
    val sweepRatio = (animatedMbps / 150f).coerceIn(0f, 1f)

    Box(contentAlignment = Alignment.Center, modifier = modifier.size(196.dp)) {
        Canvas(modifier = Modifier.fillMaxSize().padding(12.dp)) {
            val stroke = 14.dp.toPx()
            val arcSize = Size(size.width, size.height)
            drawArc(
                color = p.cardBorder.copy(alpha = 0.35f),
                startAngle = 150f,
                sweepAngle = 240f,
                useCenter = false,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
            drawArc(
                brush = Brush.sweepGradient(
                    listOf(p.accentCyan, p.emerald, p.accentGold, p.accentAmethyst)
                ),
                startAngle = 150f,
                sweepAngle = 240f * sweepRatio,
                useCenter = false,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = String.format(java.util.Locale.US, "%.1f", mbps),
                color = p.textPrimary,
                fontSize = 34.sp,
                fontWeight = FontWeight.Black,
                fontFamily = FontFamily.Monospace
            )
            Text(
                text = "Mbps",
                color = p.accentCyan,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = label,
                color = p.textMuted,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
fun QrCodePreviewBox(content: String, size: Dp = 190.dp) {
    val matrix = remember(content) { GeoAndQrUtils.generateQrMatrix(content, 45) }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White)
            .padding(10.dp)
    ) {
        if (matrix != null) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val rows = matrix.size
                val cols = matrix[0].size
                val cellW = this.size.width / cols
                val cellH = this.size.height / rows
                for (y in 0 until rows) {
                    for (x in 0 until cols) {
                        if (matrix[y][x]) {
                            drawRect(
                                color = Color(0xFF0A0A14),
                                topLeft = Offset(x * cellW, y * cellH),
                                size = Size(cellW + 0.4f, cellH + 0.4f)
                            )
                        }
                    }
                }
            }
        }
    }
}
