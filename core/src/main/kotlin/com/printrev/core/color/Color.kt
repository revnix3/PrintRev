package com.printrev.core.color

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Manual colour corrections. All values are neutral at their defaults.
 * brightness/contrast/saturation are -1..1, gamma 0.5..2, gains 0.8..1.2, blackPoint 0..0.2.
 */
@Serializable
data class ColorAdjustments(
    val brightness: Double = 0.0,
    val contrast: Double = 0.0,
    val gamma: Double = 1.0,
    val saturation: Double = 0.0,
    val redGain: Double = 1.0,
    val greenGain: Double = 1.0,
    val blueGain: Double = 1.0,
    val blackPoint: Double = 0.0,
) {
    val isNeutral: Boolean get() = this == ColorAdjustments()

    fun clamped() = copy(
        brightness = brightness.coerceIn(-1.0, 1.0),
        contrast = contrast.coerceIn(-1.0, 1.0),
        gamma = gamma.coerceIn(0.5, 2.0),
        saturation = saturation.coerceIn(-1.0, 1.0),
        redGain = redGain.coerceIn(0.8, 1.2),
        greenGain = greenGain.coerceIn(0.8, 1.2),
        blueGain = blueGain.coerceIn(0.8, 1.2),
        blackPoint = blackPoint.coerceIn(0.0, 0.2),
    )

    operator fun plus(o: ColorAdjustments) = ColorAdjustments(
        brightness + o.brightness, contrast + o.contrast, gamma * o.gamma, saturation + o.saturation,
        redGain * o.redGain, greenGain * o.greenGain, blueGain * o.blueGain, blackPoint + o.blackPoint,
    ).clamped()

    /** Applies to sRGB values in 0..1 (gamma-encoded), returns 0..1. */
    fun apply(rgb: DoubleArray): DoubleArray {
        var r = rgb[0] * redGain; var g = rgb[1] * greenGain; var b = rgb[2] * blueGain
        // saturation around luminance
        val y = 0.2126 * r + 0.7152 * g + 0.0722 * b
        val s = 1.0 + saturation
        r = y + (r - y) * s; g = y + (g - y) * s; b = y + (b - y) * s
        // contrast around mid-grey, then brightness
        val c = 1.0 + contrast
        fun tone(v: Double): Double {
            var t = (v - 0.5) * c + 0.5 + brightness * 0.25
            t = t.coerceIn(0.0, 1.0)
            if (gamma != 1.0) t = t.pow(1.0 / gamma)
            // black point lifts or lowers the darkest ink: map [0,1] -> [bp,1]
            return blackPoint + (1 - blackPoint) * t
        }
        return doubleArrayOf(tone(r), tone(g), tone(b))
    }
}

/** A 3D lookup table on sRGB (gamma-encoded) values, applied with trilinear interpolation. */
class Lut3D(val size: Int, val data: FloatArray) {
    init { require(size >= 2 && data.size == size * size * size * 3) }

    private fun idx(r: Int, g: Int, b: Int) = ((b * size + g) * size + r) * 3

    fun apply(r: Double, g: Double, b: Double, out: DoubleArray) {
        val n = size - 1
        val fr = (r.coerceIn(0.0, 1.0) * n); val fg = (g.coerceIn(0.0, 1.0) * n); val fb = (b.coerceIn(0.0, 1.0) * n)
        val r0 = min(fr.toInt(), n - 1); val g0 = min(fg.toInt(), n - 1); val b0 = min(fb.toInt(), n - 1)
        val dr = fr - r0; val dg = fg - g0; val db = fb - b0
        for (ch in 0 until 3) {
            fun v(ri: Int, gi: Int, bi: Int) = data[idx(ri, gi, bi) + ch].toDouble()
            val c00 = v(r0, g0, b0) * (1 - dr) + v(r0 + 1, g0, b0) * dr
            val c10 = v(r0, g0 + 1, b0) * (1 - dr) + v(r0 + 1, g0 + 1, b0) * dr
            val c01 = v(r0, g0, b0 + 1) * (1 - dr) + v(r0 + 1, g0, b0 + 1) * dr
            val c11 = v(r0, g0 + 1, b0 + 1) * (1 - dr) + v(r0 + 1, g0 + 1, b0 + 1) * dr
            val c0 = c00 * (1 - dg) + c10 * dg
            val c1 = c01 * (1 - dg) + c11 * dg
            out[ch] = c0 * (1 - db) + c1 * db
        }
    }

    /**
     * Precomputes an 8-bit transform for fast per-pixel use: 32x32x32 grid sampled into a byte table,
     * read back with trilinear interpolation in [ByteLut].
     */
    fun toByteLut(grid: Int = 33): ByteLut {
        val out = DoubleArray(3)
        val table = ByteArray(grid * grid * grid * 3)
        var i = 0
        for (b in 0 until grid) for (g in 0 until grid) for (r in 0 until grid) {
            apply(r / (grid - 1.0), g / (grid - 1.0), b / (grid - 1.0), out)
            table[i++] = (out[0] * 255).roundToInt().coerceIn(0, 255).toByte()
            table[i++] = (out[1] * 255).roundToInt().coerceIn(0, 255).toByte()
            table[i++] = (out[2] * 255).roundToInt().coerceIn(0, 255).toByte()
        }
        return ByteLut(grid, table)
    }

