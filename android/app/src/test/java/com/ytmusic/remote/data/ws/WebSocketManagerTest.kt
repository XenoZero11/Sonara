package com.ytmusic.remote.data.ws

import com.squareup.moshi.Moshi
import com.ytmusic.remote.data.model.ConnectionState
import com.ytmusic.remote.data.model.LikeStatus
import com.ytmusic.remote.data.model.PlaybackCommand
import com.ytmusic.remote.data.model.PlaybackSnapshot
import com.ytmusic.remote.data.model.RepeatMode
import com.ytmusic.remote.data.prefs.FakePreferencesManager
import com.ytmusic.remote.fake.FakeWebSocketFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The control socket's state machine, driven frame by frame.
 *
 * A real server is not needed to prove the parts that break in the field:
 * mapping the server's frames onto the shared snapshot, replacing playback
 * wholesale on `PLAYBACK_UPDATE` (the server's `StateStore.patch` replaces the
 * `playback` object rather than merging it), answering lifecycle callbacks,
 * refusing to write into a dead socket, and reconnecting on the contract's
 * backoff schedule. [FakeWebSocketFactory] records every socket the manager
 * opens and lets each test fire OkHttp's listener callbacks by hand; the
 * injected [RecordingSleeper] records the requested waits instead of sleeping,
 * so the schedule is asserted against no wall clock at all.
 */
class WebSocketManagerTest {

    private val factory = FakeWebSocketFactory()
    private val moshi = Moshi.Builder().build()
    private val prefs = FakePreferencesManager(
        serverUrl = "http://192.168.1.50:8766",
        roomId = "ytm_abc123",
    )
    private val sleeper = RecordingSleeper()

    private fun TestScope.newManager(): WebSocketManager = WebSocketManager(
        webSocketFactory = factory,
        moshi = moshi,
        prefs = prefs,
        scope = backgroundScope,
        sleeper = sleeper,
    )

    private val fullStateJson = """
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
              "muted": true,
              "shuffle": true,
              "repeatMode": "ALL"
            },
            "queue": {
              "currentIndex": 0,
              "tracks": [
                {"videoId": "dQw4w9WgXcQ", "title": "Never Gonna Give You Up", "artists": [{"name": "Rick Astley"}], "durationMs": 212000},
                {"videoId": "9bZkp7q19f0", "title": "GANGNAM STYLE", "artists": [{"name": "PSY"}], "durationMs": 253000}
              ]
            },
            "feedback": {"likeStatus": "LIKE"}
          }
        }
    """.trimIndent()

    private val emptyStateJson =
        """{"type":"STATE","payload":{"track":null,"playback":null,"queue":{"currentIndex":-1,"tracks":[]},"feedback":null}}"""

    // ---- Connection & URL ----------------------------------------------------

    @Test
    fun `connect opens the control socket for the paired server and room`() = runTest {
        val manager = newManager()

        manager.connect()

        assertEquals(1, factory.sockets.size)
        val url = factory.sockets.single().request.url
        assertEquals("192.168.1.50", url.host)
        assertEquals(8766, url.port)
        assertEquals("/ws/control", url.encodedPath)
        assertEquals("mobile", url.queryParameter("role"))
        assertEquals("ytm_abc123", url.queryParameter("roomId"))
        assertEquals(ConnectionState.Connecting, manager.connectionStateFlow.value)
        assertTrue(factory.sockets.single().sentFrames.isEmpty())
    }

    @Test
    fun `opening the socket reports Connected and asks for the full state`() = runTest {
        val manager = newManager()
        manager.connect()

        factory.sockets.single().open()

        assertEquals(ConnectionState.Connected, manager.connectionStateFlow.value)
        assertEquals(
            listOf("""{"type":"REQUEST_STATE","payload":{}}"""),
            factory.sockets.single().sentFrames,
        )
    }

    @Test
    fun `connect honours explicit overrides and maps https to wss`() = runTest {
        val manager = newManager()

        manager.connect("https://music.example.lan:9443/", "ytm_xyz789")

        val url = factory.sockets.single().request.url
        // OkHttp rewrites wss:// to https:// internally; seeing https here (not
        // http) proves the manager asked for a secure socket for an https server.
        assertEquals("https", url.scheme)
        assertEquals("music.example.lan", url.host)
        assertEquals(9443, url.port)
        assertEquals("/ws/control", url.encodedPath)
        assertEquals("ytm_xyz789", url.queryParameter("roomId"))
    }

