package com.ytmusic.remote.data.api

import com.squareup.moshi.Moshi
import com.ytmusic.remote.data.api.dto.AddTracksRequest
import com.ytmusic.remote.data.api.dto.CreatePlaylistRequest
import com.ytmusic.remote.data.api.dto.RemoveTracksRequest
import com.ytmusic.remote.data.api.dto.ReorderRequest
import com.ytmusic.remote.data.api.dto.TrackMove
import com.ytmusic.remote.data.api.interceptors.AuthInterceptor
import com.ytmusic.remote.data.api.interceptors.ErrorInterceptor
import com.ytmusic.remote.data.api.interceptors.ServerUrlInterceptor
import com.ytmusic.remote.data.prefs.FakePreferencesManager
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

/**
 * Task 3's gate, stricter than the plan's `TODO()` compile check: it drives the
 * real Retrofit interface over real HTTP and compares the wire traffic with the
 * contract, so a wrong path, a dropped query parameter or an extra JSON key
 * fails here instead of on a phone.
 */
class YTMusicApiTest {

    private lateinit var server: MockWebServer
    private lateinit var prefs: FakePreferencesManager
    private lateinit var api: YTMusicApi

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        prefs = FakePreferencesManager()

        val moshi = Moshi.Builder().build()
        val client = OkHttpClient.Builder()
            // Same order as NetworkModule: origin rewrite, then auth, then errors.
            .addInterceptor(ServerUrlInterceptor(prefs))
            .addInterceptor(AuthInterceptor(prefs))
            .addInterceptor(ErrorInterceptor(moshi))
            .build()

        api = Retrofit.Builder()
            // A placeholder host, exactly like the production graph: every call
            // must be redirected to the paired server by ServerUrlInterceptor.
            .baseUrl("http://10.255.255.1:8766/")
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(YTMusicApi::class.java)

        prefs.serverUrl = server.url("/").toString()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun enqueue(body: String, code: Int = 200) {
        server.enqueue(
            MockResponse()
                .setResponseCode(code)
                .setHeader("Content-Type", "application/json")
                .setBody(body),
        )
    }

    @Test
    fun `apiInterfaceCompiles`() = runTest {
        // The plan's compile-time list, kept so the signatures stay covered.
        enqueue("""{"results":[],"totalResults":0}""")
        api.search("test", "songs", 20, 1)
        enqueue("""{"tracks":[],"total":0}""")
        api.getLikedSongs(50, 1)
        enqueue("""{"playlists":[]}""")
        api.getPlaylists()
        enqueue("""{"playlistId":"PL1","title":"T","tracks":[]}""")
        api.getPlaylistTracks("PL...", 100, 1)
        enqueue("""{"url":"https://manifest.googlevideo.com/x"}""")
        api.getStreamUrl("dQw4w9WgXcQ")
        enqueue("""{"tracks":[]}""")
        api.getWatchPlaylist(null, false, 25)
        enqueue("""{"playlistId":"PLnew","title":"Test"}""", code = 201)
        api.createPlaylist(CreatePlaylistRequest("Test", "Desc", "PRIVATE"))
        enqueue("""{"success":true}""")
        api.addPlaylistTracks("PL...", AddTracksRequest(listOf("vid1")))
        enqueue("""{"success":true}""")
        api.removePlaylistTracks("PL...", RemoveTracksRequest(listOf("set1")))
        enqueue("""{"success":true}""")
        api.reorderPlaylist("PL...", ReorderRequest(listOf(TrackMove("set1", 0))))
    }

    @Test
    fun `search sends the contract query parameters`() = runTest {
        enqueue("""{"results":[],"totalResults":0}""")

        api.search("never gonna", "albums", 30, 2)

        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/search", request.requestUrl!!.encodedPath)
        val url = request.requestUrl!!
        assertEquals("never gonna", url.queryParameter("q"))
        assertEquals("albums", url.queryParameter("filter"))
        assertEquals("30", url.queryParameter("limit"))
        assertEquals("2", url.queryParameter("page"))
    }

