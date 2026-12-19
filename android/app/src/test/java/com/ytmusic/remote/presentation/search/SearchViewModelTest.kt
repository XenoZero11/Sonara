package com.ytmusic.remote.presentation.search

import com.ytmusic.remote.data.model.Playlist
import com.ytmusic.remote.data.model.StreamSource
import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.fake.FakeAudioFocusHandle
import com.ytmusic.remote.fake.FakeHistoryRepository
import com.ytmusic.remote.fake.FakeMusicPlaylistRepository
import com.ytmusic.remote.fake.FakePlaybackEngine
import com.ytmusic.remote.fake.FakeTrackRepository
import com.ytmusic.remote.playback.AudioFocusManager
import com.ytmusic.remote.playback.ExoPlayerWrapper
import com.ytmusic.remote.playback.PlayerController
import com.ytmusic.remote.presentation.nowplaying.FakePlaybackServiceLauncher
import com.ytmusic.remote.util.MainDispatcherRule
import java.io.IOException
import kotlin.random.Random
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * State and playback behaviour of [SearchViewModel] over Supabase fakes.
 *
 * [PlayerController] is the real implementation wired to in-memory fakes.
 * Its application-scope ticker never idles, so tests advance virtual time with
 * `runCurrent()`/`advanceTimeBy()` and never call `advanceUntilIdle()`.
 *
 * The Main dispatcher is a [StandardTestDispatcher] sharing its scheduler with
 * `runTest`, so the 300 ms debounce delay is virtual and controllable.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @get:Rule
    val mainRule = MainDispatcherRule(testDispatcher)

    private val engine = FakePlaybackEngine()
    private val player = ExoPlayerWrapper(engine)
    private val trackRepository = FakeTrackRepository()
    private val playlistRepository = FakeMusicPlaylistRepository()
    private val historyRepository = FakeHistoryRepository()
    private val focusHandle = FakeAudioFocusHandle()
    private val audioFocus = AudioFocusManager(focusHandle)
    private val launcher = FakePlaybackServiceLauncher()

    private fun TestScope.newController(): PlayerController = PlayerController(
        player = player,
        trackRepository = trackRepository,
        historyRepository = historyRepository,
        audioFocus = audioFocus,
        serviceLauncher = launcher,
        random = Random(0),
        scope = backgroundScope,
    )

    private fun newViewModel(controller: PlayerController): SearchViewModel =
        SearchViewModel(
            trackRepository = trackRepository,
            playlistRepository = playlistRepository,
            playerController = controller,
        )

    private fun track(videoId: String, title: String = "Song $videoId"): Track = Track(
        videoId = videoId,
        title = title,
        artist = "Artist $videoId",
        album = null,
        durationMs = 180_000L,
    )

    private fun playlist(
        playlistId: String = "PL1",
        title: String = "Road Trip",
    ): Playlist = Playlist(
        playlistId = playlistId,
        title = title,
        description = null,
        thumbnailUrl = null,
        trackCount = 0,
        isOwner = true,
    )

    private fun TestScope.search(
        viewModel: SearchViewModel,
        query: String,
    ) {
        viewModel.onQueryChange(query)
        advanceTimeBy(SearchViewModel.DEBOUNCE_MS)
        runCurrent()
    }

    private fun TestScope.openMenu(
        viewModel: SearchViewModel,
        track: Track,
    ) {
        viewModel.onResultLongClick(track)
        runCurrent()
    }

    // --- initial state ---

    @Test
    fun `initial state is empty and shows suggestions`() = runTest(testDispatcher) {
        val viewModel = newViewModel(newController())

        val state = viewModel.uiState.value
        assertEquals("", state.query)
        assertTrue(state.results.isEmpty())
        assertFalse(state.isLoading)
        assertNull(state.error)
        assertNull(state.menuTrack)
        assertTrue(state.playlists.isEmpty())
        assertNull(state.message)
        assertTrue(state.showSuggestions)
    }

    // --- query change / debounce ---

    @Test
    fun `query change debounces 300ms before searching`() = runTest(testDispatcher) {
        trackRepository.searchResults = listOf(track("A"))
        val viewModel = newViewModel(newController())

        viewModel.onQueryChange("song")
        advanceTimeBy(299)
        runCurrent()

        assertTrue(trackRepository.searchTracksCalls.isEmpty())
        assertTrue(viewModel.uiState.value.isLoading)
        assertTrue(viewModel.uiState.value.results.isEmpty())

        advanceTimeBy(1)
        runCurrent()

        assertEquals(listOf("song"), trackRepository.searchTracksCalls)
        assertEquals(listOf("A"), viewModel.uiState.value.results.map { it.videoId })
        assertFalse(viewModel.uiState.value.isLoading)
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun `query change trims the query sent to the repository`() = runTest(testDispatcher) {
        trackRepository.searchResults = listOf(track("A"))
        val viewModel = newViewModel(newController())

        search(viewModel, "  song  ")

        assertEquals("  song  ", viewModel.uiState.value.query)
        assertEquals(listOf("song"), trackRepository.searchTracksCalls)
    }

    @Test
    fun `changing the query before the debounce only searches the final query`() =
        runTest(testDispatcher) {
            trackRepository.searchResults = listOf(track("last"))
            val viewModel = newViewModel(newController())

            viewModel.onQueryChange("t")
            advanceTimeBy(100)
            runCurrent()
            viewModel.onQueryChange("te")
            advanceTimeBy(100)
            runCurrent()
            viewModel.onQueryChange("test")
            advanceTimeBy(SearchViewModel.DEBOUNCE_MS)
            runCurrent()

            assertEquals(listOf("test"), trackRepository.searchTracksCalls)
            assertEquals(listOf("last"), viewModel.uiState.value.results.map { it.videoId })
        }

    @Test
    fun `a blank query clears results without calling the repository`() =
        runTest(testDispatcher) {
            trackRepository.searchResults = listOf(track("a"))
            val viewModel = newViewModel(newController())
            search(viewModel, "a")
            assertEquals(1, viewModel.uiState.value.results.size)

            viewModel.onQueryChange("   ")
            advanceTimeBy(SearchViewModel.DEBOUNCE_MS)
            runCurrent()

            assertTrue(viewModel.uiState.value.results.isEmpty())
            assertFalse(viewModel.uiState.value.isLoading)
            assertTrue(viewModel.uiState.value.showSuggestions)
            assertEquals(listOf("a"), trackRepository.searchTracksCalls)
        }

    @Test
    fun `an old cancelled search does not overwrite newer results`() = runTest(testDispatcher) {
        val oldGate = CompletableDeferred<Unit>()
        trackRepository.searchTracksGate = oldGate
        trackRepository.searchResults = listOf(track("old"))
        val viewModel = newViewModel(newController())

        search(viewModel, "old")
        assertEquals(listOf("old"), trackRepository.searchTracksCalls)

        trackRepository.searchTracksGate = null
        trackRepository.searchResults = listOf(track("new"))
        search(viewModel, "new")
        assertEquals(listOf("old", "new"), trackRepository.searchTracksCalls)
        assertEquals(listOf("new"), viewModel.uiState.value.results.map { it.videoId })

        oldGate.complete(Unit)
        runCurrent()

        assertEquals("new", viewModel.uiState.value.query)
        assertEquals(listOf("new"), viewModel.uiState.value.results.map { it.videoId })
        assertFalse(viewModel.uiState.value.isLoading)
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun `a new query clears the previous error`() = runTest(testDispatcher) {
        trackRepository.searchTracksFailure = IOException("offline")
        val viewModel = newViewModel(newController())
        search(viewModel, "bad")
        assertEquals(SearchViewModel.SEARCH_FAILED, viewModel.uiState.value.error)

        trackRepository.searchTracksFailure = null
        trackRepository.searchResults = listOf(track("good"))
        viewModel.onQueryChange("good")

        assertNull(viewModel.uiState.value.error)
        advanceTimeBy(SearchViewModel.DEBOUNCE_MS)
        runCurrent()
        assertEquals(listOf("good"), viewModel.uiState.value.results.map { it.videoId })
    }

    // --- submit ---

    @Test
    fun `submit searches immediately without waiting for the debounce`() =
        runTest(testDispatcher) {
            trackRepository.searchResults = listOf(track("A"))
            val viewModel = newViewModel(newController())

            viewModel.onSearchSubmit("  song  ")
            runCurrent()

            assertEquals("  song  ", viewModel.uiState.value.query)
            assertEquals(listOf("song"), trackRepository.searchTracksCalls)
            assertEquals(listOf("A"), viewModel.uiState.value.results.map { it.videoId })
            assertFalse(viewModel.uiState.value.isLoading)
            assertNull(viewModel.uiState.value.error)
        }

    @Test
    fun `submitting a blank query clears results without calling the repository`() =
        runTest(testDispatcher) {
            trackRepository.searchResults = listOf(track("A"))
            val viewModel = newViewModel(newController())
            search(viewModel, "song")

            viewModel.onSearchSubmit("   ")
            runCurrent()

            assertTrue(viewModel.uiState.value.results.isEmpty())
            assertFalse(viewModel.uiState.value.isLoading)
            assertEquals(listOf("song"), trackRepository.searchTracksCalls)
        }

    // --- results ---

    @Test
    fun `duplicate results are deduplicated by videoId`() = runTest(testDispatcher) {
        trackRepository.searchResults = listOf(
            track("dup", title = "First"),
            track("dup", title = "Second"),
            track("other"),
        )
        val viewModel = newViewModel(newController())

        search(viewModel, "dup")

        assertEquals(listOf("dup", "other"), viewModel.uiState.value.results.map { it.videoId })
        assertEquals("First", viewModel.uiState.value.results.first().title)
    }

    @Test
    fun `a failed search clears previous results and shows SEARCH_FAILED`() =
        runTest(testDispatcher) {
            trackRepository.searchResults = listOf(track("good"))
            val viewModel = newViewModel(newController())
            search(viewModel, "good")
            assertEquals(1, viewModel.uiState.value.results.size)

            trackRepository.searchTracksFailure = IOException("offline")
            search(viewModel, "bad")

            val state = viewModel.uiState.value
            assertTrue(state.results.isEmpty())
            assertFalse(state.isLoading)
            assertEquals(SearchViewModel.SEARCH_FAILED, state.error)
        }

    // --- result click / playback ---

    @Test
    fun `clicking a result plays it with the results as queue and the right index`() =
        runTest(testDispatcher) {
            trackRepository.searchResults = listOf(track("A"), track("B"), track("C"))
            val controller = newController()
            val viewModel = newViewModel(controller)
            search(viewModel, "song")
            val results = viewModel.uiState.value.results

            viewModel.onResultClick(results[1])
            runCurrent()

            val playback = controller.state.value
            assertEquals(results[1], playback.track)
            assertEquals(results, playback.queue)
            assertEquals(1, playback.currentIndex)
            assertTrue(playback.isPlaying)
            assertEquals(
                listOf(StreamSource("B", trackRepository.signedAudioUrl)),
                engine.played,
            )
            assertEquals(listOf(results[1]), trackRepository.getSignedAudioUrlCalls)
            assertEquals(listOf("B"), historyRepository.recordPlayCalls)
            assertNull(viewModel.uiState.value.error)
            assertNull(viewModel.uiState.value.menuTrack)
        }

    @Test
    fun `clicking a result when results are empty plays a single-track queue`() =
        runTest(testDispatcher) {
            val controller = newController()
            val viewModel = newViewModel(controller)
            val clicked = track("Z")

            viewModel.onResultClick(clicked)
            runCurrent()

            val playback = controller.state.value
            assertEquals(clicked, playback.track)
            assertEquals(listOf(clicked), playback.queue)
            assertEquals(0, playback.currentIndex)
            assertTrue(playback.isPlaying)
            assertEquals(
                listOf(StreamSource("Z", trackRepository.signedAudioUrl)),
                engine.played,
            )
            assertNull(viewModel.uiState.value.error)
        }

    @Test
    fun `clicking a result not in the results plays it at index zero of the results queue`() =
        runTest(testDispatcher) {
            trackRepository.searchResults = listOf(track("A"), track("B"))
            val controller = newController()
            val viewModel = newViewModel(controller)
            search(viewModel, "song")
            val results = viewModel.uiState.value.results
            val clicked = track("outside")

            viewModel.onResultClick(clicked)
            runCurrent()

            val playback = controller.state.value
            assertEquals(clicked, playback.track)
            assertEquals(results, playback.queue)
            assertEquals(0, playback.currentIndex)
            assertNull(viewModel.uiState.value.error)
        }

    @Test
    fun `clicking a result closes the menu and clears a previous error on success`() =
        runTest(testDispatcher) {
            trackRepository.searchResults = listOf(track("A"))
            val controller = newController()
            val viewModel = newViewModel(controller)
            search(viewModel, "song")
            openMenu(viewModel, viewModel.uiState.value.results.single())
            trackRepository.signedUrlResults["A"] = Result.failure(IllegalStateException("nope"))
            viewModel.onResultClick(viewModel.uiState.value.results.single())
            runCurrent()
            assertEquals("nope", viewModel.uiState.value.error)
            openMenu(viewModel, viewModel.uiState.value.results.single())

            trackRepository.signedUrlResults.remove("A")
            viewModel.onResultClick(viewModel.uiState.value.results.single())
            runCurrent()

            assertNull(viewModel.uiState.value.error)
            assertNull(viewModel.uiState.value.menuTrack)
        }

    @Test
    fun `a signed url failure shows the playback error and does not play`() =
        runTest(testDispatcher) {
            trackRepository.searchResults = listOf(track("A"))
            trackRepository.signedUrlResults["A"] = Result.failure(
                IllegalStateException("Signed URL unavailable"),
            )
            val controller = newController()
            val viewModel = newViewModel(controller)
            search(viewModel, "song")

            viewModel.onResultClick(viewModel.uiState.value.results.single())
            runCurrent()

            assertEquals("Signed URL unavailable", viewModel.uiState.value.error)
            assertNull(viewModel.uiState.value.menuTrack)
            assertFalse(controller.state.value.isPlaying)
            assertTrue(engine.played.isEmpty())
            assertTrue(historyRepository.recordPlayCalls.isEmpty())
        }

    @Test
    fun `a playback failure without a message falls back to PLAYBACK_FAILED`() =
        runTest(testDispatcher) {
            val controller = newController()
            val viewModel = newViewModel(controller)
            trackRepository.signedUrlResults["A"] = Result.failure(IllegalStateException())

            viewModel.onResultClick(track("A"))
            runCurrent()

            assertEquals(SearchViewModel.PLAYBACK_FAILED, viewModel.uiState.value.error)
            assertFalse(controller.state.value.isPlaying)
        }

    // --- long press / playlists ---

    @Test
    fun `long press selects the track and loads playlists`() = runTest(testDispatcher) {
        val roadTrip = playlist()
        playlistRepository.playlists += roadTrip
        val viewModel = newViewModel(newController())
        val track = track("A")

        viewModel.onResultLongClick(track)
        assertEquals(track, viewModel.uiState.value.menuTrack)
        assertTrue(viewModel.uiState.value.playlists.isEmpty())

        runCurrent()

        assertEquals(track, viewModel.uiState.value.menuTrack)
        assertEquals(listOf(roadTrip), viewModel.uiState.value.playlists)
        assertEquals(1, playlistRepository.getPlaylistsCallCount)
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun `long press resets previously loaded playlists while loading`() =
        runTest(testDispatcher) {
            val roadTrip = playlist()
            playlistRepository.playlists += roadTrip
            val viewModel = newViewModel(newController())
            val first = track("A")
            openMenu(viewModel, first)
            assertEquals(listOf(roadTrip), viewModel.uiState.value.playlists)

            val gate = CompletableDeferred<Unit>()
            playlistRepository.getPlaylistsGate = gate
            val second = track("B")
            viewModel.onResultLongClick(second)

            assertEquals(second, viewModel.uiState.value.menuTrack)
            assertTrue(viewModel.uiState.value.playlists.isEmpty())

            gate.complete(Unit)
            runCurrent()
            assertEquals(listOf(roadTrip), viewModel.uiState.value.playlists)
        }

    @Test
    fun `a failed playlists load keeps the menu open and shows the error message`() =
        runTest(testDispatcher) {
            playlistRepository.getPlaylistsFailure = IOException("offline")
            val viewModel = newViewModel(newController())
            val track = track("A")

            openMenu(viewModel, track)

            assertEquals(track, viewModel.uiState.value.menuTrack)
            assertTrue(viewModel.uiState.value.playlists.isEmpty())
            assertEquals("offline", viewModel.uiState.value.error)
        }

    @Test
    fun `a playlists load failure without a message falls back to PLAYLISTS_FAILED`() =
        runTest(testDispatcher) {
            playlistRepository.getPlaylistsFailure = IllegalStateException()
            val viewModel = newViewModel(newController())
            val track = track("A")

            openMenu(viewModel, track)

            assertEquals(track, viewModel.uiState.value.menuTrack)
            assertEquals(SearchViewModel.PLAYLISTS_FAILED, viewModel.uiState.value.error)
        }

    // --- add to playlist ---

    @Test
    fun `adding to a playlist calls the repository closes the menu and confirms`() =
        runTest(testDispatcher) {
            playlistRepository.playlists += playlist("PL1", "Road Trip")
            val viewModel = newViewModel(newController())
            val track = track("A")
            openMenu(viewModel, track)

            viewModel.onAddToPlaylistClick("PL1")
            runCurrent()

            assertEquals(listOf("PL1" to "A"), playlistRepository.addTrackCalls)
            assertNull(viewModel.uiState.value.menuTrack)
            assertEquals("Added to Road Trip", viewModel.uiState.value.message)
            assertNull(viewModel.uiState.value.error)
        }

    @Test
    fun `adding to an unknown playlist uses the generic confirmation`() =
        runTest(testDispatcher) {
            val viewModel = newViewModel(newController())
            openMenu(viewModel, track("A"))

            viewModel.onAddToPlaylistClick("UNKNOWN")
            runCurrent()

            assertEquals(listOf("UNKNOWN" to "A"), playlistRepository.addTrackCalls)
            assertNull(viewModel.uiState.value.menuTrack)
            assertEquals("Added to playlist", viewModel.uiState.value.message)
            assertNull(viewModel.uiState.value.error)
        }

    @Test
    fun `a failed add closes the menu and shows ADD_FAILED without a message`() =
        runTest(testDispatcher) {
            playlistRepository.playlists += playlist("PL1", "Road Trip")
            playlistRepository.addTrackFailure = IOException("offline")
            val viewModel = newViewModel(newController())
            openMenu(viewModel, track("A"))

            viewModel.onAddToPlaylistClick("PL1")
            runCurrent()

            assertEquals(listOf("PL1" to "A"), playlistRepository.addTrackCalls)
            assertNull(viewModel.uiState.value.menuTrack)
            assertNull(viewModel.uiState.value.message)
            assertEquals(SearchViewModel.ADD_FAILED, viewModel.uiState.value.error)
        }

    @Test
    fun `adding without an open menu does nothing`() = runTest(testDispatcher) {
        val viewModel = newViewModel(newController())

        viewModel.onAddToPlaylistClick("PL1")
        runCurrent()

        assertTrue(playlistRepository.addTrackCalls.isEmpty())
        assertNull(viewModel.uiState.value.message)
        assertNull(viewModel.uiState.value.error)
    }

    // --- dismiss handlers ---

    @Test
    fun `onMenuDismissed clears the selected track`() = runTest(testDispatcher) {
        playlistRepository.playlists += playlist()
        val viewModel = newViewModel(newController())
        openMenu(viewModel, track("A"))
        assertEquals("A", viewModel.uiState.value.menuTrack?.videoId)

        viewModel.onMenuDismissed()

        assertNull(viewModel.uiState.value.menuTrack)
    }

    @Test
    fun `onErrorDismissed clears the error`() = runTest(testDispatcher) {
        trackRepository.searchTracksFailure = IOException("offline")
        val viewModel = newViewModel(newController())
        search(viewModel, "bad")
        assertEquals(SearchViewModel.SEARCH_FAILED, viewModel.uiState.value.error)

        viewModel.onErrorDismissed()

        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun `onMessageDismissed clears the message`() = runTest(testDispatcher) {
        playlistRepository.playlists += playlist("PL1", "Road Trip")
        val viewModel = newViewModel(newController())
        openMenu(viewModel, track("A"))
        viewModel.onAddToPlaylistClick("PL1")
        runCurrent()
        assertEquals("Added to Road Trip", viewModel.uiState.value.message)

        viewModel.onMessageDismissed()

        assertNull(viewModel.uiState.value.message)
    }
}
