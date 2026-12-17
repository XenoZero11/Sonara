package com.ytmusic.remote.domain.usecase

import com.ytmusic.remote.data.api.dto.ArtistDto
import com.ytmusic.remote.data.api.dto.LibraryTracksResponse
import com.ytmusic.remote.data.api.dto.PlaylistDto
import com.ytmusic.remote.data.api.dto.PlaylistsResponse
import com.ytmusic.remote.data.api.dto.ThumbnailDto
import com.ytmusic.remote.data.api.dto.TrackDto
import com.ytmusic.remote.data.db.entities.TrackEntity
import com.ytmusic.remote.data.repository.LibraryRepository
import com.ytmusic.remote.fake.FakePlaylistDao
import com.ytmusic.remote.fake.FakeTrackDao
import com.ytmusic.remote.fake.FakeYTMusicApi
import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Liked songs and playlists are read on every screen entry, so the use cases are
 * cold flows: collecting twice must hit the repository twice (and therefore pick
 * up a refreshed cache), not replay a memoised list from the first collection.
 */
class LibraryUseCasesTest {

    private val api = FakeYTMusicApi()
    private val trackDao = FakeTrackDao()
    private val playlistDao = FakePlaylistDao()
    private val repo = LibraryRepository(api, trackDao, playlistDao)

    private val getLikedSongs = GetLikedSongsUseCase(repo)
    private val getPlaylists = GetPlaylistsUseCase(repo)

    private val song = TrackDto(
        videoId = "dQw4w9WgXcQ",
        title = "Never Gonna Give You Up",
        artists = listOf(ArtistDto("Rick Astley")),
        durationSeconds = 212,
        thumbnails = listOf(ThumbnailDto("https://example.test/thumb.jpg", 1280, 720)),
    )

    private val playlist = PlaylistDto(
        playlistId = "PLnew123",
        title = "New Playlist",
        thumbnails = listOf(ThumbnailDto("https://example.test/cover.jpg")),
        trackCount = 42,
        isOwner = true,
    )

    @Test
    fun `liked songs emit the server's rows for the library screen`() = runTest {
        api.likedSongsResponse = LibraryTracksResponse(tracks = listOf(song), total = 1)

        val result = getLikedSongs().first()

        assertTrue(result.isSuccess)
        val tracks = result.getOrThrow()
        assertEquals(listOf("dQw4w9WgXcQ"), tracks.map { it.videoId })
        assertTrue(tracks[0].isLiked)
        // The default paging the UI relies on is pinned here, not in the screen.
        assertEquals(50 to 1, api.likedSongsCalls.single())
    }

    @Test
    fun `liked songs emit a failure when the cache is empty too`() = runTest {
        api.failure = IOException("Connection refused")

        val result = getLikedSongs().first()

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IOException)
    }

    @Test
    fun `liked songs emit cached likes while the server is unreachable`() = runTest {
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
        api.failure = IOException("Connection refused")

        val result = getLikedSongs().first()

        assertTrue(result.isSuccess)
        assertEquals(listOf("cached"), result.getOrThrow().map { it.videoId })
    }

    @Test
    fun `playlists emit the library with owner and cover art`() = runTest {
        api.playlistsResponse = PlaylistsResponse(playlists = listOf(playlist))

        val result = getPlaylists().first()

        assertTrue(result.isSuccess)
        val lists = result.getOrThrow()
        assertEquals(listOf("PLnew123"), lists.map { it.playlistId })
        assertEquals("https://example.test/cover.jpg", lists[0].thumbnailUrl)
        assertEquals(42, lists[0].trackCount)
        assertTrue(lists[0].isOwner)
    }

    @Test
    fun `playlists emit a failure when nothing was ever cached`() = runTest {
        api.failure = IOException("Connection refused")

        assertTrue(getPlaylists().first().isFailure)
    }

    @Test
    fun `a second collection re-reads the repository and picks up the cache`() = runTest {
        api.playlistsResponse = PlaylistsResponse(playlists = listOf(playlist))
        getPlaylists().first()
        api.failure = IOException("Connection refused")

        val offline = getPlaylists().first()

        assertTrue(offline.isSuccess)
        assertEquals(listOf("PLnew123"), offline.getOrThrow().map { it.playlistId })
    }
}
