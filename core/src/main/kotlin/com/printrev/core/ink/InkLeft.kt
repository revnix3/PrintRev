package com.printrev.core.ink

import com.printrev.core.model.ColorMode
import com.printrev.core.model.HistoryEntry

/**
 * Ink left in refillable tanks, estimated from the sides printed since the user last filled them.
 *
 * Tank printers such as the Canon G series often do not send ink percentages over the network, so the
 * app counts instead: every printed side uses some black, and every colour side also uses colour.
 * The bottle yields are ISO 5 % coverage figures, so photos and dark pages use ink faster than this
 * estimate; it is a reminder, not a sensor.
 */
data class InkLeft(val black: Float, val color: Float, val sidesSince: Int)

object InkEstimator {
    fun estimate(history: List<HistoryEntry>, printerName: String, since: Long, prices: InkPrices): InkLeft? {
        if (since <= 0L) return null
        val jobs = history.filter { it.ok && it.finishedAt >= since && it.printerName == printerName }
        val sides = jobs.sumOf { it.sides }
        val colorSides = jobs.filter { it.settings.colorMode == ColorMode.COLOR }.sumOf { it.sides }
        fun left(used: Int, yieldPages: Int) = (1f - used.toFloat() / yieldPages.coerceAtLeast(1)).coerceIn(0f, 1f)
        return InkLeft(left(sides, prices.blackYieldPages), left(colorSides, prices.colorYieldPages), sides)
    }
}
