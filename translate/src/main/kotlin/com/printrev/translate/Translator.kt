package com.printrev.translate

import java.io.File

/** A download in the language store: a language pair for translation, or a text reader for a script. */
data class Pack(
    val id: String,
    val from: String,
    val to: String,
    val sizeMb: Int,
    val ocr: Boolean = false,
    /** A token some models need in front of the text to pick the target language, such as >>ara<<. */
    val prefix: String = "",
    val basic: Boolean = false,
)

object Catalog {
    /** The packs live as assets of one GitHub release, so they come from the project itself. */
    const val RELEASE = "models-1"
    const val BASE = "https://github.com/revnix3/PrintRev/releases/download/$RELEASE/"

    val packs = listOf(
        Pack("en-ar", "en", "ar", 0, prefix = "", basic = true),
        Pack("ar-en", "ar", "en", 0, basic = true),
        Pack("ocr-ar", "ar", "ar", 0, ocr = true, basic = true),
        Pack("ocr-latin", "en", "en", 0, ocr = true, basic = true),
        Pack("en-fr", "en", "fr", 0), Pack("fr-en", "fr", "en", 0),
        Pack("en-de", "en", "de", 0), Pack("de-en", "de", "en", 0),
        Pack("en-es", "en", "es", 0), Pack("es-en", "es", "en", 0),
        Pack("en-it", "en", "it", 0), Pack("it-en", "it", "en", 0),
        Pack("en-ru", "en", "ru", 0), Pack("ru-en", "ru", "en", 0),
        Pack("en-zh", "en", "zh", 0), Pack("zh-en", "zh", "en", 0),
        Pack("tr-en", "tr", "en", 0),
    )

    fun url(p: Pack) = BASE + p.id + ".zip"

    /** Languages someone can translate into or from with at least one pack. */
    val languages: List<String> get() = packs.filter { !it.ocr }.flatMap { listOf(it.from, it.to) }.distinct()

    /** The packs a translation needs: a direct pair, or two pairs through English. */
    fun route(from: String, to: String): List<Pack>? {
        if (from == to) return emptyList()
        packs.firstOrNull { !it.ocr && it.from == from && it.to == to }?.let { return listOf(it) }
        val a = packs.firstOrNull { !it.ocr && it.from == from && it.to == "en" } ?: return null
        val b = packs.firstOrNull { !it.ocr && it.from == "en" && it.to == to } ?: return null
        return listOf(a, b)
    }

    fun ocrFor(lang: String): Pack = packs.first { it.ocr && it.id == if (lang == "ar") "ocr-ar" else "ocr-latin" }
}

/**
 * Translates text between any two languages the installed packs connect, one sentence at a time.
 * Models are opened on first use and kept; sentences already translated are remembered, so a page
 * translated again (another colour, another layout) costs nothing.
 */
class Translator(private val root: File, private val threads: Int = 2) : AutoCloseable {
    private val open = HashMap<String, MarianModel>()
    private val memo = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 2000
    }

    fun installed(p: Pack) = File(root, p.id).let { File(it, if (p.ocr) "rec.onnx" else "decoder.onnx").isFile }

    fun canTranslate(from: String, to: String) = Catalog.route(from, to)?.all { installed(it) } == true

    private fun model(p: Pack): MarianModel = synchronized(open) {
        open.getOrPut(p.id) { MarianModel(File(root, p.id), threads, p.prefix) }
    }

    fun translateSentence(s: String, from: String, to: String, cancelled: () -> Boolean = { false }): String {
        val route = Catalog.route(from, to) ?: error("no route $from→$to")
        var text = s
        for (p in route) {
            val key = p.id + "\u0000" + text
            text = synchronized(memo) { memo[key] } ?: model(p).translate(text, cancelled).also { synchronized(memo) { memo[key] = it } }
        }
        return text
    }

    /** One paragraph: split into sentences, translate each, join them again. */
    fun translateParagraph(p: String, from: String, to: String, cancelled: () -> Boolean = { false }): String =
        TextKit.sentences(p).joinToString(" ") { if (TextKit.isMath(it)) it else translateSentence(it, from, to, cancelled) }

    /** Lets the phone have its memory back when the screen closes. */
    override fun close() = synchronized(open) { open.values.forEach { it.close() }; open.clear() }
}
