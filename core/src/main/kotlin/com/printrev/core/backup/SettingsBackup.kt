package com.printrev.core.backup

import com.printrev.core.maintenance.Maintenance
import com.printrev.core.model.AppSettings
import com.printrev.core.model.ScanAutoSave
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class BackupPayload(
    val format: String = FORMAT_ID,
    val schema: Int = 1,
    val appVersion: String = "",
    val exportedAt: Long = 0,
    val settings: AppSettings,
    val trayCapacity: Int = 100,
) {
    companion object {
        const val FORMAT_ID = "printrev-backup"
    }
}

/**
 * Portable JSON backup of printers, verified duplex paper paths, colour calibration profiles,
 * presets, ink prices and appearance. Helpful when moving to a new phone or switching from a
 * debug-signed build to an official release-signed or F-Droid APK.
 */
object SettingsBackup {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun export(settings: AppSettings, trayCapacity: Int, appVersion: String, nowMs: Long = System.currentTimeMillis()): String {
        // Folder tree permissions belong to one app install and cannot be transferred in a file.
        val clean = settings.copy(scanAutoSave = ScanAutoSave())
        return json.encodeToString(
            BackupPayload.serializer(),
            BackupPayload(
                appVersion = appVersion,
                exportedAt = nowMs,
                settings = clean,
                trayCapacity = trayCapacity.coerceIn(10, 500),
            ),
        )
    }

    /** Decodes and sanitizes a backup file. Throws IllegalArgumentException if the file is not a PrintRev backup. */
    fun restore(raw: String): BackupPayload {
        val parsed = try {
            json.decodeFromString(BackupPayload.serializer(), raw)
        } catch (e: Exception) {
            throw IllegalArgumentException("not a valid PrintRev backup", e)
        }
        require(parsed.format == BackupPayload.FORMAT_ID && parsed.schema in 1..5) { "unsupported backup format" }
        val s = parsed.settings
        // Ensure built-in presets remain available alongside user presets.
        val defaults = AppSettings.defaultPresets()
        val customIds = s.presets.map { it.id }.toSet()
        val mergedPresets = s.presets + defaults.filter { it.id !in customIds }
        val sanitized = s.copy(
            presets = mergedPresets,
            scanAutoSave = ScanAutoSave(),
            duplexChunkSheets = s.duplexChunkSheets.coerceIn(10, 100),
            inkDryDelaySecondsPlain = s.inkDryDelaySecondsPlain.coerceIn(0, 600),
            inkDryDelaySecondsPhoto = s.inkDryDelaySecondsPhoto.coerceIn(0, 900),
            sheetPauseSeconds = s.sheetPauseSeconds.coerceIn(0, 120),
            maintenanceIntervalDays = Maintenance.clampDays(s.maintenanceIntervalDays),
        )
        return parsed.copy(settings = sanitized, trayCapacity = parsed.trayCapacity.coerceIn(10, 500))
    }
}
