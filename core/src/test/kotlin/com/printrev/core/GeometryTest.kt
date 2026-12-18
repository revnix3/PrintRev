package com.printrev.core

import com.printrev.core.layout.PageGeometry
import com.printrev.core.layout.Rect
import com.printrev.core.model.Margins
import com.printrev.core.model.NUpOrder
import com.printrev.core.model.Orientation
import com.printrev.core.model.ScaleMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GeometryTest {
    private val dpi = 300
    private val a4w = 210 / 25.4 * dpi
    private val a4h = 297 / 25.4 * dpi

    @Test fun actualSizeRulerIs100mm() {
        val area = PageGeometry.printableRect(a4w, a4h, Margins.uniformMm(5.0), dpi, false)
        val p = PageGeometry.place(100.0, 10.0, area, dpi, ScaleMode.ACTUAL_SIZE, orientation = Orientation.PORTRAIT)
        assertEquals(100 / 25.4 * dpi, p.dest.width, 1e-6)
    }

    @Test fun borderlessExtensionCoversPage() {
        val page = Rect.of(a4w, a4h)
        val ext = PageGeometry.extensionRect(page, 2.0)
        assertTrue(ext.contains(page))
        assertEquals(a4w * 1.02, ext.width, 1e-6)
        // FILL into the extension of a 4:3 photo covers the whole page
        val p = PageGeometry.place(400.0, 300.0, ext, dpi, ScaleMode.FILL, clip = page)
        assertTrue(p.dest.contains(page))
        assertTrue(p.rotate90) // landscape photo on a portrait sheet
    }

    @Test fun fitKeepsInside() {
        val area = Rect(10.0, 10.0, 1010.0, 2010.0)
        val p = PageGeometry.place(297.0, 210.0, area, dpi, ScaleMode.FIT, orientation = Orientation.PORTRAIT)
        assertFalse(p.rotate90)
        assertTrue(area.contains(p.dest))
    }

    @Test fun nUpCells() {
        val area = Rect.of(1000.0, 1400.0)
        val cells = PageGeometry.nUpCells(4, area, NUpOrder.ROWS_FIRST, rtl = false)
        assertEquals(4, cells.size)
        assertEquals(0.0, cells[0].left, 1e-9); assertEquals(500.0, cells[1].left, 1e-9)
        val rtl = PageGeometry.nUpCells(4, area, NUpOrder.ROWS_FIRST, rtl = true)
        assertEquals(500.0, rtl[0].left, 1e-9)
        val six = PageGeometry.nUpCells(6, area, NUpOrder.COLUMNS_FIRST, rtl = false)
        assertEquals(6, six.size); assertEquals(0.0, six[2].left, 1e-9); assertEquals(500.0, six[3].left, 1e-9)
        val two = PageGeometry.nUpCells(2, area, NUpOrder.ROWS_FIRST, false)
        assertEquals(700.0, two[1].top, 1e-9)
    }

    @Test fun passportGridOnA4() {
        val g = PageGeometry.photoGrid(210.0, 297.0, 5.0, 35.0, 45.0, 2.0)
        assertEquals(30, g.count) // 5 x 6
        val g2 = PageGeometry.photoGrid(101.6, 152.4, 3.0, 35.0, 45.0, 2.0)
        assertEquals(8, g2.count) // 2 x 4 rotated on 10x15
    }

    @Test fun poster() {
        val plan = PageGeometry.posterPlan(1000.0, 1000.0, 2, 200.0, 287.0, 10.0)
        assertEquals(390.0, plan.posterWmm, 1e-9)
        assertEquals(2, plan.rows)
        assertEquals(4, plan.tiles.size)
        assertEquals(190.0, plan.tiles[1].source.left, 1e-9)
    }

    @Test fun packPhotos() {
        val items = List(5) { 152.4 to 101.6 } // five 6x4 photos on A4
        val packed = PageGeometry.packPhotos(items, 210.0, 297.0, 5.0, 3.0)
        assertEquals(5, packed.size)
        val sheets = packed.map { it.sheet }.toSet()
        assertEquals(setOf(0, 1, 2), sheets) // two 6x4 photos fit per A4 sheet
        packed.forEach { assertTrue(Rect(5.0, 5.0, 205.0, 292.0).contains(it.rect, 1e-6)) }
    }

    @Test fun idCard() {
        val s = PageGeometry.idCardSlots(210.0, 297.0)
        assertEquals(2, s.size); assertEquals(85.6, s[0].width, 1e-9)
        assertTrue(s[0].bottom < s[1].top)
    }

    @Test fun handPlacementZoomsAboutCentreThenShifts() {
        val dpi = 300
        val area = Rect.of(PageGeometry.mmToPx(200.0, dpi), PageGeometry.mmToPx(280.0, dpi))
        val base = PageGeometry.place(100.0, 100.0, area, dpi, ScaleMode.ACTUAL_SIZE, orientation = Orientation.PORTRAIT)
        val moved = PageGeometry.place(100.0, 100.0, area, dpi, ScaleMode.ACTUAL_SIZE, orientation = Orientation.PORTRAIT,
            zoom = 1.5, shiftX = PageGeometry.mmToPx(10.0, dpi), shiftY = -PageGeometry.mmToPx(20.0, dpi))
        assertEquals(base.dest.width * 1.5, moved.dest.width, 1e-6)
        assertEquals(base.dest.centerX + PageGeometry.mmToPx(10.0, dpi), moved.dest.centerX, 1e-6)
        assertEquals(base.dest.centerY - PageGeometry.mmToPx(20.0, dpi), moved.dest.centerY, 1e-6)
    }
}
