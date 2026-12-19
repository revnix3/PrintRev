package com.printrev.core.color

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

enum class CameraCalWarning { GLARE, TOO_DARK }
enum class CameraCalIssue { NOT_RECOGNIZED }

data class CameraCalPatch(val name: String, val r: Int, val g: Int, val b: Int) {
    val srgb: DoubleArray get() = doubleArrayOf(r / 255.0, g / 255.0, b / 255.0)
}

data class CameraCalResult(
    val adjustments: ColorAdjustments,
    val deltaEBefore: Double,
    val deltaEAfter: Double,
    val warning: CameraCalWarning? = null,
    val issue: CameraCalIssue? = null,
    val rotationDegrees: Int = 0,
) {
    val ok: Boolean get() = issue == null
}

/**
 * Camera-based printer colour calibration, pure Kotlin (no closed vision libraries).
 *
 * How lighting independence works:
 * Every colour patch on the printed target sheet is surrounded by a wide unprinted paper-white gutter.
 * Sampling both the patch interior and its local paper-white ring in linear RGB cancels both the room
 * lamp's colour temperature (white balance) and uneven illumination / shadows across the page.
 */
object CameraCalibration {
    const val COLS = 6
    const val ROWS = 4
    const val GRID_LEFT = 0.11
    const val GRID_RIGHT = 0.89
    const val GRID_TOP = 0.18
    const val GRID_BOTTOM = 0.80

    /** Fraction of each grid cell painted with the patch colour (the rest is unprinted paper white). */
    const val PATCH_FILL = 0.66

    /** 24 reference patches: neutral ramp, primaries/secondaries, mid-chroma pastels, skin & nature tones. */
    val PATCHES: List<CameraCalPatch> = listOf(
        // Row 0: Paper white to deep black
        CameraCalPatch("W", 255, 255, 255),
        CameraCalPatch("G85", 217, 217, 217),
        CameraCalPatch("G65", 166, 166, 166),
        CameraCalPatch("G50", 128, 128, 128),
        CameraCalPatch("G30", 77, 77, 77),
        CameraCalPatch("K", 16, 16, 16),
        // Row 1: Strong primaries & secondaries (kept slightly inside 0..255 so camera sensors don't clip)
        CameraCalPatch("C", 25, 210, 232),
        CameraCalPatch("M", 222, 38, 182),
        CameraCalPatch("Y", 244, 228, 32),
        CameraCalPatch("R", 222, 46, 46),
        CameraCalPatch("G", 46, 188, 66),
        CameraCalPatch("B", 46, 76, 220),
        // Row 2: Mid-chroma pastels
        CameraCalPatch("C50", 145, 228, 238),
        CameraCalPatch("M50", 234, 150, 214),
        CameraCalPatch("Y50", 248, 240, 145),
        CameraCalPatch("R50", 235, 145, 145),
        CameraCalPatch("G50", 150, 216, 160),
        CameraCalPatch("B50", 150, 168, 235),
        // Row 3: Skin tones, foliage, sky & shadow detail
        CameraCalPatch("S1", 241, 194, 160),
        CameraCalPatch("S2", 210, 156, 120),
        CameraCalPatch("S3", 141, 85, 54),
        CameraCalPatch("Fol", 92, 132, 68),
        CameraCalPatch("Sky", 110, 155, 205),
        CameraCalPatch("G15", 38, 38, 38),
    )

