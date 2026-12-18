package com.printpro.ipp

import com.hp.jipp.encoding.IppPacket
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/** Thrown for network and protocol failures; [userKey] is a short machine key the UI turns into Arabic text. */
class IppException(val userKey: String, message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * Printers almost always use self-signed certificates. For ipps:// we trust a certificate the first time
 * we see a host and then require the same one (pin by SHA-256), like SSH. Pins are handed to [onNewPin]
 * so the app can persist them.
 */
class TofuTrust(
    private val pins: MutableMap<String, String> = mutableMapOf(),
    private val onNewPin: (host: String, sha256: String) -> Unit = { _, _ -> },
) {
    fun pinFor(host: String): String? = pins[host]

    fun sslContextFor(host: String): SSLContext {
        val tm = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String?) {
                val fp = sha256(chain[0].encoded)
                val known = pins[host]
                if (known == null) { pins[host] = fp; onNewPin(host, fp) }
                else if (known != fp) throw java.security.cert.CertificateException("Printer certificate changed for $host")
            }
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        return SSLContext.getInstance("TLS").apply { init(null, arrayOf<TrustManager>(tm), null) }
    }

    companion object {
        fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}

/** Sends IPP requests over HTTP(S). ipp:// maps to http:// (default port 631), ipps:// to https://. */
class IppTransport(
    private val tofu: TofuTrust = TofuTrust(),
    private val connectTimeoutMs: Int = 8_000,
    private val readTimeoutMs: Int = 120_000,
) {
    fun httpUrl(printerUri: URI): URL {
        val secure = printerUri.scheme == "ipps" || printerUri.scheme == "https"
        val port = if (printerUri.port > 0) printerUri.port else 631
        val path = printerUri.rawPath?.ifEmpty { "/ipp/print" } ?: "/ipp/print"
        val host = printerUri.host ?: throw IppException("bad_address", "No host in $printerUri")
        val h = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
        return URL((if (secure) "https" else "http") + "://" + h + ":" + port + path)
    }

    /**
     * Sends [request]; if [document] is given it is streamed after the IPP header in the same body
     * (chunked transfer), so large rasters never sit in memory.
     */
    fun send(printerUri: URI, request: IppPacket, document: ((OutputStream) -> Unit)? = null): IppPacket {
        val url = httpUrl(printerUri)
        val started = System.currentTimeMillis()
        com.printpro.core.Diag.log("ipp", "-> $url ${request.toString().take(1500)}")
        val conn = try { url.openConnection() as HttpURLConnection } catch (e: IOException) {
            throw IppException("unreachable", "Cannot open $url", e)
        }
        try {
            if (conn is HttpsURLConnection) {
                conn.sslSocketFactory = tofu.sslContextFor(url.host).socketFactory
                conn.hostnameVerifier = HostnameVerifier { _, _ -> true } // the pin above is the identity check
            }
            conn.connectTimeout = connectTimeoutMs
            conn.readTimeout = readTimeoutMs
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.useCaches = false
            conn.setRequestProperty("Content-Type", "application/ipp")
            conn.setRequestProperty("Accept", "application/ipp")
            // A print job's reply can come only after the printer has taken in most of the pages; wait long enough.
            if (document != null) { conn.setChunkedStreamingMode(64 * 1024); conn.readTimeout = maxOf(readTimeoutMs, 600_000) }
            var sent = 0L
            BufferedOutputStream(conn.outputStream, 64 * 1024).use { raw ->
                val out = object : java.io.FilterOutputStream(raw) {
                    override fun write(b: ByteArray, off: Int, len: Int) { raw.write(b, off, len); sent += len }
                    override fun write(b: Int) { raw.write(b); sent++ }
                }
                request.write(out)
                document?.invoke(out)
                out.flush()
            }
            val code = conn.responseCode
            com.printpro.core.Diag.log("ipp", "<- HTTP $code after ${System.currentTimeMillis() - started} ms, sent $sent bytes")
            if (code == 426) throw IppException("needs_tls", "Printer requires ipps")
            if (code != 200) throw IppException("http_$code", "HTTP $code from $url")
            val resp = conn.inputStream.use { IppPacket.parse(it) }
            com.printpro.core.Diag.log("ipp", "<- ${resp.toString().take(if (request.code == 0x000B) 30_000 else 3_000)}")
            return resp
        } catch (e: IppException) {
            com.printpro.core.Diag.log("ipp", "failed: ${e.userKey} ${e.message}")
            throw e
        } catch (e: java.net.SocketTimeoutException) {
            com.printpro.core.Diag.error("ipp", "timeout", e)
            throw IppException("timeout", "Timed out talking to $url", e)
        } catch (e: java.net.ConnectException) {
            throw IppException("unreachable", "Cannot connect to $url", e)
        } catch (e: java.net.UnknownHostException) {
            throw IppException("unreachable", "Unknown host ${url.host}", e)
        } catch (e: javax.net.ssl.SSLException) {
            throw IppException("tls", "TLS error with $url", e)
        } catch (e: IOException) {
            com.printpro.core.Diag.error("ipp", "I/O", e)
            throw IppException("io", e.message ?: "I/O error", e)
        } finally {
            conn.disconnect()
        }
    }
}
