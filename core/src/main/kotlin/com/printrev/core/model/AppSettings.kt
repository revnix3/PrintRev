package com.printrev.core.model

import com.printrev.core.color.ColorProfile
import com.printrev.core.duplex.PaperPathProfile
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
    val theme: ThemePrefs = ThemePrefs(),
    /** The "Completed" section of the queue starts folded. */
    val completedCollapsed: Boolean = true,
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

@Serializable
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Accent palettes. INK_RED is the PrintRev brand; the rest are alternatives users can pick. */
@Serializable
enum class ThemePalette { INK_RED, CROW_BLUE, MOSS, SEPIA, GRAPHITE }

@Serializable
enum class CornerStyle { ROUND, SOFT, SHARP }

@Serializable
data class ThemePrefs(
    val mode: ThemeMode = ThemeMode.SYSTEM,
    val palette: ThemePalette = ThemePalette.INK_RED,
    /** Android 12+: take colours from the wallpaper instead of the palette. */
    val dynamicColor: Boolean = false,
    /** Dark mode uses true black backgrounds (saves power on OLED screens). */
    val pureBlack: Boolean = false,
    val corners: CornerStyle = CornerStyle.ROUND,
)
