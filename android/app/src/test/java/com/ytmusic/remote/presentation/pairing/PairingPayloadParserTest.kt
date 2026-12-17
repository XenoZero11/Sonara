package com.ytmusic.remote.presentation.pairing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingPayloadParserTest {

    @Test
    fun `canonical extension qr extracts base url and room`() {
        val target = PairingPayloadParser.parseQr("http://192.168.1.50:8765/#room=ytm_abc123")

        assertEquals(PairingTarget("http://192.168.1.50:8765", "ytm_abc123"), target)
    }

    @Test
    fun `qr with surrounding whitespace and extra fragment params still parses`() {
        val target = PairingPayloadParser.parseQr("  http://10.0.0.7:8765/?source=qr#room=ytm_x9z0ab&foo=1 \n")

        assertEquals(PairingTarget("http://10.0.0.7:8765", "ytm_x9z0ab"), target)
    }

    @Test
    fun `qr over a path uses only the origin as the server url`() {
        val target = PairingPayloadParser.parseQr("https://music.example.test/app/#room=ytm_abc123")

        assertEquals(PairingTarget("https://music.example.test", "ytm_abc123"), target)
    }

    @Test
    fun `qr without a room fragment is rejected`() {
        assertNull(PairingPayloadParser.parseQr("http://192.168.1.50:8765/"))
        assertNull(PairingPayloadParser.parseQr("http://192.168.1.50:8765/#room="))
    }

    @Test
    fun `qr with a room id the server would reject is rejected`() {
        assertNull(PairingPayloadParser.parseQr("http://192.168.1.50:8765/#room=ytm_abc12"))
        assertNull(PairingPayloadParser.parseQr("http://192.168.1.50:8765/#room=ytm_ABC123"))
        assertNull(PairingPayloadParser.parseQr("http://192.168.1.50:8765/#room=room123"))
        assertNull(PairingPayloadParser.parseQr("http://192.168.1.50:8765/#room=ytm_abc1234"))
    }

    @Test
    fun `qr that is not an http url is rejected`() {
        assertNull(PairingPayloadParser.parseQr("not a url"))
        assertNull(PairingPayloadParser.parseQr("ftp://192.168.1.50:8765/#room=ytm_abc123"))
        assertNull(PairingPayloadParser.parseQr(""))
    }

    @Test
    fun `manual ip with port keeps that port`() {
        val target = PairingPayloadParser.parseManual("192.168.1.50:8765", "ytm_abc123")

        assertEquals(PairingTarget("http://192.168.1.50:8765", "ytm_abc123"), target)
    }

    @Test
    fun `manual bare ip gets the default bridge port`() {
        val target = PairingPayloadParser.parseManual(" 192.168.1.50 ", " ytm_abc123 ")

        assertEquals(PairingTarget("http://192.168.1.50:8765", "ytm_abc123"), target)
    }

    @Test
    fun `manual full url keeps its scheme and trims the trailing slash`() {
        val httpsTarget = PairingPayloadParser.parseManual("https://music.example.test/", "ytm_abc123")
        val slashTarget = PairingPayloadParser.parseManual("http://192.168.1.50:8765/", "ytm_abc123")

        assertEquals(PairingTarget("https://music.example.test", "ytm_abc123"), httpsTarget)
        assertEquals(PairingTarget("http://192.168.1.50:8765", "ytm_abc123"), slashTarget)
    }

    @Test
    fun `manual http url without a port still gets the bridge port`() {
        val target = PairingPayloadParser.parseManual("http://192.168.1.50", "ytm_abc123")

        assertEquals(PairingTarget("http://192.168.1.50:8765", "ytm_abc123"), target)
    }

    @Test
    fun `manual entry rejects a missing server or bad room`() {
        assertNull(PairingPayloadParser.parseManual("", "ytm_abc123"))
        assertNull(PairingPayloadParser.parseManual("   ", "ytm_abc123"))
        assertNull(PairingPayloadParser.parseManual("192.168.1.50", ""))
        assertNull(PairingPayloadParser.parseManual("192.168.1.50", "ytm_bad"))
        assertNull(PairingPayloadParser.parseManual("192.168.1.50", "ytm_ABC123"))
    }

    @Test
    fun `room id validation matches the server regex`() {
        assertTrue(PairingPayloadParser.isValidRoomId("ytm_abc123"))
        assertTrue(PairingPayloadParser.isValidRoomId("ytm_000000"))
        assertFalse(PairingPayloadParser.isValidRoomId("ytm_abc12"))
        assertFalse(PairingPayloadParser.isValidRoomId("ytm_abc1234"))
        assertFalse(PairingPayloadParser.isValidRoomId("ytm_abc12-"))
    }
}
