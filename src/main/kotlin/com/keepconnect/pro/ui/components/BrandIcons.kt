package com.keepconnect.pro.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.keepconnect.pro.ui.theme.LocalKeepPalette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Reusable sculpted 3D icon badge placed naturally beside every section title.
 */
@Composable
fun SectionIconBadge(
    icon: ImageVector,
    accent: Color,
    size: Dp = 32.dp,
    iconSize: Dp = 18.dp,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(accent.copy(alpha = 0.26f), accent.copy(alpha = 0.08f))
                )
            )
            .border(
                width = 0.9.dp,
                brush = Brush.verticalGradient(listOf(accent.copy(alpha = 0.72f), accent.copy(alpha = 0.20f))),
                shape = shape
            )
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(iconSize)
        )
    }
}

/**
 * Unified Section Header with a natural icon right beside the title + optional subtitle and trailing actions.
 */
@Composable
fun SectionHeaderRow(
    title: String,
    accent: Color,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    icon: ImageVector? = null,
    customIcon: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null
) {
    val p = LocalKeepPalette.current
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (customIcon != null) {
                customIcon()
            } else if (icon != null) {
                SectionIconBadge(icon = icon, accent = accent)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = p.textPrimary,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        color = p.textMuted,
                        fontSize = 11.2.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        if (trailing != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                content = trailing
            )
        }
    }
}

// ==================== Authentic Vector Brand Icons (3D Multi-Layer) ====================

/**
 * Authentic Firefox emblem: 3D indigo-violet globe wrapped by a glowing orange-gold-crimson fox tail & ear silhouette.
 */
@Composable
fun FirefoxBrandIcon(
    size: Dp = 36.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val c = Offset(w * 0.50f, h * 0.52f)
        val r = this.size.minDimension * 0.45f

        // 1. Deep purple-blue Mozilla globe
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF8B5CF6), Color(0xFF4F46E5), Color(0xFF1E1B4B)),
                center = Offset(c.x - r * 0.16f, c.y - r * 0.18f),
                radius = r * 1.15f
            ),
            radius = r * 0.72f,
            center = Offset(c.x + r * 0.04f, c.y + r * 0.02f)
        )

        // Subtle globe continents sheen
        drawArc(
            color = Color(0xFF38BDF8).copy(alpha = 0.38f),
            startAngle = 195f,
            sweepAngle = 105f,
            useCenter = false,
            topLeft = Offset(c.x - r * 0.48f, c.y - r * 0.46f),
            size = Size(r * 1.05f, r * 0.92f),
            style = Stroke(width = r * 0.14f, cap = StrokeCap.Round)
        )

        // 2. Sweeping fiery fox tail wrapping bottom-left to top-right
        val outerFlame = Path().apply {
            moveTo(c.x + r * 0.62f, c.y - r * 0.62f)
            cubicTo(
                c.x + r * 1.06f, c.y - r * 0.08f,
                c.x + r * 0.84f, c.y + r * 0.96f,
                c.x - r * 0.06f, c.y + r * 0.94f
            )
            cubicTo(
                c.x - r * 0.94f, c.y + r * 0.90f,
                c.x - r * 1.08f, c.y - r * 0.12f,
                c.x - r * 0.42f, c.y - r * 0.78f
            )
            // Fox ear peak
            cubicTo(
                c.x - r * 0.24f, c.y - r * 0.96f,
                c.x - r * 0.04f, c.y - r * 0.76f,
                c.x - r * 0.06f, c.y - r * 0.50f
            )
            // Snout curving inward toward globe
            cubicTo(
                c.x + r * 0.20f, c.y - r * 0.48f,
                c.x + r * 0.34f, c.y - r * 0.34f,
                c.x + r * 0.22f, c.y - r * 0.18f
            )
            cubicTo(
                c.x - r * 0.06f, c.y - r * 0.24f,
                c.x - r * 0.36f, c.y - r * 0.08f,
                c.x - r * 0.32f, c.y + r * 0.24f
            )
            cubicTo(
                c.x - r * 0.26f, c.y + r * 0.56f,
                c.x + r * 0.26f, c.y + r * 0.60f,
                c.x + r * 0.48f, c.y + r * 0.22f
            )
            cubicTo(
                c.x + r * 0.66f, c.y - r * 0.08f,
                c.x + r * 0.56f, c.y - r * 0.42f,
                c.x + r * 0.62f, c.y - r * 0.62f
            )
            close()
        }

        drawPath(
            path = outerFlame,
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFFFFE047), Color(0xFFFF8A1E), Color(0xFFFF3B30), Color(0xFFD91E63)),
                start = Offset(c.x - r * 0.7f, c.y - r * 0.9f),
                end = Offset(c.x + r * 0.8f, c.y + r * 0.85f)
            )
        )

        // 3. Golden inner flame highlight along fox head & tail crest
        drawArc(
            brush = Brush.linearGradient(listOf(Color(0xFFFFF59D), Color(0xFFFFA726), Color.Transparent)),
            startAngle = 110f,
            sweepAngle = 145f,
            useCenter = false,
            topLeft = Offset(c.x - r * 0.84f, c.y - r * 0.84f),
            size = Size(r * 1.68f, r * 1.68f),
            style = Stroke(width = r * 0.13f, cap = StrokeCap.Round)
        )
    }
}

