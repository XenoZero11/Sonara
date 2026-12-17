package com.ytmusic.remote.data.repository

import com.ytmusic.remote.data.api.dto.ArtistDto
import com.ytmusic.remote.data.api.dto.CreatePlaylistResponse
import com.ytmusic.remote.data.api.dto.PlaylistDetailResponse
import com.ytmusic.remote.data.api.dto.TrackDto
import com.ytmusic.remote.data.api.dto.UnitResponse
import com.ytmusic.remote.fake.FakePlaylistDao
import com.ytmusic.remote.fake.FakeTrackDao
import com.ytmusic.remote.fake.FakeYTMusicApi
import com.ytmusic.remote.data.model.TrackMove
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * Playlist edits are the one place where the app mutates the user's real
 * library, so the wire arguments matter more than the return value: a wrong
 * `setVideoId`, a dropped `sourcePlaylistId` or a lost track index silently
 * corrupts a playlist on the desktop side.
 */
class PlaylistRepositoryTest {

    private val api = FakeYTMusicApi()
    private val trackDao = FakeTrackDao()
    private val playlistDao = FakePlaylistDao()
    private val repo = PlaylistRepository(api, trackDao, playlistDao)

    private val first = TrackDto(
        videoId = "vid1",
        title = "First",
        artists = listOf(ArtistDto("Artist One")),
        durationSeconds = 100,
        setVideoId = "PLabc_1",
    )

    private val second = TrackDto(
        videoId = "vid2",
        title = "Second",
        artists = listOf(ArtistDto("Artist Two")),
        durationSeconds = 200,
        setVideoId = "PLabc_2",
    )

    @Test
    fun `playlist tracks keep their set video id so they can be removed or moved`() = runTest {
        api.playlistDetailResponse = PlaylistDetailResponse(
            playlistId = "PLabc",
            title = "Abc",
            tracks = listOf(first, second),
            totalTracks = 2,
        )

        val tracks = repo.getPlaylistTracks("PLabc").getOrThrow()

        assertEquals(listOf("PLabc_1", "PLabc_2"), tracks.map { it.setVideoId })
        assertEquals(listOf("vid1", "vid2"), tracks.map { it.videoId })
        assertEquals(100_000L, tracks[0].durationMs)
    }

    @Test
    fun `playlist tracks are requested with the caller's paging`() = runTest {
        api.playlistDetailResponse = PlaylistDetailResponse("PLabc", "Abc", tracks = emptyList())

        repo.getPlaylistTracks("PLabc", limit = 50, page = 3)

        assertEquals(
            FakeYTMusicApi.DetailCall("PLabc", 50, 3),
            api.detailCalls.single(),
        )
    }

    @Test
    fun `playlist tracks are cached for offline playback`() = runTest {
        api.playlistDetailResponse = PlaylistDetailResponse("PLabc", "Abc", tracks = listOf(first))

        repo.getPlaylistTracks("PLabc")

        // Rows fetched with setVideoId must keep it — the fake mirrors the real
        // upsert on videoId, so one video is one row even across playlists.
        val cached = trackDao.rows.getValue("vid1")
        assertEquals("PLabc_1", cached.setVideoId)
        assertEquals("vid1", cached.videoId)
    }

