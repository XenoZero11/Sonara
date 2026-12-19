package com.ytmusic.remote.fake

import com.ytmusic.remote.data.model.StreamSource
import com.ytmusic.remote.playback.PlaybackEngine
import com.ytmusic.remote.playback.PlaybackState

/** Shared JVM double for the media3 engine behind `ExoPlayerWrapper`. */
class FakePlaybackEngine : PlaybackEngine {

    var stateListener: ((PlaybackState) -> Unit)? = null

    val played = mutableListOf<StreamSource>()
    var pauseCalls = 0
        private set
    var resumeCalls = 0
        private set
    var stopCalls = 0
        private set
    val seeks = mutableListOf<Long>()
    val volumes = mutableListOf<Float>()
    var released = false
        private set

    /** Position reported by [currentPositionMs]; tests set it to simulate progress. */
    var simulatedPositionMs: Long = 0L
    /** Duration reported by [durationMs]; 0 mimics an unknown/unset duration. */
    var simulatedDurationMs: Long = 0L

    override fun setListener(listener: (PlaybackState) -> Unit) {
        stateListener = listener
    }

    override fun prepareAndPlay(source: StreamSource) {
        played += source
        stateListener?.invoke(PlaybackState.READY)
    }

    override fun pause() {
        pauseCalls++
    }

    override fun resume() {
        resumeCalls++
    }

    override fun seekTo(positionMs: Long) {
        seeks += positionMs
    }

    override fun setVolume(volume: Float) {
        volumes += volume
    }

    override fun release() {
        released = true
        stateListener?.invoke(PlaybackState.IDLE)
    }

    override fun currentPositionMs(): Long = simulatedPositionMs

    override fun durationMs(): Long = simulatedDurationMs

    override fun stop() {
        stopCalls++
        stateListener?.invoke(PlaybackState.IDLE)
    }

    fun emit(state: PlaybackState) {
        stateListener?.invoke(state)
    }
}
