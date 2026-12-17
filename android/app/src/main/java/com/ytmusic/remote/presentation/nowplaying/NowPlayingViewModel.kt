package com.ytmusic.remote.presentation.nowplaying

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ytmusic.remote.data.model.LikeStatus
import com.ytmusic.remote.data.model.PlaybackCommand
import com.ytmusic.remote.data.model.PlaybackSnapshot
import com.ytmusic.remote.data.model.QueueState
import com.ytmusic.remote.data.model.RepeatMode
import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.domain.usecase.ObservePlaybackStateUseCase
import com.ytmusic.remote.domain.usecase.ObserveQueueUseCase
import com.ytmusic.remote.domain.usecase.SendPlaybackCommandUseCase
import com.ytmusic.remote.playback.ExoPlayerWrapper
import com.ytmusic.remote.playback.PlaybackServiceLauncher
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn

/** One immutable frame of the Now Playing screen. */
data class NowPlayingUiState(
    val track: Track? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val volume: Float = 1f,
    val muted: Boolean = false,
    val shuffle: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.NONE,
    val likeStatus: LikeStatus = LikeStatus.INDIFFERENT,
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = 0,
    val error: String? = null,
) {
    val hasTrack: Boolean get() = track != null

    /** 0f..1f for the seek slider. */
    val progress: Float
        get() = if (durationMs > 0L) {
            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
}

/**
 * Main control screen state machine.
 *
 * Server state comes from the socket-backed use cases; user actions are sent as
 * [PlaybackCommand]s and mirrored onto the local player where it makes sense
 * without waiting for a round trip (seek, volume, pause). Starting local
 * streaming and stream-URL fetching stay in `PlaybackService`, the single owner
 * of the ExoPlayer pipeline, so only one component calls `/api/playback/stream`.
 */
@HiltViewModel
class NowPlayingViewModel @Inject constructor(
    private val observePlaybackState: ObservePlaybackStateUseCase,
    private val observeQueue: ObserveQueueUseCase,
    private val sendCommand: SendPlaybackCommandUseCase,
    private val player: ExoPlayerWrapper,
    private val serviceLauncher: PlaybackServiceLauncher,
) : ViewModel() {

    /** Non-null while the user is dragging the seek slider, until fresh state arrives. */
    private val scrubPosition = MutableStateFlow<Long?>(null)

    /** Non-null while the user is moving the volume slider, until fresh state arrives. */
    private val volumeOverride = MutableStateFlow<Float?>(null)

    private val error = MutableStateFlow<String?>(null)

    val uiState: StateFlow<NowPlayingUiState> = combine(
        observePlaybackState()
            .onStart { emit(PlaybackSnapshot(track = null)) }
            .onEach {
                scrubPosition.value = null
                volumeOverride.value = null
            },
        observeQueue().onStart { emit(QueueState()) },
        scrubPosition,
        volumeOverride,
        error,
    ) { state, queue, scrub, volume, errorMessage ->
        val track = state.track
        NowPlayingUiState(
            track = track,
            isPlaying = state.isPlaying,
            positionMs = scrub ?: state.positionMs,
            durationMs = track?.durationMs ?: 0L,
            volume = volume ?: state.volume,
            muted = state.muted,
            shuffle = state.shuffle,
            repeatMode = state.repeatMode,
            likeStatus = state.likeStatus,
            queue = queue.tracks,
            currentIndex = queue.currentIndex,
            error = errorMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = NowPlayingUiState(),
    )

    fun onPlayClick() {
        val result = sendCommand(PlaybackCommand.Play)
        if (result.isSuccess) {
            error.value = null
            serviceLauncher.start()
            val track = uiState.value.track
            if (track != null && player.currentVideoId == track.videoId) {
                player.resume()
            }
        } else {
            error.value = NOT_CONNECTED
        }
    }

    fun onPauseClick() {
        send(PlaybackCommand.Pause)
        player.pause()
    }

    fun onNextClick() {
        send(PlaybackCommand.Next)
    }

    fun onPreviousClick() {
        send(PlaybackCommand.Previous)
    }

    fun onSeek(positionMs: Long) {
        val clamped = clampPosition(positionMs)
        scrubPosition.value = clamped
        player.seekTo(clamped)
    }

    fun onSeekFinished(positionMs: Long) {
        val clamped = clampPosition(positionMs)
        scrubPosition.value = clamped
        send(PlaybackCommand.Seek(clamped))
    }

    fun onVolumeChange(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        volumeOverride.value = clamped
        player.setVolume(clamped)
    }

    fun onVolumeChangeFinished(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        volumeOverride.value = clamped
        send(PlaybackCommand.SetVolume(clamped))
    }

    fun onShuffleClick() {
        send(PlaybackCommand.SetShuffle(!uiState.value.shuffle))
    }

    fun onRepeatClick() {
        val next = when (uiState.value.repeatMode) {
            RepeatMode.NONE -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.NONE
        }
        send(PlaybackCommand.SetRepeat(next))
    }

    fun onLikeClick() {
        val track = uiState.value.track ?: return
        send(PlaybackCommand.Like(track.videoId))
    }

    fun onDislikeClick() {
        val track = uiState.value.track ?: return
        send(PlaybackCommand.Dislike(track.videoId))
    }

    fun onMuteClick() {
        send(PlaybackCommand.SetMuted(!uiState.value.muted))
    }

    fun onRadioClick() {
        val track = uiState.value.track ?: return
        send(PlaybackCommand.PlayRadio(track.videoId))
    }

    fun onQueueTrackClick(index: Int) {
        val track = uiState.value.queue.getOrNull(index) ?: return
        send(PlaybackCommand.PlayTrack(track.videoId, index = index))
    }

    fun onErrorDismissed() {
        error.value = null
    }

    private fun send(command: PlaybackCommand) {
        val result = sendCommand(command)
        if (result.isSuccess) {
            error.value = null
        } else {
            error.value = NOT_CONNECTED
        }
    }

    private fun clampPosition(positionMs: Long): Long {
        val duration = uiState.value.durationMs
        val nonNegative = positionMs.coerceAtLeast(0L)
        return if (duration > 0L) nonNegative.coerceAtMost(duration) else nonNegative
    }

    companion object {
        const val NOT_CONNECTED = "Not connected to the desktop — open the extension and try again."
    }
}
