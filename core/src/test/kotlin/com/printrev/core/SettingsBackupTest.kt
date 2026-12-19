package com.printrev.core

import com.printrev.core.backup.SettingsBackup
import com.printrev.core.color.ColorAdjustments
import com.printrev.core.color.ColorProfile
import com.printrev.core.duplex.PaperPathProfile
import com.printrev.core.duplex.ReloadOrder
import com.printrev.core.ink.InkPrices
import com.printrev.core.model.AppSettings
import com.printrev.core.model.SavedPrinter
import com.printrev.core.model.ScanAutoSave
import com.printrev.core.model.ThemeMode
import com.printrev.core.model.ThemePalette
import com.printrev.core.model.ThemePrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsBackupTest {

    @Test
    fun roundTripsPrintersProfilesAndStripsTreePermission() {
        val original = AppSettings(
            printers = listOf(SavedPrinter("p1", "Canon G3410", "ipp://192.168.1.25:631/ipp/print")),
            defaultPrinterId = "p1",
            paperPaths = listOf(PaperPathProfile("p1", ReloadOrder.FORWARD, 0, verified = true)),
            colorProfiles = listOf(
                ColorProfile("cp1", "Glossy camera", "p1", "photographic-glossy", "HIGH", ColorAdjustments(redGain = 0.95), "camera", 100L),
            ),
            inkPrices = InkPrices("USD", 12.0, 11.0, 6000, 7000),
            theme = ThemePrefs(mode = ThemeMode.DARK, palette = ThemePalette.CROW_BLUE, pureBlack = true),
            scanAutoSave = ScanAutoSave(treeUri = "content://downloads/tree/123", label = "Scans"),
        )
        val json = SettingsBackup.export(original, trayCapacity = 150, appVersion = "0.8.0", nowMs = 123456L)
        val restored = SettingsBackup.restore(json)

        assertEquals(150, restored.trayCapacity)
        assertEquals(1, restored.settings.printers.size)
        assertEquals("Canon G3410", restored.settings.printers.first().name)
        assertTrue(restored.settings.paperPaths.first().verified)
        assertEquals("camera", restored.settings.colorProfiles.first().method)
        assertEquals(0.95, restored.settings.colorProfiles.first().adjustments.redGain, 1e-6)
        assertEquals(ThemePalette.CROW_BLUE, restored.settings.theme.palette)
        assertNull("SAF treeUri cannot transfer across installs", restored.settings.scanAutoSave.treeUri)
        assertTrue("Built-in presets preserved", restored.settings.presets.isNotEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsArbitraryJson() {
        SettingsBackup.restore("""{"hello": "world"}""")
    }
}
