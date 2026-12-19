package com.printrev.core.maintenance

/**
 * When to suggest a light nozzle-check print. Ink tank printers (like the G3410) dry out at the nozzles
 * when they sit unused, so the reminder counts from the last time anything was printed, not only from
 * the last check page.
 */
object Maintenance {
    const val DAY_MS = 24L * 60 * 60 * 1000

    /** Days allowed between prints: at least 2, at most 60. */
    fun clampDays(days: Int): Int = days.coerceIn(2, 60)

    /** The last moment the printer put ink on paper as far as the app knows; 0 = never. */
    fun lastInk(lastJobAt: Long, lastCheckAt: Long): Long = maxOf(lastJobAt, lastCheckAt)

    /**
     * True when a reminder should go out now. [lastRemindedAt] keeps it to one reminder per idle period,
     * and nothing is suggested before the app has printed at least once (a new install has no history).
     */
    fun isDue(now: Long, lastJobAt: Long, lastCheckAt: Long, lastRemindedAt: Long, intervalDays: Int, enabled: Boolean): Boolean {
        if (!enabled) return false
        val last = lastInk(lastJobAt, lastCheckAt)
        if (last <= 0L) return false
        val dueAt = last + clampDays(intervalDays) * DAY_MS
        return now >= dueAt && lastRemindedAt < dueAt
    }
}