    @Test
    fun `a ws base URL coerces to http so OkHttp accepts it`() = runTest {
        val manager = newManager()

        manager.connect("ws://192.168.1.50:8766", "ytm_abc123")

        val url = factory.sockets.single().request.url
        // The manager coerces ws:// → http:// so OkHttp's HttpUrl can parse it,
        // then buildRequest swaps the scheme back to ws:// for the Request.
        assertEquals("http", url.scheme)
        assertEquals("192.168.1.50", url.host)
        assertEquals(8766, url.port)
        assertEquals("/ws/control", url.encodedPath)
        assertEquals("ytm_abc123", url.queryParameter("roomId"))
    }

    @Test
    fun `a wss base URL coerces to https so OkHttp accepts it`() = runTest {
        val manager = newManager()

        manager.connect("wss://music.example.lan:9443", "ytm_xyz789")

        val url = factory.sockets.single().request.url
        // The manager coerces wss:// → https:// so OkHttp's HttpUrl can parse it,
        // then buildRequest swaps the scheme back to wss:// for the Request.
        assertEquals("https", url.scheme)
        assertEquals("music.example.lan", url.host)
        assertEquals(9443, url.port)
        assertEquals("/ws/control", url.encodedPath)
        assertEquals("ytm_xyz789", url.queryParameter("roomId"))
    }

    @Test
    fun `connect without a paired server stays disconnected and opens nothing`() = runTest {
        prefs.clearSession()
        val manager = newManager()

        manager.connect()

        assertTrue(factory.sockets.isEmpty())
        assertEquals(ConnectionState.Disconnected, manager.connectionStateFlow.value)
    }

    // ---- Incoming frames ----------------------------------------------------

    @Test
    fun `a STATE frame emits the shared snapshot and queue`() = runTest {
        val manager = newManager()
        manager.connect()
        factory.sockets.single().open()

        factory.sockets.single().receive(fullStateJson)

        val snapshot = manager.state.first()
        val track = snapshot.track
        assertNotNull(track)
        assertEquals("dQw4w9WgXcQ", track!!.videoId)
        assertEquals("Never Gonna Give You Up", track.title)
        assertEquals("Rick Astley", track.artist)
        assertEquals("Whenever You Need Somebody", track.album)
        assertEquals(212_000L, track.durationMs)
        assertEquals("3:32", track.durationLabel)
        assertEquals("https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg", track.thumbnailUrl)
        assertTrue(snapshot.isPlaying)
        assertEquals(45_000L, snapshot.positionMs)
        assertEquals(0.8f, snapshot.volume, 0.0001f)
        assertTrue(snapshot.muted)
        assertTrue(snapshot.shuffle)
        assertEquals(RepeatMode.ALL, snapshot.repeatMode)
        assertEquals(LikeStatus.LIKE, snapshot.likeStatus)
        assertEquals(2, snapshot.queue.size)
        assertEquals(0, snapshot.currentIndex)

        val queue = manager.queue.first()
        assertEquals(2, queue.tracks.size)
        assertEquals(0, queue.currentIndex)
        assertEquals("dQw4w9WgXcQ", queue.currentTrack?.videoId)
        assertEquals(253_000L, queue.tracks[1].durationMs)
    }

    @Test
    fun `the empty STATE snapshot maps to safe defaults and a minus one queue index`() = runTest {
        val manager = newManager()
        manager.connect()
        factory.sockets.single().open()

        factory.sockets.single().receive(emptyStateJson)

        val snapshot = manager.state.first()
        assertNull(snapshot.track)
        assertFalse(snapshot.hasTrack)
        assertFalse(snapshot.isPlaying)
        assertEquals(0L, snapshot.positionMs)
        assertEquals(1f, snapshot.volume, 0.0001f)
        assertFalse(snapshot.muted)
        assertEquals(RepeatMode.NONE, snapshot.repeatMode)
        assertEquals(LikeStatus.INDIFFERENT, snapshot.likeStatus)
        assertTrue(snapshot.queue.isEmpty())
        assertEquals(-1, snapshot.currentIndex)

        val queue = manager.queue.first()
        assertEquals(-1, queue.currentIndex)
        assertNull(queue.currentTrack)
    }

