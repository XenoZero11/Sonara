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
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Queue, shuffle/repeat, like, volume, ended and position-ticker behaviour of
 * [PlayerController]. Uses only in-memory fakes and the JVM test scheduler.
 *
 * Note: [PlayerController] runs a forever ticker on its application scope, so
 * these tests drive virtual time with `runCurrent()`/`advanceTimeBy(...)` and
 * never call `advanceUntilIdle()`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlayerControllerQueueTest {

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

    private fun threeTracks(): List<Track> = listOf(track("A"), track("B"), track("C"))

    private fun fiveTracks(): List<Track> = listOf(
        track("A"),
        track("B"),
        track("C"),
        track("D"),
        track("E"),
    )

    private val expectedSignedUrl: String
        get() = trackRepository.signedAudioUrl

    // --- next / previous ---

    @Test
    fun `next advances forward and records history`() = runTest {
        val controller = newController()
        runCurrent()
        val queue = listOf(track("A"), track("B", isLiked = true), track("C"))
        controller.playTrack(queue[0], queue = queue, index = 0)

        val result = controller.next()

        assertTrue(result.isSuccess)
        val state = controller.state.value
        assertEquals(queue[1], state.track)
        assertEquals(1, state.currentIndex)
        assertEquals(queue, state.queue)
        assertEquals(LikeStatus.LIKE, state.likeStatus)
        assertTrue(state.isPlaying)
        assertEquals(0L, state.positionMs)
        assertEquals(listOf("A", "B"), historyRepository.recordPlayCalls)
        assertEquals(
            listOf(
                StreamSource("A", expectedSignedUrl),
                StreamSource("B", expectedSignedUrl),
            ),
            engine.played,
        )
        assertEquals("B", player.currentVideoId)
        assertEquals(2, launcher.starts)
        assertEquals(2, focusHandle.requestCount)
    }

    @Test
    fun `previous moves backward and records history`() = runTest {
        val controller = newController()
        runCurrent()
        val queue = threeTracks()
        controller.playTrack(queue[2], queue = queue, index = 2)

        val result = controller.previous()

        assertTrue(result.isSuccess)
        val state = controller.state.value
        assertEquals(queue[1], state.track)
        assertEquals(1, state.currentIndex)
        assertEquals(queue, state.queue)
        assertTrue(state.isPlaying)
        assertEquals(0L, state.positionMs)
        assertEquals(listOf("C", "B"), historyRepository.recordPlayCalls)
        assertEquals(StreamSource("B", expectedSignedUrl), engine.played.last())
        assertEquals("B", player.currentVideoId)
        assertEquals(2, launcher.starts)
    }

    @Test
    fun `previous at index zero seeks to start without reloading or recording history`() = runTest {
        val controller = newController()
        runCurrent()
        val queue = threeTracks()
        controller.playTrack(queue[0], queue = queue, index = 0)
        engine.simulatedDurationMs = 180_000L
        controller.seekTo(10_000L)

        val result = controller.previous()

        assertTrue(result.isSuccess)
        val state = controller.state.value
        assertEquals(queue[0], state.track)
        assertEquals(0, state.currentIndex)
        assertTrue(state.isPlaying)
        assertEquals(0L, state.positionMs)
        assertEquals(0L, engine.seeks.last())
        assertEquals(1, engine.played.size)
        assertEquals(1, trackRepository.getSignedAudioUrlCalls.size)
        assertEquals(listOf("A"), historyRepository.recordPlayCalls)
    }

    @Test
    fun `previous at index zero with repeat all wraps to the last track`() = runTest {
        val controller = newController()
        runCurrent()
        val queue = threeTracks()
        controller.playTrack(queue[0], queue = queue, index = 0)
        controller.setRepeat(RepeatMode.ALL)

        val result = controller.previous()

        assertTrue(result.isSuccess)
        val state = controller.state.value
        assertEquals(queue[2], state.track)
        assertEquals(2, state.currentIndex)
        assertTrue(state.isPlaying)
        assertEquals(listOf("A", "C"), historyRepository.recordPlayCalls)
        assertEquals(StreamSource("C", expectedSignedUrl), engine.played.last())
        assertEquals(2, trackRepository.getSignedAudioUrlCalls.size)
    }

    @Test
    fun `previous at index zero with repeat all and a single track restarts without reload`() = runTest {
        val controller = newController()
        runCurrent()
        val song = track("A")
        controller.playTrack(song)
        controller.setRepeat(RepeatMode.ALL)
        engine.simulatedDurationMs = 180_000L
        controller.seekTo(10_000L)

        val result = controller.previous()

        assertTrue(result.isSuccess)
        val state = controller.state.value
        assertEquals(song, state.track)
        assertEquals(0, state.currentIndex)
        assertTrue(state.isPlaying)
        assertEquals(0L, state.positionMs)
        assertEquals(0L, engine.seeks.last())
        assertEquals(1, engine.played.size)
        assertEquals(1, trackRepository.getSignedAudioUrlCalls.size)
        assertEquals(listOf("A"), historyRepository.recordPlayCalls)
    }

    @Test
    fun `next at the last track is a no-op for repeat none`() = runTest {
        val controller = newController()
        runCurrent()
        val queue = threeTracks()
        controller.playTrack(queue[2], queue = queue, index = 2)

        val result = controller.next()

        assertTrue(result.isSuccess)
        val state = controller.state.value
        assertEquals(queue[2], state.track)
        assertEquals(2, state.currentIndex)
        assertTrue(state.isPlaying)
        assertEquals(1, engine.played.size)
        assertEquals(1, trackRepository.getSignedAudioUrlCalls.size)
        assertEquals(listOf("C"), historyRepository.recordPlayCalls)
        assertEquals(1, launcher.starts)
    }

    @Test
    fun `next at the last track wraps for repeat all`() = runTest {
        val controller = newController()
        runCurrent()
        val queue = threeTracks()
        controller.playTrack(queue[2], queue = queue, index = 2)
        controller.setRepeat(RepeatMode.ALL)

        val result = controller.next()

        assertTrue(result.isSuccess)
        val state = controller.state.value
        assertEquals(queue[0], state.track)
        assertEquals(0, state.currentIndex)
        assertEquals(queue, state.queue)
        assertTrue(state.isPlaying)
        assertEquals(listOf("C", "A"), historyRepository.recordPlayCalls)
        assertEquals(StreamSource("A", expectedSignedUrl), engine.played.last())
        assertEquals(2, trackRepository.getSignedAudioUrlCalls.size)
    }

    @Test
    fun `manual next still advances in repeat one but stops at the last track`() = runTest {
        val controller = newController()
        runCurrent()
        val queue = threeTracks()
        controller.playTrack(queue[0], queue = queue, index = 0)
        controller.setRepeat(RepeatMode.ONE)

        assertTrue(controller.next().isSuccess)
        assertEquals(queue[1], controller.state.value.track)
        assertEquals(1, controller.state.value.currentIndex)
        assertEquals(RepeatMode.ONE, controller.state.value.repeatMode)

        assertTrue(controller.next().isSuccess)
        assertEquals(queue[2], controller.state.value.track)
        assertEquals(2, controller.state.value.currentIndex)
        assertEquals(listOf("A", "B", "C"), historyRepository.recordPlayCalls)

        assertTrue(controller.next().isSuccess)
        assertEquals(queue[2], controller.state.value.track)
        assertEquals(2, controller.state.value.currentIndex)
        assertTrue(controller.state.value.isPlaying)
        assertEquals(3, engine.played.size)
        assertEquals(listOf("A", "B", "C"), historyRepository.recordPlayCalls)
    }

    @Test
    fun `next and previous without a track are no-op successes`() = runTest {
        val controller = newController()
        runCurrent()

        assertTrue(controller.next().isSuccess)
        assertTrue(controller.previous().isSuccess)

        val state = controller.state.value
        assertNull(state.track)
        assertTrue(state.queue.isEmpty())
        assertTrue(engine.played.isEmpty())
        assertTrue(historyRepository.recordPlayCalls.isEmpty())
        assertTrue(engine.seeks.isEmpty())
    }

    // --- playAt ---

    @Test
    fun `playAt loads the chosen queue index and records history`() = runTest {
        val controller = newController()
        runCurrent()
        val queue = listOf(track("A"), track("B"), track("C", isLiked = true))
        controller.playTrack(queue[0], queue = queue, index = 0)

        val result = controller.playAt(2)

        assertTrue(result.isSuccess)
        val state = controller.state.value
        assertEquals(queue[2], state.track)
        assertEquals(2, state.currentIndex)
        assertEquals(queue, state.queue)
        assertEquals(LikeStatus.LIKE, state.likeStatus)
        assertTrue(state.isPlaying)
        assertEquals(0L, state.positionMs)
        assertEquals(listOf("A", "C"), historyRepository.recordPlayCalls)
        assertEquals(StreamSource("C", expectedSignedUrl), engine.played.last())
        assertEquals(2, trackRepository.getSignedAudioUrlCalls.size)
        assertEquals(2, launcher.starts)
    }

    @Test
    fun `playAt invalid index fails without side effects`() = runTest {
        val controller = newController()
        runCurrent()

        assertTrue(controller.playAt(0).isFailure)
        assertNull(controller.state.value.track)
        assertTrue(engine.played.isEmpty())
        assertTrue(historyRepository.recordPlayCalls.isEmpty())

        val queue = listOf(track("A"), track("B"))
        controller.playTrack(queue[0], queue = queue, index = 0)
        val before = controller.state.value
        val playedBefore = engine.played.toList()
        val historyBefore = historyRepository.recordPlayCalls.toList()
        val signedBefore = trackRepository.getSignedAudioUrlCalls.size
        val launcherBefore = launcher.starts
        val focusBefore = focusHandle.requestCount

        assertTrue(controller.playAt(-1).isFailure)
        assertTrue(controller.playAt(2).isFailure)

        assertEquals(before, controller.state.value)
        assertEquals(playedBefore, engine.played)
        assertEquals(historyBefore, historyRepository.recordPlayCalls)
        assertEquals(signedBefore, trackRepository.getSignedAudioUrlCalls.size)
        assertEquals(launcherBefore, launcher.starts)
        assertEquals(focusBefore, focusHandle.requestCount)
        assertTrue(engine.seeks.isEmpty())
        assertEquals(0, engine.pauseCalls)
        assertEquals(0, engine.resumeCalls)
    }

    @Test
    fun `a stale next signed url result does not override a newer playAt`() = runTest {
        val controller = newController()
        runCurrent()
        val queue = threeTracks()
        controller.playTrack(queue[0], queue = queue, index = 0)
        val gateB = CompletableDeferred<Result<String>>()
        trackRepository.signedUrlGates["B"] = gateB

        val nextResult = async { controller.next() }
        runCurrent()
        assertEquals("B", controller.state.value.track?.videoId)
        assertEquals(1, controller.state.value.currentIndex)
        assertEquals(queue, controller.state.value.queue)
        assertFalse(controller.state.value.isPlaying)

        val playC = controller.playAt(2)
        assertTrue(playC.isSuccess)
        assertEquals("C", controller.state.value.track?.videoId)
        assertEquals(2, controller.state.value.currentIndex)

        gateB.complete(Result.success("https://signed.test/b.mp3"))
        assertTrue(nextResult.await().isSuccess)

        val state = controller.state.value
        assertEquals("C", state.track?.videoId)
        assertEquals(2, state.currentIndex)
        assertTrue(state.isPlaying)
        assertEquals(StreamSource("C", expectedSignedUrl), engine.played.last())
        assertEquals(2, engine.played.size)
        assertEquals(listOf("A", "C"), historyRepository.recordPlayCalls)
        assertEquals(2, launcher.starts)
        assertEquals(2, focusHandle.requestCount)
    }

    // --- shuffle ---

    @Test
    fun `setShuffle true keeps current first shuffles rest and does not restart playback`() = runTest {
        val controller = newController()
        runCurrent()
        val original = fiveTracks()
        controller.playTrack(original[0], queue = original, index = 0)
        val playedBefore = engine.played.toList()
        val historyBefore = historyRepository.recordPlayCalls.toList()
        val signedBefore = trackRepository.getSignedAudioUrlCalls.size

        controller.setShuffle(true)

        val state = controller.state.value
        assertTrue(state.shuffle)
        assertEquals(original[0], state.track)
        assertEquals(0, state.currentIndex)
        val expectedRest = original.drop(1).shuffled(Random(0))
        assertNotEquals(original.drop(1), expectedRest)
        assertEquals(listOf(original[0]) + expectedRest, state.queue)
        assertEquals(playedBefore, engine.played)
        assertEquals(historyBefore, historyRepository.recordPlayCalls)
        assertEquals(signedBefore, trackRepository.getSignedAudioUrlCalls.size)
        assertEquals(0, engine.pauseCalls)
        assertEquals(1, launcher.starts)
        assertEquals(1, focusHandle.requestCount)
        assertTrue(state.isPlaying)

        // Calling true again does not reshuffle or overwrite the saved original.
        controller.setShuffle(true)
        assertEquals(listOf(original[0]) + expectedRest, controller.state.value.queue)

        controller.setShuffle(false)
        assertEquals(original, controller.state.value.queue)
        assertEquals(0, controller.state.value.currentIndex)
        assertFalse(controller.state.value.shuffle)
        assertEquals(playedBefore, engine.played)
        assertEquals(historyBefore, historyRepository.recordPlayCalls)
    }

    @Test
    fun `setShuffle false restores original order at the current track index without restarting`() = runTest {
        val controller = newController()
        runCurrent()
        val original = fiveTracks()
        controller.playTrack(original[0], queue = original, index = 0)
        controller.setShuffle(true)

        assertTrue(controller.next().isSuccess)
        val current = controller.state.value.track!!
        assertEquals(1, controller.state.value.currentIndex)
        assertEquals(controller.state.value.queue[1], current)
        val playedAfterNext = engine.played.toList()
        val historyAfterNext = historyRepository.recordPlayCalls.toList()
        val signedAfterNext = trackRepository.getSignedAudioUrlCalls.size

        controller.setShuffle(false)

        val state = controller.state.value
        assertFalse(state.shuffle)
        assertEquals(original, state.queue)
        assertEquals(
            original.indexOfFirst { it.videoId == current.videoId },
            state.currentIndex,
        )
        assertEquals(current, state.track)
        assertTrue(state.isPlaying)
        assertEquals(playedAfterNext, engine.played)
        assertEquals(historyAfterNext, historyRepository.recordPlayCalls)
        assertEquals(signedAfterNext, trackRepository.getSignedAudioUrlCalls.size)
        assertEquals(0, engine.pauseCalls)
    }

    @Test
    fun `playTrack while shuffle is active shuffles the rest and keeps the original queue`() = runTest {
        val controller = newController()
        runCurrent()
        controller.setShuffle(true)
        assertTrue(controller.state.value.shuffle)
        assertNull(controller.state.value.track)

        val incoming = fiveTracks()
        val selected = incoming[2]
        val result = controller.playTrack(selected, queue = incoming, index = 2)

        assertTrue(result.isSuccess)
        val rest = incoming.filterIndexed { index, _ -> index != 2 }
        val expectedQueue = listOf(selected) + rest.shuffled(Random(0))
        assertNotEquals(rest, expectedQueue.drop(1))
        val state = controller.state.value
        assertTrue(state.shuffle)
        assertEquals(expectedQueue, state.queue)
        assertEquals(0, state.currentIndex)
        assertEquals(selected, state.track)
        assertTrue(state.isPlaying)
        assertEquals(StreamSource("C", expectedSignedUrl), engine.played.last())
        assertEquals(listOf("C"), historyRepository.recordPlayCalls)
        assertEquals(1, trackRepository.getSignedAudioUrlCalls.size)
        assertEquals(1, launcher.starts)

        controller.setShuffle(false)
        val restored = controller.state.value
        assertFalse(restored.shuffle)
        assertEquals(incoming, restored.queue)
        assertEquals(2, restored.currentIndex)
        assertEquals(selected, restored.track)
        assertEquals(1, engine.played.size)
        assertEquals(listOf("C"), historyRepository.recordPlayCalls)
    }

    // --- repeat ---

    @Test
    fun `cycleRepeat rotates none all one and setRepeat updates the snapshot`() = runTest {
        val controller = newController()
        runCurrent()
        assertEquals(RepeatMode.NONE, controller.state.value.repeatMode)

        controller.cycleRepeat()
        assertEquals(RepeatMode.ALL, controller.state.value.repeatMode)

        controller.cycleRepeat()
        assertEquals(RepeatMode.ONE, controller.state.value.repeatMode)

        controller.cycleRepeat()
        assertEquals(RepeatMode.NONE, controller.state.value.repeatMode)

        controller.setRepeat(RepeatMode.ONE)
        assertEquals(RepeatMode.ONE, controller.state.value.repeatMode)

        controller.setRepeat(RepeatMode.ALL)
        assertEquals(RepeatMode.ALL, controller.state.value.repeatMode)
    }

    // --- ended ---

    @Test
    fun `ended in repeat one replays from the start without new history or signed url`() = runTest {
        val controller = newController()
        runCurrent()
        val queue = listOf(track("A"), track("B"))
        controller.playTrack(queue[0], queue = queue, index = 0)
        controller.setRepeat(RepeatMode.ONE)
        engine.simulatedDurationMs = 180_000L
        engine.simulatedPositionMs = 180_000L

        engine.emit(PlaybackState.ENDED)
        runCurrent()

        val state = controller.state.value
        assertTrue(state.isPlaying)
        assertEquals(0L, state.positionMs)
        assertEquals(queue[0], state.track)
        assertEquals(0, state.currentIndex)
        assertEquals(0L, engine.seeks.last())
        assertEquals(1, engine.resumeCalls)
        assertEquals(1, engine.played.size)
        assertEquals(1, trackRepository.getSignedAudioUrlCalls.size)
        assertEquals(listOf("A"), historyRepository.recordPlayCalls)
    }

    @Test
    fun `repeated ended emissions trigger only one repeat-one replay`() = runTest {
        val controller = newController()
        runCurrent()
        controller.playTrack(track("A"))
        controller.setRepeat(RepeatMode.ONE)

        engine.emit(PlaybackState.ENDED)
        runCurrent()
        engine.emit(PlaybackState.ENDED)
        runCurrent()

        assertEquals(listOf(0L), engine.seeks)
        assertEquals(1, engine.resumeCalls)
        assertTrue(controller.state.value.isPlaying)
        assertEquals(0L, controller.state.value.positionMs)

        // A real READY -> ENDED transition after the replay is observed again.
        engine.emit(PlaybackState.READY)
        runCurrent()
        engine.emit(PlaybackState.ENDED)
        runCurrent()

        assertEquals(listOf(0L, 0L), engine.seeks)
        assertEquals(2, engine.resumeCalls)
        assertTrue(controller.state.value.isPlaying)
        assertEquals(0L, controller.state.value.positionMs)
    }

    @Test
    fun `ended auto advance does not block observing the next track's ended transition`() = runTest {
        val controller = newController()
        runCurrent()
        val queue = listOf(track("A"), track("B"))
        controller.playTrack(queue[0], queue = queue, index = 0)
        val gateB = CompletableDeferred<Result<String>>()
        trackRepository.signedUrlGates["B"] = gateB

        engine.emit(PlaybackState.ENDED)
        runCurrent()
        // The NONE auto-advance has moved state to B but is waiting on its URL.
        assertEquals("B", controller.state.value.track?.videoId)
        assertFalse(controller.state.value.isPlaying)

        val newerTrack = track("C")
        assertTrue(
            controller.playTrack(newerTrack, queue = listOf(newerTrack), index = 0).isSuccess,
        )
        engine.emit(PlaybackState.READY)
        runCurrent()
        assertEquals("C", controller.state.value.track?.videoId)
        assertTrue(controller.state.value.isPlaying)

        engine.emit(PlaybackState.ENDED)
        runCurrent()

        // The newer track's ENDED must be handled even though B's fetch is pending.
        val endedState = controller.state.value
        assertEquals(newerTrack, endedState.track)
        assertFalse(endedState.isPlaying)
        assertEquals(newerTrack.durationMs, endedState.positionMs)

        gateB.complete(Result.success("https://signed.test/b.mp3"))
        runCurrent()

        val finalState = controller.state.value
        assertEquals(newerTrack, finalState.track)
        assertFalse(finalState.isPlaying)
        assertEquals(newerTrack.durationMs, finalState.positionMs)
        assertEquals(0, finalState.currentIndex)
        assertEquals(listOf(newerTrack), finalState.queue)
        assertEquals(StreamSource("C", expectedSignedUrl), engine.played.last())
        assertEquals(2, engine.played.size)
        assertEquals(listOf("A", "C"), historyRepository.recordPlayCalls)
    }

    @Test
    fun `ended in repeat all wraps and records history`() = runTest {
        val controller = newController()
        runCurrent()
        val queue = threeTracks()
        controller.playTrack(queue[2], queue = queue, index = 2)
        controller.setRepeat(RepeatMode.ALL)

        engine.emit(PlaybackState.ENDED)
        runCurrent()

        val state = controller.state.value
        assertEquals(queue[0], state.track)
        assertEquals(0, state.currentIndex)
        assertTrue(state.isPlaying)
        assertEquals(0L, state.positionMs)
        assertEquals(listOf("C", "A"), historyRepository.recordPlayCalls)
        assertEquals(StreamSource("A", expectedSignedUrl), engine.played.last())
        assertEquals(2, trackRepository.getSignedAudioUrlCalls.size)
        assertEquals(2, launcher.starts)
        assertEquals(2, focusHandle.requestCount)
    }

    @Test
    fun `ended in repeat all with a single track reloads it and records history`() = runTest {
        val controller = newController()
        runCurrent()
        val song = track("A")
        controller.playTrack(song)
        controller.setRepeat(RepeatMode.ALL)

        engine.emit(PlaybackState.ENDED)
        runCurrent()

        val state = controller.state.value
        assertEquals(song, state.track)
        assertEquals(0, state.currentIndex)
        assertTrue(state.isPlaying)
        assertEquals(0L, state.positionMs)
        assertEquals(listOf("A", "A"), historyRepository.recordPlayCalls)
        assertEquals(2, engine.played.size)
        assertEquals(2, trackRepository.getSignedAudioUrlCalls.size)
        assertEquals(2, launcher.starts)
    }

    @Test
    fun `ended in repeat none auto advances to the next track`() = runTest {
        val controller = newController()
        runCurrent()
        val queue = threeTracks()
        controller.playTrack(queue[0], queue = queue, index = 0)

        engine.emit(PlaybackState.ENDED)
        runCurrent()

        val state = controller.state.value
        assertEquals(queue[1], state.track)
        assertEquals(1, state.currentIndex)
        assertTrue(state.isPlaying)
        assertEquals(0L, state.positionMs)
        assertEquals(listOf("A", "B"), historyRepository.recordPlayCalls)
        assertEquals(StreamSource("B", expectedSignedUrl), engine.played.last())
        assertEquals(2, trackRepository.getSignedAudioUrlCalls.size)
        assertEquals(2, launcher.starts)
    }

    @Test
    fun `ended in repeat none at the last track stops at the track duration`() = runTest {
        val controller = newController()
        runCurrent()
        val queue = listOf(track("A"), track("B"))
        controller.playTrack(queue[1], queue = queue, index = 1)

        engine.emit(PlaybackState.ENDED)
        runCurrent()

        val state = controller.state.value
        assertEquals(queue[1], state.track)
        assertEquals(1, state.currentIndex)
        assertFalse(state.isPlaying)
        assertEquals(queue[1].durationMs, state.positionMs)
        assertEquals(listOf("B"), historyRepository.recordPlayCalls)
        assertEquals(1, engine.played.size)
        assertEquals(1, trackRepository.getSignedAudioUrlCalls.size)
        assertEquals(1, launcher.starts)
        assertEquals(0, engine.resumeCalls)
    }

    @Test
    fun `ended without a track is ignored safely`() = runTest {
        val controller = newController()
        runCurrent()

        engine.emit(PlaybackState.ENDED)
        runCurrent()

        val state = controller.state.value
        assertNull(state.track)
        assertFalse(state.isPlaying)
        assertEquals(0L, state.positionMs)
        assertTrue(engine.played.isEmpty())
        assertTrue(historyRepository.recordPlayCalls.isEmpty())
    }

    // --- volume / mute / duck ---

    @Test
    fun `setVolume clamps and updates player volume`() = runTest {
        val controller = newController()
        runCurrent()
        controller.playTrack(track("A"))

        controller.setVolume(1.5f)
        assertEquals(1f, controller.state.value.volume, 0.0001f)
        assertEquals(1f, engine.volumes.last(), 0.0001f)

        controller.setVolume(-0.25f)
        assertEquals(0f, controller.state.value.volume, 0.0001f)
        assertEquals(0f, engine.volumes.last(), 0.0001f)

        controller.setVolume(0.4f)
        assertEquals(0.4f, controller.state.value.volume, 0.0001f)
        assertEquals(0.4f, engine.volumes.last(), 0.0001f)
        assertFalse(controller.state.value.muted)
    }

    @Test
    fun `mute sets player volume to zero and unmute restores the user volume`() = runTest {
        val controller = newController()
        runCurrent()
        controller.playTrack(track("A"))
        controller.setVolume(0.6f)

        controller.setMuted(true)
        assertTrue(controller.state.value.muted)
        assertEquals(0.6f, controller.state.value.volume, 0.0001f)
        assertEquals(0f, engine.volumes.last(), 0.0001f)

        controller.setVolume(0.35f)
        assertEquals(0.35f, controller.state.value.volume, 0.0001f)
        assertEquals(0f, engine.volumes.last(), 0.0001f)

        controller.setMuted(false)
        assertFalse(controller.state.value.muted)
        assertEquals(0.35f, engine.volumes.last(), 0.0001f)

        controller.toggleMute()
        assertTrue(controller.state.value.muted)
        assertEquals(0f, engine.volumes.last(), 0.0001f)

        controller.toggleMute()
        assertFalse(controller.state.value.muted)
        assertEquals(0.35f, engine.volumes.last(), 0.0001f)
    }

    @Test
    fun `duck scales the user volume while state keeps the user value`() = runTest {
        val controller = newController()
        runCurrent()
        controller.playTrack(track("A"))
        controller.setVolume(0.8f)

        focusHandle.emit(AudioFocusEvent.CAN_DUCK)
        runCurrent()

        assertTrue(audioFocus.isDucked.value)
        assertEquals(0.16f, engine.volumes.last(), 0.0001f)
        assertEquals(0.8f, controller.state.value.volume, 0.0001f)
        assertFalse(controller.state.value.muted)

        focusHandle.emit(AudioFocusEvent.GAIN)
        runCurrent()

        assertFalse(audioFocus.isDucked.value)
        assertEquals(0.8f, engine.volumes.last(), 0.0001f)
    }

    // --- like ---

    @Test
    fun `setLiked success updates like status track queue entries and original queue`() = runTest {
        val controller = newController()
        runCurrent()
        val a = track("A")
        val b = track("B")
        val original = listOf(a, b, a)
        controller.playTrack(a, queue = original, index = 0)
        controller.setShuffle(true)

        val result = controller.setLiked(true)

        assertTrue(result.isSuccess)
        val state = controller.state.value
        assertEquals(listOf("A" to true), trackRepository.setLikedCalls)
        assertEquals(LikeStatus.LIKE, state.likeStatus)
        assertTrue(state.track!!.isLiked)
        assertTrue(state.queue.filter { it.videoId == "A" }.all { it.isLiked })
        assertFalse(state.queue.first { it.videoId == "B" }.isLiked)
        assertEquals(1, engine.played.size)
        assertEquals(1, trackRepository.getSignedAudioUrlCalls.size)
        assertEquals(listOf("A"), historyRepository.recordPlayCalls)

        controller.setShuffle(false)
        val restored = controller.state.value
        assertFalse(restored.shuffle)
        assertEquals(original.map { it.videoId }, restored.queue.map { it.videoId })
        assertTrue(restored.queue.filter { it.videoId == "A" }.all { it.isLiked })
        assertFalse(restored.queue.first { it.videoId == "B" }.isLiked)
        assertEquals(LikeStatus.LIKE, restored.likeStatus)
        assertTrue(restored.track!!.isLiked)
    }

    @Test
    fun `setLiked failure leaves state unchanged and preserves the failure`() = runTest {
        val controller = newController()
        runCurrent()
        controller.playTrack(track("A"))
        val before = controller.state.value
        trackRepository.setLikedFailure = IllegalStateException("like failed")

        val result = controller.setLiked(true)

        assertTrue(result.isFailure)
        assertEquals("like failed", result.exceptionOrNull()?.message)
        assertEquals(before, controller.state.value)
        assertEquals(listOf("A" to true), trackRepository.setLikedCalls)
    }

    @Test
    fun `toggleLike computes the target from the track like state`() = runTest {
        val controller = newController()
        runCurrent()
        val liked = track("A", isLiked = true)
        controller.playTrack(liked)
        assertEquals(LikeStatus.LIKE, controller.state.value.likeStatus)

        assertTrue(controller.toggleLike().isSuccess)
        assertEquals(listOf("A" to false), trackRepository.setLikedCalls)
        assertEquals(LikeStatus.INDIFFERENT, controller.state.value.likeStatus)
        assertFalse(controller.state.value.track!!.isLiked)

        assertTrue(controller.toggleLike().isSuccess)
        assertEquals(listOf("A" to false, "A" to true), trackRepository.setLikedCalls)
        assertEquals(LikeStatus.LIKE, controller.state.value.likeStatus)
        assertTrue(controller.state.value.track!!.isLiked)
        assertEquals(listOf("A"), historyRepository.recordPlayCalls)
    }

    @Test
    fun `like without a track fails without calling the repository`() = runTest {
        val controller = newController()
        runCurrent()

        assertTrue(controller.setLiked(true).isFailure)
        assertTrue(controller.toggleLike().isFailure)

        assertTrue(trackRepository.setLikedCalls.isEmpty())
        assertNull(controller.state.value.track)
        assertEquals(LikeStatus.INDIFFERENT, controller.state.value.likeStatus)
    }

    // --- position ticker ---

    @Test
    fun `ticker updates position while playing and clamps to duration and zero`() = runTest {
        val controller = newController()
        runCurrent()
        controller.playTrack(track("A"))
        engine.simulatedDurationMs = 180_000L

        engine.simulatedPositionMs = 12_345L
        advanceTimeBy(500)
        runCurrent()
        assertEquals(12_345L, controller.state.value.positionMs)

        engine.simulatedPositionMs = 250_000L
        advanceTimeBy(500)
        runCurrent()
        assertEquals(180_000L, controller.state.value.positionMs)

        engine.simulatedPositionMs = -10L
        advanceTimeBy(500)
        runCurrent()
        assertEquals(0L, controller.state.value.positionMs)
    }

    @Test
    fun `ticker only clamps below zero when duration is unknown`() = runTest {
        val controller = newController()
        runCurrent()
        controller.playTrack(track("A"))
        engine.simulatedDurationMs = 0L

        engine.simulatedPositionMs = 55_000L
        advanceTimeBy(500)
        runCurrent()
        assertEquals(55_000L, controller.state.value.positionMs)

        engine.simulatedPositionMs = -1L
        advanceTimeBy(500)
        runCurrent()
        assertEquals(0L, controller.state.value.positionMs)
    }

    @Test
    fun `ticker stops updating position while paused and resumes when playing`() = runTest {
        val controller = newController()
        runCurrent()
        controller.playTrack(track("A"))
        engine.simulatedPositionMs = 1_000L
        advanceTimeBy(500)
        runCurrent()
        assertEquals(1_000L, controller.state.value.positionMs)

        controller.pause()
        engine.simulatedPositionMs = 9_000L
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(1_000L, controller.state.value.positionMs)

        assertTrue(controller.resume().isSuccess)
        engine.simulatedPositionMs = 12_000L
        advanceTimeBy(500)
        runCurrent()
        assertEquals(12_000L, controller.state.value.positionMs)
    }
}
