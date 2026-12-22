package com.printrev.core

import com.printrev.core.ink.Coverage
import com.printrev.core.ink.InkEstimator
import com.printrev.core.ink.InkPrices
import com.printrev.core.model.ColorMode
import com.printrev.core.model.HistoryEntry
import com.printrev.core.model.InkUse
import com.printrev.core.model.MediaTypes
import com.printrev.core.model.PaperSizes
import com.printrev.core.model.PrintQuality
import com.printrev.core.model.PrintSettings
import com.printrev.core.model.Tank
import com.printrev.core.model.TankReading
import com.printrev.core.model.TankSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test fun paperAndQualityChangeTheInk() {
        val cov = Coverage(0.05, 0.05, 0.05, 0.05)
        val plain = InkEstimator.use(cov, 1, PrintSettings())
        assertEquals(1.0, plain.k, 1e-9); assertEquals(1.0, plain.c, 1e-9)
        val draft = InkEstimator.use(cov, 1, PrintSettings(quality = PrintQuality.DRAFT))
        val high = InkEstimator.use(cov, 1, PrintSettings(quality = PrintQuality.HIGH))
        assertTrue(draft.k < plain.k && plain.k < high.k)
        // Glossy paper: no pigment black, the colours carry it, in a heavier layer.
        val photo = InkEstimator.use(cov, 1, PrintSettings(mediaType = MediaTypes.GLOSSY))
        assertEquals(0.0, photo.k, 1e-9)
        assertEquals(2 * 1.55, photo.c, 1e-9)
        // A5 is half of A4.
        val a5 = InkEstimator.use(cov, 1, PrintSettings(media = PaperSizes.A5))
        assertEquals(0.5, a5.k, 0.01)
    }

    @Test fun learnsFromMeasuredLevels() {
        assertEquals(1f, InkEstimator.learn(1f, 1f, 0.98f, 0.9f), 1e-6f)      // too little printed to tell
        assertEquals(1f, InkEstimator.learn(1f, 0.5f, 0.3f, 1f), 1e-6f)       // refilled
        assertEquals(1.5f, InkEstimator.learn(1f, 1f, 0.8f, 0.6f), 1e-3f)     // used twice as much: halfway to 2
        val left = InkEstimator.estimate(listOf(job(100, 150)), "G3010", full(100), InkPrices(blackYieldPages = 1000, colorYieldPages = 1000), mapOf(Tank.K to 2f))!!
        assertEquals(0.8f, left.levels.getValue(Tank.K), 1e-3f)
        assertEquals(0.9f, left.levels.getValue(Tank.C), 1e-3f)
    }

    @Test fun greyscaleCoverageGoesToBlack() {
        val u = InkEstimator.use(Coverage(0.03, 0.03, 0.03, 0.02), 10, monochrome = true)
        assertEquals(10.0, u.k, 1e-9)
        assertEquals(0.0, u.c, 1e-9)
    }
}