    companion object {
        const val DEFAULT_SIZE = 33

        fun identity(size: Int = DEFAULT_SIZE): Lut3D = build(size) { it }

        fun build(size: Int = DEFAULT_SIZE, f: (DoubleArray) -> DoubleArray): Lut3D {
            val data = FloatArray(size * size * size * 3)
            var i = 0
            val inp = DoubleArray(3)
            for (b in 0 until size) for (g in 0 until size) for (r in 0 until size) {
                inp[0] = r / (size - 1.0); inp[1] = g / (size - 1.0); inp[2] = b / (size - 1.0)
                val o = f(inp.copyOf())
                data[i++] = o[0].toFloat(); data[i++] = o[1].toFloat(); data[i++] = o[2].toFloat()
            }
            return Lut3D(size, data)
        }

        fun fromAdjustments(a: ColorAdjustments, size: Int = DEFAULT_SIZE): Lut3D = build(size) { a.apply(it) }
    }
}

/** Integer trilinear 3D LUT on 8-bit RGB, for converting rows of pixels quickly. */
class ByteLut(val grid: Int, private val table: ByteArray) {
    private val scale = (grid - 1) * 256 / 255.0

    /** In-place transform of packed RGB bytes. */
    fun applyRgb(buf: ByteArray, offset: Int, pixels: Int) {
        var p = offset
        val n = grid - 1
        repeat(pixels) {
            val r = buf[p].toInt() and 0xFF; val g = buf[p + 1].toInt() and 0xFF; val b = buf[p + 2].toInt() and 0xFF
            val fr = (r * scale).toInt(); val fg = (g * scale).toInt(); val fb = (b * scale).toInt()
            var r0 = fr shr 8; var g0 = fg shr 8; var b0 = fb shr 8
            var dr = fr and 0xFF; var dg = fg and 0xFF; var db = fb and 0xFF
            if (r0 >= n) { r0 = n - 1; dr = 256 }
            if (g0 >= n) { g0 = n - 1; dg = 256 }
            if (b0 >= n) { b0 = n - 1; db = 256 }
            for (ch in 0 until 3) {
                fun v(ri: Int, gi: Int, bi: Int) = table[((bi * grid + gi) * grid + ri) * 3 + ch].toInt() and 0xFF
                val c00 = v(r0, g0, b0) * (256 - dr) + v(r0 + 1, g0, b0) * dr
                val c10 = v(r0, g0 + 1, b0) * (256 - dr) + v(r0 + 1, g0 + 1, b0) * dr
                val c01 = v(r0, g0, b0 + 1) * (256 - dr) + v(r0 + 1, g0, b0 + 1) * dr
                val c11 = v(r0, g0 + 1, b0 + 1) * (256 - dr) + v(r0 + 1, g0 + 1, b0 + 1) * dr
                val c0 = (c00 * (256 - dg) + c10 * dg) shr 8
                val c1 = (c01 * (256 - dg) + c11 * dg) shr 8
                val v = (c0 * (256 - db) + c1 * db) shr 16
                buf[p + ch] = v.coerceIn(0, 255).toByte()
            }
            p += 3
        }
    }
}

/** A stored colour correction for one (printer, media type, quality) combination. */
@Serializable
data class ColorProfile(
    val id: String,
    val name: String,
    val printerId: String,
    val mediaType: String,
    val quality: String,
    val adjustments: ColorAdjustments = ColorAdjustments(),
    val method: String = "manual",
    val createdAt: Long = 0,
) {
    fun lut(): Lut3D = Lut3D.fromAdjustments(adjustments)
}

/** Ring-around calibration: 9 variations around the current best guess, with finer steps each round. */
object RingAround {
    data class Variant(val label: String, val delta: ColorAdjustments)

    fun stepFor(round: Int): Double = when (round) { 0 -> 0.12; 1 -> 0.06; else -> 0.03 }

    fun variants(round: Int): List<Variant> {
        val s = stepFor(round)
        return listOf(
            Variant("lighter", ColorAdjustments(brightness = s)),
            Variant("more_saturated", ColorAdjustments(saturation = s * 1.5)),
            Variant("warmer", ColorAdjustments(redGain = 1 + s / 2, blueGain = 1 - s / 2)),
            Variant("more_green", ColorAdjustments(greenGain = 1 + s / 2)),
            Variant("current", ColorAdjustments()),
            Variant("more_magenta", ColorAdjustments(greenGain = 1 - s / 2)),
            Variant("cooler", ColorAdjustments(redGain = 1 - s / 2, blueGain = 1 + s / 2)),
            Variant("less_saturated", ColorAdjustments(saturation = -s * 1.5)),
            Variant("darker", ColorAdjustments(brightness = -s)),
        )
    }

