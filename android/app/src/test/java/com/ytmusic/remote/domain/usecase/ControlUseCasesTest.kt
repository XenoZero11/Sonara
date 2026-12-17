package com.ytmusic.remote.domain.usecase

import com.ytmusic.remote.data.model.PlaybackCommand
import com.ytmusic.remote.data.model.PlaybackSnapshot
import com.ytmusic.remote.data.model.QueueState
import com.ytmusic.remote.data.model.RepeatMode
import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.fake.FakePlaybackTransport
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The three socket-backed use cases.
 *
 * They are the only members of the domain layer that do not go through a
 * repository, so their whole job is to delegate: forward the command untouched,
 * and expose the transport's flows without adding a second layer of buffering or
 * a `Result` the transport never produces.
 */
class ControlUseCasesTest {

    private val transport = FakePlaybackTransport()

    private val sendCommand = SendPlaybackCommandUseCase(transport)
    private val observeState = ObservePlaybackStateUseCase(transport)
    private val observeQueue = ObserveQueueUseCase(transport)

    private val track = Track(
        videoId = "dQw4w9WgXcQ",
        title = "Never Gonna Give You Up",
        artist = "Rick Astley",
        album = null,
        durationMs = 212_000,
    )

    @Test
    fun `a seek reaches the socket with its position intact`() {
        val result = sendCommand(PlaybackCommand.Seek(positionMs = 45_000))

        assertTrue(result.isSuccess)
        assertEquals(listOf<PlaybackCommand>(PlaybackCommand.Seek(45_000)), transport.sent)
    }

    @Test
    fun `a command on a closed socket fails instead of throwing`() {
        transport.connected = false

        val result = sendCommand(PlaybackCommand.Pause)

        assertTrue(result.isFailure)
        assertTrue(transport.sent.isEmpty())
    }

    @Test
    fun `every command shape is forwarded as-is, not collapsed`() {
        val commands = listOf(
            PlaybackCommand.Play,
            PlaybackCommand.TogglePlay,
            PlaybackCommand.SetVolume(0.4f),
            PlaybackCommand.SetRepeat(RepeatMode.ONE),
            PlaybackCommand.PlayTrack(videoId = "dQw4w9WgXcQ", playlistId = "PLabc", index = 2),
            PlaybackCommand.Ping,
        )

        commands.forEach { sendCommand(it) }

        assertEquals(commands, transport.sent)
    }

    @Test
    fun `the now-playing state is the transport's own flow`() = runTest {
        val snapshot = PlaybackSnapshot(track = track, isPlaying = true, positionMs = 1_000L)
        transport.emitState(snapshot)

        val emitted = observeState().first()

        assertEquals(snapshot, emitted)
        assertEquals("dQw4w9WgXcQ", emitted.track?.videoId)
    }

    @Test
    fun `the queue is observed separately from the state`() = runTest {
        transport.emitQueue(QueueState(tracks = listOf(track), currentIndex = 0))

        val queue = observeQueue().first()

        assertEquals(listOf("dQw4w9WgXcQ"), queue.tracks.map { it.videoId })
        assertEquals(track, queue.currentTrack)
    }
}
