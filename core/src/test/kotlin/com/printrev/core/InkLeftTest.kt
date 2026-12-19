package com.printrev.core

import com.printrev.core.ink.Coverage
import com.printrev.core.ink.InkEstimator
import com.printrev.core.ink.InkPrices
import com.printrev.core.model.ColorMode
import com.printrev.core.model.HistoryEntry
import com.printrev.core.model.InkUse
import com.printrev.core.model.PrintSettings
import com.printrev.core.model.Tank
import com.printrev.core.model.TankReading
import com.printrev.core.model.TankSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InkLeftTest {
    private fun job(sides: Int, at: Long, mode: ColorMode = ColorMode.COLOR, ok: Boolean = true, printer: String = "G3010", ink: InkUse? = null) =
        HistoryEntry("j$at", "f", "u", printer, sides, sides, PrintSettings(colorMode = mode), at, ok, ink)
    private fun full(at: Long) = Tank.entries.map { TankReading(it, 1f, at, TankSource.REFILL) }

    @Test fun noReadingMeansNoEstimate() {
        assertNull(InkEstimator.estimate(listOf(job(10, 5)), "G3010", emptyList(), InkPrices()))
    }

    @Test fun countsOnlyJobsAfterEachTanksReading() {
        val prices = InkPrices(blackYieldPages = 1000, colorYieldPages = 2000)
        val history = listOf(
            job(500, 50),                                  // before the refill: ignored
            job(100, 150),                                 // colour, no measured use: 100 of each
            job(100, 160, ColorMode.MONOCHROME),           // black only
            job(300, 170, ok = false),                     // failed: ignored
            job(300, 180, printer = "Other"),              // other printer: ignored
        )
        val e = InkEstimator.estimate(history, "G3010", full(100), prices)!!
        assertEquals(0.8f, e.levels.getValue(Tank.K), 0.001f)
        assertEquals(0.95f, e.levels.getValue(Tank.C), 0.001f)
    }

    @Test fun measuredUseAndPhotoReadingsPerTank() {
        val prices = InkPrices(blackYieldPages = 1000, colorYieldPages = 1000)
        val readings = full(100) + TankReading(Tank.Y, 0.5f, 200, TankSource.PHOTO)
        val history = listOf(job(10, 150, ink = InkUse(k = 100.0, y = 100.0)), job(10, 250, ink = InkUse(y = 50.0)))
        val e = InkEstimator.estimate(history, "G3010", readings, prices)!!
        assertEquals(0.9f, e.levels.getValue(Tank.K), 0.001f)   // both jobs after the refill: 100 standard pages
        assertEquals(0.45f, e.levels.getValue(Tank.Y), 0.001f)  // photo at 200 said 50 %, then 50 more pages
        assertEquals(1f, e.levels.getValue(Tank.M), 0.001f)
    }

    @Test fun greyscaleCoverageGoesToBlack() {
        val u = InkEstimator.use(Coverage(0.03, 0.03, 0.03, 0.02), 10, monochrome = true)
        assertEquals(10.0, u.k, 1e-9)
        assertEquals(0.0, u.c, 1e-9)
    }
}
