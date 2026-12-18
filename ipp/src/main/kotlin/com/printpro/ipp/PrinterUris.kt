package com.printpro.ipp

import java.net.URI

object PrinterUris {
    /**
     * Builds a printer URI from what the user typed: "192.168.1.20", "printer.local:631",
     * "ipp://host/ipp/print" or an http URL.
     */
    fun fromUserInput(text: String, defaultPath: String = "/ipp/print"): URI? {
        val t = text.trim().replace('\u0660', '0').let { com.printpro.core.pages.PageRange.normalizeDigits(it) }
        if (t.isEmpty()) return null
        val withScheme = when {
            t.startsWith("ipp://") || t.startsWith("ipps://") -> t
            t.startsWith("http://") -> "ipp://" + t.removePrefix("http://")
            t.startsWith("https://") -> "ipps://" + t.removePrefix("https://")
            else -> "ipp://$t"
        }
        return try {
            val u = URI(withScheme)
            if (u.host.isNullOrBlank()) return null
            val path = if (u.rawPath.isNullOrEmpty() || u.rawPath == "/") defaultPath else u.rawPath
            URI(u.scheme, null, u.host, if (u.port > 0) u.port else 631, path, null, null)
        } catch (e: Exception) { null }
    }

    /** From a DNS-SD record: host, port and the "rp" TXT key (resource path, e.g. "ipp/print"). */
    fun fromService(host: String, port: Int, rp: String?, secure: Boolean): URI {
        val path = "/" + (rp?.trim('/')?.ifEmpty { null } ?: "ipp/print")
        val h = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
        return URI((if (secure) "ipps" else "ipp") + "://" + h + ":" + port + path)
    }
}
