package com.printrev.core.ink

import kotlinx.serialization.Serializable
import kotlin.math.max
import kotlin.math.min

/**
 * What the user pays for ink. Defaults are the Canon GI-490 bottles of a PIXMA G3410 (black about
 * 6000 pages, each colour about 7000 pages, Canon's ISO figures); prices are left at 0 for the user to fill in,
 * in their own currency.
 */
@Serializable
data class InkPrices(
    val currency: String = "IQD",
    val blackBottlePrice: Double = 0.0,
    /** Price of one colour bottle (cyan, magenta and yellow are sold at the same price). */
    val colorBottlePrice: Double = 0.0,
    val blackYieldPages: Int = 6000,
    val colorYieldPages: Int = 7000,
    /** Price of one ream (packet) of plain paper, and how many sheets it holds. */
    val paperReamPrice: Double = 0.0,
    val paperReamSheets: Int = 500,
) {
    val isSet: Boolean get() = blackBottlePrice > 0 || colorBottlePrice > 0 || paperReamPrice > 0
    val paperPerSheet: Double get() = if (paperReamSheets > 0) paperReamPrice / paperReamSheets else 0.0
}

/** Average ink coverage of one side, 0..1 for each of cyan, magenta, yellow and black. */
data class Coverage(val c: Double, val m: Double, val y: Double, val k: Double) {
    companion object { val ZERO = Coverage(0.0, 0.0, 0.0, 0.0) }
}

data class InkEstimate(val black: Double, val color: Double) {
    val total: Double get() = black + color
}

/**
 * Rough ink cost. Bottle yields are measured on pages that cover about 5 % of the paper with each
 * ink, so a side is charged in proportion to how much more (or less) it covers than that.
 * A rough guide, not a meter: printers spend extra ink on cleaning and on borderless edges.
 */
object InkCost {
    /** Coverage the yield figures assume. */
    const val ISO_COVERAGE = 0.05

    /** Simple RGB to CMYK coverage over [argb] (a small preview of the side is enough). */
    fun coverage(argb: IntArray): Coverage {
        if (argb.isEmpty()) return Coverage.ZERO
        var c = 0.0; var m = 0.0; var y = 0.0; var k = 0.0
        for (p in argb) {
            val r = ((p shr 16) and 0xFF) / 255.0; val g = ((p shr 8) and 0xFF) / 255.0; val b = (p and 0xFF) / 255.0
            val kk = 1 - max(r, max(g, b))
            k += kk
            if (kk < 1) {
                val d = 1 - kk
                c += (1 - r - kk) / d * d; m += (1 - g - kk) / d * d; y += (1 - b - kk) / d * d
            }
        }
        val n = argb.size.toDouble()
        return Coverage(c / n, m / n, y / n, k / n)
    }

    /**
     * What one sheet of an ordinary page costs: the paper plus the ink of one or two sides at the
     * coverage the bottle yields assume (5 % of each ink). Real pages vary; this is the price list figure.
     */
    fun sheetCost(prices: InkPrices, color: Boolean, twoSided: Boolean): Double {
        val sides = if (twoSided) 2 else 1
        val black = if (prices.blackYieldPages > 0) prices.blackBottlePrice / prices.blackYieldPages else 0.0
        val cmy = if (color && prices.colorYieldPages > 0) 3 * prices.colorBottlePrice / prices.colorYieldPages else 0.0
        return prices.paperPerSheet + sides * (black + cmy)
    }

    /**
     * Cost of [sides] sides like [cov]. In greyscale the printer uses black only (a G3410 mixes a little
     * colour into grey on photo paper; that is ignored here).
     */
    fun estimate(cov: Coverage, sides: Int, prices: InkPrices, monochrome: Boolean): InkEstimate {
        if (sides <= 0) return InkEstimate(0.0, 0.0)
        val blackPerSide = if (prices.blackYieldPages > 0) prices.blackBottlePrice / prices.blackYieldPages else 0.0
        val colorPerSide = if (prices.colorYieldPages > 0) prices.colorBottlePrice / prices.colorYieldPages else 0.0
        val k: Double
        val cmy: Double
        if (monochrome) {
            // Grey of a colour page: the black ink carries the whole tone.
            k = min(1.0, cov.k + (cov.c + cov.m + cov.y) / 3)
            cmy = 0.0
        } else {
            k = cov.k
            cmy = cov.c + cov.m + cov.y
        }
        val black = blackPerSide * (k / ISO_COVERAGE) * sides
        val color = colorPerSide * (cmy / ISO_COVERAGE) * sides
        return InkEstimate(black, color)
    }
}
