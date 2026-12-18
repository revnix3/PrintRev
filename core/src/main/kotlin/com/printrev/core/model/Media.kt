package com.printrev.core.model

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.roundToInt

/** All IPP media dimensions are in hundredths of a millimetre (PWG 5100.x convention). */
@Serializable
data class MediaSize(
    /** PWG self-describing name, e.g. iso_a4_210x297mm. */
    val keyword: String,
    val widthHmm: Int,
    val heightHmm: Int,
) {
    val widthMm: Double get() = widthHmm / 100.0
    val heightMm: Double get() = heightHmm / 100.0
    val isLandscapeShaped: Boolean get() = widthHmm > heightHmm

    fun widthPx(dpi: Int): Int = (widthMm / 25.4 * dpi).roundToInt()
    fun heightPx(dpi: Int): Int = (heightMm / 25.4 * dpi).roundToInt()

    /** Same physical size within 1 mm, orientation-insensitive. */
    fun sameSizeAs(other: MediaSize): Boolean =
        (abs(widthHmm - other.widthHmm) <= 100 && abs(heightHmm - other.heightHmm) <= 100) ||
            (abs(widthHmm - other.heightHmm) <= 100 && abs(heightHmm - other.widthHmm) <= 100)
}

@Serializable
data class Margins(val top: Int = 0, val bottom: Int = 0, val left: Int = 0, val right: Int = 0) {
    val isZero: Boolean get() = top == 0 && bottom == 0 && left == 0 && right == 0

    companion object {
        val ZERO = Margins()
        /** Typical inkjet default when a printer does not tell us (3 mm, 5 mm bottom). */
        val DEFAULT_INKJET = Margins(top = 300, bottom = 500, left = 340, right = 340)
        fun uniformMm(mm: Double): Margins {
            val h = (mm * 100).roundToInt()
            return Margins(h, h, h, h)
        }
    }
}

/** One entry of media-col-database / media-col-ready. */
@Serializable
data class MediaEntry(
    val size: MediaSize,
    val margins: Margins,
    val mediaType: String? = null,
    val mediaSource: String? = null,
) {
    val isBorderless: Boolean get() = margins.isZero
}

object PwgMediaNames {
    private val regex = Regex("""^[a-z0-9]+_[a-z0-9.\-]+?_([0-9.]+)x([0-9.]+)(mm|in)$""")

    /** Parses a PWG 5101.1 self-describing media name, e.g. iso_a4_210x297mm or na_index-4x6_4x6in. */
    fun parse(keyword: String): MediaSize? {
        val base = stripBorderlessSuffix(keyword)
        val m = regex.find(base) ?: return null
        val w = m.groupValues[1].toDoubleOrNull() ?: return null
        val h = m.groupValues[2].toDoubleOrNull() ?: return null
        val factor = if (m.groupValues[3] == "in") 2540.0 else 100.0
        return MediaSize(base, (w * factor).roundToInt(), (h * factor).roundToInt())
    }

    private val suffixes = listOf(".borderless", ".fullbleed", "_borderless")

    fun stripBorderlessSuffix(keyword: String): String {
        val lower = keyword.lowercase()
        for (suf in suffixes) if (lower.endsWith(suf)) return keyword.substring(0, keyword.length - suf.length)
        return keyword
    }

    /** Builds a custom PWG name for a size in mm. */
    fun custom(widthMm: Double, heightMm: Double): MediaSize {
        fun fmt(v: Double) = if (v == Math.floor(v)) v.toInt().toString() else String.format(java.util.Locale.US, "%.1f", v)
        return MediaSize("custom_${fmt(widthMm)}x${fmt(heightMm)}mm_${fmt(widthMm)}x${fmt(heightMm)}mm",
            (widthMm * 100).roundToInt(), (heightMm * 100).roundToInt())
    }
}

/** Well-known sizes, used for labels and as defaults before a printer answers. */
object PaperSizes {
    val A4 = MediaSize("iso_a4_210x297mm", 21000, 29700)
    val A5 = MediaSize("iso_a5_148x210mm", 14800, 21000)
    val B5 = MediaSize("jis_b5_182x257mm", 18200, 25700)
    val LETTER = MediaSize("na_letter_8.5x11in", 21590, 27940)
    val LEGAL = MediaSize("na_legal_8.5x14in", 21590, 35560)
    val PHOTO_10x15 = MediaSize("na_index-4x6_4x6in", 10160, 15240)
    val PHOTO_13x18 = MediaSize("na_5x7_5x7in", 12700, 17780)
    val PHOTO_20x25 = MediaSize("na_govt-letter_8x10in", 20320, 25400)
    val SQUARE_13 = MediaSize("oe_square-photo_5x5in", 12700, 12700)
    val ENV_DL = MediaSize("iso_dl_110x220mm", 11000, 22000)
    val ENV_COM10 = MediaSize("na_number-10_4.125x9.5in", 10478, 24130)

    val ALL = listOf(A4, A5, B5, LETTER, LEGAL, PHOTO_10x15, PHOTO_13x18, PHOTO_20x25, SQUARE_13, ENV_DL, ENV_COM10)

    /** Borderless sizes Canon lists for the PIXMA G3410 (used only until the printer answers). */
    val G3410_BORDERLESS = listOf(A4, LETTER, PHOTO_20x25, PHOTO_13x18, SQUARE_13, PHOTO_10x15)

    /** Short display label in cm/inch-free form, e.g. "A4" or "10×15". */
    fun shortLabel(size: MediaSize): String {
        val known = mapOf(
            A4 to "A4", A5 to "A5", B5 to "B5", LETTER to "Letter", LEGAL to "Legal",
            PHOTO_10x15 to "10×15", PHOTO_13x18 to "13×18", PHOTO_20x25 to "20×25",
            SQUARE_13 to "13×13", ENV_DL to "DL", ENV_COM10 to "COM10",
        )
        known.entries.firstOrNull { it.key.sameSizeAs(size) }?.let { return it.value }
        val w = Math.round(size.widthMm); val h = Math.round(size.heightMm)
        return "${w}×${h} mm"
    }
}

/** Common IPP media-type keywords (PWG 5100.7 / IPP Everywhere). */
object MediaTypes {
    const val PLAIN = "stationery"
    const val GLOSSY = "photographic-glossy"
    const val SEMI_GLOSS = "photographic-semi-gloss"
    const val MATTE = "photographic-matte"
    const val HIGH_GLOSS = "photographic-high-gloss"
    const val PHOTO = "photographic"
    const val ENVELOPE = "envelope"
    const val TRANSPARENCY = "transparency"

    fun isPhoto(type: String?): Boolean = type?.startsWith("photographic") == true
    fun isPlain(type: String?): Boolean = type == null || type.startsWith("stationery")
}
