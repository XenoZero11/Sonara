package com.ytmusic.remote.presentation.nowplaying

import com.ytmusic.remote.data.model.ConnectionState
import com.ytmusic.remote.data.model.LikeStatus
import com.ytmusic.remote.data.model.PlaybackCommand
import com.ytmusic.remote.data.model.PlaybackSnapshot
import com.ytmusic.remote.data.model.QueueState
import com.ytmusic.remote.data.model.RepeatMode
import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.domain.usecase.ObservePlaybackStateUseCase
import com.ytmusic.remote.domain.usecase.ObserveQueueUseCase
import com.ytmusic.remote.domain.usecase.SendPlaybackCommandUseCase
import com.ytmusic.remote.fake.FakeConnectionMonitor
import com.ytmusic.remote.fake.FakePlaybackEngine
import com.ytmusic.remote.fake.FakePlaybackTransport
import com.ytmusic.remote.playback.ExoPlayerWrapper
import com.ytmusic.remote.util.MainDispatcherRule
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class NowPlayingViewModelTest {

    @get:Rule
    val mainRule = MainDispatcherRule()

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

    private lateinit var transport: FakePlaybackTransport
    private lateinit var engine: FakePlaybackEngine
    private lateinit var player: ExoPlayerWrapper
    private lateinit var launcher: FakePlaybackServiceLauncher
    private lateinit var connectionMonitor: FakeConnectionMonitor
    private lateinit var vm: NowPlayingViewModel

    @Before
    fun setUp() {
        transport = FakePlaybackTransport()
        engine = FakePlaybackEngine()
        player = ExoPlayerWrapper(engine)
        launcher = FakePlaybackServiceLauncher()
        connectionMonitor = FakeConnectionMonitor()
        vm = NowPlayingViewModel(
            observePlaybackState = ObservePlaybackStateUseCase(transport),
            observeQueue = ObserveQueueUseCase(transport),
            sendCommand = SendPlaybackCommandUseCase(transport),
            player = player,
            serviceLauncher = launcher,
            connectionMonitor = connectionMonitor,
        )
    }

    @Test
    fun `socket disconnect turns on the offline flag`() = runTest {
        connectionMonitor.set(ConnectionState.Disconnected)
        advanceUntilIdle()

        assertTrue(vm.uiState.value.isOffline)

        connectionMonitor.set(ConnectionState.Connected)
        advanceUntilIdle()

        assertFalse(vm.uiState.value.isOffline)
    }

    private suspend fun emit(
        snapshot: PlaybackSnapshot = PlaybackSnapshot(
            track = track,
            isPlaying = true,
            positionMs = 30_000L,
            volume = 0.8f,
            shuffle = false,
            repeatMode = RepeatMode.NONE,
            likeStatus = LikeStatus.INDIFFERENT,
        ),
        queue: QueueState = QueueState(tracks = listOf(track, secondTrack), currentIndex = 0),
    ) {
        transport.emitState(snapshot)
        transport.emitQueue(queue)
    }

    @Test
    fun `play click sends Play and starts the playback service`() = runTest {
        vm.onPlayClick()
        advanceUntilIdle()

        assertEquals(listOf<PlaybackCommand>(PlaybackCommand.Play), transport.sent)
        assertEquals(1, launcher.starts)
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `pause click sends Pause and pauses local playback`() = runTest {
        emit()
        advanceUntilIdle()

        vm.onPauseClick()
        advanceUntilIdle()

        assertEquals(listOf<PlaybackCommand>(PlaybackCommand.Pause), transport.sent)
        assertTrue(engine.pauseCalls >= 1)
    }

    @Test
    fun `next and previous send their commands`() = runTest {
        vm.onNextClick()
        vm.onPreviousClick()
        advanceUntilIdle()

        assertEquals(listOf(PlaybackCommand.Next, PlaybackCommand.Previous), transport.sent)
    }

    @Test
    fun `playback snapshot and queue map into ui state`() = runTest {
        emit(
            snapshot = PlaybackSnapshot(
                track = track,
                isPlaying = true,
                positionMs = 30_000L,
                volume = 0.8f,
                muted = false,
                shuffle = true,
                repeatMode = RepeatMode.ALL,
                likeStatus = LikeStatus.LIKE,
            ),
            queue = QueueState(tracks = listOf(track, secondTrack), currentIndex = 1),
        )
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(track, state.track)
        assertEquals("Never Gonna Give You Up", state.track?.title)
        assertTrue(state.isPlaying)
        assertEquals(30_000L, state.positionMs)
        assertEquals(212_000L, state.durationMs)
        assertEquals(0.8f, state.volume, 0.0001f)
        assertFalse(state.muted)
        assertTrue(state.shuffle)
        assertEquals(RepeatMode.ALL, state.repeatMode)
        assertEquals(LikeStatus.LIKE, state.likeStatus)
        assertEquals(listOf(track, secondTrack), state.queue)
        assertEquals(1, state.currentIndex)
        assertFalse(state.hasTrack.not())
    }

    @Test
    fun `empty snapshot gives placeholder ui state with no crash`() = runTest {
        emit(
            snapshot = PlaybackSnapshot(track = null),
            queue = QueueState(tracks = emptyList(), currentIndex = -1),
        )
        advanceUntilIdle()

        val state = vm.uiState.value
        assertNull(state.track)
        assertFalse(state.hasTrack)
        assertFalse(state.isPlaying)
        assertEquals(0L, state.durationMs)
        assertEquals(0f, state.progress, 0.0001f)
        assertEquals(emptyList<Track>(), state.queue)
        assertEquals(-1, state.currentIndex)
    }

    @Test
    fun `seek moves the local player and updates the displayed position`() = runTest {
        emit()
        advanceUntilIdle()

        vm.onSeek(45_000L)
        advanceUntilIdle()

        assertEquals(listOf(45_000L), engine.seeks)
        assertEquals(45_000L, vm.uiState.value.positionMs)
        assertTrue(transport.sent.isEmpty())

        vm.onSeekFinished(45_000L)
        advanceUntilIdle()

        assertEquals(listOf<PlaybackCommand>(PlaybackCommand.Seek(45_000L)), transport.sent)
    }

    @Test
    fun `seek is clamped to the track bounds`() = runTest {
        emit()
        advanceUntilIdle()

        vm.onSeek(-500L)
        vm.onSeekFinished(-500L)
        vm.onSeek(999_999L)
        vm.onSeekFinished(999_999L)
        advanceUntilIdle()

        assertEquals(listOf(0L, 212_000L), engine.seeks)
        assertEquals(212_000L, vm.uiState.value.positionMs)
        assertEquals(
            listOf<PlaybackCommand>(PlaybackCommand.Seek(0L), PlaybackCommand.Seek(212_000L)),
            transport.sent,
        )
    }

    @Test
    fun `the next server state replaces the scrubbed position`() = runTest {
        emit()
        advanceUntilIdle()
        vm.onSeek(90_000L)
        advanceUntilIdle()
        assertEquals(90_000L, vm.uiState.value.positionMs)

        transport.emitState(
            PlaybackSnapshot(track = track, isPlaying = true, positionMs = 31_000L),
        )
        advanceUntilIdle()

        assertEquals(31_000L, vm.uiState.value.positionMs)
    }

    @Test
    fun `volume slider changes local volume and sends SetVolume on release`() = runTest {
        emit()
        advanceUntilIdle()

        vm.onVolumeChange(0.35f)
        advanceUntilIdle()
        assertEquals(0.35f, vm.uiState.value.volume, 0.0001f)
        assertTrue(transport.sent.isEmpty())

        vm.onVolumeChangeFinished(0.35f)
        advanceUntilIdle()
        assertEquals(listOf<PlaybackCommand>(PlaybackCommand.SetVolume(0.35f)), transport.sent)
        assertEquals(0.35f, engine.volumes.last(), 0.0001f)
    }

    @Test
    fun `volume is clamped to zero and one`() = runTest {
        emit()
        advanceUntilIdle()

        vm.onVolumeChange(-1f)
        vm.onVolumeChangeFinished(-1f)
        vm.onVolumeChange(2f)
        vm.onVolumeChangeFinished(2f)
        advanceUntilIdle()

        assertEquals(1f, vm.uiState.value.volume, 0.0001f)
        assertEquals(
            listOf<PlaybackCommand>(PlaybackCommand.SetVolume(0f), PlaybackCommand.SetVolume(1f)),
            transport.sent,
        )
    }

    @Test
    fun `shuffle toggles against the current snapshot`() = runTest {
        emit()
        advanceUntilIdle()
        vm.onShuffleClick()
        advanceUntilIdle()
        assertEquals(listOf<PlaybackCommand>(PlaybackCommand.SetShuffle(true)), transport.sent)

        emit(PlaybackSnapshot(track = track, isPlaying = true, shuffle = true))
        advanceUntilIdle()
        vm.onShuffleClick()
        advanceUntilIdle()
        assertEquals(PlaybackCommand.SetShuffle(false), transport.sent.last())
    }

    @Test
    fun `repeat cycles none to all to one to none`() = runTest {
        emit(PlaybackSnapshot(track = track, repeatMode = RepeatMode.NONE))
        advanceUntilIdle()

        vm.onRepeatClick()
        advanceUntilIdle()
        assertEquals(PlaybackCommand.SetRepeat(RepeatMode.ALL), transport.sent.last())

        emit(PlaybackSnapshot(track = track, repeatMode = RepeatMode.ALL))
        advanceUntilIdle()
        vm.onRepeatClick()
        advanceUntilIdle()
        assertEquals(PlaybackCommand.SetRepeat(RepeatMode.ONE), transport.sent.last())

        emit(PlaybackSnapshot(track = track, repeatMode = RepeatMode.ONE))
        advanceUntilIdle()
        vm.onRepeatClick()
        advanceUntilIdle()
        assertEquals(PlaybackCommand.SetRepeat(RepeatMode.NONE), transport.sent.last())
    }

    @Test
    fun `like and dislike send the current track video id`() = runTest {
        emit()
        advanceUntilIdle()

        vm.onLikeClick()
        vm.onDislikeClick()
        advanceUntilIdle()

        assertEquals(
            listOf<PlaybackCommand>(
                PlaybackCommand.Like(track.videoId),
                PlaybackCommand.Dislike(track.videoId),
            ),
            transport.sent,
        )
    }

    @Test
    fun `like dislike and radio do nothing without a current track`() = runTest {
        emit(PlaybackSnapshot(track = null), QueueState())
        advanceUntilIdle()

        vm.onLikeClick()
        vm.onDislikeClick()
        vm.onRadioClick()
        advanceUntilIdle()

        assertTrue(transport.sent.isEmpty())
    }

    @Test
    fun `radio click sends PlayRadio for the current track`() = runTest {
        emit()
        advanceUntilIdle()

        vm.onRadioClick()
        advanceUntilIdle()

        assertEquals(listOf<PlaybackCommand>(PlaybackCommand.PlayRadio(track.videoId)), transport.sent)
    }

    @Test
    fun `mute toggles against the current snapshot`() = runTest {
        emit()
        advanceUntilIdle()

        vm.onMuteClick()
        advanceUntilIdle()
        assertEquals(listOf<PlaybackCommand>(PlaybackCommand.SetMuted(true)), transport.sent)

        emit(PlaybackSnapshot(track = track, muted = true))
        advanceUntilIdle()
        vm.onMuteClick()
        advanceUntilIdle()
        assertEquals(PlaybackCommand.SetMuted(false), transport.sent.last())
    }

    @Test
    fun `tapping a queue row plays that track at its index`() = runTest {
        emit()
        advanceUntilIdle()

        vm.onQueueTrackClick(1)
        advanceUntilIdle()

        assertEquals(
            listOf<PlaybackCommand>(PlaybackCommand.PlayTrack(secondTrack.videoId, index = 1)),
            transport.sent,
            )
    }

    @Test
    fun `a command while disconnected surfaces an error that can be dismissed`() = runTest {
        emit()
        advanceUntilIdle()
        transport.connected = false

        vm.onNextClick()
        advanceUntilIdle()

        assertEquals(NowPlayingViewModel.NOT_CONNECTED, vm.uiState.value.error)
        assertTrue(transport.sent.isEmpty())

        vm.onErrorDismissed()
        advanceUntilIdle()
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `a later successful command clears the stale error`() = runTest {
        transport.connected = false
        vm.onNextClick()
        advanceUntilIdle()
        assertEquals(NowPlayingViewModel.NOT_CONNECTED, vm.uiState.value.error)

        transport.connected = true
        vm.onNextClick()
        advanceUntilIdle()

        assertNull(vm.uiState.value.error)
        assertEquals(PlaybackCommand.Next, transport.sent.last())
    }
}