    /**
     * Analyzes a perspective-straightened image of the printed target page (`argb` of size `w x h`).
     * Automatically checks all 4 page rotations (0, 90, 180, 270°) so sideways/upside-down photos work too.
     */
    fun analyzeWarped(argb: IntArray, w: Int, h: Int): CameraCalResult {
        require(w >= 48 && h >= 48 && argb.size >= w * h) { "image too small" }
        var bestRot = 0
        var bestMeasured: Array<DoubleArray>? = null
        var bestRawWhites: Array<DoubleArray>? = null
        var bestScore = Double.POSITIVE_INFINITY

        for (rot in listOf(0, 90, 180, 270)) {
            val (measured, whites) = sampleGrid(argb, w, h, rot)
            val lWhite = ColorMath.srgbToLab(measured[0][0], measured[0][1], measured[0][2])[0]
            val lBlack = ColorMath.srgbToLab(measured[5][0], measured[5][1], measured[5][2])[0]
            val contrast = lWhite - lBlack
            val meanDe = meanDeltaE(measured, PATCHES)
            val score = meanDe - (if (contrast > 25.0) 15.0 else -50.0)
            if (score < bestScore) {
                bestScore = score
                bestRot = rot
                bestMeasured = measured
                bestRawWhites = whites
            }
        }

        val measured = bestMeasured!!
        val whites = bestRawWhites!!
        val lW = ColorMath.srgbToLab(measured[0][0], measured[0][1], measured[0][2])[0]
        val lK = ColorMath.srgbToLab(measured[5][0], measured[5][1], measured[5][2])[0]
        val before = meanDeltaE(measured, PATCHES)

        if (lW - lK < 20.0 || before > 46.0) {
            return CameraCalResult(ColorAdjustments(), before, before, issue = CameraCalIssue.NOT_RECOGNIZED, rotationDegrees = bestRot)
        }

        val clippedWhites = whites.count { max(it[0], max(it[1], it[2])) >= 0.988 }
        val avgWhiteLum = whites.sumOf { 0.2126 * it[0] + 0.7152 * it[1] + 0.0722 * it[2] } / whites.size
        val warning = when {
            clippedWhites > whites.size / 2 -> CameraCalWarning.GLARE
            avgWhiteLum < 0.18 -> CameraCalWarning.TOO_DARK
            else -> null
        }

        return solveFromMeasured(measured, warning, bestRot)
    }

