package com.ytmusic.remote.data.db

import com.ytmusic.remote.data.db.entities.PlaylistEntity
import com.ytmusic.remote.data.db.entities.TrackEntity
import com.ytmusic.remote.data.db.entities.toDomain
import com.ytmusic.remote.data.db.entities.toEntity
import com.ytmusic.remote.data.model.Playlist
import com.ytmusic.remote.data.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The DAO SQL itself cannot run here (Room needs an Android runtime), so this
 * covers the half that can be proven on the JVM: the cache row and the domain
 * object must not lose or mangle fields on the way in and out. A dropped field
 * means stale or blank UI after an offline cache hit, which no compile check
 * would catch.
 */
class EntityMapperTest {

    private val track = Track(
        videoId = "dQw4w9WgXcQ",
        title = "Never Gonna Give You Up",
        artist = "Rick Astley",
        album = "Whenever You Need Somebody",
        durationMs = 212_000,
        thumbnailUrl = "https://example.test/thumb.jpg",
        isLiked = true,
        setVideoId = "set-1",
    )

    @Test
    fun `track survives a round trip through the cache`() {
        val restored = track.toEntity().toDomain()

        assertEquals("dQw4w9WgXcQ", restored.videoId)
        assertEquals("Never Gonna Give You Up", restored.title)
        assertEquals("Rick Astley", restored.artist)
        assertEquals("Whenever You Need Somebody", restored.album)
        assertEquals(212_000, restored.durationMs)
        assertEquals("https://example.test/thumb.jpg", restored.thumbnailUrl)
        assertTrue(restored.isLiked)
        assertEquals("set-1", restored.setVideoId)
    }

    @Test
    fun `absent album and artwork stay absent`() {
        val bare = track.copy(album = null, thumbnailUrl = null, setVideoId = null)

        val restored = bare.toEntity().toDomain()

        assertNull(restored.album)
        assertNull(restored.thumbnailUrl)
        assertNull(restored.setVideoId)
        assertEquals("dQw4w9WgXcQ", restored.videoId)
    }

    @Test
    fun `like state is what the row says, not a default`() {
        val unliked = track.copy(isLiked = false).toEntity()

        assertFalse(unliked.isLiked)
        assertFalse(unliked.toDomain().isLiked)
    }

    @Test
    fun `entity carries the video id as its key so the cache upserts instead of duplicating`() {
        val entity = track.toEntity()

        assertEquals("dQw4w9WgXcQ", entity.videoId)
        assertTrue(entity.addedAt > 0L)
    }

    @Test
    fun `playlist survives a round trip through the cache`() {
        val playlist = Playlist(
            playlistId = "PLnew123",
            title = "New Playlist",
            description = "Created from Android",
            thumbnailUrl = "https://example.test/cover.jpg",
            trackCount = 42,
            isOwner = true,
        )

        val restored = playlist.toEntity().toDomain()

        assertEquals("PLnew123", restored.playlistId)
        assertEquals("New Playlist", restored.title)
        assertEquals("Created from Android", restored.description)
        assertEquals("https://example.test/cover.jpg", restored.thumbnailUrl)
        assertEquals(42, restored.trackCount)
        assertTrue(restored.isOwner)
    }

    @Test
    fun `playlist without description or cover keeps nulls`() {
        val bare = Playlist(
            playlistId = "PLbare",
            title = "Bare",
            description = null,
            thumbnailUrl = null,
            trackCount = 0,
            isOwner = false,
        )

        val entity = bare.toEntity()

        assertNull(entity.description)
        assertNull(entity.thumbnailUrl)
        assertFalse(entity.isOwner)
    }

    @Test
    fun `entity constructor stays usable for hand-built rows in tests`() {
        // Keeps the shape the plan documented: every cache column available
        // positionally is not required, but the primary key must be first.
        val entity = TrackEntity(
            videoId = "vid",
            title = "Test",
            artist = "Artist",
            album = null,
            durationMs = 1_000,
            thumbnailUrl = null,
        )

        assertEquals("vid", entity.videoId)
        assertFalse(entity.isLiked)
    }

    @Test
    fun `playlist entity starts unowned and fresh`() {
        val entity = PlaylistEntity(
            playlistId = "PLx",
            title = "X",
            description = null,
            thumbnailUrl = null,
            trackCount = 0,
            isOwner = false,
        )

        assertTrue(entity.updatedAt > 0L)
    }
}
