package com.printrev.core

import com.printrev.core.maintenance.Maintenance
import com.printrev.core.maintenance.Maintenance.DAY_MS
import org.junit.Test
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

class MaintenanceTest {
    private val t0 = 1_700_000_000_000L

    @Test fun notDueBeforeInterval() {
        assertFalse(Maintenance.isDue(t0 + 6 * DAY_MS, t0, 0, 0, 7, true))
    }

    @Test fun dueAfterInterval() {
        assertTrue(Maintenance.isDue(t0 + 7 * DAY_MS, t0, 0, 0, 7, true))
    }

    @Test fun recentCheckPageResetsTheClock() {
        assertFalse(Maintenance.isDue(t0 + 8 * DAY_MS, t0, t0 + 3 * DAY_MS, 0, 7, true))
    }

    @Test fun onlyOneReminderPerIdlePeriod() {
        val reminded = t0 + 7 * DAY_MS + 1000
        assertFalse(Maintenance.isDue(t0 + 9 * DAY_MS, t0, 0, reminded, 7, true))
    }

    @Test fun offOrNeverPrintedMeansNoReminder() {
        assertFalse(Maintenance.isDue(t0 + 30 * DAY_MS, t0, 0, 0, 7, false))
        assertFalse(Maintenance.isDue(t0, 0, 0, 0, 7, true))
    }

    @Test fun intervalIsClamped() {
        assertTrue(Maintenance.isDue(t0 + 2 * DAY_MS, t0, 0, 0, 0, true))
        assertFalse(Maintenance.isDue(t0 + 59 * DAY_MS, t0, 0, 0, 999, true))
    }
}
