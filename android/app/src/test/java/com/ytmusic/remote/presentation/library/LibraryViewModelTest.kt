package com.ytmusic.remote.presentation.library

import com.ytmusic.remote.data.api.dto.ArtistDto
import com.ytmusic.remote.data.api.dto.CreatePlaylistResponse
import com.ytmusic.remote.data.api.dto.LibraryTracksResponse
import com.ytmusic.remote.data.api.dto.PlaylistDto
import com.ytmusic.remote.data.api.dto.PlaylistsResponse
import com.ytmusic.remote.data.api.dto.TrackDto
import com.ytmusic.remote.data.model.ConnectionState
import com.ytmusic.remote.data.model.PlaybackCommand
import com.ytmusic.remote.data.repository.LibraryRepository
import com.ytmusic.remote.data.repository.PlaylistRepository
import com.ytmusic.remote.domain.usecase.CreatePlaylistUseCase
import com.ytmusic.remote.domain.usecase.GetLikedSongsUseCase
import com.ytmusic.remote.domain.usecase.GetPlaylistsUseCase
import com.ytmusic.remote.domain.usecase.RemoveLikedSongUseCase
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

class LibraryViewModelTest {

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

    private lateinit var vm: LibraryViewModel

    private fun songDto(videoId: String, title: String = "Song $videoId") = TrackDto(
        videoId = videoId,
        title = title,
        artists = listOf(ArtistDto("Artist $videoId")),
        durationSeconds = 180,
    )

    private fun playlistDto(playlistId: String, title: String) = PlaylistDto(
        playlistId = playlistId,
        title = title,
        trackCount = 3,
        isOwner = true,
    )

    private fun buildVm() {
        vm = LibraryViewModel(
            getLikedSongs = GetLikedSongsUseCase(libraryRepository),
            getPlaylists = GetPlaylistsUseCase(libraryRepository),
            createPlaylist = CreatePlaylistUseCase(playlistRepository),
            removeLikedSong = RemoveLikedSongUseCase(libraryRepository, SendPlaybackCommandUseCase(transport)),
            sendCommand = SendPlaybackCommandUseCase(transport),
            serviceLauncher = launcher,
            connectionMonitor = monitor,
        )
        mainRule.dispatcher.scheduler.advanceUntilIdle()
    }

    @Before
    fun defaults() {
        api.likedSongsResponse = LibraryTracksResponse(tracks = emptyList())
        api.playlistsResponse = PlaylistsResponse(playlists = emptyList())
    }

