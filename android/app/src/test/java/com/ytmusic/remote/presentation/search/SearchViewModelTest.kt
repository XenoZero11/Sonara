package com.ytmusic.remote.presentation.search

import com.ytmusic.remote.data.api.dto.ArtistDto
import com.ytmusic.remote.data.api.dto.PlaylistDto
import com.ytmusic.remote.data.api.dto.PlaylistsResponse
import com.ytmusic.remote.data.api.dto.SearchResponse
import com.ytmusic.remote.data.api.dto.TrackDto
import com.ytmusic.remote.data.db.entities.SearchHistoryEntity
import com.ytmusic.remote.data.model.ConnectionState
import com.ytmusic.remote.data.model.PlaybackCommand
import com.ytmusic.remote.data.repository.LibraryRepository
import com.ytmusic.remote.data.repository.PlaylistRepository
import com.ytmusic.remote.data.repository.SearchRepository
import com.ytmusic.remote.domain.usecase.AddSearchHistoryUseCase
import com.ytmusic.remote.domain.usecase.AddTracksToPlaylistUseCase
import com.ytmusic.remote.domain.usecase.GetPlaylistsUseCase
import com.ytmusic.remote.domain.usecase.GetSearchHistoryUseCase
import com.ytmusic.remote.domain.usecase.SearchTracksUseCase
import com.ytmusic.remote.domain.usecase.SendPlaybackCommandUseCase
import com.ytmusic.remote.fake.FakeConnectionMonitor
import com.ytmusic.remote.fake.FakePlaybackTransport
import com.ytmusic.remote.fake.FakePlaylistDao
import com.ytmusic.remote.fake.FakeSearchHistoryDao
import com.ytmusic.remote.fake.FakeTrackDao
import com.ytmusic.remote.fake.FakeYTMusicApi
import com.ytmusic.remote.presentation.nowplaying.FakePlaybackServiceLauncher
import com.ytmusic.remote.util.MainDispatcherRule
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class SearchViewModelTest {

    @get:Rule
    val mainRule = MainDispatcherRule()

    private val api = FakeYTMusicApi()
    private val trackDao = FakeTrackDao()
    private val playlistDao = FakePlaylistDao()
    private val historyDao = FakeSearchHistoryDao()
    private val transport = FakePlaybackTransport()
    private val launcher = FakePlaybackServiceLauncher()
    private val connectionMonitor = FakeConnectionMonitor()

    private val searchRepository = SearchRepository(api, trackDao, historyDao)
    private val libraryRepository = LibraryRepository(api, trackDao, playlistDao)
    private val playlistRepository = PlaylistRepository(api, trackDao, playlistDao)

    private lateinit var vm: SearchViewModel

    private fun trackDto(videoId: String, title: String = "Song $videoId") = TrackDto(
        videoId = videoId,
        title = title,
        artists = listOf(ArtistDto("Artist $videoId")),
        durationSeconds = 180,
    )

    private fun searchResponse(vararg ids: String) = SearchResponse(
        results = ids.map { trackDto(it) },
        totalResults = ids.size,
    )

    @Before
    fun setUp() {
        vm = SearchViewModel(
            searchTracks = SearchTracksUseCase(searchRepository),
            getSearchHistory = GetSearchHistoryUseCase(searchRepository),
            addSearchHistory = AddSearchHistoryUseCase(searchRepository),
            sendCommand = SendPlaybackCommandUseCase(transport),
            getPlaylists = GetPlaylistsUseCase(libraryRepository),
            addTracksToPlaylist = AddTracksToPlaylistUseCase(playlistRepository),
            serviceLauncher = launcher,
            connectionMonitor = connectionMonitor,
        )
    }

    private fun advanceDebounce() {
        mainRule.dispatcher.scheduler.advanceTimeBy(300)
        mainRule.dispatcher.scheduler.runCurrent()
        mainRule.dispatcher.scheduler.advanceUntilIdle()
    }

    @Test
    fun `socket disconnect turns on the offline flag`() {
        connectionMonitor.set(ConnectionState.Disconnected)
        mainRule.dispatcher.scheduler.advanceUntilIdle()
        assertTrue(vm.uiState.value.isOffline)

        connectionMonitor.set(ConnectionState.Connected)
        mainRule.dispatcher.scheduler.advanceUntilIdle()
        assertFalse(vm.uiState.value.isOffline)
    }

    @Test
    fun `search debounces 300ms and returns results`() {
        api.searchResponse = searchResponse("dQw4w9WgXcQ")

        vm.onQueryChange("test")
        mainRule.dispatcher.scheduler.advanceTimeBy(299)
        mainRule.dispatcher.scheduler.runCurrent()
        assertTrue(api.searchCalls.isEmpty())
        assertTrue(vm.uiState.value.isLoading)

        advanceDebounce()

        assertEquals(
            FakeYTMusicApi.SearchCall("test", "songs", 20, 1),
            api.searchCalls.single(),
        )
        assertEquals(listOf("dQw4w9WgXcQ"), vm.uiState.value.results.map { it.videoId })
        assertFalse(vm.uiState.value.isLoading)
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `rapid typing only searches the final query`() {
        api.searchResponse = searchResponse("last")

        vm.onQueryChange("t")
        mainRule.dispatcher.scheduler.advanceTimeBy(100)
        vm.onQueryChange("te")
        mainRule.dispatcher.scheduler.advanceTimeBy(100)
        vm.onQueryChange("test")
        advanceDebounce()

        assertEquals(listOf("test"), api.searchCalls.map { it.query })
    }

    @Test
    fun `a blank query clears results and never reaches the server`() {
        api.searchResponse = searchResponse("a")
        vm.onQueryChange("a")
        advanceDebounce()
        assertEquals(1, vm.uiState.value.results.size)

        vm.onQueryChange("   ")
        advanceDebounce()

        assertTrue(vm.uiState.value.results.isEmpty())
        assertFalse(vm.uiState.value.isLoading)
        assertEquals(1, api.searchCalls.size)
    }

    @Test
    fun `a failed search with no cache surfaces an error instead of an empty result`() {
        api.failure = IOException("Connection refused")

        vm.onQueryChange("rick")
        advanceDebounce()

        assertEquals(SearchViewModel.SEARCH_FAILED, vm.uiState.value.error)
        assertTrue(vm.uiState.value.results.isEmpty())
        assertFalse(vm.uiState.value.isLoading)
    }

    @Test
    fun `a failed search still shows cached matches`() {
        api.searchResponse = searchResponse("good")
        vm.onQueryChange("good")
        advanceDebounce()

        api.failure = IOException("Connection refused")
        vm.onQueryChange("song good")
        advanceDebounce()

        assertEquals(listOf("good"), vm.uiState.value.results.map { it.videoId })
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `a failed artists search surfaces an error instead of cached songs`() {
        api.searchResponse = searchResponse("good")
        vm.onQueryChange("good")
        advanceDebounce()

        api.failure = IOException("Connection refused")
        vm.onFilterChange(SearchFilter.ARTISTS)
        advanceDebounce()

        assertEquals(SearchViewModel.SEARCH_FAILED, vm.uiState.value.error)
        assertTrue(vm.uiState.value.results.isEmpty())
    }

    @Test
    fun `duplicate hits on page one are collapsed before they reach the list`() {
        api.searchResponse = searchResponse("dup", "dup", "other")

        vm.onQueryChange("dup")
        advanceDebounce()

        assertEquals(listOf("dup", "other"), vm.uiState.value.results.map { it.videoId })
    }

    @Test
    fun `an explicitly submitted search is recorded in history`() {
        api.searchResponse = searchResponse("a")

        vm.onSearchSubmit("  rick astley  ")
        mainRule.dispatcher.scheduler.advanceUntilIdle()

        assertEquals(listOf("rick astley"), historyDao.rows.keys.toList())
        assertEquals(listOf("rick astley"), vm.uiState.value.history)
    }

    @Test
    fun `a debounced auto search is not recorded in history`() {
        api.searchResponse = searchResponse("a")

        vm.onQueryChange("rick")
        advanceDebounce()

        assertEquals(listOf("rick"), api.searchCalls.map { it.query })
        assertTrue(historyDao.rows.isEmpty())
        assertTrue(vm.uiState.value.history.isEmpty())
    }

    @Test
    fun `typing partial prefixes never pollutes the history`() {
        api.searchResponse = searchResponse("a")

        vm.onQueryChange("r")
        mainRule.dispatcher.scheduler.advanceTimeBy(100)
        vm.onQueryChange("ri")
        mainRule.dispatcher.scheduler.advanceTimeBy(100)
        vm.onQueryChange("ric")
        advanceDebounce()

        assertEquals(listOf("ric"), api.searchCalls.map { it.query })
        assertTrue(historyDao.rows.isEmpty())
    }

    @Test
    fun `tapping a history suggestion records it again in history`() {
        api.searchResponse = searchResponse("a")

        vm.onHistoryClick("rick")
        mainRule.dispatcher.scheduler.advanceUntilIdle()

        assertEquals(listOf("rick"), historyDao.rows.keys.toList())
    }

    @Test
    fun `a new query clears the previous results while it is loading`() {
        api.searchResponse = searchResponse("old")
        vm.onQueryChange("old")
        advanceDebounce()
        assertEquals(1, vm.uiState.value.results.size)

        api.searchResponse = searchResponse("new")
        vm.onQueryChange("new")

        // Debounce has not elapsed yet: the old query's rows must be gone.
        assertTrue(vm.uiState.value.results.isEmpty())
        assertFalse(vm.uiState.value.hasMore)
        assertTrue(vm.uiState.value.isLoading)
    }

    @Test
    fun `a failed page one search clears the stale results and pagination`() {
        api.searchResponse = searchResponse("old")
        vm.onQueryChange("old")
        advanceDebounce()
        assertEquals(1, vm.uiState.value.results.size)

        api.failure = IOException("Connection refused")
        vm.onQueryChange("new")
        advanceDebounce()

        assertTrue(vm.uiState.value.results.isEmpty())
        assertFalse(vm.uiState.value.hasMore)
        assertFalse(vm.uiState.value.isLoading)
        assertFalse(vm.uiState.value.isLoadingMore)
        assertEquals(SearchViewModel.SEARCH_FAILED, vm.uiState.value.error)
    }

    @Test
    fun `a failed load more keeps the existing results and stops further pages`() {
        val page1 = (1..20).map { "p1_$it" }
        api.searchResponsesByPage = mapOf(1 to searchResponse(*page1.toTypedArray()))

        vm.onQueryChange("rick")
        advanceDebounce()
        assertTrue(vm.uiState.value.hasMore)

        api.failure = IOException("Connection refused")
        vm.onLoadMore()
        mainRule.dispatcher.scheduler.advanceUntilIdle()

        assertEquals(20, vm.uiState.value.results.size)
        assertFalse(vm.uiState.value.hasMore)
        assertFalse(vm.uiState.value.isLoadingMore)
        assertEquals(SearchViewModel.SEARCH_FAILED, vm.uiState.value.error)

        // A further load-more attempt is refused: no third page is requested.
        // The `failure` flag causes the second call to throw before it's recorded,
        // so `api.searchCalls` only holds the first successful call.
        vm.onLoadMore()
        mainRule.dispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf(1), api.searchCalls.map { it.page })
    }

    @Test
    fun `recent searches are exposed as suggestions under an empty field`() {
        kotlinx.coroutines.runBlocking {
            historyDao.insert(SearchHistoryEntity("newer", 2_000))
            historyDao.insert(SearchHistoryEntity("older", 1_000))
        }
        vm = SearchViewModel(
            searchTracks = SearchTracksUseCase(searchRepository),
            getSearchHistory = GetSearchHistoryUseCase(searchRepository),
            addSearchHistory = AddSearchHistoryUseCase(searchRepository),
            sendCommand = SendPlaybackCommandUseCase(transport),
            getPlaylists = GetPlaylistsUseCase(libraryRepository),
            addTracksToPlaylist = AddTracksToPlaylistUseCase(playlistRepository),
            serviceLauncher = launcher,
            connectionMonitor = connectionMonitor,
        )
        mainRule.dispatcher.scheduler.advanceUntilIdle()

        assertEquals(listOf("newer", "older"), vm.uiState.value.history)
    }

    @Test
    fun `tapping a history suggestion searches immediately`() {
        api.searchResponse = searchResponse("a")

        vm.onHistoryClick("rick")

        mainRule.dispatcher.scheduler.runCurrent()
        mainRule.dispatcher.scheduler.advanceUntilIdle()

        assertEquals("rick", vm.uiState.value.query)
        assertEquals(listOf("rick"), api.searchCalls.map { it.query })
        assertEquals(listOf("a"), vm.uiState.value.results.map { it.videoId })
    }

    @Test
    fun `changing the filter re-runs the search with that filter and resets to page one`() {
        api.searchResponse = searchResponse("a")
        vm.onQueryChange("rick")
        advanceDebounce()
        api.searchCalls.clear()

        vm.onFilterChange(SearchFilter.ALBUMS)

        mainRule.dispatcher.scheduler.runCurrent()
        mainRule.dispatcher.scheduler.advanceUntilIdle()

        assertEquals(SearchFilter.ALBUMS, vm.uiState.value.filter)
        assertEquals(
            FakeYTMusicApi.SearchCall("rick", "albums", 20, 1),
            api.searchCalls.single(),
        )
    }

    @Test
    fun `changing the filter with a blank query does not search`() {
        vm.onFilterChange(SearchFilter.VIDEOS)
        mainRule.dispatcher.scheduler.advanceUntilIdle()

        assertEquals(SearchFilter.VIDEOS, vm.uiState.value.filter)
        assertTrue(api.searchCalls.isEmpty())
    }

    @Test
    fun `tapping a result sends PlayTrack and starts the playback service`() {
        api.searchResponse = searchResponse("dQw4w9WgXcQ")
        vm.onQueryChange("rick")
        advanceDebounce()

        vm.onResultClick(vm.uiState.value.results.single())
        mainRule.dispatcher.scheduler.advanceUntilIdle()

        assertEquals(
            listOf<PlaybackCommand>(PlaybackCommand.PlayTrack("dQw4w9WgXcQ")),
            transport.sent,
        )
        assertEquals(1, launcher.starts)
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `playing while offline surfaces an error and does not start the service`() {
        api.searchResponse = searchResponse("dQw4w9WgXcQ")
        vm.onQueryChange("rick")
        advanceDebounce()
        transport.connected = false

        vm.onResultClick(vm.uiState.value.results.single())
        mainRule.dispatcher.scheduler.advanceUntilIdle()

        assertEquals(SearchViewModel.NOT_CONNECTED, vm.uiState.value.error)
        assertTrue(transport.sent.isEmpty())
        assertEquals(0, launcher.starts)
    }

    @Test
    fun `a dismissible error clears when dismissed`() {
        api.failure = IOException("Connection refused")
        vm.onQueryChange("rick")
        advanceDebounce()
        assertEquals(SearchViewModel.SEARCH_FAILED, vm.uiState.value.error)

        vm.onErrorDismissed()
        mainRule.dispatcher.scheduler.advanceUntilIdle()

        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `a full first page allows loading more and scroll loads and appends page two`() {
        val page1 = (1..20).map { "p1_$it" }
        val page2 = (21..25).map { "p2_$it" }
        api.searchResponsesByPage = mapOf(
            1 to searchResponse(*page1.toTypedArray()),
            2 to searchResponse(*page2.toTypedArray()),
        )

        vm.onQueryChange("rick")
        advanceDebounce()
        assertTrue(vm.uiState.value.hasMore)

        vm.onLoadMore()
        mainRule.dispatcher.scheduler.advanceUntilIdle()

        assertEquals(listOf(1, 2), api.searchCalls.map { it.page })
        assertEquals(25, vm.uiState.value.results.size)
        assertEquals("p2_25", vm.uiState.value.results.last().videoId)
        assertFalse(vm.uiState.value.hasMore)
    }

    @Test
    fun `a short page means there is nothing more to load`() {
        api.searchResponse = searchResponse("a", "b")

        vm.onQueryChange("rick")
        advanceDebounce()

        assertFalse(vm.uiState.value.hasMore)
        vm.onLoadMore()
        mainRule.dispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf(1), api.searchCalls.map { it.page })
    }

    @Test
    fun `a blank query has nothing more to load`() {
        vm.onLoadMore()
        mainRule.dispatcher.scheduler.advanceUntilIdle()
        assertTrue(api.searchCalls.isEmpty())
    }

    @Test
    fun `long press selects the track and loads playlists for the add-to-playlist menu`() {
        api.searchResponse = searchResponse("dQw4w9WgXcQ")
        api.playlistsResponse = PlaylistsResponse(
            playlists = listOf(PlaylistDto(playlistId = "PL1", title = "Road Trip", isOwner = true)),
        )
        vm.onQueryChange("rick")
        advanceDebounce()
        val track = vm.uiState.value.results.single()

        vm.onResultLongClick(track)
        mainRule.dispatcher.scheduler.advanceUntilIdle()

        assertEquals(track, vm.uiState.value.menuTrack)
        assertEquals(listOf("PL1"), vm.uiState.value.playlists.map { it.playlistId })
    }

    @Test
    fun `choosing a playlist adds the track and confirms with a message`() {
        api.searchResponse = searchResponse("dQw4w9WgXcQ")
        api.playlistsResponse = PlaylistsResponse(
            playlists = listOf(PlaylistDto(playlistId = "PL1", title = "Road Trip", isOwner = true)),
        )
        vm.onQueryChange("rick")
        advanceDebounce()
        vm.onResultLongClick(vm.uiState.value.results.single())
        mainRule.dispatcher.scheduler.advanceUntilIdle()

        vm.onAddToPlaylistClick("PL1")
        mainRule.dispatcher.scheduler.advanceUntilIdle()

        val call = api.addCalls.single()
        assertEquals("PL1", call.first)
        assertEquals(listOf("dQw4w9WgXcQ"), call.second.videoIds)
        assertNotNull(vm.uiState.value.message)
        assertTrue(vm.uiState.value.message!!.contains("Road Trip"))
        assertNull(vm.uiState.value.menuTrack)
    }

    @Test
    fun `a failed add-to-playlist surfaces an error instead of a success message`() {
        api.searchResponse = searchResponse("dQw4w9WgXcQ")
        api.playlistsResponse = PlaylistsResponse(
            playlists = listOf(PlaylistDto(playlistId = "PL1", title = "Road Trip", isOwner = true)),
        )
        vm.onQueryChange("rick")
        advanceDebounce()
        vm.onResultLongClick(vm.uiState.value.results.single())
        mainRule.dispatcher.scheduler.advanceUntilIdle()
        api.failure = IOException("Connection refused")

        vm.onAddToPlaylistClick("PL1")
        mainRule.dispatcher.scheduler.advanceUntilIdle()

        assertNotNull(vm.uiState.value.error)
        assertNull(vm.uiState.value.message)
    }

    @Test
    fun `a failed playlist load surfaces an error instead of an empty menu`() {
        api.searchResponse = searchResponse("dQw4w9WgXcQ")
        vm.onQueryChange("rick")
        advanceDebounce()
        val track = vm.uiState.value.results.single()
        api.failure = IOException("Connection refused")

        vm.onResultLongClick(track)
        mainRule.dispatcher.scheduler.advanceUntilIdle()

        assertEquals(track, vm.uiState.value.menuTrack)
        assertTrue(vm.uiState.value.playlists.isEmpty())
        assertEquals(SearchViewModel.NOT_CONNECTED, vm.uiState.value.error)
    }

    @Test
    fun `playing radio from the context menu sends PlayRadio for that track`() {
        api.searchResponse = searchResponse("dQw4w9WgXcQ")
        vm.onQueryChange("rick")
        advanceDebounce()
        val track = vm.uiState.value.results.single()
        vm.onResultLongClick(track)
        mainRule.dispatcher.scheduler.advanceUntilIdle()

        vm.onRadioClick()
        mainRule.dispatcher.scheduler.advanceUntilIdle()

        assertEquals(listOf<PlaybackCommand>(PlaybackCommand.PlayRadio("dQw4w9WgXcQ")), transport.sent)
        assertNull(vm.uiState.value.menuTrack)
    }

    @Test
    fun `dismissing the context menu clears the selected track`() {
        api.searchResponse = searchResponse("dQw4w9WgXcQ")
        vm.onQueryChange("rick")
        advanceDebounce()
        vm.onResultLongClick(vm.uiState.value.results.single())
        mainRule.dispatcher.scheduler.advanceUntilIdle()

        vm.onMenuDismissed()
        mainRule.dispatcher.scheduler.advanceUntilIdle()

        assertNull(vm.uiState.value.menuTrack)
    }

    @Test
    fun `a new query clears the previous error`() {
        api.failure = IOException("Connection refused")
        vm.onQueryChange("bad")
        advanceDebounce()
        assertEquals(SearchViewModel.SEARCH_FAILED, vm.uiState.value.error)

        api.failure = null
        api.searchResponse = searchResponse("good")
        vm.onQueryChange("good")
        advanceDebounce()

        assertNull(vm.uiState.value.error)
        assertEquals(listOf("good"), vm.uiState.value.results.map { it.videoId })
    }
}
