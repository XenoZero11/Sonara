package com.ytmusic.remote.data.supabase

import com.ytmusic.remote.data.supabase.dto.NewTrackRow
import com.ytmusic.remote.data.supabase.dto.PlaylistRow
import com.ytmusic.remote.data.supabase.dto.TrackRow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure mapping and serialization tests for the Supabase DTO layer.
 *
 * No network calls: these lock the contract between PostgREST row shapes and
 * domain models, plus the LIKE-pattern escaping used by search.
 */
class SupabaseMappersTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `track row maps uuid to videoId and passes like and cover url through`() {
        val row = TrackRow(
            id = "0b6b5a0e-7d3d-4c5d-9a4e-2b1f3c4d5e6f",
            userId = "u1",
            title = "Song",
            artist = "Artist",
            album = "Album",
            durationMs = 123_000,
            audioPath = "u1/t1.mp3",
            coverPath = "u1/t1.jpg",
            createdAt = "2026-12-18T00:00:00Z",
        )

        val track = row.toDomain(isLiked = true, coverUrl = "https://example.test/cover.jpg")

        assertEquals("0b6b5a0e-7d3d-4c5d-9a4e-2b1f3c4d5e6f", track.videoId)
        assertEquals("Song", track.title)
        assertEquals("Artist", track.artist)
        assertEquals("Album", track.album)
        assertEquals(123_000L, track.durationMs)
        assertTrue(track.isLiked)
        assertEquals("https://example.test/cover.jpg", track.thumbnailUrl)
        assertEquals("u1/t1.mp3", track.audioPath)
        assertEquals("u1/t1.jpg", track.coverPath)
        assertNull(track.setVideoId)
    }

    @Test
    fun `null artist and null duration map to empty artist and zero duration`() {
        val row = TrackRow(
            id = "t1",
            userId = "u1",
            title = "Song",
            artist = null,
            album = null,
            durationMs = null,
            audioPath = "u1/t1.mp3",
            coverPath = null,
        )

        val track = row.toDomain(isLiked = false, coverUrl = null)

        assertEquals("", track.artist)
        assertNull(track.album)
        assertEquals(0L, track.durationMs)
        assertFalse(track.isLiked)
        assertNull(track.thumbnailUrl)
        assertEquals("u1/t1.mp3", track.audioPath)
        assertNull(track.coverPath)
    }

    @Test
    fun `negative duration is clamped to zero`() {
        val row = TrackRow(
            id = "t1",
            userId = "u1",
            title = "Song",
            durationMs = -500,
            audioPath = "u1/t1.mp3",
        )

        val track = row.toDomain(isLiked = false, coverUrl = null)

        assertEquals(0L, track.durationMs)
    }

    @Test
    fun `new track row maps to unliked track without thumbnail`() {
        val row = NewTrackRow(
            id = "t1",
            userId = "u1",
            title = "Uploaded",
            artist = "Artist",
            album = "Album",
            durationMs = 5_000,
            audioPath = "u1/t1.mp3",
            coverPath = "u1/t1.png",
        )

        val track = row.toDomain()

        assertEquals("t1", track.videoId)
        assertEquals("Uploaded", track.title)
        assertEquals("Artist", track.artist)
        assertEquals("Album", track.album)
        assertEquals(5_000L, track.durationMs)
        assertFalse(track.isLiked)
        assertNull(track.thumbnailUrl)
        assertEquals("u1/t1.mp3", track.audioPath)
        assertEquals("u1/t1.png", track.coverPath)
        assertNull(track.setVideoId)
    }

    @Test
    fun `playlist row maps to owned playlist with given track count`() {
        val row = PlaylistRow(
            id = "p1",
            userId = "u1",
            name = "Road Trip",
            description = "Driving songs",
            createdAt = "2026-12-18T00:00:00Z",
            updatedAt = "2026-12-18T01:00:00Z",
        )

        val playlist = row.toDomain(trackCount = 3)

        assertEquals("p1", playlist.playlistId)
        assertEquals("Road Trip", playlist.title)
        assertEquals("Driving songs", playlist.description)
        assertNull(playlist.thumbnailUrl)
        assertEquals(3, playlist.trackCount)
        assertTrue(playlist.isOwner)
    }

    @Test
    fun `playlist row with null description keeps null`() {
        val row = PlaylistRow(
            id = "p1",
            userId = "u1",
            name = "Empty",
            description = null,
        )

        val playlist = row.toDomain(trackCount = 0)

        assertNull(playlist.description)
        assertEquals(0, playlist.trackCount)
        assertTrue(playlist.isOwner)
    }

    @Test
    fun `escapeLikePattern escapes backslash percent and underscore`() {
        assertEquals("50\\%\\_a\\\\b", escapeLikePattern("50%_a\\b"))
    }

    @Test
    fun `track row json example deserializes with snake case names`() {
        val payload =
            """{"id":"t1","user_id":"u1","title":"Song","artist":null,"album":null,"duration_ms":123000,"audio_path":"u1/t1.mp3","cover_path":null,"created_at":"2026-12-18T00:00:00Z"}"""

        val row = json.decodeFromString<TrackRow>(payload)

        assertEquals("t1", row.id)
        assertEquals("u1", row.userId)
        assertEquals("Song", row.title)
        assertNull(row.artist)
        assertNull(row.album)
        assertEquals(123_000, row.durationMs)
        assertEquals("u1/t1.mp3", row.audioPath)
        assertNull(row.coverPath)
        assertEquals("2026-12-18T00:00:00Z", row.createdAt)
    }

    @Test
    fun `new track row serializes snake case keys and omits timestamps`() {
        val encoded = json.encodeToString(
            NewTrackRow(
                id = "t1",
                userId = "u1",
                title = "Song",
                durationMs = 1_000,
                audioPath = "u1/t1.mp3",
            )
        )

        assertTrue(encoded.contains("\"user_id\":\"u1\""))
        assertTrue(encoded.contains("\"duration_ms\":1000"))
        assertTrue(encoded.contains("\"audio_path\":\"u1/t1.mp3\""))
        assertFalse(encoded.contains("created_at"))
    }
}
