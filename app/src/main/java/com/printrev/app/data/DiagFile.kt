package com.printrev.app.data

import android.content.Context
import android.os.Build
import android.util.Log
import com.printrev.app.BuildConfig
import com.printrev.core.Diag
import com.printrev.core.model.AppSettings
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Keeps the diagnostic log (see [Diag]) in a small file in the app's private storage, and builds the report
 * the user can share from Settings. Only printer/scanner traffic summaries are logged, never file contents.
 */
object DiagFile {
    private const val MAX_BYTES = 700_000L
    private const val KEEP_CHARS = 350_000
    private var file: File? = null
    private val lock = Any()
    private val writer = Executors.newSingleThreadExecutor()
    private val stamp = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.ROOT)

    fun install(context: Context) {
        file = File(context.filesDir, "diag.log")
        Diag.sink = { append(it) }
        Diag.log("app", "start PrintRev ${BuildConfig.VERSION_NAME} on Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
    }

    private fun append(line: String) {
        Log.d("PrintRev", line.take(3_000))
        val now = Date()
        writer.execute {
            synchronized(lock) {
                val f = file ?: return@synchronized
                try {
                    if (f.length() > MAX_BYTES) f.writeText(f.readText().takeLast(KEEP_CHARS))
                    f.appendText(stamp.format(now) + " " + line + "\n")
                } catch (_: Exception) {}
            }
        }
    }

    fun clear() = synchronized(lock) { file?.delete(); Unit }

    /** Writes the shareable report into cache/exports and returns it. */
    fun report(context: Context, settings: AppSettings): File {
        runCatching { writer.submit {}.get(2, TimeUnit.SECONDS) }   // lines still on their way to the file
        val out = File(File(context.cacheDir, "exports").apply { mkdirs() }, "PrintRev_diagnostics.txt")
        val sb = StringBuilder()
        sb.appendLine("PrintRev ${BuildConfig.VERSION_NAME} diagnostics, ${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(Date())}")
        sb.appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
        sb.appendLine()
        for (p in settings.printers) {
            sb.appendLine("Printer: ${p.name}  ${p.uri}")
            p.capabilities?.let { c ->
                sb.appendLine("  model: ${c.makeAndModel}")
                sb.appendLine("  formats: ${c.documentFormats}")
                sb.appendLine("  pwg resolutions: ${c.pwgResolutions.joinToString { "${it.x}x${it.y}" }}")
                sb.appendLine("  media types: ${c.mediaTypes}")
                sb.appendLine("  borderless: ${c.borderlessSizes.joinToString { it.keyword }}")
                sb.appendLine("  state: ${c.state} ${c.stateMessage ?: ""}")
            } ?: sb.appendLine("  capabilities: not read")
            sb.appendLine("  scanner: ${p.scanner?.let { "${it.protocol} ${it.url} ${it.name ?: ""} res=${it.resolutions}" } ?: "none"} (checked ${p.scannerCheckedAt})")
            sb.appendLine("  borderless strategy: ${p.borderlessStrategy}")
        }
        sb.appendLine()
        sb.appendLine("---- log ----")
        synchronized(lock) { file?.takeIf { it.exists() }?.let { sb.append(it.readText()) } }
        out.writeText(sb.toString())
        return out
    }
}
