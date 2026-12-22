package com.printrev.app.reader

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.printrev.app.files.PdfTools
import java.io.File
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
data class RecentDoc(val uri: String, val name: String, val page: Int = 0, val pages: Int = 0, val offset: Int = 0, val at: Long = 0, val shelf: String = "")

/** The reader's library, newest first: each file with its shelf and the page where reading stopped. */
class ReaderStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = context.getSharedPreferences("reader", 0)
    private val json = Json { ignoreUnknownKeys = true }

    fun recent(): List<RecentDoc> = runCatching { json.decodeFromString<List<RecentDoc>>(prefs.getString("recent", "[]")!!) }.getOrDefault(emptyList())

    fun get(uri: String): RecentDoc? = recent().firstOrNull { it.uri == uri }

    fun save(d: RecentDoc) {
        val old = recent()
        val before = old.firstOrNull { it.uri == d.uri }
        // The shelf and a name given by hand survive reading on.
        write(listOf(d.copy(at = System.currentTimeMillis(), shelf = d.shelf.ifEmpty { before?.shelf.orEmpty() }, name = before?.name ?: d.name)) + old.filterNot { it.uri == d.uri })
    }

    private fun write(list: List<RecentDoc>) = prefs.edit().putString("recent", json.encodeToString(list)).apply()

    /**
     * Adds a picked file to the library, on [shelf]. Access to a file from another app can end when that app
     * says so; when it cannot be kept, the library keeps its own copy instead.
     */
    fun add(uri: Uri, shelf: String = ""): RecentDoc {
        val kept = keep(uri)
        val old = get(kept.toString())
        val pages = old?.pages ?: PdfTools.pageCount(app, kept)
        val d = (old ?: RecentDoc(kept.toString(), PdfTools.displayName(app, uri), pages = pages)).copy(at = System.currentTimeMillis(), shelf = shelf.ifEmpty { old?.shelf.orEmpty() })
        write(listOf(d) + recent().filterNot { it.uri == d.uri })
        return d
    }

    private fun keep(uri: Uri): Uri {
        if (uri.scheme != "content") return uri
        val lasting = runCatching { app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }.isSuccess
        if (lasting) return uri
        val name = PdfTools.displayName(app, uri).replace(Regex("[^\\p{L}\\p{N}._ ()-]"), "_").takeLast(100)
        val f = File(File(app.filesDir, "books").apply { mkdirs() }, name)
        val part = File(f.path + ".part")
        app.contentResolver.openInputStream(uri)!!.use { input -> part.outputStream().use { input.copyTo(it) } }
        // The same file again replaces its copy; another file with the same name gets a number.
        val target = if (!f.exists() || f.length() == part.length()) f else generateSequence(2) { it + 1 }.map { File(f.parentFile, "${f.nameWithoutExtension} ($it).pdf") }.first { !it.exists() }
        part.renameTo(target)
        return Uri.fromFile(target)
    }

    suspend fun cover(d: RecentDoc): Bitmap? = Covers.of(app, d.uri)

    /** Deletes the library's own copies and translated files that no entry points to any more. */
    fun tidy() {
        val used = recent().map { it.uri }.toSet()
        val old = System.currentTimeMillis() - 24 * 3600_000L
        listOf("books", "translated").forEach { dir ->
            File(app.filesDir, dir).listFiles()?.filter { it.lastModified() < old && Uri.fromFile(it).toString() !in used }?.forEach { it.delete() }
        }
    }

    /** Shelves the reader's files are sorted onto, in the order they were made. */
    fun shelves(): List<String> = runCatching { json.decodeFromString<List<String>>(prefs.getString("shelves", "[]")!!) }.getOrDefault(emptyList())

    fun addShelf(name: String) {
        val n = name.trim().take(SHELF_NAME)
        if (n.isNotEmpty() && n !in shelves()) prefs.edit().putString("shelves", json.encodeToString(shelves() + n)).apply()
    }

    fun removeShelf(name: String) {
        prefs.edit().putString("shelves", json.encodeToString(shelves() - name)).apply()
        write(recent().map { if (it.shelf == name) it.copy(shelf = "") else it })
    }

    /** Gives a shelf another name; its files and its place in the row stay. */
    fun renameShelf(old: String, name: String) {
        val n = name.trim().take(SHELF_NAME)
        if (n.isEmpty() || n == old || n in shelves()) return
        prefs.edit().putString("shelves", json.encodeToString(shelves().map { if (it == old) n else it })).apply()
        write(recent().map { if (it.shelf == old) it.copy(shelf = n) else it })
    }

    fun move(uris: Set<String>, shelf: String) = write(recent().map { if (it.uri in uris) it.copy(shelf = shelf) else it })

    fun rename(uri: String, name: String) = write(recent().map { if (it.uri == uri) it.copy(name = name) else it })

    /**
     * The shelf a file most likely belongs on: the one whose files share the most words of its name
     * (course codes, subjects, "lab", "invoice"...). Null when nothing matches.
     */
    fun suggest(d: RecentDoc): String? {
        val mine = words(d.name)
        if (mine.isEmpty()) return null
        return recent().filter { it.shelf.isNotEmpty() && it.uri != d.uri }
            .groupBy { it.shelf }
            .mapValues { (_, docs) -> docs.sumOf { o -> (words(o.name) intersect mine).size } }
            .filter { it.value > 0 }.maxByOrNull { it.value }?.key
            ?: shelves().firstOrNull { sh -> words(sh).any { it in mine } }
    }

    private fun words(name: String): Set<String> = name.substringBeforeLast('.').lowercase()
        .split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 3 && it.any(Char::isLetter) }.toSet()

    /** Takes files out of the library (the files themselves stay on the phone) and returns them for undo. */
    fun forget(uris: Set<String>): List<RecentDoc> {
        val (gone, kept) = recent().partition { it.uri in uris }
        write(kept)
        return gone
    }

    fun restore(docs: List<RecentDoc>) = write((recent().filterNot { r -> docs.any { it.uri == r.uri } } + docs).sortedByDescending { it.at })

    var mode: Int
        get() = prefs.getInt("mode", 0)
        set(v) = prefs.edit().putInt("mode", v).apply()
    var brightness: Float
        get() = prefs.getFloat("brightness", -1f)
        set(v) = prefs.edit().putFloat("brightness", v).apply()

    companion object { const val SHELF_NAME = 40 }
}

data class Section(val title: String, val page: Int, val level: Int)

/**
 * One open PDF. Android's own renderer draws the pages (fast, no extra library); only one page can be
 * open at a time, so drawing goes through a lock. Sections come from the file's outline (bookmarks).
 */
class ReaderDoc(private val context: Context, val uri: Uri) : AutoCloseable {
    private val pfd: ParcelFileDescriptor = context.contentResolver.openFileDescriptor(uri, "r") ?: error("cannot open")
    private val renderer = try { PdfRenderer(pfd) } catch (e: Exception) { pfd.close(); throw e }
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