    @Test
    fun `playlist tracks report the server failure instead of an empty list`() = runTest {
        api.failure = IOException("Connection refused")

        val result = repo.getPlaylistTracks("PLabc")

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IOException)
    }

    @Test
    fun `create playlist sends title, description and privacy`() = runTest {
        api.createPlaylistResponse = CreatePlaylistResponse("PLnew", "My Mix")

        val result = repo.createPlaylist("My Mix", "Made on the phone")

        assertTrue(result.isSuccess)
        assertEquals("PLnew", result.getOrThrow())
        val request = api.createCalls.single()
        assertEquals("My Mix", request.title)
        assertEquals("Made on the phone", request.description)
        assertEquals("PRIVATE", request.privacyStatus)
    }

    @Test
    fun `a cloned playlist passes the source playlist id along`() = runTest {
        api.createPlaylistResponse = CreatePlaylistResponse("PLclone", "Copy")

        repo.createPlaylist("Copy", sourcePlaylistId = "PLoriginal")

        assertEquals("PLoriginal", api.createCalls.single().sourcePlaylistId)
    }

    @Test
    fun `a new playlist shows up in the cache immediately`() = runTest {
        api.createPlaylistResponse = CreatePlaylistResponse("PLnew", "My Mix")

        repo.createPlaylist("My Mix", "Made on the phone")

        val cached = playlistDao.rows.getValue("PLnew")
        assertEquals("My Mix", cached.title)
        assertEquals("Made on the phone", cached.description)
        assertEquals(0, cached.trackCount)
        assertTrue(cached.isOwner)
    }

    @Test
    fun `a failed create is not cached as an empty playlist`() = runTest {
        api.failure = IOException("Connection refused")

        val result = repo.createPlaylist("My Mix", null)

        assertTrue(result.isFailure)
        assertTrue(playlistDao.rows.isEmpty())
    }

    @Test
    fun `adding tracks sends the video ids and the source playlist`() = runTest {
        api.unitResponse = UnitResponse(success = true)

        val result = repo.addTracks("PLnew", listOf("vid1", "vid2"), sourcePlaylistId = "PLold")

        assertTrue(result.isSuccess)
        val (playlistId, request) = api.addCalls.single()
        assertEquals("PLnew", playlistId)
        assertEquals(listOf("vid1", "vid2"), request.videoIds)
        assertEquals("PLold", request.sourcePlaylistId)
    }

    @Test
    fun `removing tracks sends set video ids, not video ids`() = runTest {
        repo.removeTracks("PLnew", listOf("PLnew_1", "PLnew_2"))

        val (playlistId, request) = api.removeCalls.single()
        assertEquals("PLnew", playlistId)
        assertEquals(listOf("PLnew_1", "PLnew_2"), request.setVideoIds)
    }

    @Test
    fun `reordering converts domain moves into the server's track moves`() = runTest {
        repo.reorderTracks(
            "PLnew",
            listOf(TrackMove("PLnew_2", 0), TrackMove("PLnew_1", 1)),
        )

        val (playlistId, request) = api.reorderCalls.single()
        assertEquals("PLnew", playlistId)
        assertEquals(2, request.trackMoves.size)
        assertEquals("PLnew_2", request.trackMoves[0].setVideoId)
        assertEquals(0, request.trackMoves[0].newIndex)
        assertEquals(1, request.trackMoves[1].newIndex)
    }

    @Test
    fun `a rejected add surfaces the server's reason`() = runTest {
        api.failure = com.ytmusic.remote.data.api.ApiException("UNAUTHENTICATED", 401, "Cookie expired")

        val result = repo.addTracks("PLnew", listOf("vid1"))

        assertTrue(result.isFailure)
        assertEquals("UNAUTHENTICATED", (result.exceptionOrNull() as? com.ytmusic.remote.data.api.ApiException)?.code)
    }

    @Test
    fun `an empty add or remove never reaches the server`() = runTest {
        assertTrue(repo.addTracks("PLnew", emptyList()).isSuccess)
        assertTrue(repo.removeTracks("PLnew", emptyList()).isSuccess)
        assertTrue(repo.reorderTracks("PLnew", emptyList()).isSuccess)
        assertTrue(api.addCalls.isEmpty())
        assertTrue(api.removeCalls.isEmpty())
        assertTrue(api.reorderCalls.isEmpty())
    }

    @Test
    fun `edits that the server refuses with success false are reported as failures`() = runTest {
        api.unitResponse = UnitResponse(success = false)

        val result = repo.removeTracks("PLnew", listOf("PLnew_1"))

        assertFalse(result.isSuccess)
    }
}