/**
 * Authentic Psiphon Free VPN 3D crimson-coral orbital "P" emblem with metallic rim & glowing core.
 */
@Composable
fun PsiphonBrandIcon(
    size: Dp = 36.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension * 0.44f

        // 3D Crimson-Red metallic sphere backing
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFFFF5A5F), Color(0xFFDC2626), Color(0xFF7F1D1D)),
                center = Offset(c.x - r * 0.22f, c.y - r * 0.22f),
                radius = r * 1.35f
            ),
            radius = r,
            center = c
        )

        // Subtle outer specular metallic ring
        drawCircle(
            brush = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.55f), Color(0xFF7F1D1D).copy(alpha = 0.4f))),
            radius = r,
            center = c,
            style = Stroke(width = 1.4.dp.toPx())
        )

        // Crisp sculptural white "P" + anti-censorship orbital arc
        val sw = (r * 0.24f).coerceAtLeast(2.2.dp.toPx())
        // Vertical stem of P
        drawLine(
            color = Color.White,
            start = Offset(c.x - r * 0.26f, c.y - r * 0.44f),
            end = Offset(c.x - r * 0.26f, c.y + r * 0.46f),
            strokeWidth = sw,
            cap = StrokeCap.Round
        )
        // Curved top bowl of P
        drawArc(
            color = Color.White,
            startAngle = -90f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(c.x - r * 0.48f, c.y - r * 0.44f),
            size = Size(r * 0.90f, r * 0.54f),
            style = Stroke(width = sw, cap = StrokeCap.Round)
        )
        // Glowing golden-amber signal dot symbolizing open tunnel breakthrough
        drawCircle(
            color = Color(0xFFFDE047),
            radius = r * 0.14f,
            center = Offset(c.x + r * 0.34f, c.y + r * 0.36f)
        )
    }
}

/**
 * Authentic Cloudflare WARP Free (1.1.1.1 Turbo) emblem: 3D luminous amber-coral cloud + white-gold lightning bolt.
 */
