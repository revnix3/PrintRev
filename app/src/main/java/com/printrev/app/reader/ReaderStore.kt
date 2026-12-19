package com.printrev.app.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.printrev.app.files.PdfTools
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class RecentDoc(val uri: String, val name: String, val page: Int = 0, val pages: Int = 0, val offset: Int = 0, val at: Long = 0)

/** Files opened in the reader, newest first, each with the page where reading stopped. */
class ReaderStore(context: Context) {
    private val prefs = context.getSharedPreferences("reader", 0)
    private val json = Json { ignoreUnknownKeys = true }

    fun recent(): List<RecentDoc> = runCatching { json.decodeFromString<List<RecentDoc>>(prefs.getString("recent", "[]")!!) }.getOrDefault(emptyList())

    fun get(uri: String): RecentDoc? = recent().firstOrNull { it.uri == uri }

    fun save(d: RecentDoc) {
        val list = listOf(d.copy(at = System.currentTimeMillis())) + recent().filterNot { it.uri == d.uri }
        prefs.edit().putString("recent", json.encodeToString(list.take(12))).apply()
    }

    fun forget(uri: String) = prefs.edit().putString("recent", json.encodeToString(recent().filterNot { it.uri == uri })).apply()

    var mode: Int
        get() = prefs.getInt("mode", 0)
        set(v) = prefs.edit().putInt("mode", v).apply()
    var brightness: Float
        get() = prefs.getFloat("brightness", -1f)
        set(v) = prefs.edit().putFloat("brightness", v).apply()
}

data class Section(val title: String, val page: Int, val level: Int)

/**
 * One open PDF. Android's own renderer draws the pages (fast, no extra library); only one page can be
 * open at a time, so drawing goes through a lock. Sections come from the file's outline (bookmarks).
 */
class ReaderDoc(private val context: Context, val uri: Uri) : AutoCloseable {
    private val pfd: ParcelFileDescriptor = context.contentResolver.openFileDescriptor(uri, "r") ?: error("cannot open")
    private val renderer = PdfRenderer(pfd)
    private val lock = Mutex()
    val pageCount = renderer.pageCount
    /** Width / height of each page. */
    val ratios: List<Float> = (0 until pageCount).map { i -> renderer.openPage(i).use { it.width.toFloat() / it.height } }
    val name: String = PdfTools.displayName(context, uri)

    suspend fun render(index: Int, width: Int): Bitmap? = lock.withLock {
        runCatching {
            renderer.openPage(index).use { p ->
                val h = (width * p.height.toFloat() / p.width).toInt().coerceAtLeast(1)
                Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888).also {
                    it.eraseColor(Color.WHITE)
                    p.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                }
            }
        }.getOrNull()
    }

    fun sections(): List<Section> = runCatching {
        PDFBoxResourceLoader.init(context.applicationContext)
        context.contentResolver.openInputStream(uri)!!.use { input ->
            PDDocument.load(input).use { doc ->
                val out = ArrayList<Section>()
                fun walk(node: PDOutlineNode, level: Int) {
                    for (item in node.children()) {
                        val dest = item.destination as? PDPageDestination ?: (item.action as? PDActionGoTo)?.destination as? PDPageDestination
                        val page = dest?.let { d -> d.page?.let { doc.pages.indexOf(it) } ?: d.pageNumber }?.takeIf { it >= 0 }
                        if (page != null && item.title != null) out += Section(item.title.trim(), page, level)
                        if (level < 3) walk(item, level + 1)
                    }
                }
                doc.documentCatalog.documentOutline?.let { walk(it, 0) }
                out
            }
        }
    }.getOrDefault(emptyList())

    override fun close() { renderer.close(); pfd.close() }
}
