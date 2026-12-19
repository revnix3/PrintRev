package com.printrev.core.ink

import com.printrev.core.model.ColorMode
import com.printrev.core.model.HistoryEntry
import com.printrev.core.model.InkUse
import com.printrev.core.model.Tank
import com.printrev.core.model.TankReading

/** Estimated level of each tank (0..1), and since when it is counted. */
data class InkLeft(val levels: Map<Tank, Float>, val since: Map<Tank, Long>) {
    val black: Float get() = levels[Tank.K] ?: 0f
    val lowest: Float get() = levels.values.minOrNull() ?: 0f
}

/**
 * Ink left in refillable tanks. Tank printers such as the Canon G series often send no ink levels over
 * the network, so the app starts from the last known level of each tank (a refill, a photo of the
 * tanks, or a value set by hand) and subtracts what every job printed since then used.
 *
 * A job's use is measured from its own pages when it is printed (see [InkCost.coverage]); older jobs
 * without that count as one standard page of black per side, plus one of each colour in colour mode.
 */
object InkEstimator {
    fun use(entry: HistoryEntry): InkUse = entry.ink ?: run {
        val s = entry.sides.toDouble()
        if (entry.settings.colorMode == ColorMode.COLOR) InkUse(s, s, s, s) else InkUse(k = s)
    }

    /** Ink use of [cov] over [sides] sides, in standard pages; greyscale puts all the tone on black. */
    fun use(cov: Coverage, sides: Int, monochrome: Boolean): InkUse {
        val n = sides / InkCost.ISO_COVERAGE
        return if (monochrome) InkUse(k = minOf(1.0, cov.k + (cov.c + cov.m + cov.y) / 3) * n)
        else InkUse(cov.k * n, cov.c * n, cov.m * n, cov.y * n)
    }

    fun estimate(history: List<HistoryEntry>, printerName: String, readings: List<TankReading>, prices: InkPrices): InkLeft? {
        if (readings.isEmpty()) return null
        val latest = readings.groupBy { it.tank }.mapValues { (_, r) -> r.maxBy { it.at } }
        val jobs = history.filter { it.ok && it.printerName == printerName }
        val levels = latest.mapValues { (tank, r) ->
            val used = jobs.filter { it.finishedAt >= r.at }.sumOf { use(it).of(tank) }
            val yieldPages = (if (tank == Tank.K) prices.blackYieldPages else prices.colorYieldPages).coerceAtLeast(1)
            (r.level - (used / yieldPages).toFloat()).coerceIn(0f, 1f)
        }
        return InkLeft(levels, latest.mapValues { it.value.at })
    }
}
