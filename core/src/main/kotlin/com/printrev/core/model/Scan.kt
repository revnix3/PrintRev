package com.printrev.core.model

import kotlinx.serialization.Serializable

/** How the app talks to a scanner: eSCL (AirScan, HTTP + XML) or WSD (WS-Scan, SOAP), whichever the device offers. */
@Serializable
enum class ScanProtocol { ESCL, WSD }

/** Colour mode asked of the scanner. BW is scanned as grey and cleaned to black and white on the phone. */
@Serializable
enum class ScanColor { COLOR, GRAY, BW }

/** What a scanner on the network can do, saved with its printer so the scan tab opens instantly. */
@Serializable
data class ScannerInfo(
    val protocol: ScanProtocol,
    /** eSCL: base URL ending in /eSCL. WSD: the scanner service endpoint URL. */
    val url: String,
    val name: String? = null,
    val resolutions: List<Int> = listOf(150, 300, 600),
    val colors: List<ScanColor> = listOf(ScanColor.COLOR, ScanColor.GRAY, ScanColor.BW),
    /** Glass size in millimetres (A4 flatbed on a G3410: about 216 x 297). */
    val maxWidthMm: Double = 216.0,
    val maxHeightMm: Double = 297.0,
    /** WSD only: the format name to request (jfif, exif, png ...). */
    val wsdFormat: String? = null,
    /** WSD only: the device endpoint address (urn:uuid:...) used as wsa:To on the metadata request. */
    val wsdDevice: String? = null,
) {
    /** Resolutions shown to the user, limited to the useful ones the scanner supports. */
    fun offeredResolutions(): List<Int> = listOf(75, 150, 200, 300, 600).filter { r -> resolutions.isEmpty() || r in resolutions }
        .ifEmpty { resolutions.sorted().take(4) }
}

/** Area to scan, measured from the glass corner. */
@Serializable
enum class ScanArea(val widthMm: Double, val heightMm: Double) {
    A4(210.0, 297.0), LETTER(215.9, 279.4), A5(148.0, 210.0), PHOTO_10x15(101.6, 152.4), FULL(0.0, 0.0);

    fun sizeOn(info: ScannerInfo?): Pair<Double, Double> {
        val maxW = info?.maxWidthMm ?: 216.0
        val maxH = info?.maxHeightMm ?: 297.0
        return if (this == FULL) maxW to maxH else widthMm.coerceAtMost(maxW) to heightMm.coerceAtMost(maxH)
    }
}

@Serializable
data class ScanSettings(
    val color: ScanColor = ScanColor.COLOR,
    val dpi: Int = 300,
    val area: ScanArea = ScanArea.A4,
)

/** One page in the scan stack: a JPEG in the app's storage plus how it should be shown and exported. */
@Serializable
data class ScanPage(
    val id: String,
    /** Absolute path of the JPEG on the phone. */
    val path: String,
    val widthPx: Int,
    val heightPx: Int,
    /** Pixels per inch, so the PDF page gets the real paper size. */
    val dpi: Int,
    /** Extra clockwise rotation chosen by the user: 0, 90, 180 or 270. */
    val rotation: Int = 0,
    /** "front", "back" or null, when the user scans a two-sided original. */
    val side: String? = null,
    val source: String = "scanner",
    val addedAt: Long = 0,
    /** Clean-up applied when the page is shown, saved or printed; the stored file stays as scanned. */
    val filter: com.printrev.core.scan.DocFilter = com.printrev.core.scan.DocFilter.ORIGINAL,
)

@Serializable
data class ScanStack(
    val pages: List<ScanPage> = emptyList(),
    val settings: ScanSettings = ScanSettings(),
    /** Two-sided original: the app asks for the front, then the back, of each sheet. */
    val twoSidedOriginal: Boolean = false,
    /** Auto-save: the file this stack is saved to in the chosen folder (a document URI), once the first page arrived. */
    val autoSaveDocUri: String? = null,
    /** Filter for the whole stack; new pages take it too. */
    val filter: com.printrev.core.scan.DocFilter = com.printrev.core.scan.DocFilter.ORIGINAL,
)