    /** Combine the user's pick into the running result. */
    fun choose(current: ColorAdjustments, round: Int, pickedIndex: Int): ColorAdjustments =
        current + variants(round)[pickedIndex].delta
}

/** CIE colour maths used by verification and future camera calibration. */
object ColorMath {
    fun srgbToLinear(c: Double): Double = if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    fun linearToSrgb(c: Double): Double = if (c <= 0.0031308) 12.92 * c else 1.055 * c.pow(1 / 2.4) - 0.055

    /** sRGB (0..1) to CIELAB (D65). */
    fun srgbToLab(r: Double, g: Double, b: Double): DoubleArray {
        val rl = srgbToLinear(r); val gl = srgbToLinear(g); val bl = srgbToLinear(b)
        val x = (0.4124564 * rl + 0.3575761 * gl + 0.1804375 * bl) / 0.95047
        val y = (0.2126729 * rl + 0.7151522 * gl + 0.0721750 * bl) / 1.0
        val z = (0.0193339 * rl + 0.1191920 * gl + 0.9503041 * bl) / 1.08883
        fun f(t: Double) = if (t > 216.0 / 24389) cbrt(t) else (24389.0 / 27 * t + 16) / 116
        val fx = f(x); val fy = f(y); val fz = f(z)
        return doubleArrayOf(116 * fy - 16, 500 * (fx - fy), 200 * (fy - fz))
    }

    fun deltaE76(a: DoubleArray, b: DoubleArray): Double =
        sqrt((a[0] - b[0]).pow(2) + (a[1] - b[1]).pow(2) + (a[2] - b[2]).pow(2))

    /** CIEDE2000 colour difference. */
    fun deltaE2000(l1: DoubleArray, l2: DoubleArray): Double {
        val (L1, a1, b1) = Triple(l1[0], l1[1], l1[2]); val (L2, a2, b2) = Triple(l2[0], l2[1], l2[2])
        val c1 = sqrt(a1 * a1 + b1 * b1); val c2 = sqrt(a2 * a2 + b2 * b2)
        val cBar = (c1 + c2) / 2
        val g = 0.5 * (1 - sqrt(cBar.pow(7) / (cBar.pow(7) + 25.0.pow(7))))
        val a1p = a1 * (1 + g); val a2p = a2 * (1 + g)
        val c1p = sqrt(a1p * a1p + b1 * b1); val c2p = sqrt(a2p * a2p + b2 * b2)
        fun hue(b: Double, a: Double): Double { if (a == 0.0 && b == 0.0) return 0.0; val h = Math.toDegrees(atan2(b, a)); return if (h < 0) h + 360 else h }
        val h1p = hue(b1, a1p); val h2p = hue(b2, a2p)
        val dLp = L2 - L1; val dCp = c2p - c1p
        var dhp = h2p - h1p
        if (c1p * c2p == 0.0) dhp = 0.0 else if (dhp > 180) dhp -= 360 else if (dhp < -180) dhp += 360
        val dHp = 2 * sqrt(c1p * c2p) * sin(Math.toRadians(dhp / 2))
        val lBarP = (L1 + L2) / 2; val cBarP = (c1p + c2p) / 2
        var hBarP = h1p + h2p
        if (c1p * c2p != 0.0) hBarP = if (abs(h1p - h2p) <= 180) hBarP / 2 else if (hBarP < 360) (hBarP + 360) / 2 else (hBarP - 360) / 2
        val t = 1 - 0.17 * cos(Math.toRadians(hBarP - 30)) + 0.24 * cos(Math.toRadians(2 * hBarP)) +
            0.32 * cos(Math.toRadians(3 * hBarP + 6)) - 0.20 * cos(Math.toRadians(4 * hBarP - 63))
        val dTheta = 30 * exp(-((hBarP - 275) / 25).pow(2))
        val rc = 2 * sqrt(cBarP.pow(7) / (cBarP.pow(7) + 25.0.pow(7)))
        val sl = 1 + 0.015 * (lBarP - 50).pow(2) / sqrt(20 + (lBarP - 50).pow(2))
        val sc = 1 + 0.045 * cBarP; val sh = 1 + 0.015 * cBarP * t
        val rt = -sin(Math.toRadians(2 * dTheta)) * rc
        return sqrt((dLp / sl).pow(2) + (dCp / sc).pow(2) + (dHp / sh).pow(2) + rt * (dCp / sc) * (dHp / sh))
    }

    /** Fraction of ink coverage per channel (C, M, Y, K) estimated from RGB, for cost hints. */
    fun cmykCoverage(r: Int, g: Int, b: Int): DoubleArray {
        val rf = r / 255.0; val gf = g / 255.0; val bf = b / 255.0
        val k = 1 - max(rf, max(gf, bf))
        if (k >= 1.0) return doubleArrayOf(0.0, 0.0, 0.0, 1.0)
        return doubleArrayOf((1 - rf - k) / (1 - k), (1 - gf - k) / (1 - k), (1 - bf - k) / (1 - k), k)
    }
}
