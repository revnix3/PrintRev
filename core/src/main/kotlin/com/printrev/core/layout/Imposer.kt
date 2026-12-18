package com.printrev.core.layout

import com.printrev.core.duplex.PageRef
import com.printrev.core.model.Margins
import com.printrev.core.model.MediaSize
import com.printrev.core.model.Orientation
import com.printrev.core.model.PrintSettings
import com.printrev.core.model.ScaleMode
import com.printrev.core.model.SpecialLayout
import kotlin.math.max
import kotlin.math.roundToInt

/** A source page with its physical size (PDF page size, or image size at its own DPI / a default). */
data class SourcePage(val ref: PageRef, val widthMm: Double, val heightMm: Double)

/**
 * One source page drawn on a side. [crop] is the part of the source to use as fractions 0..1
 * (null = whole page); the drawn content fills [placement].dest.
 */
data class PlacedPage(val ref: PageRef, val placement: Placement, val crop: Rect? = null)

/** Everything drawn on one side of one sheet. */
data class SideSpec(
    val pages: List<PlacedPage>,
    /** Thin cutting guides (pixels) for photo grids and ID cards. */
    val cutGuides: List<Rect> = emptyList(),
    /** Frames drawn around N-up cells when the user asked for borders. */
    val frames: List<Rect> = emptyList(),
    /** 1-based number printed at the bottom when page numbers are on. */
    val pageNumber: Int? = null,
    /** Short assembly label for poster tiles, e.g. "R1 C2". */
    val label: String? = null,
)

/** The physical sheet in device pixels. PWG pages are always sent in the media's portrait orientation. */
data class SheetFormat(val widthPx: Int, val heightPx: Int, val dpi: Int, val printable: Rect, val borderless: Boolean) {
    val full: Rect get() = Rect.of(widthPx.toDouble(), heightPx.toDouble())
    val widthMm: Double get() = widthPx * 25.4 / dpi
    val heightMm: Double get() = heightPx * 25.4 / dpi

    companion object {
        fun of(media: MediaSize, margins: Margins, dpi: Int, borderless: Boolean, customMarginMm: Double? = null): SheetFormat {
            val w = media.widthPx(dpi); val h = media.heightPx(dpi)
            val m = when {
                borderless -> Margins.ZERO
                customMarginMm != null -> {
                    val c = Margins.uniformMm(customMarginMm)
                    // never go inside the printer's own hardware margins
                    Margins(max(c.top, margins.top), max(c.bottom, margins.bottom), max(c.left, margins.left), max(c.right, margins.right))
                }
                else -> margins
            }
            return SheetFormat(w, h, dpi, PageGeometry.printableRect(w.toDouble(), h.toDouble(), m, dpi, borderless), borderless)
        }
    }
}

object Imposer {

    fun impose(pages: List<SourcePage>, s: PrintSettings, fmt: SheetFormat, rtl: Boolean): List<SideSpec> {
        if (pages.isEmpty()) return emptyList()
        val sides = when (s.special) {
            SpecialLayout.PHOTO_GRID -> photoGrid(pages, s, fmt)
            SpecialLayout.ID_CARD -> idCard(pages, fmt)
            SpecialLayout.POSTER -> poster(pages, s, fmt)
            SpecialLayout.BOOKLET -> booklet(pages, fmt, rtl)
            SpecialLayout.AUTO_PACK -> autoPack(pages, fmt)
            SpecialLayout.NONE -> if (s.nUp > 1) nUp(pages, s, fmt, rtl) else single(pages, s, fmt)
        }
        return if (s.pageNumbers) sides.mapIndexed { i, side -> side.copy(pageNumber = i + 1) } else sides
    }

    /** Area content is placed into, and the clip, for ordinary pages. */
    fun contentArea(s: PrintSettings, fmt: SheetFormat): Pair<Rect, Rect> =
        if (fmt.borderless) PageGeometry.extensionRect(fmt.full, s.borderlessExtensionPercent) to fmt.full
        else fmt.printable to fmt.printable

    private fun single(pages: List<SourcePage>, s: PrintSettings, fmt: SheetFormat): List<SideSpec> {
        val (area, clip) = contentArea(s, fmt)
        // Borderless needs the paper covered, so FIT becomes FILL there.
        val mode = if (fmt.borderless && s.scaleMode == ScaleMode.FIT) ScaleMode.FILL else s.scaleMode
        return pages.map { p ->
            SideSpec(listOf(PlacedPage(p.ref, PageGeometry.place(p.widthMm, p.heightMm, area, fmt.dpi, mode, s.customScalePercent, s.orientation, clip,
                zoom = s.placeZoom, shiftX = PageGeometry.mmToPx(s.placeOffsetXmm, fmt.dpi), shiftY = PageGeometry.mmToPx(s.placeOffsetYmm, fmt.dpi)))))
        }
    }

    private fun nUp(pages: List<SourcePage>, s: PrintSettings, fmt: SheetFormat, rtl: Boolean): List<SideSpec> {
        val gap = PageGeometry.mmToPx(3.0, fmt.dpi)
        var cells = PageGeometry.nUpCells(s.nUp, fmt.printable, s.nUpOrder, rtl, gap)
        // With 2-up the pages are turned sideways; when the sheet is read landscape the top cell is the
        // left page, so right-to-left documents start in the bottom cell.
        if (rtl && s.nUp == 2) cells = cells.reversed()
        return pages.chunked(s.nUp).map { group ->
            SideSpec(
                pages = group.mapIndexed { i, p -> PlacedPage(p.ref, PageGeometry.place(p.widthMm, p.heightMm, cells[i], fmt.dpi, ScaleMode.FIT, 100, Orientation.AUTO, cells[i])) },
                frames = if (s.nUpBorders) cells.take(group.size) else emptyList(),
            )
        }
    }

