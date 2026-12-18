package com.printrev.scan

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.xml.parsers.DocumentBuilderFactory

/** Scanner failures; [key] becomes a translated message in the app (msg_err_scan_<key>). */
class ScanException(val key: String, message: String, cause: Throwable? = null) : IOException(message, cause)

class HttpResponse(val code: Int, val headers: Map<String, List<String>>, val body: ByteArray) {
    fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.firstOrNull()
    val text: String get() = String(body, Charsets.UTF_8)
}

/** Tiny HTTP client on HttpURLConnection (works on Android and on the JVM for tests). */
class Http(private val connectTimeoutMs: Int = 5_000, private val readTimeoutMs: Int = 60_000) {
    fun request(method: String, url: String, body: ByteArray? = null, contentType: String? = null, extra: Map<String, String> = emptyMap()): HttpResponse {
        val c = (URL(url).openConnection() as HttpURLConnection)
        // Printers use self-signed certificates; accept them only for addresses on the local network.
        if (c is javax.net.ssl.HttpsURLConnection && isLocal(c.url.host)) {
            c.sslSocketFactory = trustAll.socketFactory
            c.hostnameVerifier = javax.net.ssl.HostnameVerifier { _, _ -> true }
        }
        try {
            c.requestMethod = method
            c.connectTimeout = connectTimeoutMs
            c.readTimeout = readTimeoutMs
            c.instanceFollowRedirects = false
            c.useCaches = false
            c.setRequestProperty("Connection", "close")
            extra.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (body != null) {
                c.doOutput = true
                contentType?.let { c.setRequestProperty("Content-Type", it) }
                c.setFixedLengthStreamingMode(body.size)
                c.outputStream.use { it.write(body) }
            }
            val code = c.responseCode
            val stream = if (code >= 400) c.errorStream else c.inputStream
            val bytes = stream?.use { it.readBytes() } ?: ByteArray(0)
            val headers: Map<String, List<String>> = c.headerFields.entries.filter { it.key != null }.associate { it.key!! to it.value }
            return HttpResponse(code, headers, bytes)
        } catch (e: java.net.SocketTimeoutException) {
            throw ScanException("timeout", "No answer from $url", e)
        } catch (e: java.net.ConnectException) {
            throw ScanException("unreachable", "Cannot connect to $url", e)
        } catch (e: java.net.UnknownHostException) {
            throw ScanException("unreachable", "Unknown host in $url", e)
        } finally {
            c.disconnect()
        }
    }

    companion object {
        private val trustAll: javax.net.ssl.SSLContext by lazy {
            val tm = object : javax.net.ssl.X509TrustManager {
                override fun checkClientTrusted(chain: Array<out java.security.cert.X509Certificate>?, authType: String?) {}
                override fun checkServerTrusted(chain: Array<out java.security.cert.X509Certificate>?, authType: String?) {}
                override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = emptyArray()
            }
            javax.net.ssl.SSLContext.getInstance("TLS").apply { init(null, arrayOf<javax.net.ssl.TrustManager>(tm), null) }
        }

        /** Private IPv4 ranges, link-local, IPv6 ULA/link-local and .local names. */
        fun isLocal(host: String): Boolean {
            val h = host.trim('[', ']').lowercase()
            if (h.endsWith(".local") || h == "localhost") return true
            val p = h.split('.').mapNotNull { it.toIntOrNull() }
            if (p.size == 4) return p[0] == 10 || p[0] == 127 || (p[0] == 192 && p[1] == 168) || (p[0] == 172 && p[1] in 16..31) || (p[0] == 169 && p[1] == 254)
            return h.startsWith("fe80") || h.startsWith("fc") || h.startsWith("fd")
        }
    }

    fun get(url: String) = request("GET", url)
    fun delete(url: String) = request("DELETE", url)
    fun post(url: String, body: ByteArray, contentType: String, extra: Map<String, String> = emptyMap()) = request("POST", url, body, contentType, extra)
}

/** Namespace-aware XML helpers that match elements by local name, so prefixes don't matter. */
object Xml {
    fun parse(bytes: ByteArray): Document {
        val f = DocumentBuilderFactory.newInstance()
        f.isNamespaceAware = true
        // No external entities or DTDs from a device on the network.
        try { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) } catch (_: Exception) {}
        try { f.isExpandEntityReferences = false } catch (_: Exception) {}
        return f.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
    }

    fun all(root: Node, local: String): List<Element> {
        val out = mutableListOf<Element>()
        fun walk(n: Node) {
            val kids = n.childNodes
            for (i in 0 until kids.length) {
                val k = kids.item(i)
                if (k is Element) {
                    if ((k.localName ?: k.nodeName.substringAfter(':')) == local) out += k
                    walk(k)
                }
            }
        }
        walk(root)
        return out
    }

    fun first(root: Node, local: String): Element? = all(root, local).firstOrNull()
    fun text(root: Node, local: String): String? = first(root, local)?.textContent?.trim()?.takeIf { it.isNotEmpty() }
    fun texts(root: Node, local: String): List<String> = all(root, local).mapNotNull { it.textContent?.trim()?.takeIf { s -> s.isNotEmpty() } }

    fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
