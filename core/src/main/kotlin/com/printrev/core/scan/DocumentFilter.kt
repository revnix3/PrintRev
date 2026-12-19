package com.printrev.core.scan

import kotlinx.serialization.Serializable
import kotlin.math.max
import kotlin.math.min

/** How a camera page is cleaned up for printing. */
@Serializable
enum class DocFilter {
    /** Straightened only. */
    ORIGINAL,
    /** Paper made white and shadows lifted, colours kept (receipts, forms with stamps). */
    DOCUMENT,
    /** As [DOCUMENT], in grey. */
    GRAY,
    /** Clean black text on white: least ink, best for copies of text. */
    BW,
    /** As [DOCUMENT] with livelier colour: charts, highlighter, coloured handouts. */
    MAGIC,
}

/**
 * Lighting estimate of a photographed page: the paper colour at each point, from a small copy of the
 * page. Dividing by it whitens the paper, removes the shadow of the phone and the colour cast of the
 * lamp, and leaves ink where it was.
 */
class PaperLight internal constructor(private val r: IntArray, private val g: IntArray, private val b: IntArray, val w: Int, val h: Int) {
    /** Paper colour (r, g, b) at a point of the full page given as a fraction of its width and height. */
    fun at(fx: Double, fy: Double, out: IntArray) {
        val x = (fx * (w - 1)).coerceIn(0.0, (w - 1).toDouble())
        val y = (fy * (h - 1)).coerceIn(0.0, (h - 1).toDouble())
        val x0 = x.toInt(); val y0 = y.toInt()
        val x1 = min(x0 + 1, w - 1); val y1 = min(y0 + 1, h - 1)
        val ax = x - x0; val ay = y - y0
        out[0] = lerp(r, x0, x1, y0, y1, ax, ay); out[1] = lerp(g, x0, x1, y0, y1, ax, ay); out[2] = lerp(b, x0, x1, y0, y1, ax, ay)
    }

    private fun lerp(a: IntArray, x0: Int, x1: Int, y0: Int, y1: Int, ax: Double, ay: Double): Int {
        val top = a[y0 * w + x0] * (1 - ax) + a[y0 * w + x1] * ax
        val bot = a[y1 * w + x0] * (1 - ax) + a[y1 * w + x1] * ax
        return (top * (1 - ay) + bot * ay).toInt()
    }
}

object DocumentFilter {
    /**
     * Estimates the paper light from a small copy of the straightened page ([small] ARGB, about 200 px
     * wide). A local maximum lifts the paper over the text, then a blur smooths the result.
     */
    fun estimateLight(small: IntArray, w: Int, h: Int): PaperLight {
        val radius = max(2, max(w, h) / 20)
        fun channel(shift: Int): IntArray {
            val c = IntArray(w * h) { (small[it] shr shift) and 0xFF }
            val m = maxFilter(c, w, h, radius)
            return DocumentDetector.boxBlur(m, w, h, radius).also { a -> for (i in a.indices) a[i] = a[i].coerceAtLeast(24) }
        }
        return PaperLight(channel(16), channel(8), channel(0), w, h)
    }

    private fun maxFilter(src: IntArray, w: Int, h: Int, r: Int): IntArray {
        val tmp = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var m = 0
            for (k in max(0, x - r)..min(w - 1, x + r)) m = max(m, src[y * w + k])
            tmp[y * w + x] = m
        }
        val out = IntArray(w * h)
        for (x in 0 until w) for (y in 0 until h) {
            var m = 0
            for (k in max(0, y - r)..min(h - 1, y + r)) m = max(m, tmp[k * w + x])
            out[y * w + x] = m
        }
        return out
    }

    /**
     * Applies [filter] in place to a strip of the full page: [pixels] holds rows [y0] until [y0] + rows
     * of a page [fullW] x [fullH]. Working in strips keeps memory low on a 12 MP photo.
     */
    fun apply(filter: DocFilter, pixels: IntArray, fullW: Int, fullH: Int, y0: Int, rows: Int, light: PaperLight?) {
        if (filter == DocFilter.ORIGINAL) return
        val paper = IntArray(3)
        for (j in 0 until rows) {
            val fy = (y0 + j).toDouble() / max(1, fullH - 1)
            for (x in 0 until fullW) {
                val i = j * fullW + x
                val p = pixels[i]
                var r = (p shr 16) and 0xFF; var g = (p shr 8) and 0xFF; var b = p and 0xFF
                if (light != null) {
                    light.at(x.toDouble() / max(1, fullW - 1), fy, paper)
                    r = min(255, r * 255 / paper[0]); g = min(255, g * 255 / paper[1]); b = min(255, b * 255 / paper[2])
                }
                when (filter) {
                    DocFilter.DOCUMENT -> { r = levels(r); g = levels(g); b = levels(b) }
                    DocFilter.GRAY -> { val v = levels((r * 299 + g * 587 + b * 114) / 1000); r = v; g = v; b = v }
                    DocFilter.BW -> { val v = blackWhite((r * 299 + g * 587 + b * 114) / 1000); r = v; g = v; b = v }
                    DocFilter.MAGIC -> {
                        r = levels(r); g = levels(g); b = levels(b)
                        val l = (r * 299 + g * 587 + b * 114) / 1000
                        r = (l + (r - l) * 3 / 2).coerceIn(0, 255); g = (l + (g - l) * 3 / 2).coerceIn(0, 255); b = (l + (b - l) * 3 / 2).coerceIn(0, 255)
                    }
                    DocFilter.ORIGINAL -> {}
                }
                pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
    }

    /** Pushes near-white to white and deepens dark ink a little (input already divided by the paper light). */
    internal fun levels(v: Int): Int = when {
        v >= 232 -> 255
        v <= 24 -> 0
        else -> ((v - 24) * 255 / (232 - 24)).let { (it * it / 255 * 0.35 + it * 0.65).toInt() }.coerceIn(0, 255)
    }

    /** Black below 150, white above 205, a short soft ramp between so letters keep smooth edges. */
    internal fun blackWhite(v: Int): Int = when { v <= 150 -> 0; v >= 205 -> 255; else -> (v - 150) * 255 / 55 }
}
