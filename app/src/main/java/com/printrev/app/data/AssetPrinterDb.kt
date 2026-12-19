package com.printrev.app.data

import android.content.Context
import com.printrev.app.BuildConfig
import com.printrev.core.Diag
import com.printrev.core.duplex.PaperPathProfile
import com.printrev.core.model.SavedPrinter
import com.printrev.core.printers.PrinterDb
import com.printrev.core.printers.PrinterProfile
import java.io.File

/** Loads the bundled community printer profiles from `assets/printers/` and formats shareable printer reports. */
object AssetPrinterDb {
    private const val DIR = "printers"

    fun load(context: Context): PrinterDb = try {
        val names = context.assets.list(DIR)?.filter { it.endsWith(".json") && !it.startsWith("_") }?.sorted().orEmpty()
        val profiles = names.mapNotNull { name ->
            runCatching {
                context.assets.open("$DIR/$name").bufferedReader().use { PrinterDb.parse(it.readText()) }
            }.onFailure { e -> Diag.error("printerdb", "bad profile $name", e) }.getOrNull()
        }
        PrinterDb(profiles)
    } catch (e: Exception) {
        Diag.error("printerdb", "could not list assets/printers", e)
        PrinterDb.EMPTY
    }

    fun match(db: PrinterDb, printer: SavedPrinter?): PrinterProfile? {
        printer ?: return null
        return db.find(printer.capabilities?.makeAndModel, printer.capabilities?.printerName, printer.name)
    }

    /** Writes a privacy-safe printer report into `cache/exports/` so it can be shared with other apps. */
    fun exportReport(context: Context, printer: SavedPrinter, paperPath: PaperPathProfile?): File {
        val text = PrinterDb.buildReport(printer, paperPath, BuildConfig.VERSION_NAME)
        val slug = PrinterDb.slugify(printer.capabilities?.makeAndModel ?: printer.name).take(40)
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        return File(dir, "printer_report_$slug.md").apply { writeText(text) }
    }
}
