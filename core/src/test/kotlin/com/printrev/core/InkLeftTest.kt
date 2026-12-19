package com.printrev.core

import com.printrev.core.ink.InkEstimator
import com.printrev.core.ink.InkPrices
import com.printrev.core.model.ColorMode
import com.printrev.core.model.HistoryEntry
import com.printrev.core.model.PrintSettings
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

class InkLeftTest {
    private fun job(sides: Int, at: Long, mode: ColorMode = ColorMode.COLOR, ok: Boolean = true, printer: String = "G3010") =
        HistoryEntry("j$at", "f", "u", printer, sides, sides, PrintSettings(colorMode = mode), at, ok)

    @Test fun noRefillDateMeansNoEstimate() {
        assertNull(InkEstimator.estimate(listOf(job(10, 5)), "G3010", 0, InkPrices()))
    }

    @Test fun countsOnlySidesAfterRefillOnThisPrinter() {
        val prices = InkPrices(blackYieldPages = 1000, colorYieldPages = 2000)
        val history = listOf(
            job(500, 50),                                  // before the refill: ignored
            job(100, 150),                                 // colour
            job(100, 160, ColorMode.MONOCHROME),           // black only
            job(300, 170, ok = false),                     // failed: ignored
            job(300, 180, printer = "Other"),              // other printer: ignored
        )
        val e = InkEstimator.estimate(history, "G3010", 100, prices)!!
        assertEquals(200, e.sidesSince.toLong())
        assertEquals(0.8f, e.black, 0.001f)
        assertEquals(0.95f, e.color, 0.001f)
    }

    @Test fun neverBelowZero() {
        val e = InkEstimator.estimate(listOf(job(9000, 200)), "G3010", 100, InkPrices(blackYieldPages = 1000))!!
        assertEquals(0f, e.black, 0f)
    }
}
