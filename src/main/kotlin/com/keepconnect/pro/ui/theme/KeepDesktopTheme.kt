package com.keepconnect.pro.ui.theme

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.keepconnect.pro.model.AppLanguage
import com.keepconnect.pro.model.ThemeMode
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

data class KeepPalette(
    val mode: ThemeMode,
    val isLight: Boolean,
    val isAurora: Boolean,
    val bgTop: Color,
    val bgMid: Color,
    val bgBottom: Color,
    val sidebarBg: Color,
    val cardTop: Color,
    val cardBottom: Color,
    val cardSelectedTop: Color,
    val cardSelectedBottom: Color,
    val cardLip: Color,
    val cardBorder: Color,
    val specularTop: Color,
    val wellBg: Color,
    val textPrimary: Color,
    val textMuted: Color,
    val accentCyan: Color,
    val accentTeal: Color,
    val accentGold: Color,
    val accentAmethyst: Color,
    val emerald: Color,
    val danger: Color,
    val amber: Color
)

object KeepPalettes {
    val Aurora3D = KeepPalette(
        mode = ThemeMode.AURORA_3D,
        isLight = false,
        isAurora = true,
        bgTop = Color(0xFF060412),
        bgMid = Color(0xFF0C0722),
        bgBottom = Color(0xFF070F24),
        sidebarBg = Color(0xE80A061C),
        cardTop = Color(0xEB1D1442),
        cardBottom = Color(0xEB100B29),
        cardSelectedTop = Color(0xF52A1D5C),
        cardSelectedBottom = Color(0xF5150F36),
        cardLip = Color(0xFF04020C),
        cardBorder = Color(0xFF3E2B7D),
        specularTop = Color(0x6AFBBF24),
        wellBg = Color(0xD9090619),
        textPrimary = Color(0xFFF5F3FF),
        textMuted = Color(0xFFA89CC8),
        accentCyan = Color(0xFF22D3EE),
        accentTeal = Color(0xFF2DD4BF),
        accentGold = Color(0xFFFBBF24),
        accentAmethyst = Color(0xFFA855F7),
        emerald = Color(0xFF10B981),
        danger = Color(0xFFEF4444),
        amber = Color(0xFFF59E0B)
    )

    val MidnightDark = KeepPalette(
        mode = ThemeMode.DARK,
        isLight = false,
        isAurora = false,
        bgTop = Color(0xFF040914),
        bgMid = Color(0xFF081220),
        bgBottom = Color(0xFF0B1628),
        sidebarBg = Color(0xF2060D1A),
        cardTop = Color(0xFF131F33),
        cardBottom = Color(0xFF0C1525),
        cardSelectedTop = Color(0xFF172C42),
        cardSelectedBottom = Color(0xFF0E1D2F),
        cardLip = Color(0xFF03060C),
        cardBorder = Color(0xFF1F3550),
        specularTop = Color(0x38FFFFFF),
        wellBg = Color(0xFF070E1A),
        textPrimary = Color(0xFFF1F5F9),
        textMuted = Color(0xFF8FA3BF),
        accentCyan = Color(0xFF06B6D4),
        accentTeal = Color(0xFF14B8A6),
        accentGold = Color(0xFFF59E0B),
        accentAmethyst = Color(0xFF8B5CF6),
        emerald = Color(0xFF10B981),
        danger = Color(0xFFEF4444),
        amber = Color(0xFFF59E0B)
    )

    val CrystalLight = KeepPalette(
        mode = ThemeMode.LIGHT,
        isLight = true,
        isAurora = false,
        bgTop = Color(0xFFF1F5FA),
        bgMid = Color(0xFFE9F0F7),
        bgBottom = Color(0xFFE1EBF5),
        sidebarBg = Color(0xF5FFFFFF),
        cardTop = Color(0xFFFFFFFF),
        cardBottom = Color(0xFFF5F8FC),
        cardSelectedTop = Color(0xFFE6F8F5),
        cardSelectedBottom = Color(0xFFF2FBF9),
        cardLip = Color(0xFFC9D6E4),
        cardBorder = Color(0xFFD0DCE8),
        specularTop = Color(0xFFFFFFFF),
        wellBg = Color(0xFFE8EFF7),
        textPrimary = Color(0xFF0F172A),
        textMuted = Color(0xFF52627A),
        accentCyan = Color(0xFF0891B2),
        accentTeal = Color(0xFF0D9488),
        accentGold = Color(0xFFD97706),
        accentAmethyst = Color(0xFF7C3AED),
        emerald = Color(0xFF059669),
        danger = Color(0xFFDC2626),
        amber = Color(0xFFD97706)
    )

    fun forMode(mode: ThemeMode): KeepPalette = when (mode) {
        ThemeMode.AURORA_3D -> Aurora3D
        ThemeMode.DARK -> MidnightDark
        ThemeMode.LIGHT -> CrystalLight
    }
}

val LocalKeepPalette = staticCompositionLocalOf { KeepPalettes.Aurora3D }
val LocalAppLanguage = staticCompositionLocalOf { AppLanguage.FA }
val LocalWindowVisible = staticCompositionLocalOf { true }

