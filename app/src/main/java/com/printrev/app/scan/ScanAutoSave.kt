package com.printrev.app.scan

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import com.printrev.core.model.AutoSaveFormat
import com.printrev.core.model.ScanAutoSave
import com.printrev.core.model.ScanPage
import com.printrev.core.model.ScanStack
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Saves scans by themselves into a folder the user picked once (for example a Nextcloud or Syncthing
 * folder, so each scan reaches the computer without any extra step). Uses the system folder picker and
 * a persisted permission: no storage permission, no account, nothing leaves the phone except through the
 * user's own sync app.
 *
 * PDF: the whole stack is one file that is rewritten as pages are added, turned or removed.
 * JPEG: every page is written once, when it arrives.
 */
object ScanAutoSaver {
    fun takePermission(context: Context, tree: Uri) {
        context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    }

    fun releasePermission(context: Context, tree: String?) {
        tree ?: return
        runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(tree), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
    }

    /** The folder's own name, for the settings screen. */
    fun folderName(context: Context, tree: Uri): String = runCatching {
        val doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        context.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: tree.lastPathSegment?.substringAfterLast(':') ?: "?"

    private fun create(context: Context, cfg: ScanAutoSave, mime: String, name: String): Uri {
        val tree = Uri.parse(cfg.treeUri)
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        return DocumentsContract.createDocument(context.contentResolver, parent, mime, name) ?: throw IllegalStateException("cannot create file")
    }

    private fun stamp() = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ROOT).format(Date())

    /** PDF mode: writes the stack to its file (creating it the first time). Returns the file's URI. */
    fun savePdf(context: Context, cfg: ScanAutoSave, stack: ScanStack): String? {
        if (!cfg.enabled || cfg.format != AutoSaveFormat.PDF || stack.pages.isEmpty()) return stack.autoSaveDocUri
        val uri = stack.autoSaveDocUri?.let { Uri.parse(it) } ?: create(context, cfg, "application/pdf", "Scan_${stamp()}.pdf")
        val out = try { context.contentResolver.openOutputStream(uri, "wt") } catch (e: Exception) { null }
            // The file was deleted or moved meanwhile: start a new one.
            ?: create(context, cfg, "application/pdf", "Scan_${stamp()}.pdf").let { fresh -> return savePdfTo(context, fresh, stack.pages) }
        out.use { ScanImages.writePdf(stack.pages, it, "Scan") }
        return uri.toString()
    }

    private fun savePdfTo(context: Context, uri: Uri, pages: List<ScanPage>): String {
        context.contentResolver.openOutputStream(uri, "wt")?.use { ScanImages.writePdf(pages, it, "Scan") } ?: throw IllegalStateException("cannot write")
        return uri.toString()
    }

    /** JPEG mode: writes one new page. */
    fun saveJpeg(context: Context, cfg: ScanAutoSave, page: ScanPage, number: Int) {
        if (!cfg.enabled || cfg.format != AutoSaveFormat.JPEG) return
        val uri = create(context, cfg, "image/jpeg", "Scan_${stamp()}_$number.jpg")
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(ScanImages.pageJpeg(page)) } ?: throw IllegalStateException("cannot write")
    }
}
