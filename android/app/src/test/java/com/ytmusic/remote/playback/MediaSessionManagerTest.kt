package com.ytmusic.remote.playback

import com.ytmusic.remote.data.model.PlaybackCommand
import com.ytmusic.remote.fake.FakePlaybackTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Media session callback → control-socket command mapping.
 *
 * The media3 `MediaSession` itself needs a `Player` and an Android looper, so
 * the manager talks to a [MediaSessionBridge]. The bridge is what the real
 * implementation hooks up to `MediaSession.Callback` and a `ForwardingPlayer`;
 * this test drives the same callback interface a lock-screen or notification
 * button would.
 */
class MediaSessionManagerTest {

    private class FakeBridge : MediaSessionBridge {
        var capturedCallback: MediaSessionCallback? = null
        var mediaId: String? = "dQw4w9WgXcQ"
        var releaseCount = 0
        var session: androidx.media3.session.MediaSession? = null

        override fun setCallback(callback: MediaSessionCallback) {
            this.capturedCallback = callback
        }

        override fun currentMediaId(): String? = mediaId

        override fun mediaSession(): androidx.media3.session.MediaSession? = session

        override fun release() {
            releaseCount++
        }
    }

    private val transport = FakePlaybackTransport()
    private val bridge = FakeBridge()
    private val manager = MediaSessionManager(transport, bridge)

    private val callback: MediaSessionCallback
        get() = checkNotNull(bridge.capturedCallback) { "manager must register a callback" }

    @Test
    fun `onPlay sends PLAY to the desktop`() {
        callback.onPlay()

        assertEquals(listOf<PlaybackCommand>(PlaybackCommand.Play), transport.sent)
    }

    @Test
    fun `onPause sends PAUSE to the desktop`() {
        callback.onPause()

        assertEquals(listOf<PlaybackCommand>(PlaybackCommand.Pause), transport.sent)
    }

    @Test
    fun `onSeekTo sends the requested position`() {
        callback.onSeekTo(45_000L)

        assertEquals(listOf<PlaybackCommand>(PlaybackCommand.Seek(45_000L)), transport.sent)
    }

    @Test
    fun `a negative seek is clamped to the start`() {
        callback.onSeekTo(-10L)

        assertEquals(listOf<PlaybackCommand>(PlaybackCommand.Seek(0L)), transport.sent)
    }

    @Test
    fun `onSkipToNext sends NEXT`() {
        callback.onSkipToNext()

        assertEquals(listOf<PlaybackCommand>(PlaybackCommand.Next), transport.sent)
    }

    @Test
    fun `onSkipToPrevious sends PREVIOUS`() {
        callback.onSkipToPrevious()

        assertEquals(listOf<PlaybackCommand>(PlaybackCommand.Previous), transport.sent)
    }

    @Test
    fun `a thumbs-up rating likes the current track`() {
        callback.onSetRating(SessionRating.THUMB_UP)

        assertEquals(listOf<PlaybackCommand>(PlaybackCommand.Like("dQw4w9WgXcQ")), transport.sent)
    }

    @Test
    fun `a thumbs-down rating dislikes the current track`() {
        callback.onSetRating(SessionRating.THUMB_DOWN)

        assertEquals(listOf<PlaybackCommand>(PlaybackCommand.Dislike("dQw4w9WgXcQ")), transport.sent)
    }

    @Test
    fun `a heart rating likes the current track`() {
        callback.onSetRating(SessionRating.HEART)

        assertEquals(listOf<PlaybackCommand>(PlaybackCommand.Like("dQw4w9WgXcQ")), transport.sent)
    }

    @Test
    fun `a rating with no current track is ignored`() {
        bridge.mediaId = null

        callback.onSetRating(SessionRating.THUMB_UP)

        assertTrue(transport.sent.isEmpty())
    }

    @Test
    fun `release delegates to the bridge`() {
        manager.release()

        assertEquals(1, bridge.releaseCount)
    }
}
