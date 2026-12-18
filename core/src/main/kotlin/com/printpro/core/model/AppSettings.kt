package com.printpro.core.model

import com.printpro.core.color.ColorProfile
import com.printpro.core.duplex.PaperPathProfile
import kotlinx.serialization.Serializable

@Serializable
enum class DigitStyle { WESTERN, ARABIC_INDIC }

@Serializable
data class AppSettings(
    val printers: List<SavedPrinter> = emptyList(),
    val defaultPrinterId: String? = null,
    val paperPaths: List<PaperPathProfile> = emptyList(),
    val colorProfiles: List<ColorProfile> = emptyList(),
    val presets: List<Preset> = emptyList(),
    val inkDryDelaySecondsPlain: Int = 60,
    val inkDryDelaySecondsPhoto: Int = 180,
    val duplexChunkSheets: Int = 50,
    val plainPaperBorderlessWarningDismissed: Boolean = false,
    val digitStyle: DigitStyle = DigitStyle.WESTERN,
    val maintenanceReminder: Boolean = true,
    val lastMaintenancePrint: Long = 0,
) {
    fun paperPathFor(printerId: String): PaperPathProfile =
        paperPaths.firstOrNull { it.printerId == printerId } ?: PaperPathProfile.g3410Default(printerId)

    fun profileFor(printerId: String?, mediaType: String, quality: PrintQuality): ColorProfile? =
        colorProfiles.firstOrNull { it.printerId == printerId && it.mediaType == mediaType && it.quality == quality.name }

    companion object {
        fun defaultPresets(): List<Preset> = listOf(
            Preset("p_photo_10x15", "10×15 glossy borderless", PrintSettings(media = PaperSizes.PHOTO_10x15, mediaType = MediaTypes.GLOSSY, quality = PrintQuality.HIGH, borderless = true, scaleMode = ScaleMode.FILL)),
            Preset("p_gray_draft", "Grayscale draft", PrintSettings(colorMode = ColorMode.MONOCHROME, quality = PrintQuality.DRAFT)),
            Preset("p_lecture_duplex", "Lecture notes duplex", PrintSettings(duplex = DuplexMode.MANUAL_LONG_EDGE, nUp = 2, colorMode = ColorMode.MONOCHROME)),
        )
    }
}
