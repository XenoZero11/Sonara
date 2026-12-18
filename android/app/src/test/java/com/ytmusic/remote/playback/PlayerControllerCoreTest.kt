package com.ytmusic.remote.playback

import com.ytmusic.remote.data.model.LikeStatus
import com.ytmusic.remote.data.model.RepeatMode
import com.ytmusic.remote.data.model.StreamSource
import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.fake.FakeAudioFocusHandle
import com.ytmusic.remote.fake.FakeHistoryRepository
import com.ytmusic.remote.fake.FakePlaybackEngine
import com.ytmusic.remote.fake.FakeTrackRepository
import com.ytmusic.remote.presentation.nowplaying.FakePlaybackServiceLauncher
import kotlin.random.Random
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Core [PlayerController] behaviour: loading a track through a signed stream
 * URL, pause/resume/toggle, seeking, stopping, preference/state preservation,
 * generation-race protection and audio-focus reactions. Uses only in-memory
 * fakes and the JVM test coroutine scheduler.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlayerControllerCoreTest {

    private val engine = FakePlaybackEngine()
    private val player = ExoPlayerWrapper(engine)
    private val trackRepository = FakeTrackRepository()
    private val historyRepository = FakeHistoryRepository()
    private val focusHandle = FakeAudioFocusHandle()
    private val audioFocus = AudioFocusManager(focusHandle)
    private val launcher = FakePlaybackServiceLauncher()

    private fun TestScope.newController(): PlayerController = PlayerController(
        player = player,
        trackRepository = trackRepository,
        historyRepository = historyRepository,
        audioFocus = audioFocus,
        serviceLauncher = launcher,
        random = Random(0),
        scope = backgroundScope,
    )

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
    fun `playTrack success updates state and wires player service history focus`() = runTest {
        val controller = newController()
        val song = track("dQw4w9WgXcQ")

        val result = controller.playTrack(song)

        assertTrue(result.isSuccess)
        val state = controller.state.value
        assertEquals(song, state.track)
        assertEquals(listOf(song), state.queue)
        assertEquals(0, state.currentIndex)
        assertTrue(state.isPlaying)
        assertEquals(0L, state.positionMs)
        assertEquals(LikeStatus.INDIFFERENT, state.likeStatus)

        val expectedUrl = trackRepository.signedAudioUrl
        assertEquals(
            listOf(StreamSource(song.videoId, expectedUrl)),
            engine.played,
        )
        assertEquals(song.videoId, player.currentVideoId)
        assertEquals(1, launcher.starts)
        assertEquals(listOf(song.videoId), historyRepository.recordPlayCalls)
        assertTrue(audioFocus.hasFocus)
        assertEquals(1, focusHandle.requestCount)
        assertEquals(1f, engine.volumes.last(), 0.0001f)
    }

    @Test
    fun `playTrack with queue preserves queue index liked status and preferences`() = runTest {
        val controller = newController()
        val first = track("A")
        val liked = track("B", isLiked = true)

        val result = controller.playTrack(liked, queue = listOf(first, liked), index = 1)

        assertTrue(result.isSuccess)
        val state = controller.state.value
        assertEquals(liked, state.track)
        assertEquals(listOf(first, liked), state.queue)
        assertEquals(1, state.currentIndex)
        assertEquals(LikeStatus.LIKE, state.likeStatus)
        assertEquals(1f, state.volume)
        assertFalse(state.muted)
        assertFalse(state.shuffle)
        assertEquals(RepeatMode.NONE, state.repeatMode)
        assertEquals(liked.videoId, player.currentVideoId)
    }

    @Test
    fun `playTrack out of bounds index finds the track by video id`() = runTest {
        val controller = newController()
        val first = track("A")
        val second = track("B")

        val result = controller.playTrack(second, queue = listOf(first, second), index = 99)

        assertTrue(result.isSuccess)
        assertEquals(listOf(first, second), controller.state.value.queue)
        assertEquals(1, controller.state.value.currentIndex)
        assertEquals(second, controller.state.value.track)
    }

    @Test
    fun `playTrack empty queue falls back to the single track`() = runTest {
        val controller = newController()
        val song = track("A")

        val result = controller.playTrack(song, queue = emptyList(), index = 3)

        assertTrue(result.isSuccess)
        assertEquals(listOf(song), controller.state.value.queue)
        assertEquals(0, controller.state.value.currentIndex)
        assertEquals(song, controller.state.value.track)
    }

    @Test
    fun `playTrack signed url failure returns failure and does not touch playback`() = runTest {
        trackRepository.signedUrlResults["A"] =
            Result.failure(IllegalStateException("signing failed"))
        val controller = newController()
        val song = track("A")

        val result = controller.playTrack(song)

        assertTrue(result.isFailure)
        assertEquals("signing failed", result.exceptionOrNull()?.message)
        val state = controller.state.value
        assertEquals(song, state.track)
        assertFalse(state.isPlaying)
        assertEquals(0L, state.positionMs)
        assertTrue(engine.played.isEmpty())
        assertTrue(historyRepository.recordPlayCalls.isEmpty())
        assertEquals(0, launcher.starts)
        assertFalse(audioFocus.hasFocus)
        assertEquals(0, focusHandle.requestCount)
    }

    @Test
    fun `a stale playTrack success does not override the newer track`() = runTest {
        val gateA = CompletableDeferred<Result<String>>()
        trackRepository.signedUrlGates["A"] = gateA
        trackRepository.signedUrlResults["B"] = Result.success("https://signed.test/b.mp3")
        val controller = newController()
        runCurrent()

        val resultA = async { controller.playTrack(track("A")) }
        runCurrent()
        assertEquals(listOf("A"), trackRepository.getSignedAudioUrlCalls.map { it.videoId })

        val resultB = controller.playTrack(track("B"))
        assertTrue(resultB.isSuccess)
        assertEquals("B", controller.state.value.track?.videoId)
        assertEquals(
            listOf(StreamSource("B", "https://signed.test/b.mp3")),
            engine.played,
        )

        gateA.complete(Result.success("https://signed.test/a.mp3"))
        assertTrue(resultA.await().isSuccess)

        assertEquals("B", controller.state.value.track?.videoId)
        assertEquals(
            listOf(StreamSource("B", "https://signed.test/b.mp3")),
            engine.played,
        )
        assertEquals(listOf("B"), historyRepository.recordPlayCalls)
        assertEquals(1, launcher.starts)
        assertEquals(1, focusHandle.requestCount)
    }

    @Test
    fun `a stale playTrack failure is ignored and returns success`() = runTest {
        val gateA = CompletableDeferred<Result<String>>()
        trackRepository.signedUrlGates["A"] = gateA
        trackRepository.signedUrlResults["B"] = Result.success("https://signed.test/b.mp3")
        val controller = newController()
        runCurrent()

        val resultA = async { controller.playTrack(track("A")) }
        runCurrent()
        assertTrue(controller.playTrack(track("B")).isSuccess)

        gateA.complete(Result.failure(IllegalStateException("stale failure")))
        assertTrue(resultA.await().isSuccess)

        assertEquals("B", controller.state.value.track?.videoId)
        assertTrue(controller.state.value.isPlaying)
        assertEquals(
            listOf(StreamSource("B", "https://signed.test/b.mp3")),
            engine.played,
        )
        assertEquals(listOf("B"), historyRepository.recordPlayCalls)
        assertEquals(1, launcher.starts)
    }

    @Test
    fun `stop discards a pending signed url result`() = runTest {
        val gate = CompletableDeferred<Result<String>>()
        trackRepository.signedUrlGates["A"] = gate
        val controller = newController()
        runCurrent()

        val resultA = async { controller.playTrack(track("A")) }
        runCurrent()
        controller.stop()

        gate.complete(Result.success("https://signed.test/a.mp3"))
        assertTrue(resultA.await().isSuccess)

        val state = controller.state.value
        assertNull(state.track)
        assertFalse(state.isPlaying)
        assertTrue(engine.played.isEmpty())
        assertTrue(historyRepository.recordPlayCalls.isEmpty())
        assertEquals(0, launcher.starts)
    }

    @Test
    fun `pause pauses the player and keeps focus and service alive`() = runTest {
        val controller = newController()
        controller.playTrack(track("A"))

        controller.pause()

        assertFalse(controller.state.value.isPlaying)
        assertEquals(1, engine.pauseCalls)
        assertTrue(audioFocus.hasFocus)
        assertEquals(0, focusHandle.abandonCount)
        assertEquals(0, launcher.stops)
    }

    @Test
    fun `resume after pause does not refetch the signed url or record history again`() = runTest {
        val controller = newController()
        controller.playTrack(track("A"))
        controller.pause()

        val result = controller.resume()

        assertTrue(result.isSuccess)
        assertTrue(controller.state.value.isPlaying)
        assertEquals(1, engine.resumeCalls)
        assertEquals(1, trackRepository.getSignedAudioUrlCalls.size)
        assertEquals(listOf("A"), historyRepository.recordPlayCalls)
        assertEquals(1, engine.played.size)
        assertEquals(2, launcher.starts)
        assertEquals(2, focusHandle.requestCount)
        assertTrue(audioFocus.hasFocus)
    }

    @Test
    fun `resume without a loaded track fails without touching playback`() = runTest {
        val controller = newController()

        val result = controller.resume()

        assertTrue(result.isFailure)
        assertEquals("No track loaded", result.exceptionOrNull()?.message)
        assertEquals(0, engine.resumeCalls)
        assertEquals(0, launcher.starts)
        assertTrue(historyRepository.recordPlayCalls.isEmpty())
    }

    @Test
    fun `resume fails when the player source does not match the current track`() = runTest {
        val controller = newController()
        controller.playTrack(track("A"))
        player.stop()

        val result = controller.resume()

        assertTrue(result.isFailure)
        assertEquals("No audio source loaded", result.exceptionOrNull()?.message)
        assertEquals(0, engine.resumeCalls)
        assertEquals(1, launcher.starts)
        assertEquals(listOf("A"), historyRepository.recordPlayCalls)
    }

    @Test
    fun `togglePlayPause pauses when playing and resumes when paused`() = runTest {
        val controller = newController()
        assertTrue(controller.togglePlayPause().isFailure)

        controller.playTrack(track("A"))

        assertTrue(controller.togglePlayPause().isSuccess)
        assertFalse(controller.state.value.isPlaying)
        assertEquals(1, engine.pauseCalls)

        assertTrue(controller.togglePlayPause().isSuccess)
        assertTrue(controller.state.value.isPlaying)
        assertEquals(1, engine.resumeCalls)
        assertEquals(listOf("A"), historyRepository.recordPlayCalls)
        assertEquals(1, trackRepository.getSignedAudioUrlCalls.size)
    }

    @Test
    fun `seekTo clamps to the reported duration and non negative`() = runTest {
        val controller = newController()
        controller.playTrack(track("A"))
        engine.simulatedDurationMs = 100_000L

        controller.seekTo(150_000L)

        assertEquals(100_000L, engine.seeks.last())
        assertEquals(100_000L, controller.state.value.positionMs)

        controller.seekTo(-500L)

        assertEquals(0L, engine.seeks.last())
        assertEquals(0L, controller.state.value.positionMs)
    }

    @Test
    fun `seekTo only clamps below zero when duration is unknown`() = runTest {
        val controller = newController()
        controller.playTrack(track("A"))
        engine.simulatedDurationMs = 0L

        controller.seekTo(55_000L)
        assertEquals(55_000L, engine.seeks.last())
        assertEquals(55_000L, controller.state.value.positionMs)

        controller.seekTo(-1L)
        assertEquals(0L, engine.seeks.last())
        assertEquals(0L, controller.state.value.positionMs)
    }

    @Test
    fun `stop clears playback state and releases player service and focus`() = runTest {
        val controller = newController()
        val liked = track("A", isLiked = true)
        controller.playTrack(liked, queue = listOf(liked, track("B")), index = 0)
        engine.simulatedDurationMs = 100_000L
        controller.seekTo(30_000L)

        controller.stop()

        val state = controller.state.value
        assertNull(state.track)
        assertTrue(state.queue.isEmpty())
        assertEquals(0, state.currentIndex)
        assertFalse(state.isPlaying)
        assertEquals(0L, state.positionMs)
        assertEquals(LikeStatus.INDIFFERENT, state.likeStatus)
        assertFalse(state.shuffle)
        assertEquals(RepeatMode.NONE, state.repeatMode)
        assertEquals(1f, state.volume)
        assertFalse(state.muted)

        assertEquals(1, engine.stopCalls)
        assertNull(player.currentSource)
        assertNull(player.currentVideoId)
        assertEquals(1, launcher.stops)
        assertEquals(1, focusHandle.abandonCount)
        assertFalse(audioFocus.hasFocus)
    }

    @Test
    fun `focus loss pauses local playback`() = runTest {
        val controller = newController()
        runCurrent()
        controller.playTrack(track("A"))
        assertTrue(controller.state.value.isPlaying)

        focusHandle.emit(AudioFocusEvent.LOSS_TRANSIENT)
        runCurrent()

        assertFalse(controller.state.value.isPlaying)
        assertEquals(1, engine.pauseCalls)
    }

    @Test
    fun `focus loss emitted before the dispatcher runs still pauses playback`() = runTest {
        val controller = newController()
        controller.playTrack(track("A"))
        assertTrue(controller.state.value.isPlaying)

        focusHandle.emit(AudioFocusEvent.LOSS_TRANSIENT)
        runCurrent()

        assertFalse(controller.state.value.isPlaying)
        assertEquals(1, engine.pauseCalls)
    }

    @Test
    fun `duck lowers volume to a fifth and gain restores it`() = runTest {
        val controller = newController()
        runCurrent()
        controller.playTrack(track("A"))

        focusHandle.emit(AudioFocusEvent.CAN_DUCK)
        runCurrent()

        assertTrue(audioFocus.isDucked.value)
        assertEquals(0.2f, engine.volumes.last(), 0.0001f)

        focusHandle.emit(AudioFocusEvent.GAIN)
        runCurrent()

        assertFalse(audioFocus.isDucked.value)
        assertEquals(1f, engine.volumes.last(), 0.0001f)
    }
}
