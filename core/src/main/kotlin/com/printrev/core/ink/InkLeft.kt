package com.printrev.core.ink

import com.printrev.core.model.ColorMode
import com.printrev.core.model.HistoryEntry
import com.printrev.core.model.InkUse
import com.printrev.core.model.PrintSettings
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
    fun use(entry: HistoryEntry): InkUse {
        val measured = entry.ink
        if (measured != null && entry.inkByPaper) return measured
        val sides = entry.sides.toDouble()
        val plain = measured ?: if (entry.settings.colorMode == ColorMode.COLOR) InkUse(sides, sides, sides, sides) else InkUse(k = sides)
        // Jobs from before 0.11 did not allow for the paper: do it here, from the settings they ran with.
        val c = InkCost.onPaper(Coverage(plain.c, plain.m, plain.y, plain.k), entry.settings.copy(colorMode = ColorMode.COLOR))
        return InkUse(c.k, c.c, c.m, c.y)
    }

    /** Ink use of [cov] over [sides] sides printed with [s], in standard pages. */
    fun use(cov: Coverage, sides: Int, s: PrintSettings): InkUse = use(InkCost.onPaper(cov, s), sides, monochrome = false)

    /** Ink use of [cov] over [sides] sides, in standard pages; greyscale puts all the tone on black. */
    fun use(cov: Coverage, sides: Int, monochrome: Boolean): InkUse {
        val n = sides / InkCost.ISO_COVERAGE
        return if (monochrome) InkUse(k = minOf(1.0, cov.k + (cov.c + cov.m + cov.y) / 3) * n)
        else InkUse(cov.k * n, cov.c * n, cov.m * n, cov.y * n)
    }

    fun estimate(history: List<HistoryEntry>, printerName: String, readings: List<TankReading>, prices: InkPrices,
                 factors: Map<Tank, Float> = emptyMap()): InkLeft? {
        if (readings.isEmpty()) return null
        val latest = readings.groupBy { it.tank }.mapValues { (_, r) -> r.maxBy { it.at } }
        val jobs = history.filter { (it.ok || it.ink != null) && it.printerName == printerName }
        val levels = latest.mapValues { (tank, r) ->
            val used = jobs.filter { it.finishedAt >= r.at }.sumOf { use(it).of(tank) } * (factors[tank] ?: 1f)
            val yieldPages = (if (tank == Tank.K) prices.blackYieldPages else prices.colorYieldPages).coerceAtLeast(1)
            (r.level - (used / yieldPages).toFloat()).coerceIn(0f, 1f)
        }
        return InkLeft(levels, latest.mapValues { it.value.at })
    }

    /**
     * Learns from a new measurement. [start] is the last known level, [estimated] what the app thought was
     * left, [measured] what is really there: the ratio of the two drops corrects [factor] halfway, so one bad
     * reading cannot throw it off. Small drops say too little, and a level that rose means a refill.
     */
    fun learn(factor: Float, start: Float, estimated: Float, measured: Float): Float {
        val thought = start - estimated
        val real = start - measured
        if (thought < 0.08f || real < 0.02f || estimated <= 0f) return factor
        val target = factor * (real / thought).coerceIn(0.4f, 2.5f)
        return ((factor + target) / 2).coerceIn(0.3f, 3f)
    }
}
