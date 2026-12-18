package com.printrev.core.layout

import com.printrev.core.model.Margins
import com.printrev.core.model.NUpOrder
import com.printrev.core.model.Orientation
import com.printrev.core.model.ScaleMode
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

data class Rect(val left: Double, val top: Double, val right: Double, val bottom: Double) {
    val width: Double get() = right - left
    val height: Double get() = bottom - top
    val centerX: Double get() = (left + right) / 2
    val centerY: Double get() = (top + bottom) / 2
    val isLandscape: Boolean get() = width > height

    fun inset(dx: Double, dy: Double) = Rect(left + dx, top + dy, right - dx, bottom - dy)
    fun offset(dx: Double, dy: Double) = Rect(left + dx, top + dy, right + dx, bottom + dy)
    fun scaledAboutCenter(f: Double): Rect {
        val hw = width * f / 2; val hh = height * f / 2
        return Rect(centerX - hw, centerY - hh, centerX + hw, centerY + hh)
    }
    fun scaled(f: Double) = Rect(left * f, top * f, right * f, bottom * f)
    fun intersect(o: Rect): Rect? {
        val l = max(left, o.left); val t = max(top, o.top); val r = min(right, o.right); val b = min(bottom, o.bottom)
        return if (l < r && t < b) Rect(l, t, r, b) else null
    }
    fun contains(o: Rect, eps: Double = 1e-6) = o.left >= left - eps && o.top >= top - eps && o.right <= right + eps && o.bottom <= bottom + eps

    companion object {
        fun of(w: Double, h: Double) = Rect(0.0, 0.0, w, h)
        fun centered(cx: Double, cy: Double, w: Double, h: Double) = Rect(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
    }
}

/** Where one piece of content goes on the sheet. */
data class Placement(
    /** Destination rectangle on the sheet in pixels (may extend beyond the sheet for FILL / borderless). */
    val dest: Rect,
    /** Rotate content 90° clockwise before placing. */
    val rotate90: Boolean,
    /** Clip rectangle on the sheet in pixels. */
    val clip: Rect,
)

object PageGeometry {
    fun mmToPx(mm: Double, dpi: Int) = mm / 25.4 * dpi
    fun hmmToPx(hmm: Int, dpi: Int) = hmm / 2540.0 * dpi

    /** The area we may draw on: whole sheet when borderless, otherwise inside margins. */
    fun printableRect(pageWpx: Double, pageHpx: Double, margins: Margins, dpi: Int, borderless: Boolean): Rect =
        if (borderless) Rect.of(pageWpx, pageHpx)
        else Rect(hmmToPx(margins.left, dpi), hmmToPx(margins.top, dpi), pageWpx - hmmToPx(margins.right, dpi), pageHpx - hmmToPx(margins.bottom, dpi))

    /** Borderless extension: grow the target by [percent] so slight paper skew never shows a white sliver. */
    fun extensionRect(page: Rect, percent: Double): Rect = page.scaledAboutCenter(1.0 + percent.coerceIn(0.0, 3.0) / 100.0)

    fun shouldRotate(contentW: Double, contentH: Double, area: Rect, orientation: Orientation): Boolean = when (orientation) {
        // PORTRAIT: content stays upright on the sheet. LANDSCAPE: content is turned to read across a portrait sheet.
        Orientation.PORTRAIT -> area.isLandscape
        Orientation.LANDSCAPE -> !area.isLandscape
        Orientation.AUTO -> (contentW > contentH) != area.isLandscape && contentW != contentH && area.width != area.height
    }

    /**
     * Places content of physical size [contentWmm] x [contentHmm] into [area] (pixels at [dpi]).
     * Returns the destination (centered) and clip. Rotation is decided by [orientation].
     */
    fun place(
        contentWmm: Double,
        contentHmm: Double,
        area: Rect,
        dpi: Int,
        mode: ScaleMode,
        percent: Int = 100,
        orientation: Orientation = Orientation.AUTO,
        clip: Rect = area,
        /** Hand placement on top of [mode]: zoom about the centre, then shift (pixels). */
        zoom: Double = 1.0,
        shiftX: Double = 0.0,
        shiftY: Double = 0.0,
    ): Placement {
        val rotate = shouldRotate(contentWmm, contentHmm, area, orientation)
        val cw = if (rotate) contentHmm else contentWmm
        val ch = if (rotate) contentWmm else contentHmm
        val scale = when (mode) {
            ScaleMode.FIT -> min(area.width / cw, area.height / ch)
            ScaleMode.FILL -> max(area.width / cw, area.height / ch)
            ScaleMode.ACTUAL_SIZE -> dpi / 25.4
            ScaleMode.CUSTOM_PERCENT -> dpi / 25.4 * percent / 100.0
        }
        val dest = Rect.centered(area.centerX + shiftX, area.centerY + shiftY, cw * scale * zoom, ch * scale * zoom)
        return Placement(dest, rotate, clip)
    }

