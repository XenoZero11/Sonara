package com.ytmusic.remote.domain.usecase

import com.ytmusic.remote.data.api.dto.ArtistDto
import com.ytmusic.remote.data.api.dto.CreatePlaylistRequest
import com.ytmusic.remote.data.api.dto.CreatePlaylistResponse
import com.ytmusic.remote.data.api.dto.PlaylistDetailResponse
import com.ytmusic.remote.data.api.dto.RemoveTracksRequest
import com.ytmusic.remote.data.api.dto.TrackDto
import com.ytmusic.remote.data.api.dto.UnitResponse
import com.ytmusic.remote.data.model.TrackMove
import com.ytmusic.remote.data.repository.PlaylistRepository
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
 * Playlist use cases are thin, but they are the boundary the ViewModels hold,
 * and playlist edits write to the user's real library — so the wire arguments
 * each one forwards are pinned here rather than trusted.
 */
class PlaylistUseCasesTest {

    private val api = FakeYTMusicApi()
    private val trackDao = FakeTrackDao()
    private val playlistDao = FakePlaylistDao()
    private val repo = PlaylistRepository(api, trackDao, playlistDao)

    private val getPlaylistTracks = GetPlaylistTracksUseCase(repo)
    private val createPlaylist = CreatePlaylistUseCase(repo)
    private val addTracks = AddTracksToPlaylistUseCase(repo)
    private val removeTracks = RemoveTracksFromPlaylistUseCase(repo)
    private val reorder = ReorderPlaylistUseCase(repo)

    private val song = TrackDto(
        videoId = "dQw4w9WgXcQ",
        title = "Never Gonna Give You Up",
        artists = listOf(ArtistDto("Rick Astley")),
        durationSeconds = 212,
        setVideoId = "PLabc_1",
    )

    @Test
    fun `playlist tracks emit rows that keep the setVideoId edits need`() = runTest {
        api.playlistDetailResponse = PlaylistDetailResponse(
            playlistId = "PLabc",
            title = "Road Trip",
            tracks = listOf(song),
            totalTracks = 1,
        )

        val result = getPlaylistTracks("PLabc").first()

        assertTrue(result.isSuccess)
        val tracks = result.getOrThrow()
        assertEquals(listOf("dQw4w9WgXcQ"), tracks.map { it.videoId })
        assertEquals("PLabc_1", tracks[0].setVideoId)
    }

    @Test
    fun `create playlist returns the new id and defaults the description`() = runTest {
        api.createPlaylistResponse = CreatePlaylistResponse(playlistId = "PLnew", title = "My List")

        val result = createPlaylist(title = "My List", desc = null)

        assertEquals("PLnew", result.getOrThrow())
        assertEquals(
            CreatePlaylistRequest(title = "My List", description = null),
            api.createCalls.single(),
        )
    }

    @Test
    fun `add tracks forwards the video ids to the chosen playlist`() = runTest {
        val result = addTracks(playlistId = "PLabc", videoIds = listOf("a", "b"))

        assertTrue(result.isSuccess)
        assertEquals("PLabc", api.addCalls.single().first)
        assertEquals(listOf("a", "b"), api.addCalls.single().second.videoIds)
    }

    @Test
    fun `remove tracks addresses rows by setVideoId, not videoId`() = runTest {
        val result = removeTracks(playlistId = "PLabc", setVideoIds = listOf("PLabc_1"))

        assertTrue(result.isSuccess)
        assertEquals(
            RemoveTracksRequest(setVideoIds = listOf("PLabc_1")),
            api.removeCalls.single().second,
        )
    }

    @Test
    fun `reorder forwards each move with its target index`() = runTest {
        val result = reorder(
            playlistId = "PLabc",
            moves = listOf(TrackMove("PLabc_2", 0), TrackMove("PLabc_1", 1)),
        )

        assertTrue(result.isSuccess)
        val moves = api.reorderCalls.single().second.trackMoves
        assertEquals(listOf("PLabc_2" to 0, "PLabc_1" to 1), moves.map { it.setVideoId to it.newIndex })
    }

    @Test
    fun `an empty add never touches the network`() = runTest {
        api.failure = IOException("must not be called")

        val result = addTracks(playlistId = "PLabc", videoIds = emptyList())

        assertTrue(result.isSuccess)
        assertTrue(api.addCalls.isEmpty())
    }

    @Test
    fun `a rejected edit is a failure even without an HTTP error`() = runTest {
        api.unitResponse = UnitResponse(success = false)

        assertTrue(removeTracks(playlistId = "PLabc", setVideoIds = listOf("PLabc_1")).isFailure)
    }
}
