package com.printrev.core

import com.printrev.core.net.HttpFraming
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class HttpFramingTest {
    private fun bytes(s: String) = ByteArrayInputStream(s.toByteArray(Charsets.ISO_8859_1))

    @Test fun relaysChunkedRequestAndSizedResponse() {
        val req = "POST /ipp/print HTTP/1.1\r\nHost: 127.0.0.1:40123\r\nTransfer-Encoding: chunked\r\nContent-Type: application/ipp\r\n\r\n" +
            "5\r\nhello\r\n3;x=1\r\nabc\r\n0\r\n\r\n" +
            "GET / HTTP/1.1\r\n\r\n" // the next request must stay unread
        val resp = "HTTP/1.1 100 Continue\r\n\r\nHTTP/1.1 200 OK\r\nContent-Length: 4\r\n\r\nIPP!extra"
        val client = bytes(req); val device = bytes(resp)
        val toDevice = ByteArrayOutputStream(); val toClient = ByteArrayOutputStream()
        val keep = HttpFraming.relayExchange(client, toClient, device, toDevice)
        assertTrue(keep)
        val sent = toDevice.toString("ISO-8859-1")
        assertTrue(sent.startsWith("POST /ipp/print HTTP/1.1\r\n"))
        assertTrue(sent.contains("Host: localhost\r\n"))
        assertFalse(sent.contains("40123"))
        assertTrue(sent.endsWith("5\r\nhello\r\n3;x=1\r\nabc\r\n0\r\n\r\n"))
        assertEquals("HTTP/1.1 100 Continue\r\n\r\nHTTP/1.1 200 OK\r\nContent-Length: 4\r\n\r\nIPP!", toClient.toString("ISO-8859-1"))
        assertEquals("GET / HTTP/1.1", HttpFraming.readHead(client)!!.startLine)
    }

    @Test fun closeWhenAsked() {
        val client = bytes("POST / HTTP/1.1\r\nContent-Length: 2\r\nConnection: close\r\n\r\nhi")
        val device = bytes("HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n")
        assertFalse(HttpFraming.relayExchange(client, ByteArrayOutputStream(), device, ByteArrayOutputStream()))
    }

    @Test fun closeClientKeepsDeviceOpen() {
        val client = bytes("POST / HTTP/1.1\r\nContent-Length: 1\r\nConnection: close\r\n\r\nx")
        val device = bytes("HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok")
        val toDevice = ByteArrayOutputStream(); val toClient = ByteArrayOutputStream()
        assertFalse(HttpFraming.relayExchange(client, toClient, device, toDevice, closeClient = true))
        assertTrue(toDevice.toString("ISO-8859-1").contains("Connection: keep-alive\r\n"))
        assertTrue(toClient.toString("ISO-8859-1").contains("Connection: close\r\n"))
        assertTrue(toClient.toString("ISO-8859-1").endsWith("\r\n\r\nok"))
    }

    @Test fun endOfStreamIsNull() = assertNull(HttpFraming.readHead(bytes("")))

    @Test fun bodyKinds() {
        val r = HttpFraming.readHead(bytes("HTTP/1.1 204 No Content\r\nContent-Length: 10\r\n\r\n"))!!
        assertEquals(HttpFraming.BodyKind.None, HttpFraming.bodyKind(r))
        val u = HttpFraming.readHead(bytes("HTTP/1.0 200 OK\r\n\r\n"))!!
        assertEquals(HttpFraming.BodyKind.UntilClose, HttpFraming.bodyKind(u))
        val g = HttpFraming.readHead(bytes("GET / HTTP/1.1\r\nhost: x\r\n\r\n"))!!
        assertEquals(HttpFraming.BodyKind.None, HttpFraming.bodyKind(g))
        assertEquals("x", g.header("Host"))
    }
}
