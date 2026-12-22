package com.printrev.app.translate

import android.content.Context
import com.printrev.translate.Catalog
import com.printrev.translate.Pack
import java.io.File
import java.io.FileOutputStream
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

    /**
     * Downloads and unpacks one pack. [progress] gets 0..1, or -1 while the size is unknown. A download that
     * was cut off leaves its part behind, and the next try carries on from there.
     */
    fun download(p: Pack, progress: (Float) -> Unit, cancelled: () -> Boolean) {
        val zip = File(tmp, p.id + ".zip")
        val part = File(tmp, p.id + ".part")
        if (root.usableSpace < p.sizeMb * 2_200_000L) throw PackException("pack_space")
        val have = part.length()
        val conn = open(Catalog.url(p), have)
        try {
            val resumed = have > 0 && conn.responseCode == HttpURLConnection.HTTP_PARTIAL
            var done = if (resumed) have else 0L
            val total = conn.contentLengthLong.let { if (it > 0) it + done else -1L }
            var shown = -1
            conn.inputStream.use { input ->
                FileOutputStream(part, resumed).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (cancelled()) throw PackException("pack_cancelled")
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n); done += n
                        val now = if (total > 0) (done * 200 / total).toInt() else -1
                        if (now != shown) { shown = now; progress(if (total > 0) done.toFloat() / total else -1f) }
                    }
                }
            }
            if (total > 0 && done != total) throw PackException("pack_network")
        } catch (e: PackException) { throw e } catch (e: Exception) { throw PackException("pack_network") }
        finally { conn.disconnect() }
        zip.delete()
        if (!part.renameTo(zip)) throw PackException("pack_broken")
        unpack(p, zip)
    }

    /** GitHub answers with a redirect to its file host; it is followed by hand so https stays https. */
    private fun open(url: String, from: Long): HttpURLConnection {
        var conn = URL(url).openConnection() as HttpURLConnection
        var hops = 0
        var start = from
        while (true) {
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 20_000; conn.readTimeout = 30_000
            if (start > 0) conn.setRequestProperty("Range", "bytes=$start-")
            val code = try { conn.responseCode } catch (e: Exception) { throw PackException("pack_network") }
            when {
                code in 300..399 && hops++ < 5 -> {
                    val next = conn.getHeaderField("Location") ?: throw PackException("pack_no_file")
                    val target = URL(conn.url, next)
                    if (target.protocol != "https") throw PackException("pack_network")
                    conn.disconnect(); conn = target.openConnection() as HttpURLConnection
                }
                // The part no longer fits the file on the server: start over.
                code == 416 && start > 0 -> { start = 0; conn.disconnect(); conn = URL(url).openConnection() as HttpURLConnection; hops = 0 }
                code == 404 -> throw PackException("pack_no_file")
                code !in 200..299 -> throw PackException("pack_network")
                else -> return conn
            }
        }
    }

    private fun unpack(p: Pack, zip: File) {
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
        val need = when {
            p.ocr -> listOf("rec.onnx", "dict.txt")
            p.light -> listOf("encoder.onnx", "decoder.onnx", "source.spm", "vocab.json", "config.json")
            else -> listOf("encoder.onnx", "decoder.onnx", "source.spm", "source_vocab.json", "target_vocab.json", "config.json")
        }
        if (!need.all { File(staging, it).isFile }) { staging.deleteRecursively(); throw PackException("pack_broken") }
        dir(p).deleteRecursively()
        if (!staging.renameTo(dir(p))) { staging.deleteRecursively(); throw PackException("pack_broken") }
    }

    fun delete(p: Pack) { dir(p).deleteRecursively() }
}

class PackException(val key: String) : Exception(key)