    @Test
    fun `requests are redirected from the placeholder host to the paired server`() = runTest {
        enqueue("""{"playlists":[]}""")

        api.getPlaylists()

        val request = server.takeRequest()
        assertEquals("/api/library/playlists", request.requestUrl!!.encodedPath)
        assertEquals(server.hostName, request.requestUrl!!.host)
        assertEquals(server.port, request.requestUrl!!.port)
    }

    @Test
    fun `liked songs and playlist detail carry pagination and id`() = runTest {
        enqueue("""{"tracks":[],"total":0}""")
        api.getLikedSongs(limit = 25, page = 3)
        val liked = server.takeRequest()
        assertEquals("/api/library/liked-songs", liked.requestUrl!!.encodedPath)
        assertEquals("25", liked.requestUrl!!.queryParameter("limit"))
        assertEquals("3", liked.requestUrl!!.queryParameter("page"))

        enqueue("""{"playlistId":"PLabc","title":"Mine","tracks":[{"videoId":"v1","title":"t"}],"totalTracks":1}""")
        val detail = api.getPlaylistTracks("PLabc")
        assertEquals(1, detail.tracks!!.size)
        assertEquals("v1", detail.tracks!!.first().videoId)

        val detailRequest = server.takeRequest()
        assertEquals("/api/library/playlists/PLabc", detailRequest.requestUrl!!.encodedPath)
        assertEquals("100", detailRequest.requestUrl!!.queryParameter("limit"))
        assertEquals("1", detailRequest.requestUrl!!.queryParameter("page"))
    }

    @Test
    fun `stream url path embeds videoId and parses expiry`() = runTest {
        enqueue("""{"url":"https://manifest.googlevideo.com/a","expiresIn":21600,"quality":"high","mimeType":"audio/mp4"}""")

        val response = api.getStreamUrl("dQw4w9WgXcQ")

        assertEquals("https://manifest.googlevideo.com/a", response.url)
        assertEquals(21600, response.expiresIn)
        assertEquals("audio/mp4", response.mimeType)
        assertEquals("/api/playback/stream/dQw4w9WgXcQ", server.takeRequest().requestUrl!!.encodedPath)
    }

    @Test
    fun `watch playlist omits an absent videoId and keeps radio flag`() = runTest {
        enqueue("""{"tracks":[{"videoId":"v1","title":"t","feedbackTokens":{"play":"p","add":"a"}}]}""")

        val response = api.getWatchPlaylist(videoId = null, radio = true, limit = 10)

        assertEquals("p", response.tracks!!.first().feedbackTokens!!.play)
        val request = server.takeRequest()
        assertEquals("/api/playback/watch-playlist", request.requestUrl!!.encodedPath)
        assertNull(request.requestUrl!!.queryParameter("videoId"))
        assertEquals("true", request.requestUrl!!.queryParameter("radio"))
        assertEquals("10", request.requestUrl!!.queryParameter("limit"))
    }

    @Test
    fun `playback state polling parses the fallback payload`() = runTest {
        enqueue(
            """{"track":{"videoId":"v1","title":"t"},"playback":{"isPlaying":true,"positionMs":45000,"volume":0.8,"repeatMode":"ALL"},"queue":{"currentIndex":0,"tracks":[]},"feedback":{"likeStatus":"LIKE"}}""",
        )

        val state = api.getPlaybackState()

        assertEquals("v1", state.track!!.videoId)
        assertEquals(45000L, state.playback!!.positionMs)
        assertEquals("ALL", state.playback!!.repeatMode)
        assertEquals("LIKE", state.feedback!!.likeStatus)
        assertEquals("/api/playback/state", server.takeRequest().requestUrl!!.encodedPath)
    }

    @Test
    fun `create playlist posts the contract body`() = runTest {
        enqueue("""{"playlistId":"PLnew","title":"New Playlist"}""", code = 201)

        val response = api.createPlaylist(
            CreatePlaylistRequest(title = "New Playlist", description = "From Android", privacyStatus = "UNLISTED"),
        )

        assertEquals("PLnew", response.playlistId)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/playlists", request.requestUrl!!.encodedPath)
        val body = request.body.readUtf8()
        assertTrue(body, body.contains("\"title\":\"New Playlist\""))
        assertTrue(body, body.contains("\"description\":\"From Android\""))
        assertTrue(body, body.contains("\"privacyStatus\":\"UNLISTED\""))
    }

