package com.ytmusic.remote.presentation.library

import com.ytmusic.remote.data.api.dto.ArtistDto
import com.ytmusic.remote.data.api.dto.PlaylistDetailResponse
import com.ytmusic.remote.data.api.dto.PlaylistDto
import com.ytmusic.remote.data.api.dto.PlaylistsResponse
import com.ytmusic.remote.data.api.dto.RemoveTracksRequest
import com.ytmusic.remote.data.api.dto.ReorderRequest
import com.ytmusic.remote.data.api.dto.TrackDto
import com.ytmusic.remote.data.api.dto.TrackMove as TrackMoveDto
import com.ytmusic.remote.data.model.ConnectionState
import com.ytmusic.remote.data.model.PlaybackCommand
import com.ytmusic.remote.data.repository.LibraryRepository
import com.ytmusic.remote.data.repository.PlaylistRepository
import com.ytmusic.remote.domain.usecase.GetPlaylistTracksUseCase
import com.ytmusic.remote.domain.usecase.GetPlaylistsUseCase
import com.ytmusic.remote.domain.usecase.RemoveTracksFromPlaylistUseCase
import com.ytmusic.remote.domain.usecase.ReorderPlaylistUseCase
import com.ytmusic.remote.domain.usecase.SendPlaybackCommandUseCase
import com.ytmusic.remote.fake.FakeConnectionMonitor
import com.ytmusic.remote.fake.FakePlaybackTransport
import com.ytmusic.remote.fake.FakePlaylistDao
import com.ytmusic.remote.fake.FakeTrackDao
import com.ytmusic.remote.fake.FakeYTMusicApi
import com.ytmusic.remote.presentation.nowplaying.FakePlaybackServiceLauncher
import com.ytmusic.remote.util.MainDispatcherRule
import java.io.IOException
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class PlaylistDetailViewModelTest {

    @get:Rule
    val mainRule = MainDispatcherRule()

    private val api = FakeYTMusicApi()
    private val trackDao = FakeTrackDao()
    private val playlistDao = FakePlaylistDao()
    private val transport = FakePlaybackTransport()
    private val launcher = FakePlaybackServiceLauncher()
    private val monitor = FakeConnectionMonitor()

    private val libraryRepository = LibraryRepository(api, trackDao, playlistDao)
    private val playlistRepository = PlaylistRepository(api, trackDao, playlistDao)

    private lateinit var vm: PlaylistDetailViewModel

    private fun trackDto(videoId: String, setVideoId: String? = "set_$videoId") = TrackDto(
        videoId = videoId,
        title = "Title $videoId",
        artists = listOf(ArtistDto("Artist $videoId")),
        durationSeconds = 180,
        setVideoId = setVideoId,
    )

    private fun buildVm() {
        vm = PlaylistDetailViewModel(
            getPlaylists = GetPlaylistsUseCase(libraryRepository),
            getPlaylistTracks = GetPlaylistTracksUseCase(playlistRepository),
            reorderPlaylist = ReorderPlaylistUseCase(playlistRepository),
            removeTracks = RemoveTracksFromPlaylistUseCase(playlistRepository),
            sendCommand = SendPlaybackCommandUseCase(transport),
            serviceLauncher = launcher,
            connectionMonitor = monitor,
        )
        mainRule.dispatcher.scheduler.advanceUntilIdle()
    }

    @Before
    fun defaults() {
        api.playlistsResponse = PlaylistsResponse(
            playlists = listOf(PlaylistDto(playlistId = "PL1", title = "Road Trip", isOwner = true)),
        )
        api.playlistDetailResponse = PlaylistDetailResponse(
            playlistId = "PL1",
            title = "Road Trip",
            tracks = listOf(trackDto("a"), trackDto("b"), trackDto("c")),
        )
    }

    private fun openPlaylist() {
        buildVm()
        vm.load("PL1")
        mainRule.dispatcher.scheduler.advanceUntilIdle()
    }

    @Test
    fun `loading a playlist fills the title and tracks`() = runTest {
        openPlaylist()

        assertEquals("PL1", vm.uiState.value.playlistId)
        assertEquals("Road Trip", vm.uiState.value.title)
        assertEquals(listOf("a", "b", "c"), vm.uiState.value.tracks.map { it.videoId })
        assertEquals(listOf("set_a", "set_b", "set_c"), vm.uiState.value.tracks.map { it.setVideoId })
        assertFalse(vm.uiState.value.isLoading)
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `a failed playlist load surfaces an error`() = runTest {
        api.failure = IOException("Connection refused")
        openPlaylist()

        assertEquals(PlaylistDetailViewModel.LOAD_FAILED, vm.uiState.value.error)
        assertTrue(vm.uiState.value.tracks.isEmpty())
        assertFalse(vm.uiState.value.isLoading)
    }

    @Test
    fun `moving the last track to the top sends every row's new index`() = runTest {
        openPlaylist()

        vm.onTrackMoved(fromIndex = 2, toIndex = 0)
        advanceUntilIdle()

        assertEquals(listOf("c", "a", "b"), vm.uiState.value.tracks.map { it.videoId })
        val call = api.reorderCalls.single()
        assertEquals("PL1", call.first)
        assertEquals(
            listOf(
                TrackMoveDto("set_c", 0),
                TrackMoveDto("set_a", 1),
                TrackMoveDto("set_b", 2),
            ),
            call.second.trackMoves,
        )
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `moving the first track to the bottom computes the new indexes`() = runTest {
        openPlaylist()

        vm.onTrackMoved(fromIndex = 0, toIndex = 2)
        advanceUntilIdle()

        assertEquals(listOf("b", "c", "a"), vm.uiState.value.tracks.map { it.videoId })
        assertEquals(
            ReorderRequest(
                listOf(
                    TrackMoveDto("set_b", 0),
                    TrackMoveDto("set_c", 1),
                    TrackMoveDto("set_a", 2),
                ),
            ),
            api.reorderCalls.single().second,
        )
    }

    @Test
    fun `moving a track onto itself does not call the server`() = runTest {
        openPlaylist()

        vm.onTrackMoved(fromIndex = 1, toIndex = 1)
        advanceUntilIdle()

        assertTrue(api.reorderCalls.isEmpty())
        assertEquals(listOf("a", "b", "c"), vm.uiState.value.tracks.map { it.videoId })
    }

    @Test
    fun `an out of range move is ignored`() = runTest {
        openPlaylist()

        vm.onTrackMoved(fromIndex = 7, toIndex = 0)
        advanceUntilIdle()

        assertTrue(api.reorderCalls.isEmpty())
        assertEquals(listOf("a", "b", "c"), vm.uiState.value.tracks.map { it.videoId })
    }

    @Test
    fun `a failed reorder rolls back the local order and shows an error`() = runTest {
        openPlaylist()
        api.failure = IOException("Connection refused")

        vm.onTrackMoved(fromIndex = 2, toIndex = 0)
        advanceUntilIdle()

        assertEquals(PlaylistDetailViewModel.REORDER_FAILED, vm.uiState.value.error)
        assertEquals(listOf("a", "b", "c"), vm.uiState.value.tracks.map { it.videoId })
    }

    @Test
    fun `a track without setVideoId blocks reordering instead of sending a bogus move`() = runTest {
        api.playlistDetailResponse = PlaylistDetailResponse(
            playlistId = "PL1",
            title = "Road Trip",
            tracks = listOf(trackDto("a"), trackDto("b", setVideoId = null), trackDto("c")),
        )
        openPlaylist()

        vm.onTrackMoved(fromIndex = 2, toIndex = 0)
        advanceUntilIdle()

        assertTrue(api.reorderCalls.isEmpty())
        assertEquals(PlaylistDetailViewModel.REORDER_FAILED, vm.uiState.value.error)
        assertEquals(listOf("a", "b", "c"), vm.uiState.value.tracks.map { it.videoId })
    }

    @Test
    fun `removing a track sends its setVideoId and drops the row on success`() = runTest {
        openPlaylist()
        val track = vm.uiState.value.tracks[1]

        vm.onRemoveTrack(track)
        advanceUntilIdle()

        val call = api.removeCalls.single()
        assertEquals("PL1", call.first)
        assertEquals(RemoveTracksRequest(listOf("set_b")), call.second)
        assertEquals(listOf("a", "c"), vm.uiState.value.tracks.map { it.videoId })
        assertNotNull(vm.uiState.value.message)
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `a failed remove keeps the track and shows an error`() = runTest {
        openPlaylist()
        val track = vm.uiState.value.tracks[1]
        api.failure = IOException("Connection refused")

        vm.onRemoveTrack(track)
        advanceUntilIdle()

        assertEquals(listOf("a", "b", "c"), vm.uiState.value.tracks.map { it.videoId })
        assertEquals(PlaylistDetailViewModel.REMOVE_FAILED, vm.uiState.value.error)
    }

    @Test
    fun `removing a track with no setVideoId fails without calling the server`() = runTest {
        api.playlistDetailResponse = PlaylistDetailResponse(
            playlistId = "PL1",
            title = "Road Trip",
            tracks = listOf(trackDto("a", setVideoId = null)),
        )
        openPlaylist()

        vm.onRemoveTrack(vm.uiState.value.tracks.single())
        advanceUntilIdle()

        assertTrue(api.removeCalls.isEmpty())
        assertEquals(PlaylistDetailViewModel.REMOVE_FAILED, vm.uiState.value.error)
    }

    @Test
    fun `tapping a track plays it in this playlist at its index and starts the service`() = runTest {
        openPlaylist()

        vm.onTrackClick(1)
        advanceUntilIdle()

        assertEquals(
            listOf<PlaybackCommand>(PlaybackCommand.PlayTrack("b", playlistId = "PL1", index = 1)),
            transport.sent,
        )
        assertEquals(1, launcher.starts)
    }

    @Test
    fun `play all and shuffle send PlayPlaylist for this playlist`() = runTest {
        openPlaylist()

        vm.onPlayAllClick()
        advanceUntilIdle()
        vm.onShuffleClick()
        advanceUntilIdle()

        assertEquals(
            listOf<PlaybackCommand>(
                PlaybackCommand.PlayPlaylist("PL1", shuffle = false, index = 0),
                PlaybackCommand.PlayPlaylist("PL1", shuffle = true),
            ),
            transport.sent,
        )
        assertEquals(2, launcher.starts)
    }

    @Test
    fun `playing while offline surfaces an error and does not start the service`() = runTest {
        openPlaylist()
        transport.connected = false

        vm.onTrackClick(0)
        advanceUntilIdle()

        assertEquals(PlaylistDetailViewModel.NOT_CONNECTED, vm.uiState.value.error)
        assertTrue(transport.sent.isEmpty())
        assertEquals(0, launcher.starts)
    }

    @Test
    fun `offline banner follows the socket connection state`() = runTest {
        openPlaylist()
        assertFalse(vm.uiState.value.isOffline)

        monitor.set(ConnectionState.Reconnecting(2))
        advanceUntilIdle()

        assertTrue(vm.uiState.value.isOffline)
    }

    @Test
    fun `dismissing an error clears it`() = runTest {
        openPlaylist()
        transport.connected = false
        vm.onTrackClick(0)
        advanceUntilIdle()
        assertEquals(PlaylistDetailViewModel.NOT_CONNECTED, vm.uiState.value.error)

        vm.onErrorDismissed()
        advanceUntilIdle()

        assertNull(vm.uiState.value.error)
    }
}
