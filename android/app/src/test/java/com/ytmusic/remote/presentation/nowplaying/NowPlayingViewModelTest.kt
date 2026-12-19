package com.ytmusic.remote.presentation.nowplaying

import com.ytmusic.remote.data.model.LikeStatus
import com.ytmusic.remote.data.model.RepeatMode
import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.fake.FakeAudioFocusHandle
import com.ytmusic.remote.fake.FakeHistoryRepository
import com.ytmusic.remote.fake.FakePlaybackEngine
import com.ytmusic.remote.fake.FakeTrackRepository
import com.ytmusic.remote.playback.AudioFocusManager
import com.ytmusic.remote.playback.ExoPlayerWrapper
import com.ytmusic.remote.playback.PlayerController
import com.ytmusic.remote.util.MainDispatcherRule
import kotlin.random.Random
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * State and intent handling of [NowPlayingViewModel]. The controller is the
 * real one wired to in-memory fakes; because its application-scope ticker
 * runs forever, tests drive virtual time with `runCurrent()` /
 * `advanceTimeBy(...)` and never call `advanceUntilIdle()`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NowPlayingViewModelTest {

    @get:Rule
    val mainRule = MainDispatcherRule()

    private val engine = FakePlaybackEngine()
    private val player = ExoPlayerWrapper(engine)
    private val trackRepository = FakeTrackRepository()
    private val historyRepository = FakeHistoryRepository()
    private val focusHandle = FakeAudioFocusHandle()
    private val audioFocus = AudioFocusManager(focusHandle)
    private val launcher = FakePlaybackServiceLauncher()

    private val track = Track(
        videoId = "dQw4w9WgXcQ",
        title = "Never Gonna Give You Up",
        artist = "Rick Astley",
        album = "Whenever You Need Somebody",
        durationMs = 212_000L,
        thumbnailUrl = "https://i.ytimg.com/vi/dQw4w9WgXcQ/hq.jpg",
    )
    private val secondTrack = Track(
        videoId = "abc12345678",
        title = "Second Song",
        artist = "Some Artist",
        album = null,
        durationMs = 180_000L,
    )
    private val queue = listOf(track, secondTrack)

    private fun TestScope.newController(): PlayerController = PlayerController(
        player = player,
        trackRepository = trackRepository,
        historyRepository = historyRepository,
        audioFocus = audioFocus,
        serviceLauncher = launcher,
        random = Random(0),
        scope = backgroundScope,
    )

    private fun TestScope.setup(): Pair<PlayerController, NowPlayingViewModel> {
        val controller = newController()
        val viewModel = NowPlayingViewModel(controller)
        runCurrent()
        return controller to viewModel
    }

    @Test
    fun `initial state is empty defaults`() = runTest {
        val (_, vm) = setup()

        val state = vm.uiState.value
        assertNull(state.track)
        assertFalse(state.hasTrack)
        assertFalse(state.isPlaying)
        assertEquals(0L, state.positionMs)
        assertEquals(0L, state.durationMs)
        assertEquals(1f, state.volume, 0.0001f)
        assertFalse(state.muted)
        assertFalse(state.shuffle)
        assertEquals(RepeatMode.NONE, state.repeatMode)
        assertEquals(LikeStatus.INDIFFERENT, state.likeStatus)
        assertTrue(state.queue.isEmpty())
        assertEquals(0, state.currentIndex)
        assertNull(state.error)
        assertEquals(0f, state.progress, 0.0001f)
    }

    @Test
    fun `played track maps snapshot into ui state`() = runTest {
        val (controller, vm) = setup()

        controller.playTrack(track, queue, 0)
        runCurrent()

        val state = vm.uiState.value
        assertEquals(track, state.track)
        assertTrue(state.hasTrack)
        assertTrue(state.isPlaying)
        assertEquals(0L, state.positionMs)
        assertEquals(212_000L, state.durationMs)
        assertEquals(queue, state.queue)
        assertEquals(0, state.currentIndex)
        assertEquals(LikeStatus.INDIFFERENT, state.likeStatus)
        assertEquals(1f, state.volume, 0.0001f)
        assertNull(state.error)
    }

    @Test
    fun `liked track maps to LIKE like status`() = runTest {
        val liked = secondTrack.copy(isLiked = true)
        val likedQueue = listOf(track, liked)
        val (controller, vm) = setup()

        controller.playTrack(liked, likedQueue, 1)
        runCurrent()

        val state = vm.uiState.value
        assertEquals(liked, state.track)
        assertEquals(1, state.currentIndex)
        assertEquals(LikeStatus.LIKE, state.likeStatus)
        assertEquals(180_000L, state.durationMs)
    }

    @Test
    fun `ticker refreshes position and scrub overrides it until finished`() = runTest {
        val (controller, vm) = setup()
        controller.playTrack(track, queue, 0)
        runCurrent()

        engine.simulatedPositionMs = 1_200L
        advanceTimeBy(500L)
        runCurrent()
        assertEquals(1_200L, vm.uiState.value.positionMs)

        vm.onSeek(5_000L)
        runCurrent()
        assertEquals(5_000L, vm.uiState.value.positionMs)

        engine.simulatedPositionMs = 1_500L
        advanceTimeBy(500L)
        runCurrent()
        assertEquals(1_500L, controller.state.value.positionMs)
        assertEquals(5_000L, vm.uiState.value.positionMs)
    }

    @Test
    fun `play and pause clicks toggle the controller`() = runTest {
        val (controller, vm) = setup()
        controller.playTrack(track, queue, 0)
        runCurrent()
        assertTrue(vm.uiState.value.isPlaying)

        vm.onPauseClick()
        runCurrent()
        assertFalse(controller.state.value.isPlaying)
        assertFalse(vm.uiState.value.isPlaying)
        assertNull(vm.uiState.value.error)
        assertTrue(engine.pauseCalls >= 1)

        vm.onPlayClick()
        runCurrent()
        assertTrue(controller.state.value.isPlaying)
        assertTrue(vm.uiState.value.isPlaying)
        assertNull(vm.uiState.value.error)
        assertTrue(engine.resumeCalls >= 1)
    }

    @Test
    fun `play click without a track surfaces the controller failure`() = runTest {
        val (_, vm) = setup()

        vm.onPlayClick()
        runCurrent()

        // PlayerController.resume() fails with message "No track loaded"; the
        // ViewModel prefers the failure message over PLAYBACK_FAILED.
        assertEquals("No track loaded", vm.uiState.value.error)
        assertFalse(vm.uiState.value.isPlaying)
    }

    @Test
    fun `playback failure without a message uses PLAYBACK_FAILED`() = runTest {
        val (controller, vm) = setup()
        trackRepository.signedUrlResults[secondTrack.videoId] =
            Result.failure(IllegalStateException())
        controller.playTrack(track, queue, 0)
        runCurrent()

        vm.onNextClick()
        runCurrent()

        assertEquals(NowPlayingViewModel.PLAYBACK_FAILED, vm.uiState.value.error)
    }

    @Test
    fun `next and previous clicks change the current track`() = runTest {
        val (controller, vm) = setup()
        controller.playTrack(track, queue, 0)
        runCurrent()

        vm.onNextClick()
        runCurrent()
        assertEquals(secondTrack, controller.state.value.track)
        assertEquals(1, controller.state.value.currentIndex)
        assertEquals(secondTrack, vm.uiState.value.track)
        assertEquals(1, vm.uiState.value.currentIndex)
        assertNull(vm.uiState.value.error)
        assertEquals(secondTrack.videoId, engine.played.last().videoId)

        vm.onPreviousClick()
        runCurrent()
        assertEquals(track, controller.state.value.track)
        assertEquals(0, controller.state.value.currentIndex)
        assertEquals(track, vm.uiState.value.track)
        assertEquals(0, vm.uiState.value.currentIndex)
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `next click signed url failure surfaces the error and stops playback`() = runTest {
        val (controller, vm) = setup()
        trackRepository.signedUrlResults[secondTrack.videoId] =
            Result.failure(IllegalStateException("Signed URL unavailable"))
        controller.playTrack(track, queue, 0)
        runCurrent()

        vm.onNextClick()
        runCurrent()

        assertEquals("Signed URL unavailable", vm.uiState.value.error)
        assertEquals(secondTrack, controller.state.value.track)
        assertFalse(controller.state.value.isPlaying)
        assertFalse(vm.uiState.value.isPlaying)
    }

    @Test
    fun `seek only updates displayed position without calling controller seek`() = runTest {
        val (controller, vm) = setup()
        controller.playTrack(track, queue, 0)
        runCurrent()

        vm.onSeek(5_000L)
        runCurrent()

        assertTrue(engine.seeks.isEmpty())
        assertEquals(0L, controller.state.value.positionMs)
        assertEquals(5_000L, vm.uiState.value.positionMs)
    }

    @Test
    fun `seek finished calls controller seek and clears scrub`() = runTest {
        val (controller, vm) = setup()
        controller.playTrack(track, queue, 0)
        runCurrent()
        vm.onSeek(5_000L)
        runCurrent()

        vm.onSeekFinished(5_000L)
        runCurrent()

        assertEquals(listOf(5_000L), engine.seeks)
        assertEquals(5_000L, controller.state.value.positionMs)
        assertEquals(5_000L, vm.uiState.value.positionMs)

        // Scrub is cleared: the next ticker frame wins again.
        engine.simulatedPositionMs = 6_000L
        advanceTimeBy(500L)
        runCurrent()
        assertEquals(6_000L, vm.uiState.value.positionMs)
    }

    @Test
    fun `seek is clamped between zero and track duration`() = runTest {
        val (controller, vm) = setup()
        controller.playTrack(track, queue, 0)
        runCurrent()

        vm.onSeek(-500L)
        runCurrent()
        assertEquals(0L, vm.uiState.value.positionMs)

        vm.onSeek(999_999L)
        runCurrent()
        assertEquals(212_000L, vm.uiState.value.positionMs)

        vm.onSeekFinished(999_999L)
        runCurrent()
        assertEquals(listOf(212_000L), engine.seeks)
        assertEquals(212_000L, controller.state.value.positionMs)
        assertEquals(212_000L, vm.uiState.value.positionMs)
    }

    @Test
    fun `volume change updates controller volume and clamps to zero and one`() = runTest {
        val (controller, vm) = setup()
        controller.playTrack(track, queue, 0)
        runCurrent()

        vm.onVolumeChange(0.4f)
        runCurrent()
        assertEquals(0.4f, controller.state.value.volume, 0.0001f)
        assertEquals(0.4f, vm.uiState.value.volume, 0.0001f)

        vm.onVolumeChangeFinished(-1f)
        runCurrent()
        assertEquals(0f, controller.state.value.volume, 0.0001f)
        assertEquals(0f, vm.uiState.value.volume, 0.0001f)

        vm.onVolumeChangeFinished(2f)
        runCurrent()
        assertEquals(1f, controller.state.value.volume, 0.0001f)
        assertEquals(1f, vm.uiState.value.volume, 0.0001f)
    }

    @Test
    fun `mute click toggles controller muted`() = runTest {
        val (controller, vm) = setup()

        vm.onMuteClick()
        runCurrent()
        assertTrue(controller.state.value.muted)
        assertTrue(vm.uiState.value.muted)

        vm.onMuteClick()
        runCurrent()
        assertFalse(controller.state.value.muted)
        assertFalse(vm.uiState.value.muted)
    }

    @Test
    fun `shuffle click toggles controller shuffle and queue`() = runTest {
        val (controller, vm) = setup()
        controller.playTrack(track, queue, 0)
        runCurrent()

        vm.onShuffleClick()
        runCurrent()
        assertTrue(controller.state.value.shuffle)
        assertTrue(vm.uiState.value.shuffle)
        assertEquals(track, controller.state.value.queue.first())
        assertEquals(0, controller.state.value.currentIndex)

        vm.onShuffleClick()
        runCurrent()
        assertFalse(controller.state.value.shuffle)
        assertFalse(vm.uiState.value.shuffle)
        assertEquals(queue, controller.state.value.queue)
        assertEquals(0, controller.state.value.currentIndex)
    }

    @Test
    fun `repeat click cycles NONE to ALL to ONE to NONE`() = runTest {
        val (controller, vm) = setup()

        assertEquals(RepeatMode.NONE, vm.uiState.value.repeatMode)
        vm.onRepeatClick()
        runCurrent()
        assertEquals(RepeatMode.ALL, controller.state.value.repeatMode)
        assertEquals(RepeatMode.ALL, vm.uiState.value.repeatMode)

        vm.onRepeatClick()
        runCurrent()
        assertEquals(RepeatMode.ONE, controller.state.value.repeatMode)
        assertEquals(RepeatMode.ONE, vm.uiState.value.repeatMode)

        vm.onRepeatClick()
        runCurrent()
        assertEquals(RepeatMode.NONE, controller.state.value.repeatMode)
        assertEquals(RepeatMode.NONE, vm.uiState.value.repeatMode)
    }

    @Test
    fun `like click marks the track liked`() = runTest {
        val (controller, vm) = setup()
        controller.playTrack(track, queue, 0)
        runCurrent()

        vm.onLikeClick()
        runCurrent()

        assertEquals(listOf(track.videoId to true), trackRepository.setLikedCalls)
        assertEquals(LikeStatus.LIKE, controller.state.value.likeStatus)
        assertEquals(LikeStatus.LIKE, vm.uiState.value.likeStatus)
        assertTrue(controller.state.value.track?.isLiked == true)
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `like click failure uses LIKE_FAILED and keeps state unchanged`() = runTest {
        val (controller, vm) = setup()
        trackRepository.setLikedFailure = IllegalStateException()
        controller.playTrack(track, queue, 0)
        runCurrent()

        vm.onLikeClick()
        runCurrent()

        assertEquals(listOf(track.videoId to true), trackRepository.setLikedCalls)
        assertEquals(NowPlayingViewModel.LIKE_FAILED, vm.uiState.value.error)
        assertEquals(LikeStatus.INDIFFERENT, controller.state.value.likeStatus)
        assertEquals(LikeStatus.INDIFFERENT, vm.uiState.value.likeStatus)
        assertEquals(track, vm.uiState.value.track)
    }

    @Test
    fun `queue track click plays the track at that index`() = runTest {
        val (controller, vm) = setup()
        controller.playTrack(track, queue, 0)
        runCurrent()

        vm.onQueueTrackClick(1)
        runCurrent()

        assertEquals(secondTrack, controller.state.value.track)
        assertEquals(1, controller.state.value.currentIndex)
        assertEquals(secondTrack, vm.uiState.value.track)
        assertEquals(1, vm.uiState.value.currentIndex)
        assertEquals(secondTrack.videoId, engine.played.last().videoId)
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `queue track click with invalid index surfaces error without crashing`() = runTest {
        val (controller, vm) = setup()
        controller.playTrack(track, queue, 0)
        runCurrent()

        vm.onQueueTrackClick(99)
        runCurrent()

        assertEquals(track, controller.state.value.track)
        assertEquals(0, controller.state.value.currentIndex)
        assertEquals("Invalid queue index: 99", vm.uiState.value.error)
    }

    @Test
    fun `success clears a previous error`() = runTest {
        val (controller, vm) = setup()
        trackRepository.signedUrlResults[secondTrack.videoId] =
            Result.failure(IllegalStateException("nope"))
        controller.playTrack(track, queue, 0)
        runCurrent()

        vm.onNextClick()
        runCurrent()
        assertEquals("nope", vm.uiState.value.error)

        trackRepository.signedUrlResults.remove(secondTrack.videoId)
        vm.onQueueTrackClick(0)
        runCurrent()

        assertNull(vm.uiState.value.error)
        assertEquals(track, controller.state.value.track)
        assertEquals(0, controller.state.value.currentIndex)
    }

    @Test
    fun `error dismissed clears the error`() = runTest {
        val (controller, vm) = setup()
        trackRepository.signedUrlResults[secondTrack.videoId] =
            Result.failure(IllegalStateException("nope"))
        controller.playTrack(track, queue, 0)
        runCurrent()
        vm.onNextClick()
        runCurrent()
        assertEquals("nope", vm.uiState.value.error)

        vm.onErrorDismissed()
        runCurrent()

        assertNull(vm.uiState.value.error)
        assertEquals(secondTrack, vm.uiState.value.track)
    }
}