    @Test
    fun `PLAYBACK_UPDATE replaces the playback fields wholesale and keeps the track`() = runTest {
        val manager = newManager()
        manager.connect()
        factory.sockets.single().open()
        factory.sockets.single().receive(fullStateJson)

        factory.sockets.single().receive("""{"type":"PLAYBACK_UPDATE","payload":{"isPlaying":false,"positionMs":12000}}""")

        val snapshot = manager.state.first()
        assertEquals("dQw4w9WgXcQ", snapshot.track?.videoId)
        assertFalse(snapshot.isPlaying)
        assertEquals(12_000L, snapshot.positionMs)
        // The server replaces its `playback` object with the delta, so fields the
        // delta omits are gone: they fall back to the snapshot defaults.
        assertEquals(1f, snapshot.volume, 0.0001f)
        assertFalse(snapshot.muted)
        assertFalse(snapshot.shuffle)
        assertEquals(RepeatMode.NONE, snapshot.repeatMode)
        assertEquals(LikeStatus.LIKE, snapshot.likeStatus)
        assertEquals(2, snapshot.queue.size)
    }

    @Test
    fun `PLAYBACK_UPDATE without a prior STATE still surfaces the delta`() = runTest {
        val manager = newManager()
        manager.connect()
        factory.sockets.single().open()

        factory.sockets.single().receive("""{"type":"PLAYBACK_UPDATE","payload":{"isPlaying":true,"positionMs":1000,"volume":0.25,"repeatMode":"ONE"}}""")

        val snapshot = manager.state.first()
        assertNull(snapshot.track)
        assertTrue(snapshot.isPlaying)
        assertEquals(1_000L, snapshot.positionMs)
        assertEquals(0.25f, snapshot.volume, 0.0001f)
        assertEquals(RepeatMode.ONE, snapshot.repeatMode)
    }

    @Test
    fun `QUEUE_UPDATE patches tracks and index independently and mirrors into the snapshot`() = runTest {
        val manager = newManager()
        manager.connect()
        factory.sockets.single().open()
        factory.sockets.single().receive(fullStateJson)

        // Reorder: only tracks, index stays where it was.
        factory.sockets.single().receive(
            """{"type":"QUEUE_UPDATE","payload":{"tracks":[{"videoId":"9bZkp7q19f0","title":"GANGNAM STYLE"},{"videoId":"dQw4w9WgXcQ","title":"Never Gonna Give You Up"}]}}""",
        )
        val reordered = manager.queue.first()
        assertEquals(listOf("9bZkp7q19f0", "dQw4w9WgXcQ"), reordered.tracks.map { it.videoId })
        assertEquals(0, reordered.currentIndex)

        // Now playing moved on: only currentIndex.
        factory.sockets.single().receive("""{"type":"QUEUE_UPDATE","payload":{"currentIndex":1}}""")
        val moved = manager.queue.first()
        assertEquals(listOf("9bZkp7q19f0", "dQw4w9WgXcQ"), moved.tracks.map { it.videoId })
        assertEquals(1, moved.currentIndex)
        assertEquals("dQw4w9WgXcQ", moved.currentTrack?.videoId)

        val snapshot = manager.state.first()
        assertEquals(listOf("9bZkp7q19f0", "dQw4w9WgXcQ"), snapshot.queue.map { it.videoId })
        assertEquals(1, snapshot.currentIndex)
    }

    @Test
    fun `ERROR is surfaced with its requestId and the extension offline hint`() = runTest {
        val manager = newManager()
        manager.connect()
        factory.sockets.single().open()

        factory.sockets.single().receive(
            """{"type":"ERROR","payload":{"code":"EXTENSION_OFFLINE","message":"no extension is connected to this room"},"requestId":"req-7"}""",
        )

        val error = manager.errors.first()
        assertEquals("EXTENSION_OFFLINE", error.code)
        assertTrue(error.isExtensionOffline)
        assertNotNull(error.hint)
        assertTrue(error.hint!!.contains("extension", ignoreCase = true))
        // The socket itself is still healthy.
        assertEquals(ConnectionState.Connected, manager.connectionStateFlow.value)
    }

