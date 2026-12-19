package com.printrev.core

import com.printrev.core.scan.DocFilter
import com.printrev.core.scan.DocumentDetector
import com.printrev.core.scan.DocumentFilter
import com.printrev.core.scan.Pt
import com.printrev.core.scan.Quad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class DocumentScanTest {
    /** Dark table with a light, slightly rotated sheet whose corners are [corners] (pixels). */
    private fun scene(w: Int, h: Int, corners: List<Pt>, paper: Int = 225, table: Int = 60): IntArray {
        val lum = IntArray(w * h) { table + (it * 7919 % 13) } // a little texture on the table
        for (y in 0 until h) for (x in 0 until w) if (inside(corners, x + 0.5, y + 0.5)) {
            // Some "text" lines on the page.
            val text = (y % 17 < 2) && x % 5 != 0
            lum[y * w + x] = if (text) 40 else paper
        }
        return lum
    }

    private fun inside(poly: List<Pt>, x: Double, y: Double): Boolean {
        var c = false
        var j = poly.size - 1
        for (i in poly.indices) {
            val a = poly[i]; val b = poly[j]
            if ((a.y > y) != (b.y > y) && x < (b.x - a.x) * (y - a.y) / (b.y - a.y) + a.x) c = !c
            j = i
        }
        return c
    }

    @Test fun findsRotatedSheet() {
        val w = 320; val h = 400
        val cx = 160.0; val cy = 205.0; val hw = 105.0; val hh = 145.0; val a = Math.toRadians(8.0)
        fun rot(dx: Double, dy: Double) = Pt(cx + dx * cos(a) - dy * sin(a), cy + dx * sin(a) + dy * cos(a))
        val corners = listOf(rot(-hw, -hh), rot(hw, -hh), rot(hw, hh), rot(-hw, hh))
        val q = DocumentDetector.detect(scene(w, h, corners), w, h)
        assertNotNull(q)
        val px = q!!.scaled((w - 1).toDouble(), (h - 1).toDouble())
        val expected = Quad.orderCorners(corners)
        for ((got, want) in px.points.zip(expected.points)) {
            assertTrue("corner $got far from $want", got.dist(want) < 6.0)
        }
    }

    @Test fun flatPictureGivesNothing() {
        val w = 100; val h = 120
        assertNull(DocumentDetector.detect(IntArray(w * h) { 128 }, w, h))
    }

    @Test fun pageFillingFrameKeepsWholeFrame() {
        val w = 100; val h = 120
        val lum = scene(w, h, listOf(Pt(-5.0, -5.0), Pt(105.0, -5.0), Pt(105.0, 125.0), Pt(-5.0, 125.0)))
        val q = DocumentDetector.detect(lum, w, h)
        // Either no page (the caller then offers the whole photo) or a quad that is nearly the whole photo.
        assertTrue(q == null || q.area > 0.9)
    }

    @Test fun orderAfterDrag() {
        val q = Quad(Pt(0.9, 0.1), Pt(0.1, 0.1), Pt(0.1, 0.9), Pt(0.9, 0.9)).ordered()
        assertEquals(Pt(0.1, 0.1), q.tl)
        assertEquals(Pt(0.9, 0.9), q.br)
        assertTrue(q.isConvex)
        assertEquals(0.64, q.area, 1e-9)
    }

    @Test fun outputKeepsLongerSides() {
        val q = Quad(Pt(0.0, 0.0), Pt(1.0, 0.0), Pt(0.9, 1.0), Pt(0.1, 1.0))
        val (ow, oh) = q.outputSize(1000, 1400)
        assertEquals(1000, ow)
        assertTrue(oh in 1400..1405)
    }

    @Test fun unevenLightBecomesWhitePaper() {
        val w = 120; val h = 160
        // Paper that is bright on the left and dim on the right, with a dark stroke in the middle.
        val px = IntArray(w * h) { i ->
            val x = i % w; val y = i / w
            val paper = 235 - x * 100 / w
            val v = if (y in 78..81 && x in 20..100) paper / 5 else paper
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        val light = DocumentFilter.estimateLight(px.copyOf(), w, h)
        val out = px.copyOf()
        DocumentFilter.apply(DocFilter.DOCUMENT, out, w, h, 0, h, light)
        fun grey(i: Int) = out[i] and 0xFF
        assertTrue("left paper ${grey(10 * w + 5)}", grey(10 * w + 5) >= 245)
        assertTrue("right paper ${grey(10 * w + w - 5)}", grey(10 * w + w - 5) >= 240)
        assertTrue("stroke ${grey(80 * w + 60)}", grey(80 * w + 60) < 70)
        DocumentFilter.apply(DocFilter.BW, px, w, h, 0, h, light)
        assertEquals(255, px[10 * w + w - 5] and 0xFF)
        assertEquals(0, px[80 * w + 90] and 0xFF)
    }

    @Test fun stripsMatchWholePage() {
        val w = 40; val h = 30
        val px = IntArray(w * h) { i -> val v = (i * 37) % 256; (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
        val light = DocumentFilter.estimateLight(px, w, h)
        val whole = px.copyOf().also { DocumentFilter.apply(DocFilter.GRAY, it, w, h, 0, h, light) }
        val strip = px.copyOfRange(10 * w, 20 * w).also { DocumentFilter.apply(DocFilter.GRAY, it, w, h, 10, 10, light) }
        assertTrue(strip.contentEquals(whole.copyOfRange(10 * w, 20 * w)))
    }
}