    /** Solves for the best pre-compensation [ColorAdjustments] from 24 paper-normalized sRGB measurements. */
    fun solveFromMeasured(
        measured: Array<DoubleArray>,
        warning: CameraCalWarning? = null,
        rotationDegrees: Int = 0,
    ): CameraCalResult {
        require(measured.size == PATCHES.size)
        val targets = Array(PATCHES.size) { PATCHES[it].srgb }
        val targetLabs = Array(PATCHES.size) { i -> ColorMath.srgbToLab(targets[i][0], targets[i][1], targets[i][2]) }
        val before = meanDeltaE(measured, PATCHES)

        // Estimated channel dynamic span of the printer from paper white (0) to deep black (5).
        val span = DoubleArray(3) { ch -> (measured[0][ch] - measured[5][ch]).coerceIn(0.38, 1.12) }

        fun clampSafe(a: ColorAdjustments) = ColorAdjustments(
            brightness = a.brightness.coerceIn(-0.35, 0.35),
            contrast = a.contrast.coerceIn(-0.35, 0.35),
            gamma = a.gamma.coerceIn(0.72, 1.42),
            saturation = a.saturation.coerceIn(-0.30, 0.40),
            redGain = a.redGain.coerceIn(0.84, 1.16),
            greenGain = a.greenGain.coerceIn(0.84, 1.16),
            blueGain = a.blueGain.coerceIn(0.84, 1.16),
            blackPoint = a.blackPoint.coerceIn(0.0, 0.12),
        )

        fun evaluate(a: ColorAdjustments, includeReg: Boolean): Double {
            var sum = 0.0
            // Skip patch 0 (unprinted white) so paper white stays clean.
            for (i in 1 until PATCHES.size) {
                val u = a.apply(targets[i])
                val pr = (measured[i][0] + span[0] * (u[0] - targets[i][0])).coerceIn(0.0, 1.0)
                val pg = (measured[i][1] + span[1] * (u[1] - targets[i][1])).coerceIn(0.0, 1.0)
                val pb = (measured[i][2] + span[2] * (u[2] - targets[i][2])).coerceIn(0.0, 1.0)
                val lab = ColorMath.srgbToLab(pr, pg, pb)
                // Give neutral greys and skin tones slightly higher weight so casts disappear cleanly.
                val w = if (i in 1..5 || i in 18..20 || i == 23) 1.35 else 1.0
                sum += w * ColorMath.deltaE2000(lab, targetLabs[i])
            }
            val weightSum = 9 * 1.35 + 14 * 1.0
            var loss = sum / weightSum
            if (includeReg) {
                val reg = a.brightness.pow(2) + a.contrast.pow(2) + (a.gamma - 1.0).pow(2) +
                    a.saturation.pow(2) + 3.0 * ((a.redGain - 1.0).pow(2) + (a.greenGain - 1.0).pow(2) + (a.blueGain - 1.0).pow(2)) +
                    4.0 * a.blackPoint.pow(2)
                loss += 1.4 * reg
            }
            return loss
        }

        var cur = ColorAdjustments()
        var curLoss = evaluate(cur, includeReg = true)

        fun mutate(a: ColorAdjustments, param: Int, delta: Double): ColorAdjustments = clampSafe(
            when (param) {
                0 -> a.copy(brightness = a.brightness + delta)
                1 -> a.copy(contrast = a.contrast + delta)
                2 -> a.copy(gamma = a.gamma + delta * 1.2)
                3 -> a.copy(saturation = a.saturation + delta)
                4 -> a.copy(redGain = a.redGain + delta * 0.5)
                5 -> a.copy(greenGain = a.greenGain + delta * 0.5)
                6 -> a.copy(blueGain = a.blueGain + delta * 0.5)
                else -> a.copy(blackPoint = a.blackPoint + delta * 0.35)
            },
        )

        for (step in doubleArrayOf(0.08, 0.04, 0.02, 0.01, 0.004)) {
            repeat(8) {
                var improved = false
                for (p in 0 until 8) {
                    val plus = mutate(cur, p, step)
                    val lPlus = evaluate(plus, includeReg = true)
                    val minus = mutate(cur, p, -step)
                    val lMinus = evaluate(minus, includeReg = true)
                    if (lPlus < curLoss && lPlus <= lMinus) {
                        cur = plus; curLoss = lPlus; improved = true
                    } else if (lMinus < curLoss) {
                        cur = minus; curLoss = lMinus; improved = true
                    }
                }
                if (!improved) return@repeat
            }
        }

        // Round to 3 decimals so URI parameters and sliders stay tidy.
        fun Double.r3() = (this * 1000.0).roundToInt() / 1000.0
        val clean = clampSafe(
            ColorAdjustments(
                brightness = cur.brightness.r3(),
                contrast = cur.contrast.r3(),
                gamma = cur.gamma.r3(),
                saturation = cur.saturation.r3(),
                redGain = cur.redGain.r3(),
                greenGain = cur.greenGain.r3(),
                blueGain = cur.blueGain.r3(),
                blackPoint = cur.blackPoint.r3(),
            ),
        )
        val after = evaluate(clean, includeReg = false)
        return CameraCalResult(clean, before, min(before, after), warning = warning, rotationDegrees = rotationDegrees)
    }

    private fun meanDeltaE(measured: Array<DoubleArray>, targets: List<CameraCalPatch>): Double {
        var sum = 0.0
        for (i in 1 until targets.size) {
            val t = targets[i].srgb
            sum += ColorMath.deltaE2000(
                ColorMath.srgbToLab(measured[i][0], measured[i][1], measured[i][2]),
                ColorMath.srgbToLab(t[0], t[1], t[2]),
            )
        }
        return sum / (targets.size - 1)
    }

