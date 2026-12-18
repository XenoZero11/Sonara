package com.ytmusic.remote.playback

import com.ytmusic.remote.data.model.LikeStatus
import com.ytmusic.remote.data.model.PlaybackSnapshot
import com.ytmusic.remote.data.model.RepeatMode
import com.ytmusic.remote.data.model.StreamSource
import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.data.repository.HistoryRepository
import com.ytmusic.remote.data.repository.TrackRepository
import com.ytmusic.remote.di.ApplicationScope
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Owns local playback for the app: resolves signed stream URLs, drives the
 * [ExoPlayerWrapper], coordinates audio focus and the foreground service, and
 * exposes the single [PlaybackSnapshot] the UI and notification read from.
 */
@Singleton
class PlayerController @Inject constructor(
    private val player: ExoPlayerWrapper,
    private val trackRepository: TrackRepository,
    private val historyRepository: HistoryRepository,
    private val audioFocus: AudioFocusManager,
    private val serviceLauncher: PlaybackServiceLauncher,
    private val random: Random,
    @param:ApplicationScope private val scope: CoroutineScope,
) {

    private val _state = MutableStateFlow(PlaybackSnapshot(track = null))
    val state: StateFlow<PlaybackSnapshot> = _state.asStateFlow()

    private var originalQueue: List<Track> = emptyList()
    private var generation: Long = 0L

    init {
        // UNDISPATCHED subscribes synchronously: a focus loss arriving before
        // the application-scope dispatcher runs must not be dropped by the
        // replayless pauseRequests SharedFlow.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            audioFocus.pauseRequests.collect { pause() }
        }
        scope.launch {
            audioFocus.isDucked.collect { player.setVolume(effectiveVolume()) }
        }
    }

    suspend fun playTrack(
        track: Track,
        queue: List<Track> = listOf(track),
        index: Int = 0,
    ): Result<Unit> {
        val effectiveQueue = queue.ifEmpty { listOf(track) }
        val effectiveIndex = if (index in effectiveQueue.indices) {
            index
        } else {
            effectiveQueue.indexOfFirst { it.videoId == track.videoId }.let { found ->
                if (found >= 0) found else 0
            }
        }
        originalQueue = effectiveQueue
        val gen = ++generation

        _state.update { current ->
            current.copy(
                track = track,
                queue = effectiveQueue,
                currentIndex = effectiveIndex,
                isPlaying = false,
                positionMs = 0L,
                likeStatus = if (track.isLiked) LikeStatus.LIKE else LikeStatus.INDIFFERENT,
            )
        }

        if (gen != generation) return Result.success(Unit)

        val urlResult = trackRepository.getSignedAudioUrl(track)
        if (gen != generation) return Result.success(Unit)

        return urlResult.fold(
            onSuccess = { url ->
                player.setVolume(effectiveVolume())
                player.play(StreamSource(track.videoId, url))
                audioFocus.requestFocus()
                _state.update { it.copy(isPlaying = true) }
                serviceLauncher.start()
                runCatching { historyRepository.recordPlay(track.videoId) }
                Result.success(Unit)
            },
            onFailure = { error ->
                _state.update { it.copy(isPlaying = false) }
                Result.failure(error)
            },
        )
    }

    suspend fun togglePlayPause(): Result<Unit> =
        if (_state.value.isPlaying) {
            pause()
            Result.success(Unit)
        } else {
            resume()
        }

    suspend fun pause() {
        player.pause()
        _state.update { it.copy(isPlaying = false) }
    }

    suspend fun resume(): Result<Unit> {
        val track = _state.value.track
            ?: return Result.failure(IllegalStateException("No track loaded"))
        if (player.currentVideoId != track.videoId) {
            return Result.failure(IllegalStateException("No audio source loaded"))
        }
        player.resume()
        audioFocus.requestFocus()
        _state.update { it.copy(isPlaying = true) }
        serviceLauncher.start()
        return Result.success(Unit)
    }

    fun seekTo(positionMs: Long) {
        val duration = player.durationMs()
        val clamped = if (duration > 0L) {
            positionMs.coerceIn(0L, duration)
        } else {
            positionMs.coerceAtLeast(0L)
        }
        player.seekTo(clamped)
        _state.update { it.copy(positionMs = clamped) }
    }

    fun stop() {
        generation++
        player.stop()
        audioFocus.abandonFocus()
        serviceLauncher.stop()
        originalQueue = emptyList()
        _state.update { current ->
            current.copy(
                track = null,
                queue = emptyList(),
                currentIndex = 0,
                isPlaying = false,
                positionMs = 0L,
                likeStatus = LikeStatus.INDIFFERENT,
                shuffle = false,
                repeatMode = RepeatMode.NONE,
            )
        }
    }

    private fun effectiveVolume(): Float = when {
        _state.value.muted -> 0f
        audioFocus.isDucked.value -> _state.value.volume * DUCK_FACTOR
        else -> _state.value.volume
    }

    private companion object {
        const val DUCK_FACTOR = 0.2f
    }
}