@Composable
fun CloudflareWarpBrandIcon(
    size: Dp = 36.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val c = Offset(w / 2f, h / 2f)
        val r = this.size.minDimension * 0.45f

        // Soft warm ambient halo
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFFF97316).copy(alpha = 0.36f), Color(0xFFEA580C).copy(alpha = 0.14f), Color.Transparent),
                center = c,
                radius = r * 1.18f
            ),
            radius = r * 1.18f,
            center = c
        )

        // 3D Rounded Ember-Orange Squircle Backing
        val corner = r * 0.56f
        val pad = w * 0.08f
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFFFB923C), Color(0xFFF97316), Color(0xFFC2410C)),
                start = Offset(pad, pad),
                end = Offset(w - pad, h - pad)
            ),
            topLeft = Offset(pad, pad),
            size = Size(w - pad * 2f, h - pad * 2f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner, corner)
        )
        drawRoundRect(
            brush = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.55f), Color.Transparent)),
            topLeft = Offset(pad, pad),
            size = Size(w - pad * 2f, h - pad * 2f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner, corner),
            style = Stroke(width = 1.25.dp.toPx())
        )

        // Crisp stylized Turbo Bolt ("WARP 1.1.1.1")
        val bolt = Path().apply {
            moveTo(w * 0.57f, h * 0.19f)
            lineTo(w * 0.28f, h * 0.54f)
            lineTo(w * 0.49f, h * 0.54f)
            lineTo(w * 0.43f, h * 0.81f)
            lineTo(w * 0.72f, h * 0.46f)
            lineTo(w * 0.51f, h * 0.46f)
            close()
        }
        drawPath(
            path = bolt,
            brush = Brush.verticalGradient(listOf(Color.White, Color(0xFFFEF3C7)))
        )
    }
}

/**
 * Authentic Aether MASQUE quantum orbital emblem (3D intersecting rings + luminous core).
 */
@Composable
fun AetherBrandIcon(
    size: Dp = 36.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension * 0.44f

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF22D3EE).copy(alpha = 0.32f), Color(0xFF312E81).copy(alpha = 0.22f), Color.Transparent),
                center = c,
                radius = r * 1.15f
            ),
            radius = r * 1.15f,
            center = c
        )

        val ringStroke = Stroke(width = (r * 0.14f).coerceAtLeast(1.6.dp.toPx()), cap = StrokeCap.Round)
        for (deg in listOf(-32f, 32f, 90f)) {
            rotate(degrees = deg, pivot = c) {
                drawOval(
                    brush = Brush.linearGradient(listOf(Color(0xFF22D3EE), Color(0xFFA855F7), Color(0xFF38BDF8))),
                    topLeft = Offset(c.x - r * 0.92f, c.y - r * 0.42f),
                    size = Size(r * 1.84f, r * 0.84f),
                    style = ringStroke
                )
            }
        }

        drawCircle(
            brush = Brush.radialGradient(listOf(Color.White, Color(0xFF22D3EE), Color(0xFF0284C7)), center = c, radius = r * 0.34f),
            radius = r * 0.32f,
            center = c
        )
    }
}

/**
 * Authentic Serverless Anti-DPI emblem: golden sculpted shield with fragmented TLS wave bars.
 */
@Composable
fun ServerlessAntiDpiIcon(
    size: Dp = 36.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val cy = h / 2f

        // Sleek 3D Golden Hexagonal Prism (modern non-shield emblem)
        val hex = Path().apply {
            moveTo(cx, h * 0.06f)
            lineTo(w * 0.89f, h * 0.28f)
            lineTo(w * 0.89f, h * 0.72f)
            lineTo(cx, h * 0.94f)
            lineTo(w * 0.11f, h * 0.72f)
            lineTo(w * 0.11f, h * 0.28f)
            close()
        }
        drawPath(
            path = hex,
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFFFEF08A), Color(0xFFF59E0B), Color(0xFFB45309)),
                start = Offset(0f, 0f),
                end = Offset(w, h)
            )
        )
        drawPath(
            path = hex,
            color = Color.White.copy(alpha = 0.55f),
            style = Stroke(width = 1.25.dp.toPx(), join = StrokeJoin.Round)
        )
        // Fragmented TLS packet segments gliding through the prism
        val barWidth = (w * 0.075f).coerceAtLeast(1.8.dp.toPx())
        drawLine(Color(0xFF1E1306), Offset(w * 0.26f, h * 0.37f), Offset(w * 0.44f, h * 0.37f), strokeWidth = barWidth, cap = StrokeCap.Round)
        drawLine(Color(0xFF1E1306), Offset(w * 0.54f, h * 0.37f), Offset(w * 0.74f, h * 0.37f), strokeWidth = barWidth, cap = StrokeCap.Round)
        drawLine(Color(0xFF1E1306), Offset(w * 0.24f, cy), Offset(w * 0.52f, cy), strokeWidth = barWidth, cap = StrokeCap.Round)
        drawLine(Color(0xFF1E1306), Offset(w * 0.62f, cy), Offset(w * 0.76f, cy), strokeWidth = barWidth, cap = StrokeCap.Round)
        drawLine(Color(0xFF1E1306), Offset(w * 0.32f, h * 0.63f), Offset(w * 0.68f, h * 0.63f), strokeWidth = barWidth, cap = StrokeCap.Round)
    }
}

