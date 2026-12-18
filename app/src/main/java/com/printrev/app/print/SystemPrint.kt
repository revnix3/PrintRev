package com.printrev.app.print

import android.content.Context
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange as AndroidPageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.print.pdf.PrintedPdfDocument
import com.printrev.app.render.Documents
import com.printrev.app.render.PrintableDocument
import com.printrev.app.render.SideRaster
import com.printrev.core.duplex.PageRef
import com.printrev.core.layout.Imposer
import com.printrev.core.layout.SheetFormat
import com.printrev.core.layout.SideSpec
import com.printrev.core.layout.SourcePage
import com.printrev.core.model.Margins
import com.printrev.core.model.MediaSize
import com.printrev.core.model.PrintSettings
import com.printrev.core.model.QueueItem
import com.printrev.core.pages.PageRange
import java.io.FileOutputStream
import java.util.Locale

/**
 * Fallback through Android's own print system (Mopria / Canon Print Service plug-ins) for printers
 * our direct IPP path can't drive. Borderless asks the print service for no margins; whether it is
 * honoured depends on the installed service.
 */
object SystemPrint {
    fun print(context: Context, items: List<QueueItem>, settings: PrintSettings) {
        val pm = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
        val attrs = PrintAttributes.Builder()
            .setColorMode(if (settings.colorMode == com.printrev.core.model.ColorMode.COLOR) PrintAttributes.COLOR_MODE_COLOR else PrintAttributes.COLOR_MODE_MONOCHROME)
            .apply { if (settings.borderless) setMinMargins(PrintAttributes.Margins.NO_MARGINS) }
            .build()
        pm.print(items.firstOrNull()?.displayName ?: "PrintRev", Adapter(context.applicationContext, items, settings), attrs)
    }

    private class Adapter(val context: Context, val items: List<QueueItem>, val settings: PrintSettings) : PrintDocumentAdapter() {
        private var docs: List<PrintableDocument> = emptyList()
        private var sides: List<SideSpec> = emptyList()
        private var fmt: SheetFormat? = null
        private var attrs: PrintAttributes? = null

        override fun onStart() {
            docs = items.map { Documents.open(context, android.net.Uri.parse(it.uri), it.kind, it.mimeType, it.password) }
        }

        override fun onLayout(old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal, cb: LayoutResultCallback, extras: Bundle?) {
            if (cancel.isCanceled) { cb.onLayoutCancelled(); return }
            attrs = new
            val ms = new.mediaSize ?: PrintAttributes.MediaSize.ISO_A4
            val portrait = if (ms.isPortrait) ms else ms.asPortrait()
            val media = MediaSize("custom", (portrait.widthMils * 2.54).toInt(), (portrait.heightMils * 2.54).toInt())
            val m = new.minMargins ?: PrintAttributes.Margins.NO_MARGINS
            val margins = Margins((m.topMils * 2.54).toInt(), (m.bottomMils * 2.54).toInt(), (m.leftMils * 2.54).toInt(), (m.rightMils * 2.54).toInt())
            val borderless = settings.borderless && margins.isZero
            val f = SheetFormat.of(media, margins, 150, borderless, settings.customMarginMm)
            fmt = f
            val rtl = Locale.getDefault().language == "ar"
            sides = docs.flatMapIndexed { fi, d ->
                val pages = PageRange.select(settings.pageRange, d.pageCount, settings.pageSubset, settings.reverseOrder)
                    .map { p -> val (w, h) = d.pageSizeMm(p); SourcePage(PageRef(fi, p), w, h) }
                Imposer.impose(pages, settings.copy(borderless = borderless), f, rtl)
            }
            val info = PrintDocumentInfo.Builder("printrev.pdf")
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .setPageCount(sides.size)
                .build()
            cb.onLayoutFinished(info, true)
        }

        override fun onWrite(pages: Array<out AndroidPageRange>, dest: ParcelFileDescriptor, cancel: CancellationSignal, cb: WriteResultCallback) {
            val a = attrs; val f = fmt
            if (a == null || f == null) { cb.onWriteFailed(null); return }
            val pdf = PrintedPdfDocument(context, a)
            try {
                for (i in sides.indices) {
                    if (pages.none { (it == AndroidPageRange.ALL_PAGES) || i in it.start..it.end }) continue
                    if (cancel.isCanceled) { cb.onWriteCancelled(); return }
                    val page = pdf.startPage(i)
                    val raster = SideRaster(sides[i], f, { docs[it] }, false, settings.mirror, null, settings.watermarkText)
                    val bmp = raster.toBitmap()
                    raster.close()
                    val c = page.canvas
                    c.drawBitmap(bmp, null, RectF(0f, 0f, c.width.toFloat(), c.height.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
                    bmp.recycle()
                    pdf.finishPage(page)
                }
                FileOutputStream(dest.fileDescriptor).use { pdf.writeTo(it) }
                cb.onWriteFinished(arrayOf(AndroidPageRange.ALL_PAGES))
            } catch (e: Exception) {
                cb.onWriteFailed(e.message)
            } finally {
                pdf.close()
            }
        }

        override fun onFinish() { docs.forEach { runCatching { it.close() } } }
    }
}
