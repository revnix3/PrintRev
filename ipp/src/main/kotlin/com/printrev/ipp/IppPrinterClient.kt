package com.printrev.ipp

import com.hp.jipp.encoding.Attribute
import com.hp.jipp.encoding.IppPacket
import com.hp.jipp.encoding.Tag
import com.hp.jipp.model.MediaCol
import com.hp.jipp.model.PrintQuality as JQuality
import com.hp.jipp.model.Status
import com.hp.jipp.model.Types
import com.printrev.core.model.ColorMode
import com.printrev.core.model.MediaSize
import com.printrev.core.model.PrintQuality
import com.printrev.core.model.PrinterCapabilities
import com.printrev.core.model.PrinterStateKind
import java.io.OutputStream
import java.net.URI

/** Ways to ask for borderless. Printers differ; we try them in order and remember what worked. */
enum class BorderlessStrategy {
    /** IPP Everywhere: media-col with all four margins = 0. */
    MEDIA_COL_ZERO_MARGINS,
    /** media-col with zero margins plus a media-size-name ending in .Borderless (CUPS-style). */
    MEDIA_COL_WITH_BORDERLESS_NAME,
    /** Plain "media" keyword with a .Borderless suffix, no media-col. */
    MEDIA_KEYWORD_BORDERLESS,
    /** Plain "media" keyword with an _borderless suffix, no media-col. */
    MEDIA_KEYWORD_UNDERSCORE;

    companion object { fun parse(s: String?) = entries.firstOrNull { it.name == s } }
}

data class JobOptions(
    val jobName: String,
    val documentFormat: String,
    val media: MediaSize,
    val mediaType: String?,
    val mediaSource: String?,
    val borderless: Boolean,
    val borderlessStrategy: BorderlessStrategy = BorderlessStrategy.MEDIA_COL_ZERO_MARGINS,
    val quality: PrintQuality,
    val colorMode: ColorMode,
    /** Copies are normally made by us (we send every page); keep 1 unless sending a PDF. */
    val copies: Int = 1,
    /** "fill" for borderless when the printer supports it, "none" for raster that is already the right size. */
    val printScaling: String? = null,
    val userName: String = "PrintRev",
)

data class JobStatusInfo(
    val jobId: Int,
    /** 3 pending, 4 held, 5 processing, 6 stopped, 7 canceled, 8 aborted, 9 completed */
    val state: Int,
    val reasons: List<String>,
    val impressionsCompleted: Int?,
) {
    val isFinished: Boolean get() = state >= 7
    val isSuccess: Boolean get() = state == 9
}

data class SubmitResult(val jobId: Int, val ignoredAttributes: List<String>)

class IppPrinterClient(val printerUri: URI, private val transport: IppTransport = IppTransport()) {

    fun getCapabilities(): PrinterCapabilities {
        val req = IppPacket.getPrinterAttributes(printerUri)
            .putOperationAttributes(Types.requestedAttributes.of("all", "media-col-database", "marker-names", "marker-levels", "marker-colors", "marker-types"))
            .build()
        val resp = transport.send(printerUri, req)
        checkOk(resp)
        return CapabilitiesParser.parse(resp)
    }

    fun getState(): Pair<PrinterStateKind, List<String>> {
        val req = IppPacket.getPrinterAttributes(printerUri)
            .putOperationAttributes(Types.requestedAttributes.of("printer-state", "printer-state-reasons", "printer-state-message"))
            .build()
        return CapabilitiesParser.parseState(transport.send(printerUri, req))
    }

    /** Validate-Job: cheap way to ask whether the printer accepts these attributes, before sending data. */
    fun validate(options: JobOptions): SubmitResult {
        val b = IppPacket.validateJob(printerUri)
        addOperation(b, options)
        b.putJobAttributes(jobAttributes(options))
        val resp = transport.send(printerUri, b.build())
        checkOk(resp)
        return SubmitResult(0, unsupportedNames(resp))
    }

    /** Print-Job with the document streamed by [document]. */
    fun print(options: JobOptions, document: (OutputStream) -> Unit): SubmitResult {
        val b = IppPacket.printJob(printerUri)
        addOperation(b, options)
        b.putJobAttributes(jobAttributes(options))
        val resp = transport.send(printerUri, b.build(), document)
        checkOk(resp)
        val jobId = resp[Tag.jobAttributes]?.getValue(Types.jobId) ?: 0
        return SubmitResult(jobId, unsupportedNames(resp))
    }