    @Test
    fun `an ERROR other than EXTENSION_OFFLINE carries no hint`() = runTest {
        val manager = newManager()
        manager.connect()
        factory.sockets.single().open()

        factory.sockets.single().receive(
            """{"type":"ERROR","payload":{"code":"RATE_LIMITED","message":"slow down"},"requestId":"req-8"}""",
        )

        val error = manager.errors.first()
        assertEquals("RATE_LIMITED", error.code)
        assertFalse(error.isExtensionOffline)
        assertNull(error.hint)
    }

    @Test
    fun `PONG records the server timestamp`() = runTest {
        val manager = newManager()
        manager.connect()
        factory.sockets.single().open()

        factory.sockets.single().receive("""{"type":"PONG","payload":{"timestamp":1730000000000},"requestId":"r1"}""")

        assertEquals(1_730_000_000_000L, manager.lastPong.value)
        assertEquals(ConnectionState.Connected, manager.connectionStateFlow.value)
    }

    @Test
    fun `malformed and unknown frames are ignored without touching the state`() = runTest {
        val manager = newManager()
        val received = mutableListOf<PlaybackSnapshot>()
        val collector = backgroundScope.launch { manager.state.toList(received) }
        runCurrent()
        manager.connect()
        val socket = factory.sockets.single()
        socket.open()

        socket.receive("")
        socket.receive("not json")
        socket.receive("[]")
        socket.receive("""{"type":"SOMETHING_NEW","payload":{}}""")
        socket.receive("""{"type":"STATE","payload":"not-an-object"}""")
        socket.receive("""{"type":"PLAYBACK_UPDATE","payload":42}""")
        runCurrent()

        assertTrue(received.isEmpty())
        assertEquals(ConnectionState.Connected, manager.connectionStateFlow.value)
        collector.cancel()
    }

    // ---- Outgoing commands ----------------------------------------------------

    @Test
    fun `send fails while there is no open socket`() = runTest {
        val manager = newManager()

        val beforeConnect = manager.send(PlaybackCommand.Pause)
        assertTrue(beforeConnect.isFailure)
        assertEquals("Socket is not connected", beforeConnect.exceptionOrNull()?.message)

        manager.connect()
        val beforeOpen = manager.send(PlaybackCommand.Pause)
        assertTrue(beforeOpen.isFailure)
        assertEquals("Socket is not connected", beforeOpen.exceptionOrNull()?.message)
        assertTrue(factory.sockets.single().sentFrames.isEmpty())
    }

    @Test
    fun `send encodes the command onto the open socket`() = runTest {
        val manager = newManager()
        manager.connect()
        val socket = factory.sockets.single()
        socket.open()

        val result = manager.send(PlaybackCommand.Seek(45_000L))

        assertTrue(result.isSuccess)
        assertEquals("""{"type":"SEEK","payload":{"positionMs":45000}}""", socket.sentFrames.last())
    }

    @Test
    fun `send fails once the socket has dropped`() = runTest {
        val manager = newManager()
        manager.connect()
        val socket = factory.sockets.single()
        socket.open()

        socket.fail()

        val result = manager.send(PlaybackCommand.Next)
        assertTrue(result.isFailure)
        assertEquals("Socket is not connected", result.exceptionOrNull()?.message)
    }

    // ---- Idempotent connect ---------------------------------------------------

    @Test
    fun `connecting twice with the same base and room while connecting keeps the first socket`() = runTest {
        val manager = newManager()

        manager.connect("http://192.168.1.50:8766", "ytm_abc123")
        manager.connect("http://192.168.1.50:8766", "ytm_abc123")

        assertEquals(1, factory.sockets.size)
        assertFalse(factory.sockets.single().closed)
    }

    @Test
    fun `connecting twice with the same base and room while connected keeps the socket`() = runTest {
        val manager = newManager()
        manager.connect()
        val socket = factory.sockets.single()
        socket.open()

        manager.connect()

        assertEquals(1, factory.sockets.size)
        assertFalse(socket.closed)
        assertEquals(ConnectionState.Connected, manager.connectionStateFlow.value)
    }