/**
 * Authentic Tap Free Config (KeepConfig) emblem: emerald-teal crystal hexagon with glowing lightning bolt.
 */
@Composable
fun KeepConfigBrandIcon(
    size: Dp = 36.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension * 0.45f
        val hex = Path().apply {
            for (i in 0 until 6) {
                val a = (-90.0 + i * 60.0) * (PI / 180.0)
                val x = c.x + (r * cos(a)).toFloat()
                val y = c.y + (r * sin(a)).toFloat()
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
        drawPath(
            path = hex,
            brush = Brush.linearGradient(listOf(Color(0xFF2DD4BF), Color(0xFF10B981), Color(0xFF0284C7)))
        )
        drawPath(
            path = hex,
            color = Color.White.copy(alpha = 0.48f),
            style = Stroke(width = 1.2.dp.toPx(), join = StrokeJoin.Round)
        )
        val bolt = Path().apply {
            moveTo(c.x + r * 0.12f, c.y - r * 0.56f)
            lineTo(c.x - r * 0.34f, c.y + r * 0.08f)
            lineTo(c.x + r * 0.02f, c.y + r * 0.08f)
            lineTo(c.x - r * 0.14f, c.y + r * 0.58f)
            lineTo(c.x + r * 0.36f, c.y - r * 0.08f)
            lineTo(c.x - r * 0.02f, c.y - r * 0.08f)
            close()
        }
        drawPath(path = bolt, color = Color.White)
    }
}

/**
 * Authentic DNS Tunnel emblem (WhiteDNS / MasterDNS / VayDNS / SlipNet): 3D emerald-cyan mesh globe with packet nodes.
 */
@Composable
fun DnsTunnelBrandIcon(
    size: Dp = 32.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension * 0.42f

        drawCircle(
            brush = Brush.radialGradient(listOf(Color(0xFF10B981).copy(0.32f), Color(0xFF064E3B).copy(0.25f)), center = c, radius = r),
            radius = r,
            center = c
        )
        val st = Stroke(width = 1.5.dp.toPx())
        drawCircle(Color(0xFF34D399), radius = r, center = c, style = st)
        drawOval(
            color = Color(0xFF22D3EE).copy(alpha = 0.85f),
            topLeft = Offset(c.x - r * 0.48f, c.y - r),
            size = Size(r * 0.96f, r * 2f),
            style = Stroke(width = 1.2.dp.toPx())
        )
        drawLine(Color(0xFF34D399), Offset(c.x - r, c.y), Offset(c.x + r, c.y), strokeWidth = 1.2.dp.toPx())
        // Orbital tunnel packet dots
        drawCircle(Color(0xFFFDE047), radius = r * 0.18f, center = Offset(c.x - r * 0.62f, c.y - r * 0.45f))
        drawCircle(Color(0xFF22D3EE), radius = r * 0.18f, center = Offset(c.x + r * 0.64f, c.y + r * 0.42f))
    }
}

/**
 * Authentic OpenVPN emblem: vibrant orange open-arc shield with dark navy central keyhole.
 */
