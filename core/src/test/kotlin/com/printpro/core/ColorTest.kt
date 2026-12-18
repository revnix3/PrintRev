package com.printpro.core

import com.printpro.core.color.ColorAdjustments
import com.printpro.core.color.ColorMath
import com.printpro.core.color.Lut3D
import com.printpro.core.color.RingAround
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorTest {
    @Test fun identityLutIsIdentity() {
        val lut = Lut3D.identity(17)
        val out = DoubleArray(3)
        lut.apply(0.3, 0.6, 0.9, out)
        assertEquals(0.3, out[0], 1e-6); assertEquals(0.6, out[1], 1e-6); assertEquals(0.9, out[2], 1e-6)
        val bytes = byteArrayOf(10, 128.toByte(), 255.toByte(), 0, 77, 200.toByte())
        val copy = bytes.copyOf()
        lut.toByteLut().applyRgb(bytes, 0, 2)
        for (i in bytes.indices) assertTrue("byte $i", kotlin.math.abs((bytes[i].toInt() and 255) - (copy[i].toInt() and 255)) <= 1)
    }

    @Test fun adjustmentsNeutral() {
        val a = ColorAdjustments()
        val o = a.apply(doubleArrayOf(0.2, 0.5, 0.8))
        assertEquals(0.2, o[0], 1e-9); assertEquals(0.5, o[1], 1e-9); assertEquals(0.8, o[2], 1e-9)
    }

    @Test fun brighterIsBrighter() {
        val o = ColorAdjustments(brightness = 0.2).apply(doubleArrayOf(0.5, 0.5, 0.5))
        assertTrue(o[0] > 0.5)
        val lut = Lut3D.fromAdjustments(ColorAdjustments(brightness = 0.2)).toByteLut()
        val px = byteArrayOf(100, 100, 100); lut.applyRgb(px, 0, 1)
        assertTrue((px[0].toInt() and 255) > 100)
    }

    @Test fun ringAround() {
        val v = RingAround.variants(0)
        assertEquals(9, v.size); assertEquals("current", v[4].label)
        val picked = RingAround.choose(ColorAdjustments(), 0, 0)
        assertTrue(picked.brightness > 0)
        assertTrue(RingAround.stepFor(2) < RingAround.stepFor(0))
    }

    @Test fun labAndDeltaE() {
        val white = ColorMath.srgbToLab(1.0, 1.0, 1.0)
        assertEquals(100.0, white[0], 0.01); assertEquals(0.0, white[1], 0.01)
        // Known CIEDE2000 pair from Sharma et al. (pair 1): 2.0425
        val d = ColorMath.deltaE2000(doubleArrayOf(50.0, 2.6772, -79.7751), doubleArrayOf(50.0, 0.0, -82.7485))
        assertEquals(2.0425, d, 1e-3)
    }
}