    @Test
    fun `connecting with ws scheme is idempotent against the normalized active pair`() = runTest {
        val manager = newManager()
        manager.connect("http://192.168.1.50:8766", "ytm_abc123")
        factory.sockets.single().open()

        manager.connect("ws://192.168.1.50:8766", "ytm_abc123")

        assertEquals(1, factory.sockets.size)
        assertEquals(ConnectionState.Connected, manager.connectionStateFlow.value)
    }

    @Test
    fun `connecting with a different base or room replaces the socket`() = runTest {
        val manager = newManager()
        manager.connect("http://192.168.1.50:8766", "ytm_abc123")
        val first = factory.sockets.single()
        first.open()

        manager.connect("http://192.168.1.60:8766", "ytm_abc123")

        assertEquals(2, factory.sockets.size)
        assertTrue(first.closed)
        assertEquals(ConnectionState.Connecting, manager.connectionStateFlow.value)
    }

    @Test
    fun `connect after disconnect opens a fresh socket`() = runTest {
        val manager = newManager()
        manager.connect()
        factory.sockets.single().open()

        manager.disconnect()
        manager.connect()

        assertEquals(2, factory.sockets.size)
        assertFalse(factory.sockets.last().closed)
        assertEquals(ConnectionState.Connecting, manager.connectionStateFlow.value)
    }

    // ---- Reconnection ---------------------------------------------------------

    @Test
    fun `failures back off 1 2 4 8 16 then 30 seconds and resend REQUEST_STATE on open`() = runTest {
        val manager = newManager()
        manager.connect()

        val expectedDelays = listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L)
        expectedDelays.forEachIndexed { index, expectedDelay ->
            val socket = factory.sockets.last()
            val attempt = index + 1

            socket.fail()

            assertEquals(ConnectionState.Reconnecting(attempt), manager.connectionStateFlow.value)
            runCurrent()
            assertEquals("wait before attempt $attempt", expectedDelay, sleeper.delays.last())
            assertEquals("socket count after attempt $attempt", index + 2, factory.sockets.size)
        }

        val recovered = factory.sockets.last()
        recovered.open()

        assertEquals(ConnectionState.Connected, manager.connectionStateFlow.value)
        assertEquals(
            listOf("""{"type":"REQUEST_STATE","payload":{}}"""),
            recovered.sentFrames,
        )
        val sent = manager.send(PlaybackCommand.TogglePlay)
        assertTrue(sent.isSuccess)
        assertEquals("""{"type":"TOGGLE_PLAY","payload":{}}""", recovered.sentFrames.last())
    }

    @Test
    fun `a successful open resets the backoff to one second`() = runTest {
        val manager = newManager()
        manager.connect()

        factory.sockets.last().fail()
        runCurrent()
        factory.sockets.last().open()
        factory.sockets.last().fail()
        runCurrent()

        assertEquals(listOf(1_000L, 1_000L), sleeper.delays)
        assertEquals(3, factory.sockets.size)
    }

    @Test
    fun `a server-initiated close is acknowledged and reconnects`() = runTest {
        val manager = newManager()
        manager.connect()
        val socket = factory.sockets.single()
        socket.open()

        socket.closeFromServer(code = 1001, reason = "going away")

        assertEquals(1001, socket.closeCode)
        assertEquals(ConnectionState.Reconnecting(1), manager.connectionStateFlow.value)
        runCurrent()
        assertEquals(2, factory.sockets.size)
        assertEquals(1_000L, sleeper.delays.single())
    }

    @Test
    fun `disconnect closes the socket and stops reconnecting`() = runTest {
        val manager = newManager()
        manager.connect()
        val socket = factory.sockets.single()
        socket.open()

        manager.disconnect()

        assertTrue(socket.closed)
        assertEquals(1000, socket.closeCode)
        assertEquals(ConnectionState.Disconnected, manager.connectionStateFlow.value)

        socket.fail()
        runCurrent()
        assertEquals(1, factory.sockets.size)
        assertEquals(ConnectionState.Disconnected, manager.connectionStateFlow.value)
    }

    /** Records the requested backoff without waiting for it. */
    private class RecordingSleeper : BackoffSleeper {
        val delays = mutableListOf<Long>()

        override suspend fun sleep(millis: Long) {
            delays += millis
        }
    }
}
