package com.printrev.core

import com.printrev.core.model.PrintSettings
import com.printrev.core.model.Stamp
import com.printrev.core.model.StampSpot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StampTest {
    @Test fun cornersKeepTheirMargin() {
        val s = Stamp("x", size = 0.2f, angle = 0f, marginMm = 10f)
        val (x, y) = s.copy(spot = StampSpot.BOTTOM_RIGHT).places(200.0, 300.0, 0.5).single()
        assertEquals(200 - 10 - 20.0, x, 1e-3)   // 40 mm wide
        assertEquals(300 - 10 - 10.0, y, 1e-3)   // 20 mm high
        val turned = s.copy(spot = StampSpot.TOP_LEFT, angle = 90f).places(200.0, 300.0, 0.5).single()
        assertEquals(20.0, turned.first, 1e-3); assertEquals(30.0, turned.second, 1e-3)
    }

    @Test fun offsetMovesFromThePlace() {
        val (x, y) = Stamp("x", offsetXmm = 5f, offsetYmm = -3f).places(210.0, 297.0, 0.2).single()
        assertEquals(110.0, x, 1e-3); assertEquals(145.5, y, 1e-3)
    }

    @Test fun tilesCoverThePageWithoutRunningAway() {
        val many = Stamp("x", spot = StampSpot.TILED, size = 0.2f).places(210.0, 297.0, 0.2)
        assertTrue(many.size in 12..Stamp.MAX_COPIES)
        // Every quarter of the page has some.
        for (h in 0..1) for (v in 0..1) assertTrue(many.any { it.first in h * 105.0..(h + 1) * 105.0 && it.second in v * 148.0..(v + 1) * 148.5 })
        assertTrue(Stamp("x", spot = StampSpot.TILED, size = 0.05f, gap = 0f).places(210.0, 297.0, 0.1).size <= Stamp.MAX_COPIES)
    }

    @Test fun oldWatermarkTextStillPrints() {
        assertEquals("DRAFT", PrintSettings(watermarkText = "DRAFT").stamp?.text)
        assertNull(PrintSettings().stamp)
        assertEquals("NEW", PrintSettings(watermarkText = "DRAFT", watermark = Stamp("NEW")).stamp?.text)
    }
}