    fun jobStatus(jobId: Int): JobStatusInfo {
        val req = IppPacket.getJobAttributes(printerUri, jobId)
            .putOperationAttributes(Types.requestingUserName.of("PrintRev"), Types.requestedAttributes.of("job-state", "job-state-reasons", "job-impressions-completed"))
            .build()
        val resp = transport.send(printerUri, req)
        checkOk(resp)
        val g = resp[Tag.jobAttributes] ?: return JobStatusInfo(jobId, 9, emptyList(), null)
        return JobStatusInfo(
            jobId,
            CapabilitiesParser.ints(g, "job-state").firstOrNull() ?: 3,
            CapabilitiesParser.strings(g, "job-state-reasons"),
            CapabilitiesParser.ints(g, "job-impressions-completed").firstOrNull(),
        )
    }

    fun cancel(jobId: Int) {
        val req = IppPacket.cancelJob(printerUri, jobId).putOperationAttributes(Types.requestingUserName.of("PrintRev")).build()
        transport.send(printerUri, req)
    }

    /**
     * Finds a borderless request style this printer accepts, using Validate-Job only (no paper used).
     * Returns null if none is accepted cleanly.
     */
    fun probeBorderless(base: JobOptions, preferred: BorderlessStrategy? = null): BorderlessStrategy? {
        val order = listOfNotNull(preferred) + BorderlessStrategy.entries.filter { it != preferred }
        for (s in order) {
            try {
                val r = validate(base.copy(borderless = true, borderlessStrategy = s))
                if (r.ignoredAttributes.none { it == "media-col" || it == "media" }) return s
            } catch (e: IppException) {
                if (e.userKey != "attributes_not_supported") throw e
            }
        }
        return null
    }

    // ---- request building -----------------------------------------------------------------------

    private fun addOperation(b: IppPacket.Builder, o: JobOptions) {
        b.putOperationAttributes(
            Types.requestingUserName.of(o.userName),
            Types.jobName.of(o.jobName.take(200)),
            Types.documentFormat.of(o.documentFormat),
        )
    }

    internal fun jobAttributes(o: JobOptions): List<Attribute<*>> {
        val out = mutableListOf<Attribute<*>>()
        val zero = o.borderless
        when {
            zero && o.borderlessStrategy == BorderlessStrategy.MEDIA_KEYWORD_BORDERLESS ->
                out += Types.media.of(o.media.keyword + ".Borderless")
            zero && o.borderlessStrategy == BorderlessStrategy.MEDIA_KEYWORD_UNDERSCORE ->
                out += Types.media.of(o.media.keyword + "_borderless")
            else -> {
                val col = MediaCol(
                    mediaSize = MediaCol.MediaSize(o.media.widthHmm, o.media.heightHmm),
                    mediaType = o.mediaType?.let { com.hp.jipp.encoding.KeywordOrName(it) },
                    mediaSource = o.mediaSource?.let { com.hp.jipp.encoding.KeywordOrName(it) },
                    mediaSizeName = if (zero && o.borderlessStrategy == BorderlessStrategy.MEDIA_COL_WITH_BORDERLESS_NAME)
                        com.hp.jipp.encoding.KeywordOrName(o.media.keyword + ".Borderless") else null,
                    mediaTopMargin = if (zero) 0 else null,
                    mediaBottomMargin = if (zero) 0 else null,
                    mediaLeftMargin = if (zero) 0 else null,
                    mediaRightMargin = if (zero) 0 else null,
                )
                out += Types.mediaCol.of(col)
            }
        }
        out += Types.printColorMode.of(if (o.colorMode == ColorMode.COLOR) "color" else "monochrome")
        out += Types.printQuality.of(when (o.quality) { PrintQuality.DRAFT -> JQuality.draft; PrintQuality.NORMAL -> JQuality.normal; PrintQuality.HIGH -> JQuality.high })
        out += Types.sides.of("one-sided")
        if (o.copies > 1) out += Types.copies.of(o.copies)
        o.printScaling?.let { out += Types.printScaling.of(it) }
        return out
    }

    private fun unsupportedNames(resp: IppPacket): List<String> = resp[Tag.unsupportedAttributes]?.map { it.name } ?: emptyList()

    private fun checkOk(resp: IppPacket) {
        val code = resp.code
        if (code < 0x0100) return // successful-ok*
        val key = when (resp.status) {
            Status.clientErrorAttributesOrValuesNotSupported -> "attributes_not_supported"
            Status.clientErrorDocumentFormatNotSupported -> "format_not_supported"
            Status.serverErrorBusy, Status.serverErrorServiceUnavailable -> "busy"
            Status.serverErrorNotAcceptingJobs -> "not_accepting"
            Status.clientErrorNotAuthorized, Status.clientErrorNotAuthenticated -> "auth"
            Status.clientErrorNotFound -> "not_found"
            else -> "ipp_error"
        }
        throw IppException(key, "IPP status 0x%04x %s".format(code, resp.status))
    }
}
