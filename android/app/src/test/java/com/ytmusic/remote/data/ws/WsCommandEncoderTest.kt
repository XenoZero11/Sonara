package com.ytmusic.remote.data.ws

import com.ytmusic.remote.data.model.PlaybackCommand
import com.ytmusic.remote.data.model.RepeatMode
import com.ytmusic.remote.data.ws.messages.WsCommandEncoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * Outgoing frames, asserted against the contract's wire vocabulary verbatim.
 *
 * The server's `MobileHandler` rejects anything whose `payload` is not a plain
 * object (a bare command needs `{}`, not an omitted payload), validates field
 * names like `positionMs`/`enabled`/`mode`, and only listens for `type` at the
 * top level: a stray `command` key is the extension's vocabulary and would be
 * silently ignored. Each of those is a test here.
 */
class WsCommandEncoderTest {

    private val encoder = WsCommandEncoder()

    private fun encode(command: PlaybackCommand): String = encoder.encode(command)

    @Test
    fun `play encodes as PLAY with an empty payload and no command field`() {
        val json = encode(PlaybackCommand.Play)

        assertEquals("""{"type":"PLAY","payload":{}}""", json)
        assertFalse(json.contains("command"))
    }

    @Test
    fun `bare commands all encode with an empty payload object`() {
        val expected = mapOf(
            PlaybackCommand.Pause to "PAUSE",
            PlaybackCommand.TogglePlay to "TOGGLE_PLAY",
            PlaybackCommand.Next to "NEXT",
            PlaybackCommand.Previous to "PREVIOUS",
            PlaybackCommand.RequestState to "REQUEST_STATE",
            PlaybackCommand.Ping to "PING",
        )

        expected.forEach { (command, type) ->
            assertEquals("""{"type":"$type","payload":{}}""", encode(command))
        }
    }

    @Test
    fun `seek carries positionMs as a number`() {
        assertEquals(
            """{"type":"SEEK","payload":{"positionMs":45000}}""",
            encode(PlaybackCommand.Seek(45_000L)),
        )
    }

    @Test
    fun `set volume carries volume between 0 and 1`() {
        assertEquals(
            """{"type":"SET_VOLUME","payload":{"volume":0.5}}""",
            encode(PlaybackCommand.SetVolume(0.5f)),
        )
    }

    @Test
    fun `set muted carries muted boolean`() {
        assertEquals(
            """{"type":"SET_MUTED","payload":{"muted":true}}""",
            encode(PlaybackCommand.SetMuted(true)),
        )
    }

    @Test
    fun `set shuffle carries enabled boolean`() {
        assertEquals(
            """{"type":"SET_SHUFFLE","payload":{"enabled":true}}""",
            encode(PlaybackCommand.SetShuffle(true)),
        )
    }

    @Test
    fun `set repeat carries the uppercase repeat mode`() {
        assertEquals(
            """{"type":"SET_REPEAT","payload":{"mode":"ALL"}}""",
            encode(PlaybackCommand.SetRepeat(RepeatMode.ALL)),
        )
        assertEquals(
            """{"type":"SET_REPEAT","payload":{"mode":"NONE"}}""",
            encode(PlaybackCommand.SetRepeat(RepeatMode.NONE)),
        )
        assertEquals(
            """{"type":"SET_REPEAT","payload":{"mode":"ONE"}}""",
            encode(PlaybackCommand.SetRepeat(RepeatMode.ONE)),
        )
    }

    @Test
    fun `play track omits null optional fields`() {
        assertEquals(
            """{"type":"PLAY_TRACK","payload":{"videoId":"dQw4w9WgXcQ"}}""",
            encode(PlaybackCommand.PlayTrack("dQw4w9WgXcQ")),
        )
    }

    @Test
    fun `play track includes playlistId and index when present`() {
        assertEquals(
            """{"type":"PLAY_TRACK","payload":{"videoId":"dQw4w9WgXcQ","playlistId":"PL123","index":2}}""",
            encode(PlaybackCommand.PlayTrack("dQw4w9WgXcQ", playlistId = "PL123", index = 2)),
        )
    }

    @Test
    fun `play playlist always sends shuffle and omits a null index`() {
        assertEquals(
            """{"type":"PLAY_PLAYLIST","payload":{"playlistId":"PL123","shuffle":false}}""",
            encode(PlaybackCommand.PlayPlaylist("PL123")),
        )
        assertEquals(
            """{"type":"PLAY_PLAYLIST","payload":{"playlistId":"PL123","shuffle":true,"index":3}}""",
            encode(PlaybackCommand.PlayPlaylist("PL123", shuffle = true, index = 3)),
        )
    }

    @Test
    fun `play radio like and dislike carry videoId`() {
        assertEquals(
            """{"type":"PLAY_RADIO","payload":{"videoId":"dQw4w9WgXcQ"}}""",
            encode(PlaybackCommand.PlayRadio("dQw4w9WgXcQ")),
        )
        assertEquals(
            """{"type":"LIKE","payload":{"videoId":"dQw4w9WgXcQ"}}""",
            encode(PlaybackCommand.Like("dQw4w9WgXcQ")),
        )
        assertEquals(
            """{"type":"DISLIKE","payload":{"videoId":"dQw4w9WgXcQ"}}""",
            encode(PlaybackCommand.Dislike("dQw4w9WgXcQ")),
        )
    }

    @Test
    fun `no command ever emits the server-to-extension command key`() {
        val all = listOf(
            PlaybackCommand.Play,
            PlaybackCommand.Pause,
            PlaybackCommand.TogglePlay,
            PlaybackCommand.Next,
            PlaybackCommand.Previous,
            PlaybackCommand.Seek(1L),
            PlaybackCommand.SetVolume(0.5f),
            PlaybackCommand.SetMuted(true),
            PlaybackCommand.SetShuffle(false),
            PlaybackCommand.SetRepeat(RepeatMode.ALL),
            PlaybackCommand.PlayTrack("v"),
            PlaybackCommand.PlayPlaylist("PL"),
            PlaybackCommand.PlayRadio("v"),
            PlaybackCommand.Like("v"),
            PlaybackCommand.Dislike("v"),
            PlaybackCommand.RequestState,
            PlaybackCommand.Ping,
        )

        all.forEach { command ->
            val json = encode(command)
            assertFalse("unexpected command key in $json", json.contains("\"command\""))
            assertEquals("frame shape for $command", true, json.startsWith("""{"type":""""))
        }
    }

    @Test
    fun `video ids are json escaped rather than pasted raw`() {
        assertEquals(
            """{"type":"PLAY_RADIO","payload":{"videoId":"a\"b"}}""",
            encode(PlaybackCommand.PlayRadio("a\"b")),
        )
    }
}