@Composable
fun OpenVpnBrandIcon(
    size: Dp = 32.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension * 0.43f

        // Dark navy backing disc
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF1E293B), Color(0xFF0F172A)),
                center = c,
                radius = r * 1.05f
            ),
            radius = r * 1.05f,
            center = c
        )

        // Iconic OpenVPN orange C-arc open at bottom
        drawArc(
            brush = Brush.verticalGradient(listOf(Color(0xFFFF9A2E), Color(0xFFEA580C))),
            startAngle = 128f,
            sweepAngle = 284f,
            useCenter = false,
            topLeft = Offset(c.x - r * 0.80f, c.y - r * 0.80f),
            size = Size(r * 1.60f, r * 1.60f),
            style = Stroke(width = (r * 0.34f).coerceAtLeast(3.dp.toPx()), cap = StrokeCap.Round)
        )

        // Central white/orange keyhole dot + tapered slot
        drawCircle(
            color = Color(0xFFFFB24D),
            radius = r * 0.25f,
            center = Offset(c.x, c.y - r * 0.05f)
        )
        val keyhole = Path().apply {
            moveTo(c.x - r * 0.11f, c.y + r * 0.06f)
            lineTo(c.x + r * 0.11f, c.y + r * 0.06f)
            lineTo(c.x + r * 0.18f, c.y + r * 0.66f)
            lineTo(c.x - r * 0.18f, c.y + r * 0.66f)
            close()
        }
        drawPath(path = keyhole, color = Color(0xFFFF9A2E))
    }
}

/**
 * Rich 3D Quantum Connect Hub emblem: multi-layered emerald-cyan orbital ring,
 * 3 illuminated network nodes & luminous central power-link core (replaces plain shield).
 */
@Composable
fun ConnectHubBrandIcon(
    size: Dp = 22.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension * 0.44f

        // Soft ambient radial glow
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF10B981).copy(alpha = 0.36f), Color(0xFF0284C7).copy(alpha = 0.18f), Color.Transparent),
                center = c,
                radius = r * 1.15f
            ),
            radius = r * 1.15f,
            center = c
        )

        // Outer 3D gradient ring
        drawArc(
            brush = Brush.sweepGradient(listOf(Color(0xFF22D3EE), Color(0xFF10B981), Color(0xFF818CF8), Color(0xFF22D3EE))),
            startAngle = -55f,
            sweepAngle = 290f,
            useCenter = false,
            topLeft = Offset(c.x - r * 0.86f, c.y - r * 0.86f),
            size = Size(r * 1.72f, r * 1.72f),
            style = Stroke(width = (r * 0.22f).coerceAtLeast(1.8.dp.toPx()), cap = StrokeCap.Round)
        )

        // Inner diagonal orbit arc
        drawArc(
            brush = Brush.linearGradient(listOf(Color(0xFF67E8F9), Color(0xFF34D399))),
            startAngle = 145f,
            sweepAngle = 150f,
            useCenter = false,
            topLeft = Offset(c.x - r * 0.56f, c.y - r * 0.56f),
            size = Size(r * 1.12f, r * 1.12f),
            style = Stroke(width = (r * 0.14f).coerceAtLeast(1.3.dp.toPx()), cap = StrokeCap.Round)
        )

        // 3 Orbital satellite nodes
        val nodeAngles = listOf(-35.0, 95.0, 215.0)
        val nodeColors = listOf(Color(0xFFFDE047), Color(0xFF34D399), Color(0xFF38BDF8))
        nodeAngles.forEachIndexed { idx, deg ->
            val rad = deg * (PI / 180.0)
            val pt = Offset(c.x + (r * 0.86f * cos(rad)).toFloat(), c.y + (r * 0.86f * sin(rad)).toFloat())
            drawCircle(color = nodeColors[idx], radius = (r * 0.17f).coerceAtLeast(1.6.dp.toPx()), center = pt)
        }

        // Luminous central link core
        drawCircle(
            brush = Brush.radialGradient(listOf(Color.White, Color(0xFF34D399), Color(0xFF059669)), center = c, radius = r * 0.36f),
            radius = r * 0.34f,
            center = c
        )
    }
}