    @Test
    fun `library loads liked songs and playlists on start`() = runTest {
        api.likedSongsResponse = LibraryTracksResponse(
            tracks = listOf(songDto("a"), songDto("b")),
        )
        api.playlistsResponse = PlaylistsResponse(
            playlists = listOf(playlistDto("PL1", "Road Trip"), playlistDto("PL2", "Focus")),
        )

        buildVm()

        assertEquals(listOf("a", "b"), vm.uiState.value.likedSongs.map { it.videoId })
        assertTrue(vm.uiState.value.likedSongs.all { it.isLiked })
        assertEquals(listOf("PL1", "PL2"), vm.uiState.value.playlists.map { it.playlistId })
        assertFalse(vm.uiState.value.isLoading)
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `a failed library load surfaces an error and clears loading`() = runTest {
        api.failure = IOException("Connection refused")

        buildVm()

        assertEquals(LibraryViewModel.LOAD_FAILED, vm.uiState.value.error)
        assertFalse(vm.uiState.value.isLoading)
        assertTrue(vm.uiState.value.likedSongs.isEmpty())
    }

    @Test
    fun `play all sends PlayPlaylist for the liked playlist and starts the service`() = runTest {
        buildVm()

        vm.onPlayLikedAll()
        advanceUntilIdle()

        assertEquals(
            listOf<PlaybackCommand>(PlaybackCommand.PlayPlaylist(LibraryViewModel.LIKED_PLAYLIST_ID)),
            transport.sent,
        )
        assertEquals(1, launcher.starts)
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `shuffle sends PlayPlaylist with shuffle enabled`() = runTest {
        buildVm()

        vm.onShuffleLiked()
        advanceUntilIdle()

        assertEquals(
            listOf<PlaybackCommand>(
                PlaybackCommand.PlayPlaylist(LibraryViewModel.LIKED_PLAYLIST_ID, shuffle = true),
            ),
            transport.sent,
        )
        assertEquals(1, launcher.starts)
    }

    @Test
    fun `tapping a liked track plays it within the liked playlist at its index`() = runTest {
        api.likedSongsResponse = LibraryTracksResponse(tracks = listOf(songDto("a"), songDto("b")))
        buildVm()
        val second = vm.uiState.value.likedSongs[1]

        vm.onLikedTrackClick(second)
        advanceUntilIdle()

        assertEquals(
            listOf<PlaybackCommand>(
                PlaybackCommand.PlayTrack("b", playlistId = LibraryViewModel.LIKED_PLAYLIST_ID, index = 1),
            ),
            transport.sent,
        )
        assertEquals(1, launcher.starts)
    }

    @Test
    fun `removing a liked track sends Dislike, hides it, and clears the cached like`() = runTest {
        api.likedSongsResponse = LibraryTracksResponse(tracks = listOf(songDto("a"), songDto("b")))
        buildVm()
        val first = vm.uiState.value.likedSongs.first()

        vm.onRemoveLiked(first)
        advanceUntilIdle()

        assertEquals(listOf<PlaybackCommand>(PlaybackCommand.Dislike("a")), transport.sent)
        assertEquals(listOf("b"), vm.uiState.value.likedSongs.map { it.videoId })
        assertFalse(trackDao.rows.getValue("a").isLiked)
        assertNotNull(vm.uiState.value.message)
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `removing a liked track while offline keeps it and shows an error`() = runTest {
        api.likedSongsResponse = LibraryTracksResponse(tracks = listOf(songDto("a")))
        buildVm()
        transport.connected = false

        vm.onRemoveLiked(vm.uiState.value.likedSongs.single())
        advanceUntilIdle()

        assertEquals(LibraryViewModel.NOT_CONNECTED, vm.uiState.value.error)
        assertEquals(listOf("a"), vm.uiState.value.likedSongs.map { it.videoId })
        assertTrue(transport.sent.isEmpty())
        assertTrue(trackDao.rows.getValue("a").isLiked)
    }

    @Test
    fun `creating a playlist adds it to the list and exposes its id`() = runTest {
        api.createPlaylistResponse = CreatePlaylistResponse(playlistId = "PLnew", title = "Road Trip")
        buildVm()

        vm.onCreatePlaylist("  Road Trip  ", " Summer songs ")
        advanceUntilIdle()

        val request = api.createCalls.single()
        assertEquals("Road Trip", request.title)
        assertEquals("Summer songs", request.description)
        assertEquals("PLnew", vm.uiState.value.createdPlaylistId)
        assertTrue(vm.uiState.value.playlists.any { it.playlistId == "PLnew" && it.title == "Road Trip" })
        assertTrue(vm.uiState.value.message!!.contains("Road Trip"))
    }

    @Test
    fun `a blank playlist title is rejected before reaching the server`() = runTest {
        buildVm()

        vm.onCreatePlaylist("   ", null)
        advanceUntilIdle()

        assertTrue(api.createCalls.isEmpty())
        assertEquals(LibraryViewModel.TITLE_REQUIRED, vm.uiState.value.error)
        assertNull(vm.uiState.value.createdPlaylistId)
    }

    @Test
    fun `a failed playlist creation surfaces an error and no new id`() = runTest {
        api.failure = IOException("Connection refused")
        buildVm()

        vm.onCreatePlaylist("Road Trip", null)
        advanceUntilIdle()

        assertEquals(LibraryViewModel.CREATE_FAILED, vm.uiState.value.error)
        assertNull(vm.uiState.value.createdPlaylistId)
        assertTrue(vm.uiState.value.playlists.isEmpty())
    }

    @Test
    fun `a created playlist id is consumed once`() = runTest {
        api.createPlaylistResponse = CreatePlaylistResponse(playlistId = "PLnew", title = "Road Trip")
        buildVm()
        vm.onCreatePlaylist("Road Trip", null)
        advanceUntilIdle()
        assertEquals("PLnew", vm.uiState.value.createdPlaylistId)

        vm.onCreatedPlaylistHandled()

        assertNull(vm.uiState.value.createdPlaylistId)
    }

    @Test
    fun `playing while offline surfaces an error and does not start the service`() = runTest {
        buildVm()
        transport.connected = false

        vm.onPlayLikedAll()
        advanceUntilIdle()

        assertEquals(LibraryViewModel.NOT_CONNECTED, vm.uiState.value.error)
        assertTrue(transport.sent.isEmpty())
        assertEquals(0, launcher.starts)
    }

    @Test
    fun `selecting a tab updates the selected tab`() = runTest {
        buildVm()

        vm.onTabSelected(LibraryTab.ARTISTS)

        assertEquals(LibraryTab.ARTISTS, vm.uiState.value.selectedTab)
    }

    @Test
    fun `offline banner follows the socket connection state`() = runTest {
        monitor.set(ConnectionState.Reconnecting(1))
        buildVm()
        assertTrue(vm.uiState.value.isOffline)

        monitor.set(ConnectionState.Connected)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isOffline)

        monitor.set(ConnectionState.Disconnected)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isOffline)
    }

    @Test
    fun `dismissing an error or a message clears only that field`() = runTest {
        api.failure = IOException("Connection refused")
        buildVm()
        assertEquals(LibraryViewModel.LOAD_FAILED, vm.uiState.value.error)

        vm.onErrorDismissed()
        advanceUntilIdle()
        assertNull(vm.uiState.value.error)

        api.failure = null
        api.likedSongsResponse = LibraryTracksResponse(tracks = listOf(songDto("a")))
        buildVm()
        vm.onRemoveLiked(vm.uiState.value.likedSongs.single())
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.message)

        vm.onMessageDismissed()
        advanceUntilIdle()
        assertNull(vm.uiState.value.message)
    }
}
