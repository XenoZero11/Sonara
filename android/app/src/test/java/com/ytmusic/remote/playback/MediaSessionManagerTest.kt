package com.ytmusic.remote.playback

import com.ytmusic.remote.data.model.LikeStatus
import com.ytmusic.remote.data.model.StreamSource
import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.fake.FakeAudioFocusHandle
import com.ytmusic.remote.fake.FakeHistoryRepository
import com.ytmusic.remote.fake.FakePlaybackEngine
import com.ytmusic.remote.fake.FakeTrackRepository
import com.ytmusic.remote.presentation.nowplaying.FakePlaybackServiceLauncher
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Media session callback → local [PlayerController] mapping.
 *
 * The media3 `MediaSession` itself needs a `Player` and an Android looper, so
 * the manager talks to a [MediaSessionBridge]. The bridge is what the real
 * implementation hooks up to `MediaSession.Callback` and a `ForwardingPlayer`;
 * this test drives the same callback interface a lock-screen or notification
 * button would, against a real controller with in-memory fakes.
 *
 * Note: [PlayerController] runs a forever ticker on its application scope, so
 * these tests drive virtual time with `runCurrent()` and never call
 * `advanceUntilIdle()`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MediaSessionManagerTest {

    private class FakeMediaSessionBridge : MediaSessionBridge {
        var capturedCallback: MediaSessionCallback? = null
        var mediaId: String? = "dQw4w9WgXcQ"
        var releaseCount = 0
        var session: androidx.media3.session.MediaSession? = null

        override fun setCallback(callback: MediaSessionCallback) {
            this.capturedCallback = callback
        }

        override fun currentMediaId(): String? = mediaId

        override fun mediaSession(): androidx.media3.session.MediaSession? = session

        override fun release() {
            releaseCount++
        }
    }

    private class Harness(scope: CoroutineScope) {
        val engine = FakePlaybackEngine()
        val player = ExoPlayerWrapper(engine)
        val trackRepository = FakeTrackRepository()
        val historyRepository = FakeHistoryRepository()
        val focusHandle = FakeAudioFocusHandle()
        val audioFocus = AudioFocusManager(focusHandle)
        val launcher = FakePlaybackServiceLauncher()
        val bridge = FakeMediaSessionBridge()
        val controller = PlayerController(
            player = player,
            trackRepository = trackRepository,
            historyRepository = historyRepository,
            audioFocus = audioFocus,
            serviceLauncher = launcher,
            random = Random(0),
            scope = scope,
        )
        val manager = MediaSessionManager(
            controller = controller,
            bridge = bridge,
            scope = scope,
        )

        val callback: MediaSessionCallback
            get() = checkNotNull(bridge.capturedCallback) { "manager must register a callback" }

        val expectedSignedUrl: String
            get() = trackRepository.signedAudioUrl
    }

    private fun TestScope.harness(): Harness = Harness(backgroundScope)

    private fun track(
        videoId: String,
        isLiked: Boolean = false,
        title: String = "Song $videoId",
    ): Track = Track(
        videoId = videoId,
        title = title,
        artist = "Artist",
        album = null,
        durationMs = 180_000L,
        isLiked = isLiked,
    )

    @Test
    fun `onPlay resumes local playback`() = runTest {
        val h = harness()
        h.controller.playTrack(track("A"))
        h.controller.pause()
        assertFalse(h.controller.state.value.isPlaying)

        h.callback.onPlay()
        runCurrent()

        assertTrue(h.controller.state.value.isPlaying)
        assertEquals(1, h.engine.resumeCalls)
        assertEquals(2, h.launcher.starts)
    }

    @Test
    fun `onPause pauses local playback`() = runTest {
        val h = harness()
        h.controller.playTrack(track("A"))
        assertTrue(h.controller.state.value.isPlaying)

        h.callback.onPause()
        runCurrent()

        assertFalse(h.controller.state.value.isPlaying)
        assertEquals(1, h.engine.pauseCalls)
    }

    @Test
    fun `onSeekTo seeks the local player to the requested position`() = runTest {
        val h = harness()
        h.controller.playTrack(track("A"))
        h.engine.simulatedDurationMs = 100_000L

        h.callback.onSeekTo(45_000L)

        assertEquals(45_000L, h.engine.seeks.last())
        assertEquals(45_000L, h.controller.state.value.positionMs)
    }

    @Test
    fun `a negative seek is clamped to the start`() = runTest {
        val h = harness()
        h.controller.playTrack(track("A"))
        h.engine.simulatedDurationMs = 100_000L

        h.callback.onSeekTo(-10L)

        assertEquals(0L, h.engine.seeks.last())
        assertEquals(0L, h.controller.state.value.positionMs)
    }

    @Test
    fun `onSkipToNext loads the next track and fetches its signed url`() = runTest {
        val h = harness()
        val queue = listOf(track("A"), track("B", isLiked = true), track("C"))
        h.controller.playTrack(queue[0], queue = queue, index = 0)

        h.callback.onSkipToNext()
        runCurrent()

        val state = h.controller.state.value
        assertEquals(queue[1], state.track)
        assertEquals(1, state.currentIndex)
        assertTrue(state.isPlaying)
        assertEquals(LikeStatus.LIKE, state.likeStatus)
        assertEquals(listOf("A", "B"), h.historyRepository.recordPlayCalls)
        assertEquals(2, h.trackRepository.getSignedAudioUrlCalls.size)
        assertEquals("B", h.trackRepository.getSignedAudioUrlCalls.last().videoId)
        assertEquals(
            StreamSource("B", h.expectedSignedUrl),
            h.engine.played.last(),
        )
    }

    @Test
    fun `onSkipToPrevious loads the previous track and fetches its signed url`() = runTest {
        val h = harness()
        val queue = listOf(track("A"), track("B"), track("C"))
        h.controller.playTrack(queue[2], queue = queue, index = 2)

        h.callback.onSkipToPrevious()
        runCurrent()

        val state = h.controller.state.value
        assertEquals(queue[1], state.track)
        assertEquals(1, state.currentIndex)
        assertTrue(state.isPlaying)
        assertEquals(listOf("C", "B"), h.historyRepository.recordPlayCalls)
        assertEquals(2, h.trackRepository.getSignedAudioUrlCalls.size)
        assertEquals("B", h.trackRepository.getSignedAudioUrlCalls.last().videoId)
        assertEquals(
            StreamSource("B", h.expectedSignedUrl),
            h.engine.played.last(),
        )
    }

    @Test
    fun `a thumbs-up rating likes the current track`() = runTest {
        val h = harness()
        h.controller.playTrack(track("A"))

        h.callback.onSetRating(SessionRating.THUMB_UP)
        runCurrent()

        assertEquals(listOf("A" to true), h.trackRepository.setLikedCalls)
        assertEquals(LikeStatus.LIKE, h.controller.state.value.likeStatus)
        assertTrue(h.controller.state.value.track!!.isLiked)
    }

    @Test
    fun `a thumbs-down rating unlikes the current track`() = runTest {
        val h = harness()
        h.controller.playTrack(track("A", isLiked = true))

        h.callback.onSetRating(SessionRating.THUMB_DOWN)
        runCurrent()

        assertEquals(listOf("A" to false), h.trackRepository.setLikedCalls)
        assertEquals(LikeStatus.INDIFFERENT, h.controller.state.value.likeStatus)
        assertFalse(h.controller.state.value.track!!.isLiked)
    }

    @Test
    fun `a heart rating likes the current track`() = runTest {
        val h = harness()
        h.controller.playTrack(track("A"))

        h.callback.onSetRating(SessionRating.HEART)
        runCurrent()

        assertEquals(listOf("A" to true), h.trackRepository.setLikedCalls)
        assertEquals(LikeStatus.LIKE, h.controller.state.value.likeStatus)
    }

    @Test
    fun `a rating with no current track is ignored`() = runTest {
        val h = harness()

        h.callback.onSetRating(SessionRating.THUMB_UP)
        runCurrent()

        assertTrue(h.trackRepository.setLikedCalls.isEmpty())
        assertNull(h.controller.state.value.track)
        assertEquals(LikeStatus.INDIFFERENT, h.controller.state.value.likeStatus)
    }

    @Test
    fun `release delegates to the bridge`() = runTest {
        val h = harness()

        h.manager.release()

        assertEquals(1, h.bridge.releaseCount)
    }
}
