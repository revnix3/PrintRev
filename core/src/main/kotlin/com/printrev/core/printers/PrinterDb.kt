package com.printrev.core.printers

import com.printrev.core.duplex.PaperPathProfile
import com.printrev.core.duplex.ReloadOrder
import com.printrev.core.ink.InkPrices
import com.printrev.core.model.MediaTypes
import com.printrev.core.model.SavedPrinter
import com.printrev.core.model.ScanProtocol
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * One printer in the community database (printers/<id>.json in the repository). It is gathered from
 * printer reports, not from vendor drivers: Android cannot load those, and IPP already tells the app
 * most of what it needs. The file adds what IPP does not say: how paper turns over for manual
 * two-sided printing, which scan protocol answers, the ink bottles' yields and plain-word notes.
 */
@Serializable
data class PrinterProfile(
    /** File name without .json, lower case with dashes: canon-pixma-g3410. */
    val id: String,
    /** Name shown to people. */
    val name: String,
    /** Pieces of printer-make-and-model (or the mDNS name) that identify this printer, case does not matter. */
    val match: List<String>,
    /**
     * tested (a maintainer printed and scanned with it), reported (from user reports),
     * reference (from official Mopria/IPP specs & bottle yields, awaiting user report),
     * partial (some things fail).
     */
    val status: String = STATUS_REPORTED,
    val print: PrintInfo = PrintInfo(),
    val duplex: DuplexInfo = DuplexInfo(),
    val scan: ScanInfo? = null,
    val ink: InkInfo? = null,
    /** Short notes in each language, keyed by language code (en, ar). */
    val notes: Map<String, String> = emptyMap(),
    /** Links to the printer reports this file was built from. */
    val reports: List<String> = emptyList(),
    /** PrintRev version the last report used. */
    val testedVersion: String? = null,
) {
    fun note(language: String): String? = notes[language] ?: notes["en"]

    /** Starting duplex guess for this printer, used until the in-app test sheet confirms one. */
    fun paperPath(printerId: String): PaperPathProfile =
        PaperPathProfile(printerId, duplex.reloadOrder, duplex.backRotation, PaperPathProfile.FLIP_BOOK_PAGE_REAR_TRAY, verified = false)

    /** The user's ink prices with this printer's bottle yields. */
    fun applyYields(p: InkPrices): InkPrices =
        ink?.let { p.copy(blackYieldPages = it.blackYieldPages, colorYieldPages = it.colorYieldPages) } ?: p

    companion object {
        const val STATUS_TESTED = "tested"
        const val STATUS_REPORTED = "reported"
        const val STATUS_REFERENCE = "reference"
        const val STATUS_PARTIAL = "partial"
        val STATUSES = setOf(STATUS_TESTED, STATUS_REPORTED, STATUS_REFERENCE, STATUS_PARTIAL)
    }
}

@Serializable
data class PrintInfo(
    val works: Boolean = true,
    /** "none", "photo-paper" (only on photo paper types) or "all". */
    val borderless: String = "none",
)

@Serializable
data class DuplexInfo(
    /** True when the printer turns paper over by itself (then manual two-sided is not needed). */
    val automatic: Boolean = false,
    val reloadOrder: ReloadOrder = ReloadOrder.FORWARD,
    /** 0 or 180, measured for long-edge binding. */
    val backRotation: Int = 0,
    /** True once a report confirmed it with the two-sheet test. */
    val confirmed: Boolean = false,
)

@Serializable
data class ScanInfo(
    /** "escl" or "wsd": the protocol that answered. */
    val protocol: String,
    val works: Boolean = true,
)

@Serializable
data class InkInfo(
    /** Bottle or cartridge family, e.g. "Canon GI-490". */
    val system: String,
    val blackYieldPages: Int,
    val colorYieldPages: Int,
)

/** The loaded database. Matching is plain text, so it works on any JVM and in tests. */
class PrinterDb(val profiles: List<PrinterProfile>) {

    /**
     * The profile for a printer, by its printer-make-and-model or name. The longest matching piece wins,
     * so "G3010 series" beats a broader "Canon".
     */
    fun find(vararg names: String?): PrinterProfile? {
        val hay = names.filterNotNull().map { normalize(it) }.filter { it.isNotEmpty() }
        if (hay.isEmpty()) return null
        var best: PrinterProfile? = null
        var bestLen = 0
        for (p in profiles) for (m in p.match) {
            val needle = normalize(m)
            if (needle.length > bestLen && hay.any { it.contains(needle) }) { best = p; bestLen = needle.length }
        }
        return best
    }

    companion object {
        val EMPTY = PrinterDb(emptyList())

        private val json = Json { ignoreUnknownKeys = true }
        private val prettyJson = Json { prettyPrint = true; encodeDefaults = true }

        fun parse(text: String): PrinterProfile = json.decodeFromString(PrinterProfile.serializer(), text)

        fun format(profile: PrinterProfile): String = prettyJson.encodeToString(PrinterProfile.serializer(), profile)

        /** Loose comparison: lower case, any run of spaces, dashes or underscores as one space. */
        fun normalize(s: String): String = s.lowercase().replace(Regex("[\\s_\\-]+"), " ").trim()

        private val ID = Regex("^[a-z0-9]+(-[a-z0-9]+)*$")

        /** Turns a model string like "Epson L3250 Series" into a clean file slug "epson-l3250-series". */
        fun slugify(text: String): String =
            text.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "unknown-printer" }

