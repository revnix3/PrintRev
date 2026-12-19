package com.printrev.app.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.graphicsLayer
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

/**
 * A crow feather built from barbs: one stroked path (so overlaps do not darken), a curved shaft,
 * a narrow leading vane and a wide trailing one, with two splits where barbs part, as real flight
 * feathers do. Tip at (0, -1), quill at (0, 1).
 */
private fun featherPath(): Path {
    val p = Path()
    fun shaft(t: Float): Offset { val y = -1f + 2f * t; return Offset(0.06f * (1 - (2 * t - 1) * (2 * t - 1)), y) }
    // Shaft
    for (i in 0..40) { val o = shaft(i / 40f); if (i == 0) p.moveTo(o.x, o.y) else p.lineTo(o.x, o.y) }
    val gapsLeft = setOf(23, 24, 38); val gapsRight = setOf(16, 17, 31, 32)
    for (i in 2..54) {
        val t = i / 62f                      // vane covers the tip side of the shaft
        val base = shaft(t)
        // sin(π) comes out a hair below zero, and a negative number to the power 0.7 is NaN, which blanks the whole path.
        val profile = sin((t / 0.87f).coerceAtMost(1f) * PI.toFloat()).coerceAtLeast(0f).pow(0.7f)
        val rightLen = 0.30f * profile; val leftLen = 0.14f * profile
        // Barbs sweep toward the tip.
        if (i !in gapsRight) { p.moveTo(base.x, base.y); p.lineTo(base.x + rightLen, base.y - rightLen * 0.75f) }
        if (i !in gapsLeft) { p.moveTo(base.x, base.y); p.lineTo(base.x - leftLen, base.y - leftLen * 0.9f) }
    }
    return p
}

/** A dandelion clock: seeds on thin stalks with a parachute of hairs, around a small head. */
private fun dandelionPath(): Path {
    val p = Path()
    val n = 34
    for (i in 0 until n) {
        val a = (2 * PI * i / n).toFloat() + (if (i % 2 == 0) 0.04f else -0.03f)
        val r0 = 0.1f; val r1 = if (i % 3 == 0) 0.78f else 0.86f
        val ex = r1 * cos(a); val ey = r1 * sin(a)
        p.moveTo(r0 * cos(a), r0 * sin(a)); p.lineTo(ex, ey)
        for (k in -3..3) {
            val b = a + k * 0.22f
            p.moveTo(ex, ey); p.lineTo(ex + 0.13f * cos(b), ey + 0.13f * sin(b))
        }
    }
    return p
}

/** A single seed drifting away from the clock. */
private fun seedPath(): Path = Path().apply {
    moveTo(0f, 0.6f); lineTo(0f, -0.35f)
    for (k in -4..4) { val b = (-PI / 2).toFloat() + k * 0.24f; moveTo(0f, -0.35f); lineTo(0.42f * cos(b), -0.35f + 0.42f * sin(b)) }
    moveTo(-0.04f, 0.6f); lineTo(0.04f, 0.6f)
}

enum class Motif { FEATHER, DANDELION, LEAVES }

/** Feathers for the ink palettes (the crow of the logo), seeds for moss, autumn leaves for sepia. */
fun motifFor(p: com.printrev.core.model.ThemePalette, choice: com.printrev.core.model.BackdropMotif): Motif = when (choice) {
    com.printrev.core.model.BackdropMotif.FEATHERS -> Motif.FEATHER
    com.printrev.core.model.BackdropMotif.DANDELION -> Motif.DANDELION
    com.printrev.core.model.BackdropMotif.LEAVES -> Motif.LEAVES
    com.printrev.core.model.BackdropMotif.AUTO -> when (p) {
        // Crow feathers are the app's own mark; the green palette gets dandelion seeds instead.
        com.printrev.core.model.ThemePalette.MOSS -> Motif.DANDELION
        else -> Motif.FEATHER
    }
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
    // Two more toward the middle, so the drawing still shows where big cards cover the corners.
    LeafSpot(0.62f, 0.36f, 0.22f, 140f, false, 0.25f),
    LeafSpot(0.22f, 0.24f, 0.20f, -70f, false, -0.2f),
)

@Composable
fun LeafBackdrop(modifier: Modifier = Modifier, motif: Motif = Motif.LEAVES) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.3f
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val maple = remember { maplePath() }
    val blade = remember { bladePath() }
    val feather = remember { featherPath() }
    val dandelion = remember { dandelionPath() }
    val seed = remember { seedPath() }
    // Light pages need a touch more opacity than dark ones to read as the same faint watermark.
    val alpha = if (dark) 0.2f else 0.11f
    val accent = scheme.primary
    // The drawing never moves, so it is painted once into a bitmap the size of the screen and then
    // only copied; its own layer keeps scrolling lists and ripples from repainting the paths.
    Spacer(modifier.graphicsLayer { }.drawWithCache {
        val w = size.width.toInt().coerceAtLeast(1); val h = size.height.toInt().coerceAtLeast(1)
        val img = ImageBitmap(w, h)
        CanvasDrawScope().draw(this, layoutDirection, androidx.compose.ui.graphics.Canvas(img), size) {
            for (s in Spots) {
                // shade > 0 moves toward the page colour, < 0 toward the ink: small steps of one hue.
                val tone = if (s.shade >= 0) lerp(accent, scheme.background, s.shade * 0.5f) else lerp(accent, scheme.onBackground, -s.shade * 0.4f)
                val fill = tone.copy(alpha = alpha)
                val vein = lerp(tone, scheme.background, 0.35f).copy(alpha = alpha * 0.9f)
                val x = (if (rtl) 1f - s.x else s.x) * size.width
                val y = s.y * size.height
                val px = s.size * size.width / 2f
                val ang = if (rtl) -s.angle else s.angle
                when (motif) {
                    Motif.LEAVES -> drawLeaf(if (s.maple) maple else blade, s.maple, Offset(x, y), px, ang, fill, vein)
                    Motif.FEATHER -> drawStrokes(feather, Offset(x, y), px * (if (s.maple) 1.15f else 0.8f), ang + (if (s.maple) 20f else -10f), fill.copy(alpha = alpha * 1.25f), 0.012f)
                    Motif.DANDELION -> if (s.maple) drawStrokes(dandelion, Offset(x, y), px * 0.85f, ang, fill.copy(alpha = alpha * 1.3f), 0.01f)
                        else drawStrokes(seed, Offset(x, y), px * 0.45f, ang - 30f, fill.copy(alpha = alpha * 1.3f), 0.022f)
                }
            }
        }
        onDrawBehind { drawImage(img) }
    })
}

private fun DrawScope.drawStrokes(shape: Path, at: Offset, half: Float, angle: Float, color: Color, width: Float) {
    translate(at.x, at.y) {
        rotate(angle, pivot = Offset.Zero) {
            scale(half, half, pivot = Offset.Zero) {
                drawPath(shape, color, style = Stroke(width = width, cap = StrokeCap.Round))
            }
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
