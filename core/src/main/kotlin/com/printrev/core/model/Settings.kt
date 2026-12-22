package com.printrev.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class Orientation { AUTO, PORTRAIT, LANDSCAPE }

@Serializable
enum class ScaleMode {
    /** Fill the printable area and crop what overflows. */
    FILL,
    /** Fit the whole page inside the printable area. */
    FIT,
    /** Print at the document's own physical size (PDF points / image DPI). */
    ACTUAL_SIZE,
    /** A percentage of actual size. */
    CUSTOM_PERCENT,
}

@Serializable
enum class PageSubset { ALL, ODD, EVEN }

@Serializable
enum class DuplexMode { OFF, MANUAL_LONG_EDGE, MANUAL_SHORT_EDGE }

@Serializable
enum class NUpOrder { ROWS_FIRST, COLUMNS_FIRST }

@Serializable
enum class SpecialLayout { NONE, BOOKLET, POSTER, ID_CARD, PHOTO_GRID, AUTO_PACK }

@Serializable
data class PrintSettings(
    val copies: Int = 1,
    val collate: Boolean = true,
    val pageRange: String = "",
    val pageSubset: PageSubset = PageSubset.ALL,
    val reverseOrder: Boolean = false,
    val media: MediaSize = PaperSizes.A4,
    val mediaType: String = MediaTypes.PLAIN,
    val mediaSource: String? = null,
    val quality: PrintQuality = PrintQuality.NORMAL,
    val colorMode: ColorMode = ColorMode.COLOR,
    val orientation: Orientation = Orientation.AUTO,
    val scaleMode: ScaleMode = ScaleMode.FIT,
    val customScalePercent: Int = 100,
    /** Custom margins in millimetres; null = printer's own margins. Ignored when borderless. */
    val customMarginMm: Double? = null,
    val borderless: Boolean = false,
    /** Scale-up for borderless pages to hide paper skew, 0..3 percent. */
    val borderlessExtensionPercent: Double = 1.0,
    val nUp: Int = 1,
    val nUpOrder: NUpOrder = NUpOrder.ROWS_FIRST,
    val nUpBorders: Boolean = false,
    val duplex: DuplexMode = DuplexMode.OFF,
    val startEachFileOnNewSheet: Boolean = true,
    val colorProfileId: String? = null,
    val special: SpecialLayout = SpecialLayout.NONE,
    /** Poster: number of sheets across (rows follow the aspect ratio). */
    val posterColumns: Int = 2,
    val posterOverlapMm: Double = 10.0,
    /** Photo grid: cell size in mm (e.g. 35x45 passport). */
    val photoCellWidthMm: Double = 35.0,
    val photoCellHeightMm: Double = 45.0,
    /** Plain watermark words from before 0.11; [watermark] wins when it is set. */
    val watermarkText: String? = null,
    val watermark: Stamp? = null,
    val pageNumbers: Boolean = false,
    val mirror: Boolean = false,
    /** Hand placement: extra zoom on top of the scale mode (1.0 = none). */
    val placeZoom: Double = 1.0,
    /** Hand placement: shift of the page from the centre of the sheet, in mm (right and down are positive). */
    val placeOffsetXmm: Double = 0.0,
    val placeOffsetYmm: Double = 0.0,
) {
    /** The watermark to print, if any. */
    val stamp: Stamp? get() = (watermark ?: watermarkText?.let { Stamp(text = it) })?.takeUnless { it.isEmpty }
    val hasHandPlacement: Boolean get() = placeZoom != 1.0 || placeOffsetXmm != 0.0 || placeOffsetYmm != 0.0

    fun normalized(): PrintSettings = copy(
        copies = copies.coerceIn(1, 99),
        customScalePercent = customScalePercent.coerceIn(10, 400),
        borderlessExtensionPercent = borderlessExtensionPercent.coerceIn(0.0, 3.0),
        nUp = if (nUp in setOf(1, 2, 4, 6, 9, 16)) nUp else 1,
        posterColumns = posterColumns.coerceIn(1, 6),
        placeZoom = placeZoom.coerceIn(0.2, 5.0),
        placeOffsetXmm = placeOffsetXmm.coerceIn(-300.0, 300.0),
        placeOffsetYmm = placeOffsetYmm.coerceIn(-300.0, 300.0),
    )
}

/** A named saved set of settings, e.g. "10x15 glossy borderless". */
@Serializable
data class Preset(val id: String, val name: String, val settings: PrintSettings)

@Serializable
data class SavedPrinter(
    val id: String,
    val name: String,
    /** e.g. ipp://192.168.1.20:631/ipp/print */
    val uri: String,
    val capabilities: PrinterCapabilities? = null,
    /** Which borderless request style worked on this printer (see BorderlessStrategy). */
    val borderlessStrategy: String? = null,
    val lastSeen: Long = 0,
    /** The scanner built into this printer, when one was found (eSCL or WSD). */
    val scanner: ScannerInfo? = null,
    /** When the app last looked for the scanner (ms); 0 = never. */
    val scannerCheckedAt: Long = 0,
    /** Last known level of each tank (refill, photo or set by hand); the ink estimate counts from these. */
    val tankReadings: List<TankReading> = emptyList(),
    /**
     * How much more (or less) ink this printer really uses than the estimate says, learned per tank each
     * time a measured level replaces an estimated one. 1 = exactly as estimated.
     */
    val inkFactors: Map<Tank, Float> = emptyMap(),
    /** This printer's own starting settings for new jobs (paper, type, quality...), or null to use the app's defaults. */
    val defaultSettings: PrintSettings? = null,
) {
    /** True for a printer on a USB cable (IPP over USB), whose uri is usb://vendor-product/serial. */
    val isUsb: Boolean get() = uri.startsWith("usb://")
}
