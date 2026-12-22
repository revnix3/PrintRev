package com.printrev.app.translate

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.printrev.app.files.PdfTools
import com.printrev.translate.Block
import com.printrev.translate.Catalog
import com.printrev.translate.LangDetect
import com.printrev.translate.Pack
import com.printrev.translate.TextKit
import com.printrev.translate.TextLine
import com.printrev.translate.Translator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream

sealed interface TrStage {
    data object Idle : TrStage
    data class Reading(val page: Int, val pages: Int) : TrStage
    data class Translating(val done: Int, val total: Int) : TrStage
    data object Writing : TrStage
    data object Done : TrStage
}

class TranslateViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("translate", 0)
    val store = PackStore(app)
    private val translator = Translator(store.root, threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4))

    var sourceUri by mutableStateOf<Uri?>(null); private set
    var sourceName by mutableStateOf(""); private set
    var pasted by mutableStateOf("")
    var from by mutableStateOf<String?>(null)          // null = find out from the text
    var detected by mutableStateOf<String?>(null); private set
    var to by mutableStateOf(prefs.getString("to", "ar")!!)
    var mode by mutableStateOf(TrMode.valueOf(prefs.getString("mode", TrMode.UNDER.name)!!))
    var mark by mutableStateOf(TrMark.valueOf(prefs.getString("mark", TrMark.YELLOW.name)!!))
    var stage by mutableStateOf<TrStage>(TrStage.Idle); private set
    var blocks by mutableStateOf<List<Block>>(emptyList()); private set
    var results by mutableStateOf<List<String?>>(emptyList()); private set
    var message by mutableStateOf<String?>(null)
    /** The translated file, written once the translation is done; opened in the reader. */
    var output by mutableStateOf<Uri?>(null); private set
    private var doc: DocText.Result? = null
    /** Pack id to download progress (0..1, or -1 while unknown). */
    val downloads = mutableStateMapOf<String, Float>()
    var installedTick by mutableStateOf(0); private set

    private var job: Job? = null
    @Volatile private var stop = false
    private val dlJobs = HashMap<String, Job>()

    fun choose(uri: Uri) {
        sourceUri = uri; sourceName = PdfTools.displayName(getApplication(), uri)
        pasted = ""; reset()
    }

    fun clearSource() { sourceUri = null; sourceName = ""; pasted = ""; reset() }

    private fun reset() { cancel(); blocks = emptyList(); results = emptyList(); detected = null; stage = TrStage.Idle; output = null; doc = null }

    fun remember() { prefs.edit().putString("to", to).putString("mode", mode.name).putString("mark", mark.name).apply() }

    val sourceLang: String? get() = from ?: detected

    /** The packs this translation still needs, the text readers included when the source is a picture. */
    fun missing(): List<Pack> {
        installedTick
        val src = sourceLang ?: (if (pasted.isNotBlank()) LangDetect.detect(pasted) else null) ?: return emptyList()
        val route = Catalog.route(src, to, store::installed) ?: return emptyList()
        return route.filterNot { store.installed(it) }
    }

    fun routeExists(): Boolean { val s = sourceLang ?: return true; return Catalog.route(s, to) != null }

    fun start() {
        cancel(); stop = false
        val ctx = getApplication<Application>()
        job = viewModelScope.launch(Dispatchers.Default) {
            try {
                val uri = sourceUri
                val lines: List<TextLine>
                if (uri != null) {
                    withContext(Dispatchers.Main) { stage = TrStage.Reading(0, 1) }
                    val r = DocText(ctx, store).read(uri, from, { p, n -> viewModelScope.launch(Dispatchers.Main) { stage = TrStage.Reading(p, n) } }) { stop }
                    if (r.missingOcr) { withContext(Dispatchers.Main) { message = "tr_need_reader"; stage = TrStage.Idle }; return@launch }
                    lines = r.lines
                    doc = r
                    withContext(Dispatchers.Main) { detected = r.lang }
                } else {
                    lines = pasted.lines().mapIndexed { i, t -> TextLine(t, 0, 0f, i * 12f, 100f, i * 12f + 10f) }
                    val lang = LangDetect.detect(pasted)
                    withContext(Dispatchers.Main) { detected = lang }
                }
                val found = if (uri == null) pastedBlocks(pasted) else TextKit.paragraphs(lines)
                if (found.isEmpty()) { withContext(Dispatchers.Main) { message = "tr_no_text"; stage = TrStage.Idle }; return@launch }
                val src = from ?: detected ?: "en"
                if (src == to) { withContext(Dispatchers.Main) { message = "tr_same_language"; stage = TrStage.Idle }; return@launch }
                if (!translator.canTranslate(src, to)) { withContext(Dispatchers.Main) { message = "tr_need_pack"; stage = TrStage.Idle }; return@launch }
                val out = arrayOfNulls<String>(found.size)
                withContext(Dispatchers.Main) { blocks = found; results = out.toList(); stage = TrStage.Translating(0, found.size) }
                for ((i, b) in found.withIndex()) {
                    if (stop) break
                    out[i] = if (b.keep) null else translator.translateParagraph(b.text, src, to) { stop }
                    val snapshot = out.toList()
                    withContext(Dispatchers.Main) { results = snapshot; stage = TrStage.Translating(i + 1, found.size) }
                }
                if (stop) { withContext(Dispatchers.Main) { stage = TrStage.Idle }; return@launch }
                withContext(Dispatchers.Main) { stage = TrStage.Writing }
                val file = writeTemp()
                withContext(Dispatchers.Main) { output = file; stage = TrStage.Done }
            } catch (e: OutOfMemoryError) {
                withContext(Dispatchers.Main) { message = "err_pdf_too_big"; stage = TrStage.Idle }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { message = "tr_failed"; stage = TrStage.Idle }
            }
        }
    }

    private fun pastedBlocks(text: String): List<Block> = text.split(Regex("\\n\\s*\\n")).flatMap { para ->
        val joined = para.lines().joinToString(" ") { it.trim() }.trim()
        when {
            joined.isEmpty() -> emptyList()
            TextKit.isMath(joined) -> listOf(Block(0, joined, true))
            else -> listOf(Block(0, joined, false))
        }
    }

    fun cancel() { stop = true; job?.cancel(); job = null; if (stage !is TrStage.Done) stage = TrStage.Idle }

    /** A file keeps its own pages with the translation written on them; typed text gets clean new pages. */
    fun writePdf(out: OutputStream) {
        val d = doc; val uri = sourceUri
        if (d != null && uri != null) OverlayPdf.write(getApplication(), uri, d.isPdf, d.pageSizes, blocks, results, mode, mark, to, out)
        else TranslatedPdf.write(blocks, results, TrMode.UNDER, mark, sourceLang ?: "en", to, out)
    }

    fun originalText(): String = blocks.joinToString("\n\n") { it.text }
    fun translatedText(): String = blocks.mapIndexed { i, b -> results.getOrNull(i) ?: b.text }.joinToString("\n\n")

    /** After a change of layout or colour, writes the file again (the translation itself is kept). */
    fun rewrite() {
        if (stage != TrStage.Done) return
        viewModelScope.launch(Dispatchers.Default) {
            withContext(Dispatchers.Main) { stage = TrStage.Writing }
            val file = runCatching { writeTemp() }.getOrNull()
            withContext(Dispatchers.Main) { output = file; stage = TrStage.Done }
        }
    }

    fun outputName(): String {
        val base = sourceName.substringBeforeLast('.').ifBlank { "PrintRev" }
        return "$base (${to.uppercase()}).pdf"
    }

    /** Saves to the app's own folder, so the reader can open it again later, and hands the file back. */
    suspend fun writeTemp(): Uri = withContext(Dispatchers.IO) {
        val dir = File(getApplication<Application>().filesDir, "translated").apply { mkdirs() }
        val f = File(dir, outputName().replace(Regex("[^\\p{L}\\p{N}._ ()-]"), "_"))
        f.outputStream().use { writePdf(it) }
        Uri.fromFile(f)
    }

    fun download(p: Pack) {
        if (dlJobs[p.id]?.isActive == true) return
        downloads[p.id] = -1f
        dlJobs[p.id] = viewModelScope.launch(Dispatchers.IO) {
            try {
                store.download(p, { v -> viewModelScope.launch(Dispatchers.Main) { if (p.id in downloads) downloads[p.id] = v } }) { dlJobs[p.id]?.isCancelled == true }
                withContext(Dispatchers.Main) { installedTick++ }
            } catch (e: PackException) {
                if (e.key != "pack_cancelled") withContext(Dispatchers.Main) { message = "tr_" + e.key }
            } finally {
                withContext(Dispatchers.Main + kotlinx.coroutines.NonCancellable) { downloads.remove(p.id) }
            }
        }
    }

    fun cancelDownload(p: Pack) { dlJobs[p.id]?.cancel(); downloads.remove(p.id) }

    fun delete(p: Pack) {
        translator.close()
        store.delete(p); installedTick++
    }

    fun downloadBasics() = Catalog.packs.filter { it.basic && !store.installed(it) }.forEach { download(it) }

    override fun onCleared() { stop = true; translator.close() }
}
