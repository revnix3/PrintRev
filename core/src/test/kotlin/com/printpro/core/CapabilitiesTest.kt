package com.printpro.core

import com.printpro.core.model.DocumentFormats
import com.printpro.core.model.Margins
import com.printpro.core.model.MediaEntry
import com.printpro.core.model.PaperSizes
import com.printpro.core.model.PrintQuality
import com.printpro.core.model.PrinterCapabilities
import com.printpro.core.model.PrinterIssue
import com.printpro.core.model.PwgMediaNames
import com.printpro.core.model.Resolution
import com.printpro.core.model.TrayPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapabilitiesTest {
    @Test fun pwgNames() {
        assertEquals(21000, PwgMediaNames.parse("iso_a4_210x297mm")!!.widthHmm)
        assertEquals(10160, PwgMediaNames.parse("na_index-4x6_4x6in")!!.widthHmm)
        assertEquals(21590, PwgMediaNames.parse("na_letter_8.5x11in")!!.widthHmm)
        assertEquals(29700, PwgMediaNames.parse("iso_a4_210x297mm.Borderless")!!.heightHmm)
    }

    @Test fun borderlessDerivedFromZeroMargins() {
        val caps = PrinterCapabilities(
            mediaColDatabase = listOf(
                MediaEntry(PaperSizes.A4, Margins(300, 500, 340, 340)),
                MediaEntry(PaperSizes.A4, Margins.ZERO, "photographic-glossy"),
                MediaEntry(PaperSizes.PHOTO_10x15, Margins.ZERO),
                MediaEntry(PaperSizes.A5, Margins(300, 500, 340, 340)),
            ),
            documentFormats = listOf(DocumentFormats.PDF, DocumentFormats.PWG_RASTER, DocumentFormats.JPEG),
            pwgResolutions = listOf(Resolution(300, 300), Resolution(600, 600)),
        )
        assertEquals(2, caps.borderlessSizes.size)
        assertTrue(caps.supportsBorderless(PaperSizes.A4))
        assertFalse(caps.supportsBorderless(PaperSizes.A5))
        assertEquals(Margins(300, 500, 340, 340), caps.marginsFor(PaperSizes.A4, null))
        assertEquals(DocumentFormats.PWG_RASTER, caps.chooseFormat(true))
        assertEquals(600, caps.rasterDpi(PrintQuality.HIGH))
        assertEquals(300, caps.rasterDpi(PrintQuality.NORMAL))
    }

    @Test fun issues() {
        val i = PrinterIssue.from(listOf("media-empty-error", "marker-supply-low-warning", "none", "other-report"))
        assertEquals(listOf(PrinterIssue.OUT_OF_PAPER, PrinterIssue.INK_LOW), i)
    }

    @Test fun tray() = assertEquals(listOf(100, 100, 30), TrayPlanner.refills(230, 100))
}

class G3410BorderlessTest {
    private val a4 = com.printpro.core.model.PaperSizes.A4
    private val caps = com.printpro.core.model.PrinterCapabilities(
        mediaTypes = listOf("stationery", "photographic", "envelope"),
        mediaColDatabase = listOf(
            com.printpro.core.model.MediaEntry(a4, com.printpro.core.model.Margins(500, 500, 340, 340), "stationery"),
            com.printpro.core.model.MediaEntry(a4, com.printpro.core.model.Margins(0, 0, 0, 0), "photographic"),
        ),
    )

    @org.junit.Test fun borderlessOnlyOnPhotoPaper() {
        org.junit.Assert.assertFalse(caps.supportsBorderless(a4, "stationery"))
        org.junit.Assert.assertTrue(caps.supportsBorderless(a4, "photographic"))
        org.junit.Assert.assertTrue("glossy maps to photographic", caps.supportsBorderless(a4, "photographic-glossy"))
        org.junit.Assert.assertEquals("photographic", caps.matchMediaType("photographic-glossy"))
        org.junit.Assert.assertEquals("stationery", caps.matchMediaType("stationery"))
        org.junit.Assert.assertEquals("photographic", caps.borderlessMediaType(a4))
    }
}
