package com.printpro.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class PrintQuality { DRAFT, NORMAL, HIGH }

@Serializable
enum class ColorMode { COLOR, MONOCHROME }

@Serializable
enum class PrinterStateKind { IDLE, PROCESSING, STOPPED, UNKNOWN }

@Serializable
data class Resolution(val x: Int, val y: Int)

@Serializable
data class Marker(val name: String, val color: String?, val level: Int?, val type: String?)

object DocumentFormats {
    const val PWG_RASTER = "image/pwg-raster"
    const val URF = "image/urf"
    const val JPEG = "image/jpeg"
    const val PDF = "application/pdf"
    const val OCTET = "application/octet-stream"
}

@Serializable
data class PrinterCapabilities(
    val makeAndModel: String? = null,
    val printerName: String? = null,
    val uuid: String? = null,
    val mediaSupported: List<MediaSize> = emptyList(),
    val mediaColDatabase: List<MediaEntry> = emptyList(),
    val mediaDefault: String? = null,
    val mediaTypes: List<String> = emptyList(),
    val mediaSources: List<String> = emptyList(),
    val qualities: List<PrintQuality> = emptyList(),
    val colorModes: List<String> = emptyList(),
    val documentFormats: List<String> = emptyList(),
    val pwgResolutions: List<Resolution> = emptyList(),
    val scalingSupported: List<String> = emptyList(),
    val sidesSupported: List<String> = emptyList(),
    val markers: List<Marker> = emptyList(),
    val state: PrinterStateKind = PrinterStateKind.UNKNOWN,
    val stateReasons: List<String> = emptyList(),
    val stateMessage: String? = null,
    /** Smallest non-zero margins the printer reports for ordinary printing. */
    val defaultMargins: Margins? = null,
) {
    /** Sizes that appear in media-col-database with all four margins zero. */
    val borderlessSizes: List<MediaSize>
        get() = mediaColDatabase.filter { it.isBorderless }.map { it.size }
            .fold(mutableListOf<MediaSize>()) { acc, s -> if (acc.none { it.sameSizeAs(s) }) acc += s; acc }

    fun supportsBorderless(size: MediaSize): Boolean = borderlessSizes.any { it.sameSizeAs(size) }

    /** Borderless for this size on this paper type (a G3410 only offers it on photo paper). */
    fun supportsBorderless(size: MediaSize, mediaType: String?): Boolean =
        mediaColDatabase.any { it.isBorderless && it.size.sameSizeAs(size) && (mediaType == null || it.mediaType == null || it.mediaType == matchMediaType(mediaType)) }

    /**
     * The printer's own name for a paper type: exact if offered, otherwise the same family
     * (photographic-glossy -> photographic on a G3410), otherwise unchanged.
     */
    fun matchMediaType(type: String): String {
        val offered = (mediaTypes + mediaColDatabase.mapNotNull { it.mediaType }).distinct()
        if (offered.isEmpty() || type in offered) return type
        val family = type.substringBefore('-')
        return offered.firstOrNull { it == family } ?: offered.firstOrNull { it.startsWith("$family-") } ?: type
    }

    /** A paper type that allows borderless at [size], for the hint in the settings screen. */
    fun borderlessMediaType(size: MediaSize): String? =
        mediaColDatabase.firstOrNull { it.isBorderless && it.size.sameSizeAs(size) }?.mediaType

    /** Every size the printer can take: media-supported plus media-col-database. */
    val allSizes: List<MediaSize>
        get() = (mediaSupported + mediaColDatabase.map { it.size })
            .fold(mutableListOf<MediaSize>()) { acc, s -> if (acc.none { it.sameSizeAs(s) }) acc += s; acc }

    fun marginsFor(size: MediaSize, mediaType: String?): Margins {
        val bordered = mediaColDatabase.filter { it.size.sameSizeAs(size) && !it.isBorderless }
        val match = bordered.firstOrNull { mediaType != null && it.mediaType == mediaType } ?: bordered.firstOrNull()
        return match?.margins ?: defaultMargins ?: Margins.DEFAULT_INKJET
    }

    val supportsColor: Boolean get() = colorModes.isEmpty() || colorModes.any { it == "color" || it == "auto" }

    /**
     * Choose what to send. We always rasterise ourselves (needed for borderless extension and colour
     * profiles), so PWG raster comes first; JPEG is only for a single photo; PDF is the last resort.
     */
    fun chooseFormat(singlePhoto: Boolean): String? = when {
        DocumentFormats.PWG_RASTER in documentFormats -> DocumentFormats.PWG_RASTER
        singlePhoto && DocumentFormats.JPEG in documentFormats -> DocumentFormats.JPEG
        DocumentFormats.PDF in documentFormats -> DocumentFormats.PDF
        else -> null
    }

    /** Best raster resolution not above [maxDpi]. */
    fun rasterDpi(quality: PrintQuality, maxDpi: Int = 600): Int {
        val candidates = pwgResolutions.filter { it.x == it.y && it.x <= maxDpi }.map { it.x }.sorted()
        if (candidates.isEmpty()) return 300
        return when (quality) {
            PrintQuality.HIGH -> candidates.last()
            PrintQuality.NORMAL -> candidates.lastOrNull { it <= 300 } ?: candidates.first()
            PrintQuality.DRAFT -> candidates.first()
        }
    }
}

/** Printer problems we explain in plain words. Raw IPP keywords map to these. */
enum class PrinterIssue {
    OUT_OF_PAPER, PAPER_JAM, COVER_OPEN, OFFLINE, INK_LOW, INK_EMPTY, TRAY_MISSING,
    PAUSED, BUSY, OUTPUT_FULL, OTHER;

    companion object {
        /** Maps printer-state-reasons (e.g. "media-empty-error") to issues, ignoring "none" and "-report". */
        fun from(reasons: List<String>): List<PrinterIssue> = reasons.mapNotNull { raw ->
            if (raw == "none" || raw.endsWith("-report")) return@mapNotNull null
            val r = raw.removeSuffix("-error").removeSuffix("-warning")
            when {
                r.startsWith("media-empty") || r.startsWith("media-needed") -> OUT_OF_PAPER
                r.startsWith("media-jam") || r.contains("jam") -> PAPER_JAM
                r.startsWith("cover-open") || r.startsWith("door-open") || r.startsWith("interlock-open") -> COVER_OPEN
                r.startsWith("offline") || r.startsWith("shutdown") || r == "connecting-to-device" -> OFFLINE
                r.startsWith("marker-supply-empty") || r.startsWith("toner-empty") -> INK_EMPTY
                r.startsWith("marker-supply-low") || r.startsWith("toner-low") -> INK_LOW
                r.startsWith("input-tray-missing") -> TRAY_MISSING
                r.startsWith("paused") || r.startsWith("moving-to-paused") -> PAUSED
                r.startsWith("output-area-full") || r.startsWith("output-tray-missing") -> OUTPUT_FULL
                r.startsWith("spool-area-full") -> BUSY
                else -> OTHER
            }
        }.distinct()

        fun isBlocking(issue: PrinterIssue): Boolean = issue in setOf(OUT_OF_PAPER, PAPER_JAM, COVER_OPEN, OFFLINE, INK_EMPTY, TRAY_MISSING)
    }
}
