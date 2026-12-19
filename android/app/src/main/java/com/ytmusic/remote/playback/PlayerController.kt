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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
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
        scope.launch {
            var previousState: PlaybackState? = null
            player.playbackStateFlow.collect { playbackState ->
                val wasEnded = previousState == PlaybackState.ENDED
                previousState = playbackState
                if (playbackState == PlaybackState.ENDED && !wasEnded) {
                    // Keep the collector non-suspending: a slow signed-URL fetch
                    // for auto-advance must not block observing later transitions.
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        handleTrackEndedSafely()
                    }
                }
            }
        }
        scope.launch {
            while (isActive) {
                delay(TICK_MS)
                updatePositionFromPlayer()
            }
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
        val shuffleActive = _state.value.shuffle
        originalQueue = effectiveQueue
        val gen = ++generation

        val nextQueue = if (shuffleActive) {
            val rest = effectiveQueue.toMutableList()
            val removalIndex = if (
                effectiveIndex in rest.indices && rest[effectiveIndex].videoId == track.videoId
            ) {
                effectiveIndex
            } else {
                rest.indexOfFirst { it.videoId == track.videoId }
            }
            if (removalIndex in rest.indices) rest.removeAt(removalIndex)
            listOf(track) + rest.shuffled(random)
        } else {
            effectiveQueue
        }
        val nextIndex = if (shuffleActive) 0 else effectiveIndex

        _state.update { current ->
            current.copy(
                track = track,
                queue = nextQueue,
                currentIndex = nextIndex,
                isPlaying = false,
                positionMs = 0L,
                likeStatus = if (track.isLiked) LikeStatus.LIKE else LikeStatus.INDIFFERENT,
            )
        }

        if (gen != generation) return Result.success(Unit)

        return fetchAndPlay(track, gen, recordHistory = true)
    }

    suspend fun next(): Result<Unit> {
        val snapshot = _state.value
        val queue = snapshot.queue
        if (snapshot.track == null || queue.isEmpty()) return Result.success(Unit)
        val currentIndex = snapshot.currentIndex
        if (currentIndex in queue.indices && currentIndex < queue.lastIndex) {
            return loadQueueIndex(currentIndex + 1)
        }
        return when (snapshot.repeatMode) {
            RepeatMode.ALL -> loadQueueIndex(0)
            RepeatMode.NONE, RepeatMode.ONE -> Result.success(Unit)
        }
    }

    suspend fun previous(): Result<Unit> {
        val snapshot = _state.value
        val queue = snapshot.queue
        if (snapshot.track == null || queue.isEmpty()) return Result.success(Unit)
        val currentIndex = snapshot.currentIndex
        if (currentIndex > 0 && currentIndex in queue.indices) {
            return loadQueueIndex(currentIndex - 1)
        }
        if (snapshot.repeatMode == RepeatMode.ALL && queue.size > 1) {
            return loadQueueIndex(queue.lastIndex)
        }
        seekTo(0L)
        return Result.success(Unit)
    }

    suspend fun playAt(index: Int): Result<Unit> {
        val queue = _state.value.queue
        if (index !in queue.indices) {
            return Result.failure(IllegalArgumentException("Invalid queue index: $index"))
        }
        return loadQueueIndex(index)
    }

    fun setShuffle(enabled: Boolean) {
        val snapshot = _state.value
        if (snapshot.shuffle == enabled) return
        if (enabled) {
            originalQueue = snapshot.queue
            val current = snapshot.track
            if (current == null) {
                _state.update { it.copy(shuffle = true) }
                return
            }
            val rest = snapshot.queue.toMutableList()
            val currentIndex = snapshot.currentIndex
            val removalIndex = if (
                currentIndex in rest.indices && rest[currentIndex].videoId == current.videoId
            ) {
                currentIndex
            } else {
                rest.indexOfFirst { it.videoId == current.videoId }
            }
            if (removalIndex in rest.indices) rest.removeAt(removalIndex)
            val shuffledQueue = listOf(current) + rest.shuffled(random)
            _state.update { currentState ->
                currentState.copy(
                    queue = shuffledQueue,
                    currentIndex = 0,
                    shuffle = true,
                )
            }
        } else {
            val restored = originalQueue
            if (restored.isNotEmpty()) {
                val current = snapshot.track
                val restoredIndex = if (current != null) {
                    restored.indexOfFirst { it.videoId == current.videoId }.let { found ->
                        if (found >= 0) found else 0
                    }
                } else {
                    0
                }
                originalQueue = emptyList()
                _state.update { currentState ->
                    currentState.copy(
                        queue = restored,
                        currentIndex = restoredIndex,
                        shuffle = false,
                    )
                }
            } else {
                _state.update { it.copy(shuffle = false) }
            }
        }
    }

    fun setRepeat(mode: RepeatMode) {
        _state.update { it.copy(repeatMode = mode) }
    }

    fun cycleRepeat() {
        val nextMode = when (_state.value.repeatMode) {
            RepeatMode.NONE -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.NONE
        }
        setRepeat(nextMode)
    }

    fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        _state.update { it.copy(volume = clamped) }
        player.setVolume(effectiveVolume())
    }

    fun setMuted(muted: Boolean) {
        _state.update { it.copy(muted = muted) }
        player.setVolume(effectiveVolume())
    }

    fun toggleMute() {
        setMuted(!_state.value.muted)
    }

    suspend fun toggleLike(): Result<Unit> {
        val snapshot = _state.value
        val liked = snapshot.track?.isLiked == true || snapshot.likeStatus == LikeStatus.LIKE
        return setLiked(!liked)
    }

    suspend fun setLiked(liked: Boolean): Result<Unit> {
        val track = _state.value.track
            ?: return Result.failure(IllegalStateException("No track loaded"))
        val result = trackRepository.setLiked(track.videoId, liked)
        if (result.isFailure) return result
        val videoId = track.videoId
        originalQueue = originalQueue.map { entry ->
            if (entry.videoId == videoId) entry.copy(isLiked = liked) else entry
        }
        _state.update { current ->
            val currentTrack = current.track
            if (currentTrack == null || currentTrack.videoId != videoId) {
                current
            } else {
                current.copy(
                    track = currentTrack.copy(isLiked = liked),
                    queue = current.queue.map { entry ->
                        if (entry.videoId == videoId) entry.copy(isLiked = liked) else entry
                    },
                    likeStatus = if (liked) LikeStatus.LIKE else LikeStatus.INDIFFERENT,
                )
            }
        }
        return result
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

    /**
     * Loads [index] from the current queue, updating state immediately and
     * applying the same generation/race protection as [playTrack]. Every
     * queue transition (next/previous/playAt/ended) goes through here so
     * history is recorded once per new load.
     */
    private suspend fun loadQueueIndex(
        index: Int,
        recordHistory: Boolean = true,
    ): Result<Unit> {
        val queue = _state.value.queue
        if (index !in queue.indices) {
            return Result.failure(IllegalArgumentException("Invalid queue index: $index"))
        }
        val track = queue[index]
        val gen = ++generation
        _state.update { current ->
            current.copy(
                track = track,
                queue = current.queue,
                currentIndex = index,
                isPlaying = false,
                positionMs = 0L,
                likeStatus = if (track.isLiked) LikeStatus.LIKE else LikeStatus.INDIFFERENT,
            )
        }
        if (gen != generation) return Result.success(Unit)
        return fetchAndPlay(track, gen, recordHistory)
    }

    private suspend fun fetchAndPlay(
        track: Track,
        gen: Long,
        recordHistory: Boolean,
    ): Result<Unit> {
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
                if (recordHistory) recordHistorySafely(track)
                Result.success(Unit)
            },
            onFailure = { error ->
                _state.update { it.copy(isPlaying = false) }
                Result.failure(error)
            },
        )
    }

    private suspend fun recordHistorySafely(track: Track) {
        try {
            historyRepository.recordPlay(track.videoId)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Throwable) {
            // History failures must never break playback.
        }
    }

    private suspend fun handleTrackEndedSafely() {
        try {
            onTrackEnded()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Throwable) {
            // An ended-handling failure must never kill the playback state collector.
        }
    }

    private suspend fun onTrackEnded() {
        val snapshot = _state.value
        val track = snapshot.track ?: return
        val queue = snapshot.queue
        if (queue.isEmpty()) return
        when (snapshot.repeatMode) {
            RepeatMode.ONE -> {
                seekTo(0L)
                player.resume()
                _state.update { it.copy(isPlaying = true, positionMs = 0L) }
            }
            RepeatMode.ALL -> {
                val nextIndex = if (snapshot.currentIndex + 1 < queue.size) {
                    snapshot.currentIndex + 1
                } else {
                    0
                }
                loadQueueIndex(nextIndex)
            }
            RepeatMode.NONE -> {
                val currentIndex = snapshot.currentIndex
                if (currentIndex in queue.indices && currentIndex < queue.lastIndex) {
                    loadQueueIndex(currentIndex + 1)
                } else {
                    _state.update {
                        it.copy(
                            isPlaying = false,
                            positionMs = track.durationMs,
                        )
                    }
                }
            }
        }
    }

    private fun updatePositionFromPlayer() {
        val snapshot = _state.value
        val track = snapshot.track
        if (!snapshot.isPlaying || track == null) return
        val rawPosition = player.currentPositionMs()
        val duration = player.durationMs()
        val clamped = if (duration > 0L) {
            rawPosition.coerceIn(0L, duration)
        } else {
            rawPosition.coerceAtLeast(0L)
        }
        if (clamped != snapshot.positionMs) {
            _state.update { current ->
                if (current.isPlaying && current.track != null) {
                    current.copy(positionMs = clamped)
                } else {
                    current
                }
            }
        }
    }

    private fun effectiveVolume(): Float = when {
        _state.value.muted -> 0f
        audioFocus.isDucked.value -> _state.value.volume * DUCK_FACTOR
        else -> _state.value.volume
    }

    private companion object {
        const val DUCK_FACTOR = 0.2f
        const val TICK_MS = 500L
    }
}
