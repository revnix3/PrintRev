package com.printrev.core

import com.printrev.core.ink.Coverage
import com.printrev.core.ink.InkCost
import com.printrev.core.ink.InkPrices
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InkCostTest {
    private val prices = InkPrices(currency = "IQD", blackBottlePrice = 12000.0, colorBottlePrice = 10500.0)

    @Test fun whitePageCostsNothing() {
        val cov = InkCost.coverage(IntArray(100) { 0xFFFFFFFF.toInt() })
        assertEquals(0.0, InkCost.estimate(cov, 10, prices, false).total, 1e-9)
    }

    @Test fun isoPageCostsBottleOverYield() {
        // 5 % black coverage is the ISO test page: one side costs price / yield.
        val est = InkCost.estimate(Coverage(0.0, 0.0, 0.0, 0.05), 1, prices, false)
        assertEquals(12000.0 / 6000, est.black, 1e-9)
        assertEquals(0.0, est.color, 1e-9)
    }

    @Test fun blackPixelIsAllK() {
        val cov = InkCost.coverage(intArrayOf(0xFF000000.toInt()))
        assertEquals(1.0, cov.k, 1e-9)
        assertEquals(0.0, cov.c + cov.m + cov.y, 1e-9)
    }

    @Test fun redIsMagentaAndYellow() {
        val cov = InkCost.coverage(intArrayOf(0xFFFF0000.toInt()))
        assertEquals(0.0, cov.c, 1e-9); assertEquals(1.0, cov.m, 1e-9); assertEquals(1.0, cov.y, 1e-9)
    }

    @Test fun greyscaleUsesBlackOnly() {
        val cov = Coverage(0.05, 0.05, 0.05, 0.0)
        val mono = InkCost.estimate(cov, 2, prices, true)
        assertEquals(0.0, mono.color, 1e-9)
        assertTrue(mono.black > 0)
    }

    @Test fun unsetPricesAreNotSet() = assertTrue(!InkPrices().isSet)

    @Test fun sheetCostAddsPaperAndInkPerSide() {
        val p = com.printrev.core.ink.InkPrices(blackBottlePrice = 6000.0, colorBottlePrice = 7000.0, blackYieldPages = 6000, colorYieldPages = 7000,
            paperReamPrice = 5000.0, paperReamSheets = 500)
        assertEquals(11.0, com.printrev.core.ink.InkCost.sheetCost(p, color = false, twoSided = false), 1e-9)   // 10 paper + 1 black
        assertEquals(14.0, com.printrev.core.ink.InkCost.sheetCost(p, color = true, twoSided = false), 1e-9)    // + 3 colour
        assertEquals(18.0, com.printrev.core.ink.InkCost.sheetCost(p, color = true, twoSided = true), 1e-9)     // 10 + 2 × 4
    }
}