    /** Columns and rows for N-up on a portrait sheet (swap for landscape sheets). */
    fun nUpGrid(n: Int, sheetLandscape: Boolean): Pair<Int, Int> {
        val (c, r) = when (n) {
            1 -> 1 to 1
            2 -> 1 to 2
            4 -> 2 to 2
            6 -> 2 to 3
            9 -> 3 to 3
            16 -> 4 to 4
            else -> throw IllegalArgumentException("Unsupported N-up: $n")
        }
        return if (sheetLandscape) r to c else c to r
    }

    /** Cell rectangles in reading order. RTL mirrors the columns (Arabic documents read right to left). */
    fun nUpCells(n: Int, area: Rect, order: NUpOrder, rtl: Boolean, gapPx: Double = 0.0): List<Rect> {
        val (cols, rows) = nUpGrid(n, area.isLandscape)
        val cw = (area.width - gapPx * (cols - 1)) / cols
        val chh = (area.height - gapPx * (rows - 1)) / rows
        fun cell(c: Int, r: Int): Rect {
            val col = if (rtl) cols - 1 - c else c
            val l = area.left + col * (cw + gapPx); val t = area.top + r * (chh + gapPx)
            return Rect(l, t, l + cw, t + chh)
        }
        val out = ArrayList<Rect>(n)
        if (order == NUpOrder.ROWS_FIRST) for (r in 0 until rows) for (c in 0 until cols) out += cell(c, r)
        else for (c in 0 until cols) for (r in 0 until rows) out += cell(c, r)
        return out
    }

    data class Grid(val cols: Int, val rows: Int, val rotated: Boolean, val cells: List<Rect>) { val count get() = cells.size }

    /**
     * Fits as many cells of [cellWmm] x [cellHmm] as possible on a sheet (all in mm), trying both
     * orientations, centred, with [gapMm] between them for cutting.
     */
    fun photoGrid(sheetWmm: Double, sheetHmm: Double, marginMm: Double, cellWmm: Double, cellHmm: Double, gapMm: Double = 2.0): Grid {
        fun build(w: Double, h: Double, rotated: Boolean): Grid {
            val aw = sheetWmm - 2 * marginMm; val ah = sheetHmm - 2 * marginMm
            val cols = max(0, ((aw + gapMm) / (w + gapMm)).toInt())
            val rows = max(0, ((ah + gapMm) / (h + gapMm)).toInt())
            val usedW = cols * w + (cols - 1).coerceAtLeast(0) * gapMm
            val usedH = rows * h + (rows - 1).coerceAtLeast(0) * gapMm
            val x0 = (sheetWmm - usedW) / 2; val y0 = (sheetHmm - usedH) / 2
            val cells = mutableListOf<Rect>()
            for (r in 0 until rows) for (c in 0 until cols) {
                val l = x0 + c * (w + gapMm); val t = y0 + r * (h + gapMm)
                cells += Rect(l, t, l + w, t + h)
            }
            return Grid(cols, rows, rotated, cells)
        }
        val a = build(cellWmm, cellHmm, false)
        val b = build(cellHmm, cellWmm, true)
        return if (b.count > a.count) b else a
    }

    /** Front and back of an ID card (85.6 x 54 mm) at true size on one sheet, one above the other. */
    fun idCardSlots(sheetWmm: Double, sheetHmm: Double, cardWmm: Double = 85.6, cardHmm: Double = 53.98): List<Rect> {
        val cx = sheetWmm / 2
        return listOf(
            Rect.centered(cx, sheetHmm * 0.25, cardWmm, cardHmm),
            Rect.centered(cx, sheetHmm * 0.60, cardWmm, cardHmm),
        )
    }

