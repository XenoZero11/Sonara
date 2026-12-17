package com.ytmusic.remote.data.ws

import com.squareup.moshi.Moshi
import com.ytmusic.remote.data.ws.messages.WsError
import com.ytmusic.remote.data.ws.messages.WsMessage
import com.ytmusic.remote.data.ws.messages.WsMessageParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Incoming frames as the server really sends them (`message-types.ts`,
 * `state-broadcaster.ts`, `state-store.ts`), parsed with the same generated
 * Moshi adapters the REST layer uses for the identical payload shapes.
 */
class WsMessageParserTest {

    private val parser = WsMessageParser(Moshi.Builder().build())

    private val stateJson = """
        {
          "type": "STATE",
          "payload": {
            "track": {
              "videoId": "dQw4w9WgXcQ",
              "title": "Never Gonna Give You Up",
              "artists": [{"name": "Rick Astley"}],
              "album": {"name": "Whenever You Need Somebody"},
              "thumbnails": [
                {"url": "https://i.ytimg.com/vi/dQw4w9WgXcQ/default.jpg", "width": 120, "height": 90},
                {"url": "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg", "width": 480, "height": 360}
              ],
              "durationMs": 212000
            },
            "playback": {
              "isPlaying": true,
              "positionMs": 45000,
              "volume": 0.8,
              "muted": false,
              "shuffle": false,
              "repeatMode": "ALL"
            },
            "queue": {
              "currentIndex": 0,
              "tracks": [
                {"videoId": "dQw4w9WgXcQ", "title": "Never Gonna Give You Up", "artists": [{"name": "Rick Astley"}], "durationMs": 212000}
              ]
            },
            "feedback": {"likeStatus": "LIKE"}
          }
        }
    """.trimIndent()

    @Test
    fun `parses a full STATE payload`() {
        val message = parser.parse(stateJson)

        assertTrue(message is WsMessage.State)
        val payload = (message as WsMessage.State).payload
        assertEquals("dQw4w9WgXcQ", payload.track?.videoId)
        assertEquals("Never Gonna Give You Up", payload.track?.title)
        assertEquals("Rick Astley", payload.track?.artists?.single()?.name)
        assertEquals("Whenever You Need Somebody", payload.track?.album?.name)
        assertEquals(212_000L, payload.track?.durationMs)
        assertEquals(true, payload.playback?.isPlaying)
        assertEquals(45_000L, payload.playback?.positionMs)
        assertEquals(0.8f, payload.playback?.volume ?: 0f, 0.0001f)
        assertEquals("ALL", payload.playback?.repeatMode)
        assertEquals(0, payload.queue?.currentIndex)
        assertEquals(1, payload.queue?.tracks?.size)
        assertEquals("LIKE", payload.feedback?.likeStatus)
    }

    @Test
    fun `parses the empty snapshot the server sends before the extension reports`() {
        val message = parser.parse(
            """{"type":"STATE","payload":{"track":null,"playback":null,"queue":{"currentIndex":-1,"tracks":[]},"feedback":null}}""",
        )

        assertTrue(message is WsMessage.State)
        val payload = (message as WsMessage.State).payload
        assertNull(payload.track)
        assertNull(payload.playback)
        assertEquals(-1, payload.queue?.currentIndex)
        assertTrue(payload.queue?.tracks.orEmpty().isEmpty())
        assertNull(payload.feedback?.likeStatus)
    }

    @Test
    fun `parses a partial PLAYBACK_UPDATE delta`() {
        val message = parser.parse("""{"type":"PLAYBACK_UPDATE","payload":{"isPlaying":false,"positionMs":12000}}""")

        assertTrue(message is WsMessage.PlaybackUpdate)
        val payload = (message as WsMessage.PlaybackUpdate).payload
        assertEquals(false, payload.isPlaying)
        assertEquals(12_000L, payload.positionMs)
        // Absent fields stay null: the delta is not the full snapshot.
        assertNull(payload.volume)
        assertNull(payload.muted)
        assertNull(payload.shuffle)
        assertNull(payload.repeatMode)
    }

    @Test
    fun `parses a QUEUE_UPDATE carrying only tracks`() {
        val message = parser.parse(
            """{"type":"QUEUE_UPDATE","payload":{"tracks":[{"videoId":"a","title":"A"},{"videoId":"b","title":"B"}]}}""",
        )

        assertTrue(message is WsMessage.QueueUpdate)
        val payload = (message as WsMessage.QueueUpdate).payload
        assertNull(payload.currentIndex)
        assertEquals(listOf("a", "b"), payload.tracks?.map { it.videoId })
    }

    @Test
    fun `parses a QUEUE_UPDATE carrying only currentIndex`() {
        val message = parser.parse("""{"type":"QUEUE_UPDATE","payload":{"currentIndex":3}}""")

        assertTrue(message is WsMessage.QueueUpdate)
        val payload = (message as WsMessage.QueueUpdate).payload
        assertEquals(3, payload.currentIndex)
        assertNull(payload.tracks)
    }

    @Test
    fun `parses ERROR with code message and echoed requestId`() {
        val message = parser.parse(
            """{"type":"ERROR","payload":{"code":"EXTENSION_OFFLINE","message":"no extension is connected to this room"},"requestId":"req-7"}""",
        )

        assertTrue(message is WsMessage.Error)
        val error = (message as WsMessage.Error)
        assertEquals("EXTENSION_OFFLINE", error.payload.code)
        assertEquals("no extension is connected to this room", error.payload.message)
        assertEquals("req-7", error.requestId)
    }

    @Test
    fun `EXTENSION_OFFLINE gets the desktop hint while other errors do not`() {
        val offline = WsError(WsError.CODE_EXTENSION_OFFLINE, "no extension is connected to this room")
        val rateLimited = WsError("RATE_LIMITED", "try again later")

        assertTrue(offline.isExtensionOffline)
        assertNotNull(offline.hint)
        assertTrue(offline.hint!!.contains("extension", ignoreCase = true))

        assertFalse(rateLimited.isExtensionOffline)
        assertNull(rateLimited.hint)
    }

    @Test
    fun `parses PONG timestamp`() {
        val message = parser.parse("""{"type":"PONG","payload":{"timestamp":1730000000000},"requestId":"r1"}""")

        assertTrue(message is WsMessage.Pong)
        assertEquals(1_730_000_000_000L, (message as WsMessage.Pong).timestamp)
        assertEquals("r1", message.requestId)
    }

    @Test
    fun `malformed and unknown frames are ignored rather than crashing the socket`() {
        val bad = listOf(
            "",
            "not json",
            "[]",
            "null",
            """{"payload":{}}""",
            """{"type":42}""",
            """{"type":""}""",
            """{"type":"SOMETHING_NEW","payload":{}}""",
            """{"type":"STATE","payload":"not-an-object"}""",
        )

        bad.forEach { text ->
            assertNull("expected null for: $text", parser.parse(text))
        }
    }
}
