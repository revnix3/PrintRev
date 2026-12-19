package com.printrev.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/*
 * Faint leaves behind the main tabs. They take the palette's accent and shift it a little toward
 * the page colour or the ink, so each leaf sits at a slightly different shade, and they hug the
 * corners so text never sits on a busy patch.
 */

/** Five-lobed maple outline in a unit box centred on the stem joint (y grows downward). */
private val MapleTips = floatArrayOf(0f, 0.98f, -0.98f, 2.0f, -2.0f)
private val MapleLengths = floatArrayOf(1f, 0.9f, 0.9f, 0.6f, 0.6f)
private val MapleWidths = floatArrayOf(0.62f, 0.6f, 0.6f, 0.5f, 0.5f)

private fun maplePath(): Path {
    val path = Path()
    val n = 540
    for (i in 0 until n) {
        val a = (2 * PI * i / n - PI).toFloat()
        var r = 0.36f
        for (k in MapleTips.indices) {
            val d = abs(atan2(sin(a - MapleTips[k]), cos(a - MapleTips[k])))
            if (d < MapleWidths[k]) r = max(r, 0.36f + (MapleLengths[k] - 0.36f) * (1 - d / MapleWidths[k]).pow(1.1f))
        }
        r += max(0f, cos(a * 16)).pow(6) * 0.07f * (r - 0.36f) / 0.6f
        val back = abs(abs(a) - PI.toFloat())
        if (back < 0.35f) r = min(r, 0.22f + 0.4f * back)
        val x = r * sin(a); val y = -r * cos(a)
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    return path
}

/** A plain pointed leaf (like a willow or laurel), tip up, base at the origin. */
private fun bladePath(): Path = Path().apply {
    moveTo(0f, 0f)
    cubicTo(-0.42f, -0.25f, -0.34f, -0.78f, 0f, -1f)
    cubicTo(0.34f, -0.78f, 0.42f, -0.25f, 0f, 0f)
    close()
}

/** Where each leaf sits: fractions of the screen, size as a fraction of the width, angle, kind and shade. */
private class LeafSpot(val x: Float, val y: Float, val size: Float, val angle: Float, val maple: Boolean, val shade: Float)

private val Spots = listOf(
    LeafSpot(1.02f, 0.03f, 0.62f, -32f, true, 0.00f),
    LeafSpot(0.80f, 0.14f, 0.26f, 24f, false, 0.35f),
    LeafSpot(-0.06f, 0.50f, 0.30f, 58f, false, -0.30f),
    LeafSpot(0.06f, 0.94f, 0.55f, 18f, true, 0.20f),
    LeafSpot(0.34f, 1.02f, 0.24f, -40f, false, -0.15f),
    LeafSpot(1.04f, 0.70f, 0.36f, -110f, true, 0.45f),
)

@Composable
fun LeafBackdrop(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.3f
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val maple = remember { maplePath() }
    val blade = remember { bladePath() }
    // Light pages need a touch more opacity than dark ones to read as the same faint watermark.
    val alpha = if (dark) 0.08f else 0.09f
    val accent = scheme.primary
    Canvas(modifier) {
        for (s in Spots) {
            // shade > 0 moves toward the page colour, < 0 toward the ink: small steps of one hue.
            val tone = if (s.shade >= 0) lerp(accent, scheme.background, s.shade * 0.5f) else lerp(accent, scheme.onBackground, -s.shade * 0.4f)
            val fill = tone.copy(alpha = alpha)
            val vein = lerp(tone, scheme.background, 0.35f).copy(alpha = alpha * 0.9f)
            val x = (if (rtl) 1f - s.x else s.x) * size.width
            val y = s.y * size.height
            val px = s.size * size.width / 2f
            val ang = if (rtl) -s.angle else s.angle
            drawLeaf(if (s.maple) maple else blade, s.maple, Offset(x, y), px, ang, fill, vein)
        }
    }
}

private fun DrawScope.drawLeaf(shape: Path, maple: Boolean, at: Offset, half: Float, angle: Float, fill: Color, vein: Color) {
    translate(at.x, at.y) {
        rotate(angle, pivot = Offset.Zero) {
            scale(half, half, pivot = Offset.Zero) {
                drawPath(shape, fill)
                val w = Stroke(width = 0.018f, cap = StrokeCap.Round)
                if (maple) {
                    drawLine(fill, Offset(0f, 0f), Offset(0f, 0.55f), strokeWidth = 0.035f, cap = StrokeCap.Round)
                    for (k in MapleTips.indices) {
                        val a = MapleTips[k]; val len = MapleLengths[k] * 0.82f
                        drawLine(vein, Offset.Zero, Offset(len * sin(a), -len * cos(a)), strokeWidth = w.width, cap = StrokeCap.Round)
                    }
                } else {
                    drawLine(vein, Offset(0f, 0.18f), Offset(0f, -0.9f), strokeWidth = w.width, cap = StrokeCap.Round)
                    for (t in 1..4) {
                        val y = -0.18f * t
                        drawLine(vein, Offset(0f, y), Offset(-0.2f, y - 0.14f), strokeWidth = w.width * 0.8f, cap = StrokeCap.Round)
                        drawLine(vein, Offset(0f, y), Offset(0.2f, y - 0.14f), strokeWidth = w.width * 0.8f, cap = StrokeCap.Round)
                    }
                }
            }
        }
    }
}
