package com.ytmusic.remote.playback

import com.ytmusic.remote.data.model.PlaybackSnapshot
import com.ytmusic.remote.data.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Notification content mapping.
 *
 * Building an actual `Notification` needs the Android framework, so the pure
 * [NotificationContent] mapping is what runs here: title/artist fallbacks,
 * progress clamping, artwork pass-through and the prev / play-pause / next
 * action order that the MediaStyle notification renders.
 */
class NotificationManagerTest {

    private val track = Track(
        videoId = "dQw4w9WgXcQ",
        title = "Never Gonna Give You Up",
        artist = "Rick Astley",
        album = "Whenever You Need Somebody",
        durationMs = 212_000L,
        thumbnailUrl = "https://i.ytimg.com/vi/dQw4w9WgXcQ/hq.jpg",
    )

    @Test
    fun `a playing snapshot renders title, artist and the three transport actions`() {
        val content = NotificationContent.from(
            PlaybackSnapshot(track = track, isPlaying = true, positionMs = 45_000L),
        )

        assertEquals("Never Gonna Give You Up", content.title)
        assertEquals("Rick Astley", content.artist)
        assertTrue(content.isPlaying)
        assertEquals(
            listOf(
                PlaybackNotificationAction.PREVIOUS,
                PlaybackNotificationAction.TOGGLE_PLAY_PAUSE,
                PlaybackNotificationAction.NEXT,
            ),
            content.actions,
        )
    }

    @Test
    fun `a paused snapshot keeps the same actions with the toggle representing play`() {
        val content = NotificationContent.from(
            PlaybackSnapshot(track = track, isPlaying = false, positionMs = 10_000L),
        )

        assertFalse(content.isPlaying)
        assertEquals(PlaybackNotificationAction.TOGGLE_PLAY_PAUSE, content.actions[1])
        assertEquals("Play", content.toggleLabel)
    }

    @Test
    fun `a playing snapshot labels the toggle Pause`() {
        val content = NotificationContent.from(
            PlaybackSnapshot(track = track, isPlaying = true),
        )

        assertEquals("Pause", content.toggleLabel)
    }

    @Test
    fun `an empty snapshot shows a placeholder and no progress`() {
        val content = NotificationContent.from(PlaybackSnapshot(track = null))

        assertEquals("Nothing playing", content.title)
        assertEquals("Sonara", content.artist)
        assertFalse(content.isPlaying)
        assertNull(content.progress)
        assertNull(content.artworkUrl)
    }

    @Test
    fun `a blank track title falls back to Nothing playing`() {
        val content = NotificationContent.from(
            PlaybackSnapshot(track = track.copy(title = "  ")),
        )

        assertEquals("Nothing playing", content.title)
        assertEquals("Rick Astley", content.artist)
    }

    @Test
    fun `a blank track artist falls back to Sonara`() {
        val content = NotificationContent.from(
            PlaybackSnapshot(track = track.copy(artist = "")),
        )

        assertEquals("Never Gonna Give You Up", content.title)
        assertEquals("Sonara", content.artist)
    }

    @Test
    fun `progress carries the current position and track duration`() {
        val content = NotificationContent.from(
            PlaybackSnapshot(track = track, isPlaying = true, positionMs = 45_000L),
        )

        val progress = requireNotNull(content.progress)
        assertEquals(45_000L, progress.positionMs)
        assertEquals(212_000L, progress.durationMs)
    }

    @Test
    fun `an explicit local position overrides the snapshot position`() {
        val content = NotificationContent.from(
            PlaybackSnapshot(track = track, isPlaying = true, positionMs = 1_000L),
            positionMs = 60_000L,
        )

        assertEquals(60_000L, content.progress?.positionMs)
    }

    @Test
    fun `a position past the end is clamped to the duration`() {
        val content = NotificationContent.from(
            PlaybackSnapshot(track = track, isPlaying = true, positionMs = 999_999L),
        )

        assertEquals(212_000L, content.progress?.positionMs)
        assertEquals(212_000L, content.progress?.durationMs)
    }

    @Test
    fun `a negative position is clamped to zero`() {
        val content = NotificationContent.from(
            PlaybackSnapshot(track = track, isPlaying = true, positionMs = -5_000L),
        )

        assertEquals(0L, content.progress?.positionMs)
    }

    @Test
    fun `a track without a known duration has no progress bar`() {
        val content = NotificationContent.from(
            PlaybackSnapshot(track = track.copy(durationMs = 0L), isPlaying = true, positionMs = 5_000L),
        )

        assertNull(content.progress)
    }

    @Test
    fun `artwork url is passed through for the notification`() {
        val content = NotificationContent.from(
            PlaybackSnapshot(track = track, isPlaying = true),
        )

        assertEquals("https://i.ytimg.com/vi/dQw4w9WgXcQ/hq.jpg", content.artworkUrl)
    }
}
