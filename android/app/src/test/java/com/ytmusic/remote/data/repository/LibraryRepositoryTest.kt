package com.ytmusic.remote.data.repository

import com.ytmusic.remote.data.api.dto.ArtistDto
import com.ytmusic.remote.data.api.dto.LibraryTracksResponse
import com.ytmusic.remote.data.api.dto.PlaylistDto
import com.ytmusic.remote.data.api.dto.PlaylistsResponse
import com.ytmusic.remote.data.api.dto.ThumbnailDto
import com.ytmusic.remote.data.api.dto.TrackDto
import com.ytmusic.remote.data.db.entities.PlaylistEntity
import com.ytmusic.remote.data.db.entities.TrackEntity
import com.ytmusic.remote.fake.FakePlaylistDao
import com.ytmusic.remote.fake.FakeTrackDao
import com.ytmusic.remote.fake.FakeYTMusicApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * The library is the app's offline-first surface: the desktop app is often
 * closed, so liked songs and playlists must render from the cache while the
 * network call fails. The tests below pin that behaviour down, plus the one
 * thing a cache can get wrong — keeping rows the server has already dropped.
 */
class LibraryRepositoryTest {

    private val api = FakeYTMusicApi()
    private val trackDao = FakeTrackDao()
    private val playlistDao = FakePlaylistDao()
    private val repo = LibraryRepository(api, trackDao, playlistDao)

    private val song = TrackDto(
        videoId = "dQw4w9WgXcQ",
        title = "Never Gonna Give You Up",
        artists = listOf(ArtistDto("Rick Astley")),
        duration = "3:32",
        durationSeconds = 212,
        thumbnails = listOf(ThumbnailDto("https://example.test/thumb.jpg", 1280, 720)),
    )

    private val playlist = PlaylistDto(
        playlistId = "PLnew123",
        title = "New Playlist",
        description = "Created from Android",
        thumbnails = listOf(ThumbnailDto("https://example.test/cover.jpg")),
        trackCount = 42,
        isOwner = true,
    )

    @Test
    fun `liked songs map to domain tracks and are cached as liked`() = runTest {
        api.likedSongsResponse = LibraryTracksResponse(tracks = listOf(song), total = 1)

        val result = repo.getLikedSongs()

        assertTrue(result.isSuccess)
        val tracks = result.getOrThrow()
        assertEquals(1, tracks.size)
        assertTrue(tracks[0].isLiked)
        assertEquals("https://example.test/thumb.jpg", tracks[0].thumbnailUrl)
        assertTrue(trackDao.rows.getValue("dQw4w9WgXcQ").isLiked)
    }

    @Test
    fun `liked songs are requested with the caller's paging`() = runTest {
        api.likedSongsResponse = LibraryTracksResponse(tracks = emptyList())

        repo.getLikedSongs(limit = 25, page = 2)

        assertEquals(25 to 2, api.likedSongsCalls.single())
    }

    @Test
    fun `liked songs fall back to cached likes when the server is down`() = runTest {
        trackDao.insert(
            TrackEntity(
                videoId = "cached",
                title = "Cached Like",
                artist = "Artist",
                album = null,
                durationMs = 1_000,
                isLiked = true,
            ),
        )
        trackDao.insert(
            TrackEntity(
                videoId = "notliked",
                title = "Unliked",
                artist = "Artist",
                album = null,
                durationMs = 1_000,
                isLiked = false,
            ),
        )
        api.failure = IOException("Connection refused")

        val result = repo.getLikedSongs()

        assertEquals(listOf("cached"), result.getOrThrow().map { it.videoId })
    }

    @Test
    fun `liked songs fail when the cache is empty instead of pretending success`() = runTest {
        api.failure = IOException("Connection refused")

        val result = repo.getLikedSongs()

        assertTrue(result.isFailure)
    }

    @Test
    fun `the liked-songs cache is a flow the UI can observe`() = runTest {
        api.likedSongsResponse = LibraryTracksResponse(tracks = listOf(song))

        repo.getLikedSongs()

        assertEquals(listOf("dQw4w9WgXcQ"), repo.observeLikedSongs().first().map { it.videoId })
    }

    @Test
    fun `playlists map to domain and keep owner and cover art`() = runTest {
        api.playlistsResponse = PlaylistsResponse(playlists = listOf(playlist))

        val result = repo.getPlaylists()

        assertTrue(result.isSuccess)
        val lists = result.getOrThrow()
        assertEquals("PLnew123", lists[0].playlistId)
        assertEquals("https://example.test/cover.jpg", lists[0].thumbnailUrl)
        assertEquals(42, lists[0].trackCount)
        assertTrue(lists[0].isOwner)
        assertTrue(playlistDao.rows.containsKey("PLnew123"))
    }

    @Test
    fun `playlist without optional fields degrades instead of throwing`() = runTest {
        api.playlistsResponse = PlaylistsResponse(
            playlists = listOf(PlaylistDto(playlistId = "PLbare", title = "Bare")),
        )

        val list = repo.getPlaylists().getOrThrow().single()

        assertEquals(0, list.trackCount)
        assertFalse(list.isOwner)
    }

    @Test
    fun `a refresh replaces the playlist table so deleted playlists disappear`() = runTest {
        playlistDao.insert(
            PlaylistEntity(
                playlistId = "PLgone",
                title = "Deleted on desktop",
                description = null,
                thumbnailUrl = null,
                trackCount = 1,
                isOwner = true,
            ),
        )
        api.playlistsResponse = PlaylistsResponse(playlists = listOf(playlist))

        repo.getPlaylists()

        assertFalse(playlistDao.rows.containsKey("PLgone"))
        assertEquals(setOf("PLnew123"), playlistDao.rows.keys)
    }

    @Test
    fun `playlists fall back to the cache when the server is down`() = runTest {
        playlistDao.insert(
            PlaylistEntity(
                playlistId = "PLcached",
                title = "Cached",
                description = null,
                thumbnailUrl = null,
                trackCount = 3,
                isOwner = false,
            ),
        )
        api.failure = IOException("Connection refused")

        val result = repo.getPlaylists()

        assertEquals(listOf("PLcached"), result.getOrThrow().map { it.playlistId })
    }

    @Test
    fun `playlists fail when there is nothing cached`() = runTest {
        api.failure = IOException("Connection refused")

        assertTrue(repo.getPlaylists().isFailure)
    }

    @Test
    fun `marking a track unliked clears the cached like so the offline library drops it`() = runTest {
        api.likedSongsResponse = LibraryTracksResponse(tracks = listOf(song))

        repo.getLikedSongs()
        repo.markUnliked("dQw4w9WgXcQ")

        assertFalse(trackDao.rows.getValue("dQw4w9WgXcQ").isLiked)
        assertTrue(repo.observeLikedSongs().first().isEmpty())
    }

    @Test
    fun `marking an unknown track unliked is a no-op`() = runTest {
        repo.markUnliked("missing")

        assertTrue(trackDao.rows.isEmpty())
    }

    @Test
    fun `playlists are observable while a refresh is in flight`() = runTest {
        api.playlistsResponse = PlaylistsResponse(playlists = listOf(playlist))

        repo.getPlaylists()

        assertEquals(listOf("PLnew123"), repo.observePlaylists().first().map { it.playlistId })
    }
}
