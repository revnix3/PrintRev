package com.printrev.core.image

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The per-pixel steps of the editor that a colour matrix cannot do: shadows and highlights,
 * sharpening and a vignette. Pixels are packed ARGB ints, the way Android hands them out, so the
 * same code runs on the phone and in plain JVM tests.
 */
object PixelOps {

    /**
     * A 256-step curve. [shadows] above 0 lifts the dark end, below 0 deepens it; [highlights] above 0
     * brightens the light end, below 0 pulls it back (useful on glare). Both run -1..1. Black and white
     * stay where they are, so text keeps its edge.
     */
    fun toneCurve(shadows: Float, highlights: Float): IntArray = IntArray(256) { i ->
        val x = i / 255f
        // Weights peak in the lower or upper third and fade to zero at both ends.
        val sw = (1f - x) * (1f - x) * x * 4f
        val hw = x * x * (1f - x) * 4f
        val y = x + shadows * 0.45f * sw + highlights * 0.45f * hw
        (y * 255f).roundToInt().coerceIn(0, 255)
    }

    fun applyCurve(px: IntArray, lut: IntArray) {
        for (i in px.indices) {
            val c = px[i]
            px[i] = (c and 0xFF000000.toInt()) or (lut[(c shr 16) and 255] shl 16) or (lut[(c shr 8) and 255] shl 8) or lut[c and 255]
        }
    }

    /** Unsharp mask with a 3x3 blur. [amount] 0..1; 1 is strong but still clean on text. */
    fun sharpen(px: IntArray, w: Int, h: Int, amount: Float) {
        if (amount <= 0f || w < 3 || h < 3) return
        val src = px.copyOf()
        val k = amount * 1.6f
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val i = row + x
                var r = 0; var g = 0; var b = 0
                for (dy in -1..1) for (dx in -1..1) {
                    val c = src[i + dy * w + dx]
                    r += (c shr 16) and 255; g += (c shr 8) and 255; b += c and 255
                }
                val c = src[i]
                val cr = (c shr 16) and 255; val cg = (c shr 8) and 255; val cb = c and 255
                val nr = (cr + k * (cr - r / 9f)).roundToInt().coerceIn(0, 255)
                val ng = (cg + k * (cg - g / 9f)).roundToInt().coerceIn(0, 255)
                val nb = (cb + k * (cb - b / 9f)).roundToInt().coerceIn(0, 255)
                px[i] = (c and 0xFF000000.toInt()) or (nr shl 16) or (ng shl 8) or nb
            }
        }
    }

    /** Darkens (amount > 0) or lightens (amount < 0) the corners. [top] is the first row of this strip in a picture of height [fullH]. */
    fun vignette(px: IntArray, w: Int, rows: Int, top: Int, fullH: Int, amount: Float) {
        if (amount == 0f) return
        val cx = w / 2f; val cy = fullH / 2f
        val maxD = sqrt(cx * cx + cy * cy)
        for (y in 0 until rows) {
            val dy = (top + y) - cy
            for (x in 0 until w) {
                val dx = x - cx
                val d = sqrt(dx * dx + dy * dy) / maxD
                val f = ((d - 0.45f) / 0.55f).coerceIn(0f, 1f)
                if (f == 0f) continue
                val i = y * w + x
                val c = px[i]
                val s = f * f * amount
                fun ch(v: Int) = if (s > 0) (v * (1f - s * 0.7f)).roundToInt() else (v + (255 - v) * (-s) * 0.7f).roundToInt()
                px[i] = (c and 0xFF000000.toInt()) or (ch((c shr 16) and 255).coerceIn(0, 255) shl 16) or
                    (ch((c shr 8) and 255).coerceIn(0, 255) shl 8) or ch(c and 255).coerceIn(0, 255)
            }
        }
    }

    /**
     * How much a picture of [w] x [h] must grow when turned by [degrees] so that no empty corner shows.
     * The result is at least 1.
     */
    fun straightenZoom(w: Int, h: Int, degrees: Float): Float {
        if (degrees == 0f || w <= 0 || h <= 0) return 1f
        val a = Math.toRadians(abs(degrees).toDouble())
        val c = cos(a); val s = sin(a)
        val fit = min(w / (w * c + h * s), h / (w * s + h * c))
        return (1.0 / fit).toFloat()
    }
}

/**
 * Fills the pixels under [mask] from their surroundings, ring by ring from the edge inwards, then
 * softens the filled patch. Meant for lifting a stain, a stamp or a word off paper or a plain
 * background; busy photos get a smooth patch rather than invented detail.
 */
object Inpaint {
    fun fill(px: IntArray, w: Int, h: Int, mask: BooleanArray) {
        var x0 = w; var y0 = h; var x1 = -1; var y1 = -1
        for (y in 0 until h) for (x in 0 until w) if (mask[y * w + x]) { if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y }
        if (x1 < 0) return
        val known = BooleanArray(w * h) { !mask[it] }
        val wantR = FloatArray(w * h); val wantG = FloatArray(w * h); val wantB = FloatArray(w * h)
        val ring = ArrayList<Int>()
        while (true) {
            ring.clear()
            for (y in y0..y1) for (x in x0..x1) {
                val i = y * w + x
                if (known[i]) continue
                var r = 0f; var g = 0f; var b = 0f; var n = 0f
                for (dy in -1..1) for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val xx = x + dx; val yy = y + dy
                    if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue
                    val j = yy * w + xx
                    if (!known[j]) continue
                    val k = if (dx == 0 || dy == 0) 1f else 0.7f
                    val c = px[j]
                    r += ((c shr 16) and 255) * k; g += ((c shr 8) and 255) * k; b += (c and 255) * k; n += k
                }
                if (n > 0f) { wantR[i] = r / n; wantG[i] = g / n; wantB[i] = b / n; ring.add(i) }
            }
            if (ring.isEmpty()) break
            for (i in ring) {
                px[i] = (px[i] and 0xFF000000.toInt()) or (wantR[i].roundToInt().coerceIn(0, 255) shl 16) or (wantG[i].roundToInt().coerceIn(0, 255) shl 8) or wantB[i].roundToInt().coerceIn(0, 255)
                known[i] = true
            }
        }
        // Two soft passes inside the patch hide the rings.
        repeat(2) {
            val src = px.copyOf()
            for (y in y0..y1) for (x in x0..x1) {
                val i = y * w + x
                if (!mask[i]) continue
                var r = 0; var g = 0; var b = 0; var n = 0
                for (dy in -2..2) for (dx in -2..2) {
                    val xx = x + dx; val yy = y + dy
                    if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue
                    val c = src[yy * w + xx]
                    r += (c shr 16) and 255; g += (c shr 8) and 255; b += c and 255; n++
                }
                px[i] = (px[i] and 0xFF000000.toInt()) or ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
            }
        }
    }
}