    /** Samples all 24 cells at [rot] degrees, returning (paperNormalizedSrgb, rawWhiteSrgb). */
    private fun sampleGrid(argb: IntArray, w: Int, h: Int, rot: Int): Pair<Array<DoubleArray>, Array<DoubleArray>> {
        val cellW = (GRID_RIGHT - GRID_LEFT) / COLS
        val cellH = (GRID_BOTTOM - GRID_TOP) / ROWS
        val measured = Array(PATCHES.size) { DoubleArray(3) }
        val whites = Array(PATCHES.size) { DoubleArray(3) }

        fun pixelAt(nx: Double, ny: Double): Int {
            val (rx, ry) = when (rot) {
                90 -> (1.0 - ny) to nx
                180 -> (1.0 - nx) to (1.0 - ny)
                270 -> ny to (1.0 - nx)
                else -> nx to ny
            }
            val px = (rx * (w - 1)).roundToInt().coerceIn(0, w - 1)
            val py = (ry * (h - 1)).roundToInt().coerceIn(0, h - 1)
            return argb[py * w + px]
        }

        for (r in 0 until ROWS) for (c in 0 until COLS) {
            val idx = r * COLS + c
            val cx = GRID_LEFT + (c + 0.5) * cellW
            val cy = GRID_TOP + (r + 0.5) * cellH

            // Inner 36% of cell -> guaranteed inside PATCH_FILL (66%).
            val patchLin = sampleBoxLinear(cx, cy, cellW * 0.18, cellH * 0.18, 7, ::pixelAt)
            // Outer white ring around the patch (between 78% and 96% of cell half-extent).
            val whiteLin = sampleRingLinear(cx, cy, cellW, cellH, ::pixelAt)

            whites[idx] = doubleArrayOf(
                ColorMath.linearToSrgb(whiteLin[0].coerceIn(0.0, 1.0)),
                ColorMath.linearToSrgb(whiteLin[1].coerceIn(0.0, 1.0)),
                ColorMath.linearToSrgb(whiteLin[2].coerceIn(0.0, 1.0)),
            )
            measured[idx] = DoubleArray(3) { ch ->
                val normLin = (patchLin[ch] / max(0.03, whiteLin[ch])).coerceIn(0.0, 1.0)
                ColorMath.linearToSrgb(normLin)
            }
        }
        return measured to whites
    }

    private fun sampleBoxLinear(
        cx: Double, cy: Double, rx: Double, ry: Double, steps: Int, pixelAt: (Double, Double) -> Int,
    ): DoubleArray {
        val rs = ArrayList<Double>(steps * steps)
        val gs = ArrayList<Double>(steps * steps)
        val bs = ArrayList<Double>(steps * steps)
        for (iy in 0 until steps) {
            val y = cy - ry + 2 * ry * iy / (steps - 1.0)
            for (ix in 0 until steps) {
                val x = cx - rx + 2 * rx * ix / (steps - 1.0)
                val p = pixelAt(x, y)
                rs += ColorMath.srgbToLinear(((p shr 16) and 0xFF) / 255.0)
                gs += ColorMath.srgbToLinear(((p shr 8) and 0xFF) / 255.0)
                bs += ColorMath.srgbToLinear((p and 0xFF) / 255.0)
            }
        }
        return doubleArrayOf(trimmedMean(rs), trimmedMean(gs), trimmedMean(bs))
    }

    private fun sampleRingLinear(
        cx: Double, cy: Double, cellW: Double, cellH: Double, pixelAt: (Double, Double) -> Int,
    ): DoubleArray {
        val rs = ArrayList<Double>(32)
        val gs = ArrayList<Double>(32)
        val bs = ArrayList<Double>(32)
        val outerX = cellW * 0.45
        val outerY = cellH * 0.45
        for (t in -3..3) {
            val k = t / 3.0
            val pts = arrayOf(
                (cx + k * outerX) to (cy - outerY),
                (cx + k * outerX) to (cy + outerY),
                (cx - outerX) to (cy + k * outerY),
                (cx + outerX) to (cy + k * outerY),
            )
            for ((x, y) in pts) {
                val p = pixelAt(x, y)
                rs += ColorMath.srgbToLinear(((p shr 16) and 0xFF) / 255.0)
                gs += ColorMath.srgbToLinear(((p shr 8) and 0xFF) / 255.0)
                bs += ColorMath.srgbToLinear((p and 0xFF) / 255.0)
            }
        }
        return doubleArrayOf(trimmedMean(rs), trimmedMean(gs), trimmedMean(bs))
    }

    /** Trimmed mean ignoring the lowest and highest 20% (rejects dust specks and stray ink). */
    private fun trimmedMean(values: MutableList<Double>): Double {
        if (values.isEmpty()) return 0.0
        values.sort()
        val drop = (values.size * 0.2).toInt()
        val sub = values.subList(drop, (values.size - drop).coerceAtLeast(drop + 1))
        return sub.sum() / sub.size
    }
}
