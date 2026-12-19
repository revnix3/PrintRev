package com.printrev.core.net

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Just enough HTTP/1.1 to pass one message at a time across a pipe that has no notion of messages,
 * such as the USB bulk endpoints of an IPP-over-USB printer. Bodies are copied as they arrive and
 * never held in memory, and chunked bodies keep their chunk framing so the far end sees exactly
 * what was sent.
 */
object HttpFraming {
    private const val MAX_LINE = 16 * 1024
    private const val MAX_HEADERS = 128

    class Head(val startLine: String, val headers: List<Pair<String, String>>) {
        fun header(name: String): String? = headers.lastOrNull { it.first.equals(name, ignoreCase = true) }?.second
        val isChunked: Boolean get() = header("Transfer-Encoding")?.lowercase()?.contains("chunked") == true
        val contentLength: Long? get() = header("Content-Length")?.trim()?.toLongOrNull()
        /** Status code of a response, or -1 for a request line. */
        val status: Int get() = if (startLine.startsWith("HTTP/")) startLine.split(' ').getOrNull(1)?.toIntOrNull() ?: -1 else -1
        val method: String get() = if (status < 0) startLine.substringBefore(' ') else ""
        val wantsClose: Boolean get() = header("Connection")?.lowercase()?.contains("close") == true

        fun withHeader(name: String, value: String?): Head {
            val rest = headers.filterNot { it.first.equals(name, ignoreCase = true) }
            return Head(startLine, if (value == null) rest else rest + (name to value))
        }
    }

    /** Reads a start line and headers. Returns null when the stream ends before the first byte. */
    fun readHead(input: InputStream): Head? {
        var start = readLine(input, allowEof = true) ?: return null
        // Tolerate stray blank lines between messages (RFC 9112 section 2.2).
        while (start.isEmpty()) start = readLine(input, allowEof = true) ?: return null
        val headers = mutableListOf<Pair<String, String>>()
        while (true) {
            val line = readLine(input, allowEof = false)!!
            if (line.isEmpty()) break
            if (headers.size >= MAX_HEADERS) throw IOException("Too many HTTP headers")
            val colon = line.indexOf(':')
            if (colon <= 0) throw IOException("Bad HTTP header line")
            headers += line.substring(0, colon).trim() to line.substring(colon + 1).trim()
        }
        return Head(start, headers)
    }

    fun writeHead(out: OutputStream, head: Head) {
        val sb = StringBuilder(head.startLine).append("\r\n")
        for ((k, v) in head.headers) sb.append(k).append(": ").append(v).append("\r\n")
        sb.append("\r\n")
        out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
    }

    /**
     * Whether a message with this head has a body, and how it ends. [requestMethod] matters for
     * responses only (a reply to HEAD has no body).
     */
    fun bodyKind(head: Head, requestMethod: String = ""): BodyKind {
        val s = head.status
        if (s >= 0) {
            if (s in 100..199 || s == 204 || s == 304 || requestMethod.equals("HEAD", true)) return BodyKind.None
            if (head.isChunked) return BodyKind.Chunked
            val n = head.contentLength ?: return BodyKind.UntilClose
            return if (n == 0L) BodyKind.None else BodyKind.Length(n)
        }
        if (head.isChunked) return BodyKind.Chunked
        val n = head.contentLength ?: 0L
        return if (n == 0L) BodyKind.None else BodyKind.Length(n)
    }

    sealed class BodyKind {
        data object None : BodyKind()
        data object Chunked : BodyKind()
        data object UntilClose : BodyKind()
        data class Length(val bytes: Long) : BodyKind()
    }

    /** Copies the body that follows [head] from [input] to [out]. Returns bytes of payload copied. */
    fun copyBody(input: InputStream, out: OutputStream, kind: BodyKind): Long = when (kind) {
        BodyKind.None -> 0L
        is BodyKind.Length -> copyExactly(input, out, kind.bytes)
        BodyKind.UntilClose -> input.copyTo(out, 64 * 1024)
        BodyKind.Chunked -> {
            var total = 0L
            while (true) {
                val sizeLine = readLine(input, allowEof = false)!!
                out.write((sizeLine + "\r\n").toByteArray(Charsets.ISO_8859_1))
                val size = sizeLine.substringBefore(';').trim().toLongOrNull(16) ?: throw IOException("Bad chunk size")
                if (size == 0L) {
                    // Trailers, then the empty line that ends the message.
                    while (true) {
                        val t = readLine(input, allowEof = false)!!
                        out.write((t + "\r\n").toByteArray(Charsets.ISO_8859_1))
                        if (t.isEmpty()) break
                    }
                    break
                }
                total += copyExactly(input, out, size)
                val crlf = readLine(input, allowEof = false)!!
                if (crlf.isNotEmpty()) throw IOException("Missing CRLF after chunk")
                out.write("\r\n".toByteArray(Charsets.ISO_8859_1))
            }
            total
        }
    }

    /**
     * Forwards one request from [client] to [device], then its response back, skipping over any
     * interim 1xx responses (which are passed on too). The Host header is replaced with [host], since
     * IPP-over-USB printers expect "localhost". With [closeClient] the reply tells the client to close its
     * connection, so no idle keep-alive connection ties up the device (the USB side stays open).
     * Returns false when the client connection should end.
     */
    fun relayExchange(
        client: InputStream, clientOut: OutputStream,
        device: InputStream, deviceOut: OutputStream,
        host: String = "localhost",
        closeClient: Boolean = false,
    ): Boolean {
        val req = readHead(client) ?: return false
        var forwarded = req.withHeader("Host", host).withHeader("Expect", null)
        if (closeClient) forwarded = forwarded.withHeader("Connection", "keep-alive")
        writeHead(deviceOut, forwarded)
        copyBody(client, deviceOut, bodyKind(forwarded))
        deviceOut.flush()
        while (true) {
            val resp = readHead(device) ?: throw EOFException("Printer closed the USB channel")
            val interim = resp.status in 100..199
            writeHead(clientOut, if (closeClient && !interim) resp.withHeader("Connection", "close") else resp)
            val kind = bodyKind(resp, req.method)
            copyBody(device, clientOut, kind)
            clientOut.flush()
            if (interim) continue
            return !(closeClient || resp.wantsClose || req.wantsClose || kind == BodyKind.UntilClose)
        }
    }

    private fun copyExactly(input: InputStream, out: OutputStream, bytes: Long): Long {
        val buf = ByteArray(64 * 1024)
        var left = bytes
        while (left > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (n < 0) throw EOFException("Stream ended $left bytes early")
            out.write(buf, 0, n)
            left -= n
        }
        return bytes
    }

    /** One line without its CRLF (a bare LF is accepted too). */
    internal fun readLine(input: InputStream, allowEof: Boolean): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) {
                if (allowEof && sb.isEmpty()) return null
                throw EOFException("Stream ended inside an HTTP line")
            }
            if (b == '\n'.code) {
                if (sb.isNotEmpty() && sb[sb.length - 1] == '\r') sb.setLength(sb.length - 1)
                return sb.toString()
            }
            if (sb.length >= MAX_LINE) throw IOException("HTTP line too long")
            sb.append(b.toChar())
        }
    }
}