    private fun photoGrid(pages: List<SourcePage>, s: PrintSettings, fmt: SheetFormat): List<SideSpec> {
        val px = fmt.dpi / 25.4
        val marginMm = max(fmt.printable.left, fmt.printable.top) / px
        val grid = PageGeometry.photoGrid(fmt.widthMm, fmt.heightMm, marginMm, s.photoCellWidthMm, s.photoCellHeightMm)
        val cells = grid.cells.map { it.scaled(px) }
        return pages.map { p ->
            SideSpec(
                pages = cells.map { c ->
                    // The photo keeps its own orientation relative to the cell (rotated grids rotate it too).
                    PlacedPage(p.ref, PageGeometry.place(p.widthMm, p.heightMm, c, fmt.dpi, ScaleMode.FILL, 100, if (grid.rotated) Orientation.LANDSCAPE else Orientation.PORTRAIT, c))
                },
                cutGuides = cells,
            )
        }
    }

    private fun idCard(pages: List<SourcePage>, fmt: SheetFormat): List<SideSpec> {
        val px = fmt.dpi / 25.4
        val slots = PageGeometry.idCardSlots(fmt.widthMm, fmt.heightMm).map { it.scaled(px) }
        return pages.chunked(2).map { pair ->
            SideSpec(
                pages = pair.mapIndexed { i, p -> PlacedPage(p.ref, PageGeometry.place(p.widthMm, p.heightMm, slots[i], fmt.dpi, ScaleMode.FILL, 100, Orientation.AUTO, slots[i])) },
                cutGuides = slots.take(pair.size),
            )
        }
    }

    private fun poster(pages: List<SourcePage>, s: PrintSettings, fmt: SheetFormat): List<SideSpec> {
        val px = fmt.dpi / 25.4
        val tileW = fmt.printable.width / px; val tileH = fmt.printable.height / px
        val out = mutableListOf<SideSpec>()
        for (p in pages) {
            val plan = PageGeometry.posterPlan(p.widthMm, p.heightMm, s.posterColumns.coerceIn(1, 8), tileW, tileH, s.posterOverlapMm.coerceIn(0.0, 30.0))
            val posterPx = Rect(0.0, 0.0, plan.posterWmm * px, plan.posterHmm * px)
            for (t in plan.tiles) {
                val dest = posterPx.offset(fmt.printable.left - t.source.left * px, fmt.printable.top - t.source.top * px)
                out += SideSpec(
                    pages = listOf(PlacedPage(p.ref, Placement(dest, false, fmt.printable))),
                    label = "R${t.row + 1} C${t.col + 1}",
                )
            }
        }
        return out
    }

    private fun booklet(pages: List<SourcePage>, fmt: SheetFormat, rtl: Boolean): List<SideSpec> {
        val a = fmt.printable
        val top = Rect(a.left, a.top, a.right, a.centerY)
        val bottom = Rect(a.left, a.centerY, a.right, a.bottom)
        return PageGeometry.bookletSides(pages.size, rtl).map { (left, right) ->
            SideSpec(listOfNotNull(
                left?.let { val p = pages[it]; PlacedPage(p.ref, PageGeometry.place(p.widthMm, p.heightMm, top, fmt.dpi, ScaleMode.FIT, 100, Orientation.AUTO, top)) },
                right?.let { val p = pages[it]; PlacedPage(p.ref, PageGeometry.place(p.widthMm, p.heightMm, bottom, fmt.dpi, ScaleMode.FIT, 100, Orientation.AUTO, bottom)) },
            ))
        }
    }

    private fun autoPack(pages: List<SourcePage>, fmt: SheetFormat): List<SideSpec> {
        val px = fmt.dpi / 25.4
        val marginMm = max(fmt.printable.left, fmt.printable.top) / px
        val packed = PageGeometry.packPhotos(pages.map { it.widthMm to it.heightMm }, fmt.widthMm, fmt.heightMm, marginMm)
        val sheets = (packed.maxOfOrNull { it.sheet } ?: -1) + 1
        return (0 until sheets).map { sheet ->
            val items = packed.filter { it.sheet == sheet }
            SideSpec(
                pages = items.map { PlacedPage(pages[it.index].ref, Placement(it.rect.scaled(px), it.rotated, it.rect.scaled(px))) },
                cutGuides = items.map { it.rect.scaled(px) },
            )
        }
    }

    /** Number of sides a file of [pages] will need with [s] (for the duplex planner and estimates). */
    fun sideCount(pages: List<SourcePage>, s: PrintSettings, fmt: SheetFormat, rtl: Boolean): Int = impose(pages, s, fmt, rtl).size

    /** Rounds a pixel rect to ints (left, top, right, bottom) for drawing APIs. */
    fun Rect.toIntArray(): IntArray = intArrayOf(left.roundToInt(), top.roundToInt(), right.roundToInt(), bottom.roundToInt())
}
