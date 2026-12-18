package com.printrev.core

import com.printrev.core.duplex.BindingEdge
import com.printrev.core.duplex.DuplexPlanner
import com.printrev.core.duplex.PageRef
import com.printrev.core.duplex.PaperPathProfile
import com.printrev.core.duplex.PrintStep
import com.printrev.core.duplex.ReloadOrder
import com.printrev.core.layout.PageGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DuplexPlannerTest {
    private val fwd = PaperPathProfile("p", ReloadOrder.FORWARD, 0)
    private val rev = PaperPathProfile("p", ReloadOrder.REVERSE, 0)

    /** Labels like "A1" for file 0 page 0, "-" for a blank. */
    private fun label(s: PrintStep) = s.page?.let { "${'A' + it.file}${it.page + 1}" } ?: "-"
    private fun labels(steps: List<PrintStep>) = steps.joinToString(" ") { label(it) }

    @Test fun oneFileOnePage() {
        val plan = DuplexPlanner.plan(listOf(1), true, BindingEdge.LONG, fwd)
        assertEquals(1, plan.sheetCount)
        assertEquals("A1", labels(plan.chunks[0].pass1))
        assertEquals("", labels(plan.chunks[0].pass2))
        assertEquals(1, plan.chunks[0].leftInTray.size)
    }

    @Test fun oneFileTwoPages() {
        val c = DuplexPlanner.plan(listOf(2), true, BindingEdge.LONG, fwd).chunks[0]
        assertEquals("A1", labels(c.pass1)); assertEquals("A2", labels(c.pass2))
    }

    @Test fun oneFileThreePages() {
        val c = DuplexPlanner.plan(listOf(3), true, BindingEdge.LONG, fwd).chunks[0]
        assertEquals("A1 A3", labels(c.pass1)); assertEquals("A2", labels(c.pass2))
        assertEquals(listOf(1), c.leftInTray.map { it.index })
    }

    @Test fun mixedBatchForwardMatchesSpec() {
        val plan = DuplexPlanner.plan(listOf(3, 4, 1), true, BindingEdge.LONG, fwd)
        val c = plan.chunks.single()
        assertEquals(5, plan.sheetCount)
        assertEquals(2, plan.blankPagesAdded)
        assertEquals("A1 A3 B1 B3 C1", labels(c.pass1))
        assertEquals("A2 - B2 B4", labels(c.pass2))
        assertEquals(listOf(4), c.leftInTray.map { it.index })      // S5 stays in the tray
        assertTrue(c.removeBeforeReload.isEmpty())
    }

    @Test fun mixedBatchReverse() {
        val c = DuplexPlanner.plan(listOf(3, 4, 1), true, BindingEdge.LONG, rev).chunks.single()
        assertEquals("A1 A3 B1 B3 C1", labels(c.pass1))
        assertEquals("B4 B2 - A2", labels(c.pass2))
        assertEquals(listOf(4), c.removeBeforeReload.map { it.index }) // S5 (front C1) taken out first
        assertEquals(PageRef(2, 0), c.removeBeforeReload.single().front)
    }

    @Test fun mergedFilesPadOnceAtEnd() {
        val plan = DuplexPlanner.plan(listOf(3, 4, 1), false, BindingEdge.LONG, fwd)
        assertEquals(4, plan.sheetCount)
        assertEquals(0, plan.blankPagesAdded)
        assertEquals("A1 A3 B2 B4", labels(plan.chunks[0].pass1))
        assertEquals("A2 B1 B3 C1", labels(plan.chunks[0].pass2))
        val odd = DuplexPlanner.plan(listOf(3, 2), false, BindingEdge.LONG, fwd)
        assertEquals(1, odd.blankPagesAdded)
    }

    @Test fun shortEdgeAddsRotation() {
        val c = DuplexPlanner.plan(listOf(2), true, BindingEdge.SHORT, fwd).chunks[0]
        assertEquals(180, c.pass2.single().rotation)
        val c2 = DuplexPlanner.plan(listOf(2), true, BindingEdge.SHORT, fwd.copy(backRotation = 180)).chunks[0]
        assertEquals(0, c2.pass2.single().rotation)
        assertEquals(0, c.pass1.single().rotation)
    }

    @Test fun nUpCombinedWithDuplex() {
        // 10 pages 4-up -> 3 logical pages -> 2 sheets
        val logical = DuplexPlanner.pagesAfterNUp(10, 4)
        assertEquals(3, logical)
        val c = DuplexPlanner.plan(listOf(logical), true, BindingEdge.LONG, fwd).chunks[0]
        assertEquals("A1 A3", labels(c.pass1)); assertEquals("A2", labels(c.pass2))
    }

    @Test fun bookletWithDuplex() {
        val sides = PageGeometry.bookletSides(8, rtl = false)
        assertEquals(4, sides.size)
        assertEquals(7 to 0, sides[0]); assertEquals(1 to 6, sides[1])
        assertEquals(5 to 2, sides[2]); assertEquals(3 to 4, sides[3])
        val c = DuplexPlanner.plan(listOf(sides.size), true, BindingEdge.SHORT, fwd).chunks[0]
        assertEquals(2, c.pass1.size); assertEquals(2, c.pass2.size)
        assertTrue(c.pass2.all { it.rotation == 180 })
        val rtl = PageGeometry.bookletSides(5, rtl = true)
        assertEquals(4, rtl.size)
        assertEquals(0 to null, rtl[0]) // first sheet front: page 1 on the left for right-bound books
    }

    @Test fun chunking() {
        val plan = DuplexPlanner.plan(listOf(250), true, BindingEdge.LONG, fwd, chunkSheets = 50)
        assertEquals(125, plan.sheetCount)
        assertEquals(listOf(50, 50, 25), plan.chunks.map { it.sheets.size })
        assertEquals(50, plan.chunks[1].sheets.first().index)
        assertEquals(PageRef(0, 100), plan.chunks[1].pass1.first().page)
        assertEquals(PageRef(0, 101), plan.chunks[1].pass2.first().page)
    }

    @Test fun jamRecoveryPass2() {
        val c = DuplexPlanner.plan(listOf(3, 4, 1), true, BindingEdge.LONG, fwd).chunks.single()
        val r = DuplexPlanner.jamRecovery(c, 2, failedSheetIndex = 2)
        assertEquals("B1", label(r.redoFront!!)); assertEquals("B2", label(r.redoBack!!))
        assertEquals("B4", labels(r.continueWith))
    }

    @Test fun jamRecoveryPass1() {
        val c = DuplexPlanner.plan(listOf(3, 4, 1), true, BindingEdge.LONG, fwd).chunks.single()
        val r = DuplexPlanner.jamRecovery(c, 1, failedSheetIndex = 3)
        assertEquals(null, r.redoFront)
        assertEquals("B3 C1", labels(r.continueWith))
    }

    @Test fun calibrationInterpretation() {
        val start = PaperPathProfile.g3410Default("p")
        assertFalse(start.verified)
        val ok = DuplexPlanner.interpretCalibration(start, numbersMatch = true, arrowsSameDirection = true)
        assertEquals(ReloadOrder.FORWARD, ok.reloadOrder); assertEquals(0, ok.backRotation); assertTrue(ok.verified)
        val bad = DuplexPlanner.interpretCalibration(start, numbersMatch = false, arrowsSameDirection = false)
        assertEquals(ReloadOrder.REVERSE, bad.reloadOrder); assertEquals(180, bad.backRotation)
        val cal = DuplexPlanner.calibrationPlan(start)
        assertEquals(2, cal.sheetCount)
    }

    @Test fun emptyFilesIgnored() {
        val plan = DuplexPlanner.plan(listOf(0, 2), true, BindingEdge.LONG, fwd)
        assertEquals("B1", labels(plan.chunks[0].pass1))
    }
}