/**
 * Custom DogLog emblem: expressive 3D-styled friendly dog face with floppy ears,
 * warm golden-amber gradient coat, glossy eyes, cute nose & smile.
 */
@Composable
fun DogLogBrandIcon(
    size: Dp = 22.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w * 0.50f
        val cy = h * 0.54f
        val r = this.size.minDimension * 0.36f

        // Left & right floppy ears (warm chestnut brown)
        val earBrush = Brush.verticalGradient(listOf(Color(0xFFB45309), Color(0xFF78350F)))
        val leftEar = Path().apply {
            moveTo(cx - r * 0.72f, cy - r * 0.58f)
            cubicTo(cx - r * 1.28f, cy - r * 0.54f, cx - r * 1.32f, cy + r * 0.42f, cx - r * 0.92f, cy + r * 0.62f)
            cubicTo(cx - r * 0.68f, cy + r * 0.72f, cx - r * 0.58f, cy + r * 0.14f, cx - r * 0.58f, cy - r * 0.25f)
            close()
        }
        val rightEar = Path().apply {
            moveTo(cx + r * 0.72f, cy - r * 0.58f)
            cubicTo(cx + r * 1.28f, cy - r * 0.54f, cx + r * 1.32f, cy + r * 0.42f, cx + r * 0.92f, cy + r * 0.62f)
            cubicTo(cx + r * 0.68f, cy + r * 0.72f, cx + r * 0.58f, cy + r * 0.14f, cx + r * 0.58f, cy - r * 0.25f)
            close()
        }
        drawPath(leftEar, brush = earBrush)
        drawPath(rightEar, brush = earBrush)

        // Head base (warm golden-amber coat)
        drawOval(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFFFDE68A), Color(0xFFF59E0B), Color(0xFFD97706)),
                center = Offset(cx - r * 0.12f, cy - r * 0.24f),
                radius = r * 1.25f
            ),
            topLeft = Offset(cx - r * 0.86f, cy - r * 0.84f),
            size = Size(r * 1.72f, r * 1.62f)
        )

        // Cream snout patch
        drawOval(
            brush = Brush.verticalGradient(listOf(Color(0xFFFFFBEB), Color(0xFFFEF3C7))),
            topLeft = Offset(cx - r * 0.50f, cy - r * 0.04f),
            size = Size(r * 1.00f, r * 0.76f)
        )

        // Glossy dark eyes with tiny specular shine
        val eyeR = (r * 0.15f).coerceAtLeast(1.3.dp.toPx())
        val leftEye = Offset(cx - r * 0.34f, cy - r * 0.18f)
        val rightEye = Offset(cx + r * 0.34f, cy - r * 0.18f)
        drawCircle(Color(0xFF1E1B4B), radius = eyeR, center = leftEye)
        drawCircle(Color(0xFF1E1B4B), radius = eyeR, center = rightEye)
        drawCircle(Color.White, radius = eyeR * 0.36f, center = Offset(leftEye.x - eyeR * 0.28f, leftEye.y - eyeR * 0.28f))
        drawCircle(Color.White, radius = eyeR * 0.36f, center = Offset(rightEye.x - eyeR * 0.28f, rightEye.y - eyeR * 0.28f))

        // Cute dark button nose
        drawOval(
            color = Color(0xFF1F2937),
            topLeft = Offset(cx - r * 0.22f, cy + r * 0.06f),
            size = Size(r * 0.44f, r * 0.28f)
        )

        // Friendly tongue / smile accent
        drawArc(
            color = Color(0xFFFB7185),
            startAngle = 15f,
            sweepAngle = 150f,
            useCenter = true,
            topLeft = Offset(cx - r * 0.14f, cy + r * 0.36f),
            size = Size(r * 0.28f, r * 0.26f)
        )
        drawLine(
            color = Color(0xFF451A03),
            start = Offset(cx, cy + r * 0.30f),
            end = Offset(cx, cy + r * 0.46f),
            strokeWidth = (r * 0.09f).coerceAtLeast(1.dp.toPx()),
            cap = StrokeCap.Round
        )
    }
}
