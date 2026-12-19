package com.printrev.core

import com.printrev.core.color.CameraCalIssue
import com.printrev.core.color.CameraCalWarning
import com.printrev.core.color.CameraCalibration
import com.printrev.core.color.ColorAdjustments
import com.printrev.core.color.ColorMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

class CameraCalibrationTest {

    /**
     * Renders a synthetic photo of the 24-patch chart after a simulated printer distortion [printer]
     * under uneven coloured room lighting (`lampRgb` + spatial shadow gradient), optionally rotated.
     */
    private fun renderSyntheticChart(
        w: Int,
        h: Int,
        printer: ColorAdjustments,
        lampLin: DoubleArray = doubleArrayOf(0.85, 0.70, 0.45), // warm 2800K room bulb
        shadowGradient: Boolean = true,
        rotateCw: Int = 0,
    ): IntArray {
        val out = IntArray(w * h)
        val cellW = (CameraCalibration.GRID_RIGHT - CameraCalibration.GRID_LEFT) / CameraCalibration.COLS
        val cellH = (CameraCalibration.GRID_BOTTOM - CameraCalibration.GRID_TOP) / CameraCalibration.ROWS
        val halfFill = CameraCalibration.PATCH_FILL / 2.0

        for (py in 0 until h) {
            for (px in 0 until w) {
                val u = px / (w - 1.0)
                val v = py / (h - 1.0)
                // Map photo coordinate (u, v) back to upright chart coordinate (nx, ny).
                val (nx, ny) = when (rotateCw) {
                    90 -> v to (1.0 - u)
                    180 -> (1.0 - u) to (1.0 - v)
                    270 -> (1.0 - v) to u
                    else -> u to v
                }

                // Default reflectance is unprinted paper white (1, 1, 1).
                var reflSrgb = doubleArrayOf(1.0, 1.0, 1.0)
                if (nx in CameraCalibration.GRID_LEFT..CameraCalibration.GRID_RIGHT &&
                    ny in CameraCalibration.GRID_TOP..CameraCalibration.GRID_BOTTOM
                ) {
                    val c = ((nx - CameraCalibration.GRID_LEFT) / cellW).toInt().coerceIn(0, CameraCalibration.COLS - 1)
                    val r = ((ny - CameraCalibration.GRID_TOP) / cellH).toInt().coerceIn(0, CameraCalibration.ROWS - 1)
                    val cx = CameraCalibration.GRID_LEFT + (c + 0.5) * cellW
                    val cy = CameraCalibration.GRID_TOP + (r + 0.5) * cellH
                    if (kotlin.math.abs(nx - cx) <= halfFill * cellW && kotlin.math.abs(ny - cy) <= halfFill * cellH) {
                        val idx = r * CameraCalibration.COLS + c
                        // Patch 0 is unprinted paper white; printed patches suffer the printer's distortion.
                        reflSrgb = if (idx == 0) doubleArrayOf(1.0, 1.0, 1.0)
                        else printer.apply(CameraCalibration.PATCHES[idx].srgb)
                    }
                }

                val shade = if (shadowGradient) (0.55 + 0.40 * u - 0.15 * v) else 1.0
                val rCam = ColorMath.linearToSrgb((ColorMath.srgbToLinear(reflSrgb[0]) * lampLin[0] * shade).coerceIn(0.0, 1.0))
                val gCam = ColorMath.linearToSrgb((ColorMath.srgbToLinear(reflSrgb[1]) * lampLin[1] * shade).coerceIn(0.0, 1.0))
                val bCam = ColorMath.linearToSrgb((ColorMath.srgbToLinear(reflSrgb[2]) * lampLin[2] * shade).coerceIn(0.0, 1.0))
                out[py * w + px] = (0xFF shl 24) or
                    ((rCam * 255).roundToInt().coerceIn(0, 255) shl 16) or
                    ((gCam * 255).roundToInt().coerceIn(0, 255) shl 8) or
                    (bCam * 255).roundToInt().coerceIn(0, 255)
            }
        }
        return out
    }

    @Test
    fun cancelsWarmUnevenRoomLightAndCompensatesPrinterCast() {
        // Simulated printer prints too dark (gamma 0.80, brightness -0.15), warm/reddish, and slightly dull.
        val badPrinter = ColorAdjustments(
            brightness = -0.15,
            gamma = 0.82,
            saturation = -0.18,
            redGain = 1.10,
            blueGain = 0.90,
        )
        val photo = renderSyntheticChart(240, 320, badPrinter)
        val res = CameraCalibration.analyzeWarped(photo, 240, 320)

        assertTrue(res.ok)
        assertNull(res.warning)
        assertEquals(0, res.rotationDegrees)
        assertTrue("Expected noticeable initial error, got ${res.deltaEBefore}", res.deltaEBefore > 6.0)
        assertTrue("Expected strong ΔE reduction: ${res.deltaEBefore} -> ${res.deltaEAfter}", res.deltaEAfter < res.deltaEBefore * 0.45)

        // Pre-compensation must oppose the printer's error: reduce red, boost blue, boost saturation, lift midtones.
        val a = res.adjustments
        assertTrue("Expected redGain < 1, got ${a.redGain}", a.redGain < 0.98)
        assertTrue("Expected blueGain > 1, got ${a.blueGain}", a.blueGain > 1.02)
        assertTrue("Expected saturation > 0, got ${a.saturation}", a.saturation > 0.05)
        assertTrue("Expected brighter midtones, got b=${a.brightness} gamma=${a.gamma}", a.brightness > 0.0 || a.gamma > 1.02)
    }

    @Test
    fun handlesUpsideDownAndSidewaysPhotos() {
        val badPrinter = ColorAdjustments(redGain = 0.90, greenGain = 1.08, brightness = -0.12)
        val upsideDown = renderSyntheticChart(240, 320, badPrinter, rotateCw = 180)
        val r180 = CameraCalibration.analyzeWarped(upsideDown, 240, 320)
        assertTrue(r180.ok)
        assertEquals(180, r180.rotationDegrees)
        assertTrue(r180.adjustments.redGain > 1.01)
        assertTrue(r180.adjustments.greenGain < 0.99)

        val sideways = renderSyntheticChart(320, 240, badPrinter, rotateCw = 90)
        val r90 = CameraCalibration.analyzeWarped(sideways, 320, 240)
        assertTrue(r90.ok)
        assertEquals(90, r90.rotationDegrees)
    }

    @Test
    fun rejectsUnrelatedImageAndWarnsOnGlare() {
        val blank = IntArray(120 * 120) { 0xFF888888.toInt() }
        val rejected = CameraCalibration.analyzeWarped(blank, 120, 120)
        assertEquals(CameraCalIssue.NOT_RECOGNIZED, rejected.issue)

        val overexposed = renderSyntheticChart(
            200, 260, ColorAdjustments(redGain = 1.08),
            lampLin = doubleArrayOf(1.35, 1.35, 1.35), shadowGradient = false,
        )
        val glare = CameraCalibration.analyzeWarped(overexposed, 200, 260)
        assertTrue(glare.ok)
        assertEquals(CameraCalWarning.GLARE, glare.warning)
    }
}