@Composable
fun KeepConnectDesktopTheme(
    themeMode: ThemeMode,
    language: AppLanguage,
    windowVisible: Boolean,
    content: @Composable () -> Unit
) {
    val palette = KeepPalettes.forMode(themeMode)
    val layoutDir = if (language == AppLanguage.FA) LayoutDirection.Rtl else LayoutDirection.Ltr
    val colorScheme = if (palette.isLight) {
        lightColorScheme(
            primary = palette.accentTeal,
            secondary = palette.accentCyan,
            background = palette.bgTop,
            surface = palette.cardTop,
            onPrimary = Color.White,
            onBackground = palette.textPrimary,
            onSurface = palette.textPrimary
        )
    } else {
        darkColorScheme(
            primary = palette.accentCyan,
            secondary = palette.accentGold,
            background = palette.bgTop,
            surface = palette.cardTop,
            onPrimary = Color(0xFF04101A),
            onBackground = palette.textPrimary,
            onSurface = palette.textPrimary
        )
    }

    CompositionLocalProvider(
        LocalKeepPalette provides palette,
        LocalAppLanguage provides language,
        LocalWindowVisible provides windowVisible,
        LocalLayoutDirection provides layoutDir
    ) {
        MaterialTheme(colorScheme = colorScheme, content = content)
    }
}

@Composable
fun KeepDesktopBackdrop(
    isConnected: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val p = LocalKeepPalette.current
    val visible = LocalWindowVisible.current

    val spin: Float
    val breath: Float
    if (visible && p.isAurora) {
        val inf = rememberInfiniteTransition(label = "DesktopAuroraBg")
        spin = inf.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(if (isConnected) 54_000 else 84_000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "mandalaSpin"
        ).value
        breath = inf.animateFloat(
            initialValue = 0.80f,
            targetValue = 1.12f,
            animationSpec = infiniteRepeatable(
                animation = tween(4200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "auraBreath"
        ).value
    } else {
        spin = 0f
        breath = 0.94f
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(p.bgTop, p.bgMid, p.bgBottom)))
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (p.isAurora) {
                // Cosmic Nebula Glows
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(p.accentAmethyst.copy(alpha = 0.18f * breath), Color.Transparent),
                        center = Offset(w * 0.16f, h * 0.15f),
                        radius = w * 0.55f
                    ),
                    radius = w * 0.55f,
                    center = Offset(w * 0.16f, h * 0.15f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            (if (isConnected) p.emerald else p.accentCyan).copy(alpha = 0.16f * breath),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.86f, h * 0.35f),
                        radius = w * 0.50f
                    ),
                    radius = w * 0.50f,
                    center = Offset(w * 0.86f, h * 0.35f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(p.accentGold.copy(alpha = 0.12f * breath), Color.Transparent),
                        center = Offset(w * 0.52f, h * 0.90f),
                        radius = w * 0.48f
                    ),
                    radius = w * 0.48f,
                    center = Offset(w * 0.52f, h * 0.90f)
                )

                // Subtle 19-circle Flower of Life Sacred Geometry Watermark
                val center = Offset(w * 0.55f, h * 0.50f)
                val r = minOf(w, h) * 0.12f
                val stroke = 0.9.dp.toPx()
                rotate(degrees = spin, pivot = center) {
                    drawCircle(
                        brush = Brush.sweepGradient(
                            listOf(
                                p.accentGold.copy(alpha = 0.11f),
                                p.accentCyan.copy(alpha = 0.11f),
                                p.accentAmethyst.copy(alpha = 0.13f),
                                p.accentGold.copy(alpha = 0.11f)
                            ),
                            center = center
                        ),
                        radius = r * 3.06f,
                        center = center,
                        style = Stroke(stroke * 1.4f)
                    )
                    drawCircle(p.accentGold.copy(alpha = 0.09f), radius = r, center = center, style = Stroke(stroke))
                    for (i in 0 until 6) {
                        val a1 = i * (PI / 3.0)
                        drawCircle(
                            color = (if (i % 2 == 0) p.accentCyan else p.accentGold).copy(alpha = 0.075f),
                            radius = r,
                            center = Offset(center.x + (r * cos(a1)).toFloat(), center.y + (r * sin(a1)).toFloat()),
                            style = Stroke(stroke)
                        )
                        drawCircle(
                            color = p.accentAmethyst.copy(alpha = 0.06f),
                            radius = r,
                            center = Offset(center.x + (r * 2f * cos(a1)).toFloat(), center.y + (r * 2f * sin(a1)).toFloat()),
                            style = Stroke(stroke * 0.85f)
                        )
                        val a2 = a1 + (PI / 6.0)
                        val d = r * 1.73205f
                        drawCircle(
                            color = p.accentCyan.copy(alpha = 0.055f),
                            radius = r,
                            center = Offset(center.x + (d * cos(a2)).toFloat(), center.y + (d * sin(a2)).toFloat()),
                            style = Stroke(stroke * 0.8f)
                        )
                    }
                }
            } else {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(p.accentCyan.copy(alpha = if (p.isLight) 0.08f else 0.10f), Color.Transparent),
                        center = Offset(w * 0.18f, h * 0.12f),
                        radius = w * 0.45f
                    ),
                    radius = w * 0.45f,
                    center = Offset(w * 0.18f, h * 0.12f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(p.accentAmethyst.copy(alpha = if (p.isLight) 0.06f else 0.08f), Color.Transparent),
                        center = Offset(w * 0.86f, h * 0.78f),
                        radius = w * 0.45f
                    ),
                    radius = w * 0.45f,
                    center = Offset(w * 0.86f, h * 0.78f)
                )
            }
        }
        content()
    }
}
