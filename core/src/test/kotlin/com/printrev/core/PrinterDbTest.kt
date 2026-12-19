package com.printrev.core

import com.printrev.core.duplex.PaperPathProfile
import com.printrev.core.duplex.ReloadOrder
import com.printrev.core.ink.InkPrices
import com.printrev.core.model.PaperSizes
import com.printrev.core.model.PrinterCapabilities
import com.printrev.core.model.SavedPrinter
import com.printrev.core.model.ScanProtocol
import com.printrev.core.model.ScannerInfo
import com.printrev.core.printers.PrinterDb
import com.printrev.core.printers.PrinterProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PrinterDbTest {

    private fun repoPrintersDir(): File =
        listOf(File("../printers"), File("printers")).first { it.isDirectory }

    @Test
    fun repositoryPrinterFilesAreValidAndNonOverlapping() {
        val dir = repoPrintersDir()
        val files = dir.listFiles { f -> f.isFile && f.extension == "json" && !f.name.startsWith("_") }
            ?.sortedBy { it.name }.orEmpty()
        assertTrue("Expected at least canon-pixma-g3410.json in printers/", files.isNotEmpty())
        val profiles = files.map { f ->
            val p = PrinterDb.parse(f.readText())
            val errors = PrinterDb.validate(p, f.name)
            assertTrue("Invalid ${f.name}: $errors", errors.isEmpty())
            p
        }
        val overlaps = PrinterDb.overlaps(profiles)
        assertTrue("Overlapping match patterns: $overlaps", overlaps.isEmpty())

        // _template.json must also parse cleanly so contributors start from valid JSON.
        val tpl = File(dir, "_template.json")
        if (tpl.isFile) {
            val parsed = PrinterDb.parse(tpl.readText())
            assertTrue(PrinterDb.validate(parsed).isEmpty())
        }
    }

    @Test
    fun matchesG3410BySeriesAndAppliesYields() {
        val files = repoPrintersDir().listFiles { f -> f.isFile && f.extension == "json" && !f.name.startsWith("_") }!!
        val db = PrinterDb(files.map { PrinterDb.parse(it.readText()) })

        val g3410 = db.find("Canon G3010 series", "Office Printer")
        assertNotNull(g3410)
        assertEquals("canon-pixma-g3410", g3410!!.id)
        assertEquals(PrinterProfile.STATUS_TESTED, g3410.status)
        assertEquals("تظهر باسم \"G3010 series\". الوجهان يدوياً فقط. بلا حواف على ورق الصور فقط. الماسح يجيب عبر WSD.", g3410.note("ar"))

        val epson = db.find("EPSON L3250 Series")
        assertNotNull(epson)
        assertEquals("epson-ecotank-l3250", epson!!.id)
        val prices = epson.applyYields(InkPrices(currency = "USD", blackBottlePrice = 10.0, colorBottlePrice = 10.0))
        assertEquals(4500, prices.blackYieldPages)
        assertEquals(7500, prices.colorYieldPages)
    }

    @Test
    fun reportStripsAddressesAndSerials() {
        val saved = SavedPrinter(
            id = "p1",
            name = "My Epson L3250 [192.168.1.77]",
            uri = "ipp://192.168.1.77:631/ipp/print",
            capabilities = PrinterCapabilities(
                makeAndModel = "EPSON L3250 Series",
                uuid = "urn:uuid:secret-1234",
                mediaSupported = listOf(PaperSizes.A4),
                documentFormats = listOf("image/pwg-raster", "image/jpeg"),
            ),
            scanner = ScannerInfo(ScanProtocol.ESCL, "http://192.168.1.77:80/eSCL"),
        )
        val path = PaperPathProfile("p1", ReloadOrder.FORWARD, 0, verified = true)
        val report = PrinterDb.buildReport(saved, path, "0.8.0")
        assertFalse("IP address must not appear in public report", "192.168.1.77" in report)
        assertFalse("Device UUID must not appear in public report", "secret-1234" in report)
        assertTrue("EPSON L3250 Series" in report)
        assertTrue("\"confirmed\": true" in report)
    }
}
