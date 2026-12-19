package com.ytmusic.remote.playback

import com.ytmusic.remote.data.model.StreamSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The ExoPlayer wrapper, driven through its [PlaybackEngine] seam.
 *
 * `ExoPlayer` needs an Android looper and audio stack, so the media3 engine is
 * replaced by a fake here. What this pins: the wrapper forwards every call,
 * clamps user-controlled numbers, mirrors player state into `playbackStateFlow`
 * and — critically — passes the stream's `userAgent` through untouched, because
 * googlevideo rejects yt-dlp URLs without it.
 */
class ExoPlayerWrapperTest {

    private class FakePlaybackEngine : PlaybackEngine {
        var capturedListener: ((PlaybackState) -> Unit)? = null
        val played = mutableListOf<StreamSource>()
        var pauseCount = 0
        var resumeCount = 0
        val seeks = mutableListOf<Long>()
        val volumes = mutableListOf<Float>()
        var releaseCount = 0
        var stopCount = 0
        var reportedPositionMs = 0L
        var reportedDurationMs = 0L

        override fun prepareAndPlay(source: StreamSource) {
            played += source
        }

        override fun pause() {
            pauseCount++
        }

        override fun resume() {
            resumeCount++
        }

        override fun seekTo(positionMs: Long) {
            seeks += positionMs
        }

        override fun setVolume(volume: Float) {
            volumes += volume
        }

        override fun release() {
            releaseCount++
        }

        override fun currentPositionMs(): Long = reportedPositionMs

        override fun durationMs(): Long = reportedDurationMs

        override fun stop() {
            stopCount++
        }

        override fun setListener(listener: (PlaybackState) -> Unit) {
            this.capturedListener = listener
        }
    }

    private val engine = FakePlaybackEngine()
    private val wrapper = ExoPlayerWrapper(engine)

    private val source = StreamSource(
        videoId = "dQw4w9WgXcQ",
        url = "https://rr1.googlevideo.test/videoplayback?expire=1",
        userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) yt-dlp/2024",
        mimeType = "audio/mp4",
        expiresInSeconds = 21_600,
    )

    @Test
    fun `play forwards url and userAgent to the engine`() {
        wrapper.play(source)

        assertEquals(listOf(source), engine.played)
        assertEquals(source.url, wrapper.currentSource?.url)
        assertEquals(source.userAgent, wrapper.currentSource?.userAgent)
        assertEquals("dQw4w9WgXcQ", wrapper.currentVideoId)
        assertEquals(source, wrapper.currentSource)
    }

    @Test
    fun `play keeps the full stream source including its user agent`() {
        wrapper.play(source)

        assertEquals(
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) yt-dlp/2024",
            engine.played.single().userAgent,
        )
    }

    @Test
    fun `a source without a user agent is still accepted`() {
        val plain = StreamSource(videoId = "abc12345678", url = "https://example.test/audio.mp3")

        wrapper.play(plain)

        assertNull(engine.played.single().userAgent)
        assertNull(wrapper.currentSource?.userAgent)
    }

    @Test
    fun `engine state changes are mirrored into playbackStateFlow`() = runTest {
        assertEquals(PlaybackState.IDLE, wrapper.playbackStateFlow.first())

        engine.capturedListener?.invoke(PlaybackState.BUFFERING)
        assertEquals(PlaybackState.BUFFERING, wrapper.playbackStateFlow.first())

        engine.capturedListener?.invoke(PlaybackState.READY)
        assertEquals(PlaybackState.READY, wrapper.playbackStateFlow.first())

        engine.capturedListener?.invoke(PlaybackState.ENDED)
        assertEquals(PlaybackState.ENDED, wrapper.playbackStateFlow.first())
    }

    @Test
    fun `pause delegates to the engine`() {
        wrapper.pause()

        assertEquals(1, engine.pauseCount)
    }

    @Test
    fun `resume delegates to the engine`() {
        wrapper.resume()

        assertEquals(1, engine.resumeCount)
    }

    @Test
    fun `seekTo forwards a valid position`() {
        wrapper.seekTo(45_000L)

        assertEquals(listOf(45_000L), engine.seeks)
    }

    @Test
    fun `seekTo clamps a negative position to zero`() {
        wrapper.seekTo(-1L)

        assertEquals(listOf(0L), engine.seeks)
    }

    @Test
    fun `setVolume clamps outside zero to one`() {
        wrapper.setVolume(1.5f)
        wrapper.setVolume(-0.2f)
        wrapper.setVolume(0.4f)

        assertEquals(listOf(1f, 0f, 0.4f), engine.volumes)
    }

    @Test
    fun `release releases the engine and resets state to idle`() = runTest {
        engine.capturedListener?.invoke(PlaybackState.READY)

        wrapper.release()

        assertEquals(1, engine.releaseCount)
        assertEquals(PlaybackState.IDLE, wrapper.playbackStateFlow.first())
    }

    @Test
    fun `currentPositionMs delegates to the engine`() {
        engine.reportedPositionMs = 42_000L

        assertEquals(42_000L, wrapper.currentPositionMs())
    }

    @Test
    fun `durationMs delegates to the engine`() {
        engine.reportedDurationMs = 212_000L

        assertEquals(212_000L, wrapper.durationMs())
    }

    @Test
    fun `stop stops the engine, clears the source and resets state to idle`() = runTest {
        wrapper.play(source)
        engine.capturedListener?.invoke(PlaybackState.READY)

        wrapper.stop()

        assertEquals(1, engine.stopCount)
        assertNull(wrapper.currentSource)
        assertNull(wrapper.currentVideoId)
        assertEquals(PlaybackState.IDLE, wrapper.playbackStateFlow.first())
    }
}
