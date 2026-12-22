package com.printrev.core.model

import com.printrev.core.color.ColorProfile
import com.printrev.core.duplex.PaperPathProfile
import com.printrev.core.ink.InkPrices
import kotlinx.serialization.Serializable

@Serializable
enum class DigitStyle { WESTERN, ARABIC_INDIC }

@Serializable
data class AppSettings(
    /** The version code whose "What's new" the user has already seen; it shows once per update. */
    val whatsNewSeen: Int = 0,
    /** The look the user gave each kind of ready-made page, by kind id. */
    val templateStyles: Map<String, TemplateStyle> = emptyMap(),
    /** The watermark last used in the file tools, so its look need not be set again. */
    val lastStamp: Stamp? = null,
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
    /** Days without printing before a nozzle-check reminder (2 to 60; switched by maintenanceReminder). Ink in an unused G3410 head dries in about a week or two. */
    val maintenanceIntervalDays: Int = 7,
    /** When the last nozzle-check reminder went out (ms), so one idle spell gives one reminder. */
    val lastMaintenanceReminder: Long = 0,
    /** Where finished scans are saved by themselves (a folder picked with the system picker; null = off). */
    val scanAutoSave: ScanAutoSave = ScanAutoSave(),
    /** What the user's ink costs, for the cost estimate in the job sheet. */
    val inkPrices: InkPrices = InkPrices(),
    /** Seconds to wait between sheets so the ink sets before the next sheet lands on it (0 = no pause). */
    val sheetPauseSeconds: Int = 0,
    /** A job sent from another app through Android printing: true = start printing at once, false = wait in the queue. */
    val systemJobsStartAtOnce: Boolean = true,
) {
    /** The learned paper path, else [known] (from the printer database), else the G3410 guess. */
    fun paperPathFor(printerId: String, known: PaperPathProfile? = null): PaperPathProfile =
        paperPaths.firstOrNull { it.printerId == printerId } ?: known?.copy(printerId = printerId) ?: PaperPathProfile.g3410Default(printerId)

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

/**
 * Auto-save of scans into a folder the user picked (for example a Nextcloud or Syncthing folder, so the scan
 * reaches the computer by itself). The folder is kept as a document-tree URI with a persisted permission.
 */
@Serializable
data class ScanAutoSave(
    val treeUri: String? = null,
    /** Name of the folder, shown in settings. */
    val label: String = "",
    val format: AutoSaveFormat = AutoSaveFormat.PDF,
) {
    val enabled: Boolean get() = treeUri != null
}

@Serializable
enum class AutoSaveFormat { PDF, JPEG }

@Serializable
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Accent palettes. INK_RED is the PrintRev brand; the rest are alternatives users can pick. */
@Serializable
enum class ThemePalette { INK_RED, CROW_BLUE, MOSS, SEPIA, GRAPHITE }

@Serializable
enum class CornerStyle { ROUND, SOFT, SHARP }

/**
 * Typefaces bundled with the app; each covers Arabic and Latin. PLEX, NASKH and TAJAWAL are calm
 * and formal; LEMONADA and MARHEY are casual.
 */
@Serializable
enum class AppFont { PLEX, NASKH, TAJAWAL, LEMONADA, MARHEY }

/** What drifts behind the screens. AUTO picks the one that suits the palette. */
@Serializable
enum class BackdropMotif { AUTO, FEATHERS, DANDELION, LEAVES }

@Serializable
data class ThemePrefs(
    val mode: ThemeMode = ThemeMode.SYSTEM,
    val palette: ThemePalette = ThemePalette.INK_RED,
    /** Android 12+: take colours from the wallpaper instead of the palette. */
    val dynamicColor: Boolean = false,
    /** Dark mode uses true black backgrounds (saves power on OLED screens). */
    val pureBlack: Boolean = false,
    val corners: CornerStyle = CornerStyle.ROUND,
    val font: AppFont = AppFont.PLEX,
    /** Faint leaves behind the screens, tinted with the palette. */
    val leaves: Boolean = true,
    val motif: BackdropMotif = BackdropMotif.AUTO,
)