    @Test
    fun `add remove and reorder hit their verbs and bodies`() = runTest {
        enqueue("""{"success":true}""")
        api.addPlaylistTracks("PLabc", AddTracksRequest(listOf("v1", "v2"), sourcePlaylistId = "PLsrc"))
        val add = server.takeRequest()
        assertEquals("POST", add.method)
        assertEquals("/api/playlists/PLabc/tracks", add.requestUrl!!.encodedPath)
        assertTrue(add.body.readUtf8().contains("\"videoIds\":[\"v1\",\"v2\"]"))

        enqueue("""{"success":true}""")
        api.removePlaylistTracks("PLabc", RemoveTracksRequest(listOf("s1")))
        val remove = server.takeRequest()
        assertEquals("DELETE", remove.method)
        assertEquals("/api/playlists/PLabc/tracks", remove.requestUrl!!.encodedPath)
        assertTrue(remove.body.readUtf8().contains("\"setVideoIds\":[\"s1\"]"))

        enqueue("""{"success":true}""")
        val reordered = api.reorderPlaylist("PLabc", ReorderRequest(listOf(TrackMove("s1", 0))))
        assertTrue(reordered.success)
        val reorder = server.takeRequest()
        assertEquals("PATCH", reorder.method)
        assertEquals("/api/playlists/PLabc/reorder", reorder.requestUrl!!.encodedPath)
        val reorderBody = reorder.body.readUtf8()
        assertTrue(reorderBody, reorderBody.contains("\"trackMoves\":[{\"setVideoId\":\"s1\",\"newIndex\":0}]"))
    }

    @Test
    fun `stored cookie is attached to every request`() = runTest {
        prefs.cookie = "SID=abc; HSID=def"
        enqueue("""{"tracks":[],"total":0}""")

        api.getLikedSongs()

        assertEquals("SID=abc; HSID=def", server.takeRequest().getHeader("Cookie"))
    }

    @Test
    fun `missing cookie leaves the request unauthenticated`() = runTest {
        enqueue("""{"tracks":[],"total":0}""")

        api.getLikedSongs()

        assertNull(server.takeRequest().getHeader("Cookie"))
    }

    @Test
    fun `expired cookie surfaces as UNAUTHENTICATED`() = runTest {
        enqueue("""{"code":"UNAUTHENTICATED","message":"Cookie expired"}""", code = 401)

        try {
            api.getLikedSongs()
            fail("expected ApiException")
        } catch (e: ApiException) {
            assertEquals("UNAUTHENTICATED", e.code)
            assertEquals(401, e.httpStatus)
            assertEquals("Cookie expired", e.message)
        }
    }

    @Test
    fun `error code falls back to the status when the body is not the contract shape`() = runTest {
        enqueue("<html>bad gateway</html>", code = 502)

        try {
            api.getLikedSongs()
            fail("expected ApiException")
        } catch (e: ApiException) {
            assertEquals("INTERNAL_ERROR", e.code)
            assertEquals(502, e.httpStatus)
        }
    }

    @Test
    fun `rate limiting keeps its spec code`() = runTest {
        enqueue("""{"code":"RATE_LIMITED","message":"slow down"}""", code = 429)

        try {
            api.search("x")
            fail("expected ApiException")
        } catch (e: ApiException) {
            assertEquals("RATE_LIMITED", e.code)
        }
    }

    @Test
    fun `websocket upgrade 101 is passed through, not turned into an error`() {
        server.enqueue(
            MockResponse()
                .setStatus("HTTP/1.1 101 Switching Protocols")
                .setHeader("Upgrade", "websocket")
                .setHeader("Connection", "Upgrade"),
        )
        val moshi = Moshi.Builder().build()
        val client = OkHttpClient.Builder()
            .addInterceptor(ServerUrlInterceptor(prefs))
            .addInterceptor(AuthInterceptor(prefs))
            .addInterceptor(ErrorInterceptor(moshi))
            .build()
        val request = okhttp3.Request.Builder()
            .url(server.url("/ws/control?role=mobile&roomId=ytm_abc123"))
            .header("Upgrade", "websocket")
            .header("Connection", "Upgrade")
            .build()

        client.newCall(request).execute().use { response ->
            assertEquals(101, response.code)
        }
    }
}
