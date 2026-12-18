package com.printrev.core

import com.printrev.core.duplex.PageRef
import com.printrev.core.layout.Imposer
import com.printrev.core.layout.SheetFormat
import com.printrev.core.layout.SourcePage
import com.printrev.core.model.Margins
import com.printrev.core.model.PaperSizes
import com.printrev.core.model.PrintSettings
import com.printrev.core.model.SpecialLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImposerTest {
    private val a4 = SheetFormat.of(PaperSizes.A4, Margins.DEFAULT_INKJET, 300, false)
    private fun pages(n: Int, w: Double = 210.0, h: Double = 297.0) = (0 until n).map { SourcePage(PageRef(0, it), w, h) }

    @Test fun singlePagesStayInsidePrintableArea() {
        val sides = Imposer.impose(pages(3), PrintSettings(), a4, false)
        assertEquals(3, sides.size)
        sides.forEach { assertTrue(a4.printable.contains(it.pages[0].placement.dest, 1.0)) }
    }

    @Test fun borderlessCoversWholeSheetWithExtension() {
        val fmt = SheetFormat.of(PaperSizes.PHOTO_10x15, Margins.DEFAULT_INKJET, 300, true)
        val side = Imposer.impose(pages(1, 150.0, 100.0), PrintSettings(borderless = true, borderlessExtensionPercent = 2.0), fmt, false)[0]
        val d = side.pages[0].placement.dest
        assertTrue(side.pages[0].placement.rotate90) // landscape photo on portrait 10x15 sheet
        assertTrue(d.left < 0 && d.top < 0 && d.right > fmt.widthPx && d.bottom > fmt.heightPx)
    }

    @Test fun nUpGroupsPages() {
        val sides = Imposer.impose(pages(9), PrintSettings(nUp = 4, nUpBorders = true), a4, false)
        assertEquals(3, sides.size)
        assertEquals(1, sides[2].pages.size)
        assertEquals(4, sides[0].frames.size)
    }

    @Test fun twoUpRtlStartsAtBottom() {
        val ltr = Imposer.impose(pages(2), PrintSettings(nUp = 2), a4, false)[0]
        val rtl = Imposer.impose(pages(2), PrintSettings(nUp = 2), a4, true)[0]
        assertTrue(ltr.pages[0].placement.dest.top < ltr.pages[1].placement.dest.top)
        assertTrue(rtl.pages[0].placement.dest.top > rtl.pages[1].placement.dest.top)
    }

    @Test fun passportGridRepeatsPhoto() {
        val fmt = SheetFormat.of(PaperSizes.PHOTO_10x15, Margins.DEFAULT_INKJET, 300, false)
        val sides = Imposer.impose(pages(1, 35.0, 45.0), PrintSettings(special = SpecialLayout.PHOTO_GRID), fmt, false)
        assertEquals(1, sides.size)
        assertTrue(sides[0].pages.size >= 4)
        assertEquals(sides[0].pages.size, sides[0].cutGuides.size)
    }

    @Test fun bookletOf8PagesIs4Sides() {
        val sides = Imposer.impose(pages(6), PrintSettings(special = SpecialLayout.BOOKLET), a4, false)
        assertEquals(4, sides.size) // 6 pages -> 8 slots -> 2 sheets -> 4 sides
        assertEquals(1, sides[0].pages.size) // first side: blank 8 + page 1
    }

    @Test fun posterTilesCoverImage() {
        val sides = Imposer.impose(pages(1), PrintSettings(special = SpecialLayout.POSTER, posterColumns = 2), a4, false)
        assertTrue(sides.size >= 4)
        assertEquals("R1 C1", sides[0].label)
    }

    @Test fun autoPackPutsSmallPhotosTogether() {
        val p = (0 until 6).map { SourcePage(PageRef(it, 0), 100.0, 150.0) }
        val sides = Imposer.impose(p, PrintSettings(special = SpecialLayout.AUTO_PACK), a4, false)
        assertEquals(3, sides.size) // two 10x15 prints fit on A4 inside the margins
        assertEquals(6, sides.sumOf { it.pages.size })
    }

    @Test fun pageNumbersAreAdded() {
        val sides = Imposer.impose(pages(2), PrintSettings(pageNumbers = true), a4, false)
        assertEquals(listOf(1, 2), sides.map { it.pageNumber })
    }
}

class PrintOrderTest {
    @Test fun collation() {
        val c = com.printrev.core.layout.PrintOrder.simplex(0, 2, 2, true).map { it.page }
        val u = com.printrev.core.layout.PrintOrder.simplex(0, 2, 2, false).map { it.page }
        assertEquals(listOf(0, 1, 0, 1), c)
        assertEquals(listOf(0, 0, 1, 1), u)
    }
}
