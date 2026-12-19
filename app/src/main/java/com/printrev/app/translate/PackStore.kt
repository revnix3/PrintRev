package com.printrev.app.translate

import android.content.Context
import com.printrev.translate.Catalog
import com.printrev.translate.Pack
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * The language store on the phone: packs are downloaded from the project's GitHub release, unpacked into
 * the app's own storage and can be removed again. Nothing is sent anywhere; text never leaves the phone.
 */
class PackStore(context: Context) {
    val root = File(context.filesDir, "models").apply { mkdirs() }
    private val tmp = File(context.cacheDir, "model-dl").apply { mkdirs() }

    fun dir(p: Pack) = File(root, p.id)
    fun installed(p: Pack) = File(dir(p), if (p.ocr) "rec.onnx" else "decoder.onnx").isFile
    fun sizeOnDisk(p: Pack): Long = dir(p).walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    /** Downloads and unpacks one pack. [progress] gets 0..1, or -1 while the size is unknown. */
    fun download(p: Pack, progress: (Float) -> Unit, cancelled: () -> Boolean) {
        val zip = File(tmp, p.id + ".zip")
        var conn = URL(Catalog.url(p)).openConnection() as HttpURLConnection
        // GitHub answers with a redirect to its file host; follow it by hand so https stays https.
        var hops = 0
        while (true) {
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 20_000; conn.readTimeout = 30_000
            val code = try { conn.responseCode } catch (e: Exception) { throw PackException("pack_network") }
            if (code in 300..399 && hops++ < 5) {
                val next = conn.getHeaderField("Location") ?: throw PackException("pack_no_file")
                val target = URL(conn.url, next)
                conn.disconnect(); conn = target.openConnection() as HttpURLConnection
                continue
            }
            if (code == 404) throw PackException("pack_no_file")
            if (code !in 200..299) throw PackException("pack_network")
            break
        }
        val total = conn.contentLengthLong
        try {
            conn.inputStream.use { input ->
                zip.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        if (cancelled()) throw PackException("pack_cancelled")
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n); done += n
                        progress(if (total > 0) done.toFloat() / total else -1f)
                    }
                }
            }
        } catch (e: PackException) { zip.delete(); throw e } catch (e: Exception) { zip.delete(); throw PackException("pack_network") }
        finally { conn.disconnect() }
        val staging = File(root, p.id + ".new").apply { deleteRecursively(); mkdirs() }
        try {
            ZipInputStream(zip.inputStream().buffered()).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    val name = e.name.substringAfterLast('/')
                    if (e.isDirectory || name.isEmpty() || name.startsWith(".")) continue
                    File(staging, name).outputStream().use { z.copyTo(it) }
                }
            }
        } catch (e: Exception) { staging.deleteRecursively(); throw PackException("pack_broken") }
        finally { zip.delete() }
        val need = if (p.ocr) listOf("rec.onnx", "dict.txt") else listOf("encoder.onnx", "decoder.onnx", "source.spm", "vocab.json", "config.json")
        if (!need.all { File(staging, it).isFile }) { staging.deleteRecursively(); throw PackException("pack_broken") }
        dir(p).deleteRecursively()
        staging.renameTo(dir(p))
    }

    fun delete(p: Pack) { dir(p).deleteRecursively() }
}

class PackException(val key: String) : Exception(key)