    data class PosterTile(val row: Int, val col: Int, val source: Rect)
    data class PosterPlan(val posterWmm: Double, val posterHmm: Double, val rows: Int, val cols: Int, val tiles: List<PosterTile>)

    /**
     * Splits an image of aspect [imageW]:[imageH] over [cols] sheets wide. Each tile covers a printable
     * area of [tileWmm] x [tileHmm]; neighbouring tiles overlap by [overlapMm] for gluing.
     * Tile sources are in poster millimetres.
     */
    fun posterPlan(imageW: Double, imageH: Double, cols: Int, tileWmm: Double, tileHmm: Double, overlapMm: Double): PosterPlan {
        require(cols >= 1 && overlapMm >= 0 && overlapMm < min(tileWmm, tileHmm))
        val posterW = cols * tileWmm - (cols - 1) * overlapMm
        val posterH = posterW * imageH / imageW
        val rows = max(1, ceil((posterH - overlapMm) / (tileHmm - overlapMm) - 1e-9).toInt())
        val tiles = mutableListOf<PosterTile>()
        for (r in 0 until rows) for (c in 0 until cols) {
            val x = c * (tileWmm - overlapMm); val y = r * (tileHmm - overlapMm)
            tiles += PosterTile(r, c, Rect(x, y, x + tileWmm, y + tileHmm))
        }
        return PosterPlan(posterW, posterH, rows, cols, tiles)
    }

    /**
     * Saddle-stitch booklet imposition. Returns the sides in printing order
     * (S1 front, S1 back, S2 front, ...); each side is (left page, right page), 0-based, null = blank.
     * [rtl] binds on the right, as Arabic books do.
     */
    fun bookletSides(pageCount: Int, rtl: Boolean): List<Pair<Int?, Int?>> {
        if (pageCount <= 0) return emptyList()
        val n = ((pageCount + 3) / 4) * 4
        fun p(i: Int): Int? = if (i < pageCount) i else null
        val out = mutableListOf<Pair<Int?, Int?>>()
        for (i in 0 until n / 4) {
            val front = p(n - 1 - 2 * i) to p(2 * i)
            val back = p(2 * i + 1) to p(n - 2 - 2 * i)
            out += if (rtl) front.second to front.first else front
            out += if (rtl) back.second to back.first else back
        }
        return out
    }

    data class PackedItem(val index: Int, val sheet: Int, val rect: Rect, val rotated: Boolean)

    /**
     * Packs photos of given sizes (mm) onto as few sheets as possible with a shelf algorithm,
     * trying each photo rotated as well. Photos larger than the area are scaled down to fit.
     */
    fun packPhotos(sizesMm: List<Pair<Double, Double>>, sheetWmm: Double, sheetHmm: Double, marginMm: Double, gapMm: Double = 3.0): List<PackedItem> {
        val aw = sheetWmm - 2 * marginMm; val ah = sheetHmm - 2 * marginMm
        data class Item(val i: Int, val w: Double, val h: Double)
        val items = sizesMm.mapIndexed { i, (w0, h0) ->
            val long = max(w0, h0); val short = min(w0, h0)
            // largest scale (never above 1) that fits in either orientation
            val s = min(1.0, max(min(aw / long, ah / short), min(ah / long, aw / short)))
            // items are stored landscape-shaped (wide shelves)
            Item(i, long * s, short * s)
        }.sortedByDescending { it.h }
        val out = mutableListOf<PackedItem>()
        var sheet = 0; var y = 0.0; var x = 0.0; var shelfH = 0.0
        for (it in items) {
            var w = it.w; var h = it.h; var rotated = false
            if (w > aw) { w = it.h; h = it.w; rotated = true }
            if (x + w > aw + 1e-9) { y += shelfH + gapMm; x = 0.0; shelfH = 0.0 }
            if (y + h > ah + 1e-9) { sheet++; y = 0.0; x = 0.0; shelfH = 0.0 }
            out += PackedItem(it.i, sheet, Rect(marginMm + x, marginMm + y, marginMm + x + w, marginMm + y + h), rotated != (sizesMm[it.i].first < sizesMm[it.i].second))
            x += w + gapMm; shelfH = max(shelfH, h)
        }
        return out.sortedBy { it.index }
    }
}
