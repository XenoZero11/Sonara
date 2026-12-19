package com.ytmusic.remote.playback

import com.ytmusic.remote.data.model.StreamSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression coverage for the Media3 threading contract: `ExoPlayer` must only
 * be touched on the main thread, while [PlayerController] drives playback from
 * its application scope (an IO dispatcher) and from main-thread UI/service
 * callers. [MainThreadPlaybackEngine] must marshal every call before it reaches
 * the delegate engine.
 */
class MainThreadPlaybackEngineTest {

    private class FakeMainThread : MainThread {
        private var executing = false

        override fun isMainThread(): Boolean = executing

        override fun post(block: () -> Unit) {
            runOnMain(block)
        }

        override fun <T> call(block: () -> T): T = runOnMain(block)

        private fun <T> runOnMain(block: () -> T): T {
            val previous = executing
            executing = true
            return try {
                block()
            } finally {
                executing = previous
            }
        }
    }

    private class RecordingEngine(
        private val mainThread: MainThread,
    ) : PlaybackEngine {
        val calls = mutableListOf<String>()
        val sawMainThread = mutableListOf<Boolean>()
        var capturedListener: ((PlaybackState) -> Unit)? = null
        var reportedPositionMs = 0L
        var reportedDurationMs = 0L

        private fun record(name: String) {
            calls += name
            sawMainThread += mainThread.isMainThread()
        }

        override fun setListener(listener: (PlaybackState) -> Unit) {
            record("setListener")
            capturedListener = listener
        }

        override fun prepareAndPlay(source: StreamSource) {
            record("prepareAndPlay:${source.videoId}")
        }

        override fun pause() {
            record("pause")
        }

        override fun resume() {
            record("resume")
        }

        override fun seekTo(positionMs: Long) {
            record("seekTo:$positionMs")
        }

        override fun setVolume(volume: Float) {
            record("setVolume:$volume")
        }

        override fun release() {
            record("release")
        }

        override fun currentPositionMs(): Long {
            record("currentPositionMs")
            return reportedPositionMs
        }

        override fun durationMs(): Long {
            record("durationMs")
            return reportedDurationMs
        }

        override fun stop() {
            record("stop")
        }
    }

    private val mainThread = FakeMainThread()
    private val delegate = RecordingEngine(mainThread)
    private val engine = MainThreadPlaybackEngine(delegate, mainThread)

    @Test
    fun `every engine method is executed on the main thread`() {
        var capturedState: PlaybackState? = null
        engine.setListener { capturedState = it }
        delegate.capturedListener?.invoke(PlaybackState.READY)

        engine.prepareAndPlay(StreamSource("track-1", "https://example.test/a.mp3"))
        engine.pause()
        engine.resume()
        engine.seekTo(12_000L)
        engine.setVolume(0.5f)
        delegate.reportedPositionMs = 34_000L
        assertEquals(34_000L, engine.currentPositionMs())
        delegate.reportedDurationMs = 180_000L
        assertEquals(180_000L, engine.durationMs())
        engine.stop()
        engine.release()

        assertEquals(PlaybackState.READY, capturedState)
        assertEquals(
            listOf(
                "setListener",
                "prepareAndPlay:track-1",
                "pause",
                "resume",
                "seekTo:12000",
                "setVolume:0.5",
                "currentPositionMs",
                "durationMs",
                "stop",
                "release",
            ),
            delegate.calls,
        )
        assertTrue(delegate.sawMainThread.all { it })
    }

    @Test
    fun `engine calls never run off the main thread`() {
        engine.prepareAndPlay(StreamSource("track-1", "https://example.test/a.mp3"))

        assertTrue(delegate.calls.isNotEmpty())
        assertFalse(delegate.sawMainThread.any { !it })
    }
}
