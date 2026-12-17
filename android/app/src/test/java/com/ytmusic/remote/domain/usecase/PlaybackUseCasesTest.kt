package com.ytmusic.remote.domain.usecase

import com.ytmusic.remote.data.api.dto.ArtistDto
import com.ytmusic.remote.data.api.dto.StreamUrlResponse
import com.ytmusic.remote.data.api.dto.TrackDto
import com.ytmusic.remote.data.api.dto.WatchPlaylistResponse
import com.ytmusic.remote.data.repository.PlaybackRepository
import com.ytmusic.remote.fake.FakeYTMusicApi
import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The two playback reads the screens need: a URL for ExoPlayer, and the queue
 * the desktop app would play next.
 *
 * Neither use case may swallow the failure: `Result` is the screen's only way to
 * tell "the desktop app is closed" from "this track has no stream".
 */
class PlaybackUseCasesTest {

    private val api = FakeYTMusicApi()
    private val repo = PlaybackRepository(api)

    private val getStreamUrl = GetStreamUrlUseCase(repo)
    private val getWatchPlaylist = GetWatchPlaylistUseCase(repo)

    private val song = TrackDto(
        videoId = "dQw4w9WgXcQ",
        title = "Never Gonna Give You Up",
        artists = listOf(ArtistDto("Rick Astley")),
        durationSeconds = 212,
    )

    @Test
    fun `stream url hands back the signed url and user agent for the video id`() = runTest {
        api.streamUrlResponse = StreamUrlResponse(
            url = "https://rr1.googlevideo.test/videoplayback?expire=1",
            expiresIn = 21_600,
            userAgent = "Mozilla/5.0 yt-dlp",
        )

        val result = getStreamUrl("dQw4w9WgXcQ")

        assertTrue(result.isSuccess)
        val source = result.getOrThrow()
        assertEquals("dQw4w9WgXcQ", source.videoId)
        assertEquals("https://rr1.googlevideo.test/videoplayback?expire=1", source.url)
        assertEquals("Mozilla/5.0 yt-dlp", source.userAgent)
        assertEquals(listOf("dQw4w9WgXcQ"), api.streamCalls)
    }

    @Test
    fun `stream url failure reaches the caller instead of an empty string`() = runTest {
        api.failure = IOException("Connection refused")

        val result = getStreamUrl("dQw4w9WgXcQ")

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IOException)
    }

    @Test
    fun `watch playlist emits the autoplay queue with the radio flag`() = runTest {
        api.watchPlaylistResponse = WatchPlaylistResponse(tracks = listOf(song))

        val result = getWatchPlaylist(videoId = "dQw4w9WgXcQ", radio = true).first()

        assertTrue(result.isSuccess)
        assertEquals(listOf("dQw4w9WgXcQ"), result.getOrThrow().map { it.videoId })
        assertEquals(
            FakeYTMusicApi.WatchCall(videoId = "dQw4w9WgXcQ", radio = true, limit = 25),
            api.watchCalls.single(),
        )
    }

    @Test
    fun `watch playlist without a seed still asks the server`() = runTest {
        api.watchPlaylistResponse = WatchPlaylistResponse(tracks = listOf(song))

        val result = getWatchPlaylist(videoId = null, radio = false).first()

        assertTrue(result.isSuccess)
        assertEquals(
            FakeYTMusicApi.WatchCall(videoId = null, radio = false, limit = 25),
            api.watchCalls.single(),
        )
    }

    @Test
    fun `watch playlist failure is emitted, not thrown out of the flow`() = runTest {
        api.failure = IOException("Connection refused")

        val result = getWatchPlaylist(videoId = null, radio = false).first()

        assertTrue(result.isFailure)
    }
}
