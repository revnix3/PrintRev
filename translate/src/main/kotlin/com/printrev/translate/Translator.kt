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
    /** An older, smaller and less accurate pack, offered only where storage is short. */
    val light: Boolean = false,
)

object Catalog {
    /** The packs live as assets of one GitHub release, so they come from the project itself. */
    const val RELEASE = "models-1"
    const val BASE = "https://github.com/revnix3/PrintRev/releases/download/$RELEASE/"

    private fun accurate(from: String, to: String, mb: Int, basic: Boolean = false) = Pack("hq-$from-$to", from, to, mb, basic = basic)
    private fun small(from: String, to: String, mb: Int, prefix: String = "") = Pack("$from-$to", from, to, mb, prefix = prefix, light = true)

    val packs = listOf(
        accurate("en", "ar", 203, basic = true), accurate("ar", "en", 206, basic = true),
        Pack("ocr-ar", "ar", "ar", 8, ocr = true, basic = true),
        Pack("ocr-latin", "en", "en", 8, ocr = true, basic = true),
    ) + listOf("fr", "de", "es", "it", "tr", "ru", "zh", "fa", "ur").flatMap { listOf(accurate("en", it, if (it == "fr") 297 else 205), accurate(it, "en", 205)) } + listOf(
        small("en", "ar", 115, ">>ara<<"), small("ar", "en", 115),
        small("en", "fr", 111), small("fr", "en", 111), small("en", "de", 110), small("de", "en", 110),
        small("en", "es", 117), small("es", "en", 117), small("en", "it", 133), small("it", "en", 133),
        small("en", "ru", 115), small("ru", "en", 115), small("en", "zh", 117, ">>cmn_Hans<<"), small("zh", "en", 117),
        small("tr", "en", 114),
    )

    fun url(p: Pack) = BASE + p.id + ".zip"

    /** Languages someone can translate into or from with at least one pack. */
    val languages: List<String> get() = packs.filter { !it.ocr }.flatMap { listOf(it.from, it.to) }.distinct()

    /**
     * The packs a translation needs: a direct pair, or two pairs through English. Where a pair has an
     * accurate and a light pack, the accurate one wins unless only the light one is [installed].
     */
    fun route(from: String, to: String, installed: (Pack) -> Boolean = { false }): List<Pack>? {
        if (from == to) return emptyList()
        fun pair(a: String, b: String): Pack? {
            val all = packs.filter { !it.ocr && it.from == a && it.to == b }.sortedBy { it.light }
            return all.firstOrNull(installed) ?: all.firstOrNull()
        }
        pair(from, to)?.let { return listOf(it) }
        return listOf(pair(from, "en") ?: return null, pair("en", to) ?: return null)
    }

    fun ocrFor(lang: String): Pack = packs.first { it.ocr && it.id == if (lang in arabicScript) "ocr-ar" else "ocr-latin" }
    private val arabicScript = setOf("ar", "fa", "ur")
}

/**
 * Translates text between any two languages the installed packs connect, one sentence at a time.
 * Models are opened on first use and kept; sentences already translated are remembered, so a page
 * translated again (another colour, another layout) costs nothing.
 */
class Translator(private val root: File, private val threads: Int = 2, var beams: Int = 4) : AutoCloseable {
    private val open = HashMap<String, MtModel>()
    private val memo = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 2000
    }

    fun installed(p: Pack) = File(root, p.id).let { File(it, if (p.ocr) "rec.onnx" else "decoder.onnx").isFile }

    fun canTranslate(from: String, to: String) = Catalog.route(from, to, ::installed)?.all { installed(it) } == true

    private fun model(p: Pack): MtModel = synchronized(open) {
        open.getOrPut(p.id) {
            val dir = File(root, p.id)
            if (p.light) MarianModel(dir, threads, p.prefix) else QuickMtModel(dir, threads)
        }
    }

    /** One sentence through the route's models. Light packs search one way only: they are slow. */
    private fun run(p: Pack, text: String, cancelled: () -> Boolean): String {
        val key = p.id + "\u0000" + text
        synchronized(memo) { memo[key] }?.let { return it }
        val out = model(p).translate(text, if (p.light) 1 else beams, cancelled)
        if (!cancelled()) synchronized(memo) { memo[key] = out }
        return out
    }

    fun translateSentence(s: String, from: String, to: String, cancelled: () -> Boolean = { false }): String {
        val route = Catalog.route(from, to, ::installed) ?: error("no route $from→$to")
        if (to == "ar" && from == "en") ArabicPolish.title(s)?.let { return it }
        // "1." or a bullet in front confuses the models: it is taken off and put back.
        val lead = listMark.find(s)?.value.orEmpty()
        var body = s.substring(lead.length)
        // TITLES IN CAPITALS read as unknown names; in small letters they translate like any sentence.
        val letters = body.filter { it.isLetter() }
        if (letters.length > 6 && letters.all { it.isUpperCase() } && body.contains(' ')) body = body.lowercase().replaceFirstChar { it.uppercase() }
        val masked = Masks.hide(body)
        fun through(t: String) = route.fold(t) { text, p -> run(p, text, cancelled) }
        var out = if (masked.parts.isEmpty()) through(body) else Masks.show(through(masked.text), masked)
            // Some sentences lose the {1} marks but carry X1 through.
            ?: Masks.show(through(masked.text.replace(Regex("\\{(\\d+)\\}"), "X$1")).replace(Regex("\\bX(\\d+)\\b"), "{$1}"), masked)
            ?: through(body)
        if (to == "ar") out = if (from == "en") ArabicPolish.fix(masked.text, out) else ArabicPolish.tidy(out)
        return lead + keepEndMark(body, out, to)
    }

    private val listMark = Regex("^\\s*(\\(?\\d{1,3}(\\.\\d{1,2})*[.)\\-]|[•▪●◦–*\\-]|\\(?[a-zA-Z][.)])\\s+")

    /** The models sometimes drop the full stop or question mark; put the source's one back. */
    private fun keepEndMark(src: String, out: String, to: String): String {
        val end = src.trimEnd().lastOrNull() ?: return out
        val o = out.trimEnd()
        if (o.isEmpty() || o.last() in ".!?؟。:;؛") return out
        return when (end) {
            '.', '。', '۔' -> "$o."
            '!' -> "$o!"
            '?', '؟' -> o + if (to == "ar" || to == "fa") "؟" else "?"
            else -> out
        }
    }

    /** One paragraph: split into sentences, translate each, join them again. */
    fun translateParagraph(p: String, from: String, to: String, cancelled: () -> Boolean = { false }): String =
        TextKit.sentences(p).joinToString(" ") { if (TextKit.isMath(it)) it else translateSentence(it, from, to, cancelled) }

    /** Lets the phone have its memory back when the screen closes. */
    override fun close() = synchronized(open) { open.values.forEach { it.close() }; open.clear() }
}
