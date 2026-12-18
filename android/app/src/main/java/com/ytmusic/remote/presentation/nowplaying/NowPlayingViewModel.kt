package com.ytmusic.remote.presentation.nowplaying

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ytmusic.remote.data.model.LikeStatus
import com.ytmusic.remote.data.model.RepeatMode
import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.playback.PlayerController
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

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
 * State holder for the Now Playing screen, driven entirely by the local
 * [PlayerController]. The controller's own ticker refreshes the playback
 * snapshot, so the screen follows position changes without a volume override;
 * the only UI-local overlay is [scrubPosition], held while the user drags the
 * seek slider and cleared in [onSeekFinished].
 */
@HiltViewModel
class NowPlayingViewModel @Inject constructor(
    private val controller: PlayerController,
) : ViewModel() {

    /** Non-null while the user is dragging the seek slider. */
    private val scrubPosition = MutableStateFlow<Long?>(null)

    private val error = MutableStateFlow<String?>(null)

    val uiState: StateFlow<NowPlayingUiState> = combine(
        controller.state,
        scrubPosition,
        error,
    ) { snapshot, scrub, errorMessage ->
        NowPlayingUiState(
            track = snapshot.track,
            isPlaying = snapshot.isPlaying,
            positionMs = (scrub ?: snapshot.positionMs).coerceAtLeast(0L),
            durationMs = snapshot.track?.durationMs?.coerceAtLeast(0L) ?: 0L,
            volume = snapshot.volume,
            muted = snapshot.muted,
            shuffle = snapshot.shuffle,
            repeatMode = snapshot.repeatMode,
            likeStatus = snapshot.likeStatus,
            queue = snapshot.queue,
            currentIndex = snapshot.currentIndex,
            error = errorMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = NowPlayingUiState(),
    )

    fun onPlayClick() {
        viewModelScope.launch {
            controller.resume().fold(
                onSuccess = { error.value = null },
                onFailure = { error.value = it.message ?: PLAYBACK_FAILED },
            )
        }
    }

    fun onPauseClick() {
        viewModelScope.launch {
            controller.pause()
            error.value = null
        }
    }

    fun onNextClick() {
        viewModelScope.launch {
            controller.next().fold(
                onSuccess = { error.value = null },
                onFailure = { error.value = it.message ?: PLAYBACK_FAILED },
            )
        }
    }

    fun onPreviousClick() {
        viewModelScope.launch {
            controller.previous().fold(
                onSuccess = { error.value = null },
                onFailure = { error.value = it.message ?: PLAYBACK_FAILED },
            )
        }
    }

    fun onSeek(positionMs: Long) {
        scrubPosition.value = clampPosition(positionMs)
    }

    fun onSeekFinished(positionMs: Long) {
        val clamped = clampPosition(positionMs)
        controller.seekTo(clamped)
        scrubPosition.value = null
    }

    fun onVolumeChange(volume: Float) {
        controller.setVolume(volume.coerceIn(0f, 1f))
    }

    fun onVolumeChangeFinished(volume: Float) {
        controller.setVolume(volume.coerceIn(0f, 1f))
    }

    fun onShuffleClick() {
        controller.setShuffle(!uiState.value.shuffle)
    }

    fun onRepeatClick() {
        controller.cycleRepeat()
    }

    fun onLikeClick() {
        viewModelScope.launch {
            controller.toggleLike().fold(
                onSuccess = { error.value = null },
                onFailure = { error.value = it.message ?: LIKE_FAILED },
            )
        }
    }

    fun onMuteClick() {
        controller.toggleMute()
    }

    fun onQueueTrackClick(index: Int) {
        viewModelScope.launch {
            controller.playAt(index).fold(
                onSuccess = { error.value = null },
                onFailure = { error.value = it.message ?: PLAYBACK_FAILED },
            )
        }
    }

    fun onErrorDismissed() {
        error.value = null
    }

    private fun clampPosition(positionMs: Long): Long {
        val duration = uiState.value.durationMs
        val nonNegative = positionMs.coerceAtLeast(0L)
        return if (duration > 0L) nonNegative.coerceAtMost(duration) else nonNegative
    }

    companion object {
        const val PLAYBACK_FAILED = "Could not play this song."
        const val LIKE_FAILED = "Could not update liked songs."
    }
}
