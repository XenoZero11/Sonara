package com.ytmusic.remote.data.repository

import com.ytmusic.remote.data.api.dto.ArtistDto
import com.ytmusic.remote.data.api.dto.FeedbackDto
import com.ytmusic.remote.data.api.dto.PlaybackDto
import com.ytmusic.remote.data.api.dto.PlaybackStateResponse
import com.ytmusic.remote.data.api.dto.QueueDto
import com.ytmusic.remote.data.api.dto.StreamUrlResponse
import com.ytmusic.remote.data.api.dto.TrackDto
import com.ytmusic.remote.data.api.dto.WatchPlaylistResponse
import com.ytmusic.remote.fake.FakeYTMusicApi
import com.ytmusic.remote.data.model.LikeStatus
import com.ytmusic.remote.data.model.RepeatMode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * Playback's REST half: a signed stream URL to hand ExoPlayer, the queue the
 * desktop app would play next, and the polling snapshot used when the control
 * socket is down. The live socket (Task 7) feeds the same [PlaybackSnapshot],
 * so the mapping between wire vocabulary and enums is pinned here once.
 */
class PlaybackRepositoryTest {

    private val api = FakeYTMusicApi()
    private val repo = PlaybackRepository(api)

    private val track = TrackDto(
        videoId = "dQw4w9WgXcQ",
        title = "Never Gonna Give You Up",
        artists = listOf(ArtistDto("Rick Astley")),
        durationSeconds = 212,
    )

    @Test
    fun `stream url is returned with the user agent ExoPlayer must send`() = runTest {
        api.streamUrlResponse = StreamUrlResponse(
            url = "https://manifest.googlevideo.com/api/manifest/x",
            expiresIn = 21_600,
            quality = "high",
            mimeType = "audio/mp4",
            userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) yt-dlp/2024",
        )

        val result = repo.getStreamUrl("dQw4w9WgXcQ")

        assertTrue(result.isSuccess)
        val source = result.getOrThrow()
        assertEquals("dQw4w9WgXcQ", source.videoId)
        assertEquals("https://manifest.googlevideo.com/api/manifest/x", source.url)
        assertEquals("Mozilla/5.0 (Windows NT 10.0; Win64; x64) yt-dlp/2024", source.userAgent)
        assertEquals("audio/mp4", source.mimeType)
        assertEquals(21_600, source.expiresInSeconds)
        assertEquals(listOf("dQw4w9WgXcQ"), api.streamCalls)
    }

    @Test
    fun `a stream url without a user agent keeps it null instead of inventing one`() = runTest {
        api.streamUrlResponse = StreamUrlResponse(url = "https://manifest.googlevideo.com/api/manifest/x")

        val source = repo.getStreamUrl("dQw4w9WgXcQ").getOrThrow()

        assertNull(source.userAgent)
        assertNull(source.mimeType)
        assertNull(source.expiresInSeconds)
    }

    @Test
    fun `an unavailable track surfaces the 404 instead of a blank url`() = runTest {
        api.failure = com.ytmusic.remote.data.api.ApiException(
            "TRACK_UNAVAILABLE",
            404,
            "Video unavailable in your region",
        )

        val result = repo.getStreamUrl("gone")

        assertTrue(result.isFailure)
        assertEquals(
            "TRACK_UNAVAILABLE",
            (result.exceptionOrNull() as? com.ytmusic.remote.data.api.ApiException)?.code,
        )
    }

    @Test
    fun `watch playlist maps the server's queue to domain tracks`() = runTest {
        api.watchPlaylistResponse = WatchPlaylistResponse(tracks = listOf(track))

        val tracks = repo.getWatchPlaylist(videoId = "dQw4w9WgXcQ", radio = true).getOrThrow()

        assertEquals(listOf("dQw4w9WgXcQ"), tracks.map { it.videoId })
        assertEquals(212_000L, tracks[0].durationMs)
        assertEquals(
            FakeYTMusicApi.WatchCall("dQw4w9WgXcQ", true, 25),
            api.watchCalls.single(),
        )
    }

    @Test
    fun `a radio-less watch playlist is requested without a seed track`() = runTest {
        api.watchPlaylistResponse = WatchPlaylistResponse(tracks = emptyList())

        repo.getWatchPlaylist(videoId = null, radio = false, limit = 10)

        assertEquals(FakeYTMusicApi.WatchCall(null, false, 10), api.watchCalls.single())
    }

    @Test
    fun `watch playlist failure is reported, not silently empty`() = runTest {
        api.failure = IOException("Connection refused")

        assertTrue(repo.getWatchPlaylist(null, radio = true).isFailure)
    }

    @Test
    fun `polling state maps track, playback, queue and feedback`() = runTest {
        api.playbackStateResponse = PlaybackStateResponse(
            track = track,
            playback = PlaybackDto(
                isPlaying = true,
                positionMs = 45_000,
                volume = 0.8f,
                muted = false,
                shuffle = false,
                repeatMode = "ALL",
            ),
            queue = QueueDto(currentIndex = 0, tracks = listOf(track)),
            feedback = FeedbackDto(likeStatus = "LIKE"),
        )

        val snapshot = repo.getPlaybackState().getOrThrow()

        assertEquals("dQw4w9WgXcQ", snapshot.track?.videoId)
        assertEquals("Rick Astley", snapshot.track?.artist)
        assertTrue(snapshot.isPlaying)
        assertEquals(45_000L, snapshot.positionMs)
        assertEquals(0.8f, snapshot.volume, 0.0001f)
        assertEquals(RepeatMode.ALL, snapshot.repeatMode)
        assertEquals(LikeStatus.LIKE, snapshot.likeStatus)
        assertEquals(0, snapshot.currentIndex)
        assertEquals(listOf("dQw4w9WgXcQ"), snapshot.queue.map { it.videoId })
    }

    @Test
    fun `a bare state payload degrades to a paused empty queue`() = runTest {
        api.playbackStateResponse = PlaybackStateResponse()

        val snapshot = repo.getPlaybackState().getOrThrow()

        assertNull(snapshot.track)
        assertTrue(snapshot.queue.isEmpty())
        assertEquals(false, snapshot.isPlaying)
        assertEquals(0L, snapshot.positionMs)
        assertEquals(RepeatMode.NONE, snapshot.repeatMode)
        assertEquals(LikeStatus.INDIFFERENT, snapshot.likeStatus)
        // Volume defaulting to full is what the desktop reports before its own
        // player has told us anything, and muting the phone's UI by accident is
        // worse than showing 100%.
        assertEquals(1f, snapshot.volume, 0.0001f)
    }

    @Test
    fun `an unknown repeat or like value falls back instead of throwing`() = runTest {
        api.playbackStateResponse = PlaybackStateResponse(
            playback = PlaybackDto(repeatMode = "SOMETHING_NEW"),
            feedback = FeedbackDto(likeStatus = "MAYBE"),
        )

        val snapshot = repo.getPlaybackState().getOrThrow()

        assertEquals(RepeatMode.NONE, snapshot.repeatMode)
        assertEquals(LikeStatus.INDIFFERENT, snapshot.likeStatus)
    }

    @Test
    fun `polling state failure is reported so the UI can show the offline banner`() = runTest {
        api.failure = IOException("Connection refused")

        assertTrue(repo.getPlaybackState().isFailure)
    }
}