        /**
         * Builds a privacy-safe printer report (no IP address, UUID or USB serial) ready to paste into a
         * GitHub printer report or save as `printers/<id>.json`.
         */
        fun buildReport(printer: SavedPrinter, paperPath: PaperPathProfile?, appVersion: String): String {
            val caps = printer.capabilities
            val rawModel = caps?.makeAndModel?.takeIf { it.isNotBlank() } ?: printer.name
            val slug = slugify(rawModel.replace(Regex("\\s*\\(.*\\)"), ""))
            val borderless = when {
                caps == null || caps.borderlessSizes.isEmpty() -> "none"
                caps.supportsBorderless(caps.borderlessSizes.first(), MediaTypes.PLAIN) -> "all"
                else -> "photo-paper"
            }
            val autoDuplex = caps?.sidesSupported?.any { it.startsWith("two-sided") } == true
            val scan = printer.scanner?.let {
                ScanInfo(protocol = if (it.protocol == ScanProtocol.ESCL) "escl" else "wsd", works = true)
            }
            val draft = PrinterProfile(
                id = slug,
                name = rawModel,
                match = listOfNotNull(caps?.makeAndModel, printer.name.replace(Regex("\\s*\\[.*]"), "").trim())
                    .map { it.trim() }.filter { it.length >= 3 }.distinct().ifEmpty { listOf(rawModel) },
                status = PrinterProfile.STATUS_REPORTED,
                print = PrintInfo(works = caps != null, borderless = borderless),
                duplex = DuplexInfo(
                    automatic = autoDuplex,
                    reloadOrder = paperPath?.reloadOrder ?: ReloadOrder.FORWARD,
                    backRotation = paperPath?.backRotation ?: 0,
                    confirmed = paperPath?.verified == true,
                ),
                scan = scan,
                testedVersion = appVersion,
            )
            return buildString {
                appendLine("# PrintRev printer report ($appVersion)")
                appendLine("Connection: ${if (printer.isUsb) "USB OTG (IPP-over-USB)" else "Network (IPP)"}")
                if (caps != null) {
                    appendLine("Formats: ${caps.documentFormats.joinToString()}")
                    appendLine("Resolutions: ${caps.pwgResolutions.joinToString { "${it.x}x${it.y}" }}")
                    appendLine("Borderless sizes: ${caps.borderlessSizes.joinToString { it.keyword }.ifEmpty { "none" }}")
                    appendLine("Borderless strategy: ${printer.borderlessStrategy ?: "untested"}")
                    appendLine("Media types: ${caps.mediaTypes.joinToString()}")
                    appendLine("Ink levels reported: ${caps.markers.any { (it.level ?: -1) >= 0 }}")
                } else {
                    appendLine("Capabilities: not read yet")
                }
                appendLine()
                appendLine("```json")
                appendLine(format(draft))
                appendLine("```")
            }
        }

        /** Problems with one file, empty when it is fine. Used by the unit test that checks printers/. */
        fun validate(p: PrinterProfile, fileName: String? = null): List<String> = buildList {
            if (!ID.matches(p.id)) add("id '${p.id}' must be lower case letters, digits and dashes")
            if (fileName != null && fileName != "${p.id}.json") add("file name $fileName should be ${p.id}.json")
            if (p.name.isBlank()) add("name is empty")
            if (p.match.isEmpty() || p.match.any { normalize(it).length < 3 }) add("match needs at least one piece of 3 or more characters")
            if (p.status !in PrinterProfile.STATUSES) add("status must be one of ${PrinterProfile.STATUSES}")
            if (p.print.borderless !in setOf("none", "photo-paper", "all")) add("print.borderless must be none, photo-paper or all")
            if (p.duplex.backRotation != 0 && p.duplex.backRotation != 180) add("duplex.backRotation must be 0 or 180")
            p.scan?.let { if (it.protocol !in setOf("escl", "wsd")) add("scan.protocol must be escl or wsd") }
            p.ink?.let { if (it.blackYieldPages <= 0 || it.colorYieldPages <= 0) add("ink yields must be above 0") }
            if (p.notes.isNotEmpty() && "en" !in p.notes) add("notes need at least an English line (en)")
        }

        /** Two files that would claim the same printer. */
        fun overlaps(all: List<PrinterProfile>): List<String> = buildList {
            val seen = HashMap<String, String>()
            for (p in all) for (m in p.match) {
                val k = normalize(m)
                seen[k]?.let { other -> if (other != p.id) add("'$m' is in both $other and ${p.id}") } ?: run { seen[k] = p.id }
            }
        }
    }
}
