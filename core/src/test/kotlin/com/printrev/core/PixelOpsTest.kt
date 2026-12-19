package com.printrev.core

import com.printrev.core.image.PixelOps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PixelOpsTest {
    private fun grey(v: Int) = (0xFF shl 24) or (v shl 16) or (v shl 8) or v

    @Test fun curveKeepsEndsAndLiftsShadows() {
        val lut = PixelOps.toneCurve(1f, 0f)
        assertEquals(0, lut[0]); assertEquals(255, lut[255])
        assertTrue(lut[60] > 70)
        assertTrue(abs(lut[230] - 230) < 6)
        val flat = PixelOps.toneCurve(0f, 0f)
        for (i in 0..255) assertEquals(i, flat[i])
    }

    @Test fun highlightsDownDarkensLightEnd() {
        val lut = PixelOps.toneCurve(0f, -1f)
        assertTrue(lut[200] < 190)
        assertEquals(255, lut[255])
    }

    @Test fun sharpenRaisesEdgeContrast() {
        val w = 6; val h = 3
        val px = IntArray(w * h) { i -> if (i % w < 3) grey(100) else grey(160) }
        PixelOps.sharpen(px, w, h, 1f)
        val row = w
        assertTrue((px[row + 2] and 255) < 100)
        assertTrue((px[row + 3] and 255) > 160)
    }

    @Test fun vignetteLeavesCentre() {
        val w = 21; val h = 21
        val px = IntArray(w * h) { grey(200) }
        PixelOps.vignette(px, w, h, 0, h, 1f)
        assertEquals(200, px[10 * w + 10] and 255)
        assertTrue((px[0] and 255) < 120)
    }

    @Test fun straightenZoomGrowsWithAngle() {
        assertEquals(1f, PixelOps.straightenZoom(100, 100, 0f), 0f)
        val z5 = PixelOps.straightenZoom(1000, 1414, 5f)
        val z10 = PixelOps.straightenZoom(1000, 1414, 10f)
        assertTrue(z5 > 1f && z10 > z5 && z10 < 1.5f)
    }
}

class TemplateStyleTest {
    @Test fun queryRoundTrip() {
        val s = com.printrev.core.model.TemplateStyle(color = 0xFF1E5AC8.toInt(), weight = 1.5f, line = com.printrev.core.model.LineStyle.DOTTED,
            header = "Name: ____", footer = "PrintRev", logoUri = "file:///x/logo.png", pageNumbers = true)
        val q = s.toQuery { java.net.URLEncoder.encode(it, "UTF-8") }
        val map = q.trim('&').split('&').associate { it.substringBefore('=') to java.net.URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        assertEquals(s, com.printrev.core.model.TemplateStyle.fromQuery { map[it] })
    }
}

class InpaintTest {
    @Test fun blotOnPaperBecomesPaper() {
        val w = 40; val h = 30
        val paper = (0xFF shl 24) or (240 shl 16) or (236 shl 8) or 228
        val px = IntArray(w * h) { paper }
        val mask = BooleanArray(w * h)
        for (y in 10..19) for (x in 12..27) { px[y * w + x] = 0xFF101010.toInt(); mask[y * w + x] = true }
        com.printrev.core.image.Inpaint.fill(px, w, h, mask)
        for (i in px.indices) {
            assertTrue(kotlin.math.abs(((px[i] shr 16) and 255) - 240) <= 2)
            assertTrue(kotlin.math.abs((px[i] and 255) - 228) <= 2)
        }
    }
}
