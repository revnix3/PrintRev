package com.printrev.ipp

import com.hp.jipp.encoding.AttributeGroup
import com.hp.jipp.encoding.IntOrIntRange
import com.hp.jipp.encoding.IppPacket
import com.hp.jipp.encoding.KeywordOrName
import com.hp.jipp.encoding.Stringable
import com.hp.jipp.encoding.Tag
import com.hp.jipp.encoding.UntypedCollection
import com.printrev.core.model.Margins
import com.printrev.core.model.Marker
import com.printrev.core.model.MediaEntry
import com.printrev.core.model.MediaSize
import com.printrev.core.model.PrintQuality
import com.printrev.core.model.PrinterCapabilities
import com.printrev.core.model.PrinterStateKind
import com.printrev.core.model.PwgMediaNames
import com.printrev.core.model.Resolution

/**
 * Turns a Get-Printer-Attributes response into [PrinterCapabilities]. Works on raw attribute values so it
 * tolerates printers that send slightly unusual types (names vs keywords, ranges vs integers).
 */
object CapabilitiesParser {

    fun parse(response: IppPacket): PrinterCapabilities {
        val g = response[Tag.printerAttributes] ?: throw IppException("no_attributes", "Printer sent no attributes")
        val db = collections(g, "media-col-database").mapNotNull { mediaEntry(it) }
        val defaults = collections(g, "media-col-default").mapNotNull { mediaEntry(it) }.firstOrNull()
        val sizes = strings(g, "media-supported").mapNotNull { PwgMediaNames.parse(it) }
        val defaultMargins = run {
            val t = ints(g, "media-top-margin-supported").filter { it > 0 }.minOrNull()
            val b = ints(g, "media-bottom-margin-supported").filter { it > 0 }.minOrNull()
            val l = ints(g, "media-left-margin-supported").filter { it > 0 }.minOrNull()
            val r = ints(g, "media-right-margin-supported").filter { it > 0 }.minOrNull()
            if (t != null && b != null && l != null && r != null) Margins(t, b, l, r) else defaults?.margins?.takeIf { !it.isZero }
        }
        val qualities = ints(g, "print-quality-supported").mapNotNull {
            when (it) { 3 -> PrintQuality.DRAFT; 4 -> PrintQuality.NORMAL; 5 -> PrintQuality.HIGH; else -> null }
        }
        val markerNames = strings(g, "marker-names")
        val markerColors = strings(g, "marker-colors")
        val markerLevels = ints(g, "marker-levels")
        val markerTypes = strings(g, "marker-types")
        val markers = markerNames.mapIndexed { i, n ->
            Marker(n, markerColors.getOrNull(i), markerLevels.getOrNull(i)?.takeIf { it >= 0 }, markerTypes.getOrNull(i))
        }
        val state = when (ints(g, "printer-state").firstOrNull()) {
            3 -> PrinterStateKind.IDLE; 4 -> PrinterStateKind.PROCESSING; 5 -> PrinterStateKind.STOPPED; else -> PrinterStateKind.UNKNOWN
        }
        return PrinterCapabilities(
            makeAndModel = strings(g, "printer-make-and-model").firstOrNull(),
            printerName = strings(g, "printer-info").firstOrNull() ?: strings(g, "printer-name").firstOrNull(),
            uuid = strings(g, "printer-uuid").firstOrNull(),
            mediaSupported = sizes,
            mediaColDatabase = db,
            mediaDefault = strings(g, "media-default").firstOrNull(),
            mediaTypes = strings(g, "media-type-supported"),
            mediaSources = strings(g, "media-source-supported"),
            qualities = qualities,
            colorModes = strings(g, "print-color-mode-supported"),
            documentFormats = strings(g, "document-format-supported"),
            pwgResolutions = resolutions(g, "pwg-raster-document-resolution-supported"),
            scalingSupported = strings(g, "print-scaling-supported"),
            sidesSupported = strings(g, "sides-supported"),
            markers = markers,
            state = state,
            stateReasons = strings(g, "printer-state-reasons"),
            stateMessage = strings(g, "printer-state-message").firstOrNull(),
            defaultMargins = defaultMargins,
        )
    }

    /** Only the live status fields, for polling. */
    fun parseState(response: IppPacket): Pair<PrinterStateKind, List<String>> {
        val g = response[Tag.printerAttributes] ?: return PrinterStateKind.UNKNOWN to emptyList()
        val state = when (ints(g, "printer-state").firstOrNull()) {
            3 -> PrinterStateKind.IDLE; 4 -> PrinterStateKind.PROCESSING; 5 -> PrinterStateKind.STOPPED; else -> PrinterStateKind.UNKNOWN
        }
        return state to strings(g, "printer-state-reasons")
    }

    // ---- raw value helpers -------------------------------------------------------------------

    internal fun values(g: AttributeGroup, name: String): List<Any?> = g[name]?.toList() ?: emptyList()

    internal fun stringOf(v: Any?): String? = when (v) {
        null -> null
        is String -> v
        is KeywordOrName -> v.keyword ?: v.name?.value
        is Stringable -> v.asString()
        else -> v.toString()
    }

    internal fun strings(g: AttributeGroup, name: String): List<String> = values(g, name).mapNotNull { stringOf(it) }

    internal fun ints(g: AttributeGroup, name: String): List<Int> = values(g, name).mapNotNull {
        when (it) { is Int -> it; is IntOrIntRange -> it.start; is com.hp.jipp.encoding.Enum -> it.code; else -> null }
    }

    private fun resolutions(g: AttributeGroup, name: String): List<Resolution> = values(g, name).mapNotNull {
        (it as? com.hp.jipp.encoding.Resolution)?.let { r ->
            // dots per cm -> dpi
            if (r.unit == com.hp.jipp.encoding.ResolutionUnit.dotsPerCentimeter) Resolution(Math.round(r.crossFeedResolution * 2.54f), Math.round(r.feedResolution * 2.54f))
            else Resolution(r.crossFeedResolution, r.feedResolution)
        }
    }

    private fun collections(g: AttributeGroup, name: String): List<AttributeGroup> = values(g, name).mapNotNull {
        when (it) {
            is UntypedCollection -> com.hp.jipp.encoding.AttributeGroup.groupOf(Tag.printerAttributes, it.attributes)
            is com.hp.jipp.encoding.AttributeCollection -> com.hp.jipp.encoding.AttributeGroup.groupOf(Tag.printerAttributes, it.attributes)
            else -> null
        }
    }

    private fun mediaEntry(c: AttributeGroup): MediaEntry? {
        val size = collections(c, "media-size").firstOrNull() ?: return null
        val x = values(size, "x-dimension").firstOrNull()
        val y = values(size, "y-dimension").firstOrNull()
        // Custom-size ranges are skipped: they describe limits, not a size we can pick.
        val xi = (x as? Int) ?: (x as? IntOrIntRange)?.takeIf { it.simpleInt }?.start ?: return null
        val yi = (y as? Int) ?: (y as? IntOrIntRange)?.takeIf { it.simpleInt }?.start ?: return null
        val sizeName = strings(c, "media-size-name").firstOrNull()
        val keyword = sizeName ?: knownName(xi, yi)
        val margins = Margins(
            top = ints(c, "media-top-margin").firstOrNull() ?: 0,
            bottom = ints(c, "media-bottom-margin").firstOrNull() ?: 0,
            left = ints(c, "media-left-margin").firstOrNull() ?: 0,
            right = ints(c, "media-right-margin").firstOrNull() ?: 0,
        )
        val hasMargins = listOf("media-top-margin", "media-bottom-margin", "media-left-margin", "media-right-margin").all { c[it] != null }
        // An entry without margin attributes is not a borderless claim; treat it as bordered with unknown margins.
        val m = if (hasMargins) margins else Margins.DEFAULT_INKJET
        return MediaEntry(MediaSize(keyword, xi, yi), m, strings(c, "media-type").firstOrNull(), strings(c, "media-source").firstOrNull())
    }

    private fun knownName(x: Int, y: Int): String =
        com.printrev.core.model.PaperSizes.ALL.firstOrNull { it.sameSizeAs(MediaSize("", x, y)) }?.keyword
            ?: PwgMediaNames.custom(x / 100.0, y / 100.0).keyword
}
