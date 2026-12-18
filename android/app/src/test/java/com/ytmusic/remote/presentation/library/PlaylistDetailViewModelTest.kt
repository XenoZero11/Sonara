package com.ytmusic.remote.presentation.library

import com.ytmusic.remote.data.model.Playlist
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
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * State and playback behaviour of [PlaylistDetailViewModel] over Supabase
 * fakes.
 *
 * [PlayerController] is the real implementation wired to in-memory fakes.
 * Its application-scope ticker never idles, so tests advance virtual time with
 * `runCurrent()` and never call `advanceUntilIdle()`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlaylistDetailViewModelTest {

    @get:Rule
    val mainRule = MainDispatcherRule()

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

    private fun newViewModel(controller: PlayerController): PlaylistDetailViewModel =
        PlaylistDetailViewModel(
            playlistRepository = playlistRepository,
            trackRepository = trackRepository,
            playerController = controller,
        )

    private fun track(videoId: String): Track = Track(
        videoId = videoId,
        title = "Song $videoId",
        artist = "Artist $videoId",
        album = null,
        durationMs = 180_000L,
    )

    private fun playlist(
        playlistId: String = "PL1",
        title: String = "Road Trip",
        description: String? = "Summer songs",
    ): Playlist = Playlist(
        playlistId = playlistId,
        title = title,
        description = description,
        thumbnailUrl = null,
        trackCount = 0,
        isOwner = true,
    )

    private fun seedDefaultPlaylist() {
        playlistRepository.playlists += playlist()
        playlistRepository.playlistTracks["PL1"] =
            mutableListOf(track("a"), track("b"), track("c"))
    }

    private fun TestScope.openPlaylist(playlistId: String = "PL1"): PlaylistDetailViewModel {
        val viewModel = newViewModel(newController())
        viewModel.load(playlistId)
        runCurrent()
        return viewModel
    }

    // --- load ---

    @Test
    fun `loading a playlist fills title description and tracks in order`() = runTest {
        seedDefaultPlaylist()

        val viewModel = openPlaylist()

        val state = viewModel.uiState.value
        assertEquals("PL1", state.playlistId)
        assertEquals("Road Trip", state.title)
        assertEquals("Summer songs", state.description)
        assertEquals(listOf("a", "b", "c"), state.tracks.map { it.videoId })
        assertFalse(state.isLoading)
        assertNull(state.error)
        assertEquals(1, playlistRepository.getPlaylistsCallCount)
        assertEquals(listOf("PL1"), playlistRepository.getPlaylistTracksCalls)
    }

    @Test
    fun `a failed playlist load surfaces LOAD_FAILED`() = runTest {
        seedDefaultPlaylist()
        playlistRepository.getPlaylistTracksFailure = IOException("offline")

        val viewModel = openPlaylist()

        val state = viewModel.uiState.value
        assertEquals(PlaylistDetailViewModel.LOAD_FAILED, state.error)
        assertFalse(state.isLoading)
        assertTrue(state.tracks.isEmpty())
    }

    @Test
    fun `a failed playlists list still loads the playlist tracks`() = runTest {
        seedDefaultPlaylist()
        playlistRepository.getPlaylistsFailure = IOException("offline")

        val viewModel = openPlaylist()

        val state = viewModel.uiState.value
        assertEquals("", state.title)
        assertEquals(listOf("a", "b", "c"), state.tracks.map { it.videoId })
        assertFalse(state.isLoading)
        assertNull(state.error)
    }

    @Test
    fun `a stale load response from a previous playlist is ignored`() = runTest {
        seedDefaultPlaylist()
        playlistRepository.playlists += playlist(
            playlistId = "PL2",
            title = "Focus",
            description = "Deep work",
        )
        playlistRepository.playlistTracks["PL2"] =
            mutableListOf(track("x"), track("y"))
        val gate = CompletableDeferred<Unit>()
        playlistRepository.getPlaylistTracksGate = gate
        val viewModel = newViewModel(newController())

        viewModel.load("PL1")
        runCurrent()
        assertTrue(viewModel.uiState.value.isLoading)

        playlistRepository.getPlaylistTracksGate = null
        viewModel.load("PL2")
        runCurrent()
        assertEquals("Focus", viewModel.uiState.value.title)
        assertEquals(listOf("x", "y"), viewModel.uiState.value.tracks.map { it.videoId })

        gate.complete(Unit)
        runCurrent()

        val state = viewModel.uiState.value
        assertEquals("PL2", state.playlistId)
        assertEquals("Focus", state.title)
        assertEquals("Deep work", state.description)
        assertEquals(listOf("x", "y"), state.tracks.map { it.videoId })
        assertFalse(state.isLoading)
        assertNull(state.error)
    }

    // --- reorder ---

    @Test
    fun `moving a track sends the new order to reorderTracks`() = runTest {
        seedDefaultPlaylist()
        val viewModel = openPlaylist()

        viewModel.onTrackMoved(fromIndex = 2, toIndex = 0)
        runCurrent()

        assertEquals(listOf("c", "a", "b"), viewModel.uiState.value.tracks.map { it.videoId })
        assertEquals(
            listOf("PL1" to listOf("c", "a", "b")),
            playlistRepository.reorderTracksCalls,
        )
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun `a failed reorder rolls back the order and shows REORDER_FAILED`() = runTest {
        seedDefaultPlaylist()
        val viewModel = openPlaylist()
        playlistRepository.reorderTracksFailure = IOException("offline")

        viewModel.onTrackMoved(fromIndex = 2, toIndex = 0)
        runCurrent()

        assertEquals(listOf("a", "b", "c"), viewModel.uiState.value.tracks.map { it.videoId })
        assertEquals(PlaylistDetailViewModel.REORDER_FAILED, viewModel.uiState.value.error)
    }

    @Test
    fun `a move while a reorder is in flight is ignored`() = runTest {
        seedDefaultPlaylist()
        val viewModel = openPlaylist()
        val gate = CompletableDeferred<Unit>()
        playlistRepository.reorderTracksGate = gate

        viewModel.onTrackMoved(fromIndex = 2, toIndex = 0)
        assertTrue(viewModel.uiState.value.tracks.map { it.videoId } == listOf("c", "a", "b"))
        viewModel.onTrackMoved(fromIndex = 0, toIndex = 2)
        assertEquals(1, playlistRepository.reorderTracksCalls.size)

        gate.complete(Unit)
        runCurrent()

        assertEquals(listOf("c", "a", "b"), viewModel.uiState.value.tracks.map { it.videoId })
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun `moving onto itself or out of range does not call the repository`() = runTest {
        seedDefaultPlaylist()
        val viewModel = openPlaylist()

        viewModel.onTrackMoved(fromIndex = 1, toIndex = 1)
        viewModel.onTrackMoved(fromIndex = 7, toIndex = 0)
        viewModel.onTrackMoved(fromIndex = 0, toIndex = -1)
        runCurrent()

        assertTrue(playlistRepository.reorderTracksCalls.isEmpty())
        assertEquals(listOf("a", "b", "c"), viewModel.uiState.value.tracks.map { it.videoId })
    }

    // --- remove ---

    @Test
    fun `removing a track calls removeTrack with playlist and video ids and drops the row`() = runTest {
        seedDefaultPlaylist()
        val viewModel = openPlaylist()
        val target = viewModel.uiState.value.tracks[1]

        viewModel.onRemoveTrack(target)
        runCurrent()

        assertEquals(listOf("PL1" to "b"), playlistRepository.removeTrackCalls)
        val state = viewModel.uiState.value
        assertEquals(listOf("a", "c"), state.tracks.map { it.videoId })
        assertEquals(PlaylistDetailViewModel.REMOVED_MESSAGE, state.message)
        assertNull(state.error)
    }

    @Test
    fun `a failed remove keeps the track and shows REMOVE_FAILED`() = runTest {
        seedDefaultPlaylist()
        val viewModel = openPlaylist()
        playlistRepository.removeTrackFailure = IOException("offline")

        viewModel.onRemoveTrack(viewModel.uiState.value.tracks[1])
        runCurrent()

        val state = viewModel.uiState.value
        assertEquals(listOf("a", "b", "c"), state.tracks.map { it.videoId })
        assertEquals(PlaylistDetailViewModel.REMOVE_FAILED, state.error)
        assertNull(state.message)
    }

    // --- add songs ---

    @Test
    fun `opening add songs loads the library minus tracks already in the playlist`() = runTest {
        seedDefaultPlaylist()
        val a = track("a")
        val b = track("b")
        val c = track("c")
        val d = track("d")
        val e = track("e")
        trackRepository.tracks.addAll(listOf(a, b, c, d, e))
        val viewModel = openPlaylist()

        viewModel.onAddSongsOpen()
        runCurrent()

        val state = viewModel.uiState.value
        assertEquals(listOf(d, e), state.availableTracks)
        assertFalse(state.isLoadingAvailable)
        assertNull(state.error)
        assertEquals(1, trackRepository.getTracksCallCount)
    }

    @Test
    fun `opening add songs failure shows LOAD_AVAILABLE_FAILED`() = runTest {
        seedDefaultPlaylist()
        trackRepository.tracks.add(track("d"))
        trackRepository.getTracksFailure = IOException("offline")
        val viewModel = openPlaylist()

        viewModel.onAddSongsOpen()
        runCurrent()

        val state = viewModel.uiState.value
        assertTrue(state.availableTracks.isEmpty())
        assertFalse(state.isLoadingAvailable)
        assertEquals(PlaylistDetailViewModel.LOAD_AVAILABLE_FAILED, state.error)
    }

    @Test
    fun `adding a track calls addTrack appends it and removes it from available`() = runTest {
        seedDefaultPlaylist()
        val d = track("d")
        val e = track("e")
        trackRepository.tracks.addAll(listOf(track("a"), track("d"), track("e")))
        val viewModel = openPlaylist()
        viewModel.onAddSongsOpen()
        runCurrent()

        viewModel.onAddTrack(d)
        runCurrent()

        assertEquals(listOf("PL1" to "d"), playlistRepository.addTrackCalls)
        val state = viewModel.uiState.value
        assertEquals(listOf("a", "b", "c", "d"), state.tracks.map { it.videoId })
        assertEquals(listOf(e), state.availableTracks)
        assertEquals(PlaylistDetailViewModel.ADDED_MESSAGE, state.message)
        assertNull(state.error)
    }

    @Test
    fun `adding a track already in the playlist does not duplicate the row`() = runTest {
        seedDefaultPlaylist()
        trackRepository.tracks.addAll(listOf(track("a"), track("b"), track("c")))
        val viewModel = openPlaylist()
        viewModel.onAddSongsOpen()
        runCurrent()

        viewModel.onAddTrack(track("a"))
        runCurrent()

        assertEquals(listOf("a", "b", "c"), viewModel.uiState.value.tracks.map { it.videoId })
        assertEquals(PlaylistDetailViewModel.ADDED_MESSAGE, viewModel.uiState.value.message)
    }

    @Test
    fun `adding a track failure shows ADD_FAILED and keeps lists unchanged`() = runTest {
        seedDefaultPlaylist()
        val d = track("d")
        trackRepository.tracks.add(d)
        val viewModel = openPlaylist()
        viewModel.onAddSongsOpen()
        runCurrent()
        playlistRepository.addTrackFailure = IOException("offline")

        viewModel.onAddTrack(d)
        runCurrent()

        val state = viewModel.uiState.value
        assertEquals(PlaylistDetailViewModel.ADD_FAILED, state.error)
        assertEquals(listOf("a", "b", "c"), state.tracks.map { it.videoId })
        assertEquals(listOf(d), state.availableTracks)
        assertNull(state.message)
    }

    // --- playback ---

    @Test
    fun `tapping a track plays it with the playlist as queue at its index`() = runTest {
        seedDefaultPlaylist()
        val controller = newController()
        val viewModel = newViewModel(controller)
        viewModel.load("PL1")
        runCurrent()

        viewModel.onTrackClick(1)
        runCurrent()

        val state = controller.state.value
        assertEquals("b", state.track?.videoId)
        assertEquals(listOf("a", "b", "c"), state.queue.map { it.videoId })
        assertEquals(1, state.currentIndex)
        assertTrue(state.isPlaying)
        assertFalse(state.shuffle)
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun `tapping a track keeps the current shuffle setting`() = runTest {
        seedDefaultPlaylist()
        val controller = newController()
        controller.setShuffle(true)
        val viewModel = newViewModel(controller)
        viewModel.load("PL1")
        runCurrent()

        viewModel.onTrackClick(1)
        runCurrent()

        val state = controller.state.value
        assertTrue(state.shuffle)
        assertEquals("b", state.track?.videoId)
        assertEquals(3, state.queue.size)
        assertEquals("b", state.queue.first().videoId)
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun `play all disables shuffle and plays the first track`() = runTest {
        seedDefaultPlaylist()
        val controller = newController()
        controller.setShuffle(true)
        val viewModel = newViewModel(controller)
        viewModel.load("PL1")
        runCurrent()

        viewModel.onPlayAllClick()
        runCurrent()

        val state = controller.state.value
        assertFalse(state.shuffle)
        assertEquals("a", state.track?.videoId)
        assertEquals(listOf("a", "b", "c"), state.queue.map { it.videoId })
        assertEquals(0, state.currentIndex)
        assertTrue(state.isPlaying)
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun `shuffle enables shuffle and plays the first track`() = runTest {
        seedDefaultPlaylist()
        val controller = newController()
        val viewModel = newViewModel(controller)
        viewModel.load("PL1")
        runCurrent()

        viewModel.onShuffleClick()
        runCurrent()

        val state = controller.state.value
        assertTrue(state.shuffle)
        assertEquals("a", state.track?.videoId)
        assertEquals(setOf("a", "b", "c"), state.queue.map { it.videoId }.toSet())
        assertEquals("a", state.queue.first().videoId)
        assertEquals(0, state.currentIndex)
        assertTrue(state.isPlaying)
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun `an empty playlist does not play anything`() = runTest {
        playlistRepository.playlists += playlist()
        playlistRepository.playlistTracks["PL1"] = mutableListOf()
        val controller = newController()
        val viewModel = newViewModel(controller)
        viewModel.load("PL1")
        runCurrent()

        viewModel.onTrackClick(0)
        viewModel.onPlayAllClick()
        viewModel.onShuffleClick()
        runCurrent()

        assertNull(controller.state.value.track)
        assertTrue(engine.played.isEmpty())
        assertTrue(trackRepository.getSignedAudioUrlCalls.isEmpty())
        assertFalse(controller.state.value.shuffle)
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun `an invalid track index does not play anything`() = runTest {
        seedDefaultPlaylist()
        val controller = newController()
        val viewModel = newViewModel(controller)
        viewModel.load("PL1")
        runCurrent()

        viewModel.onTrackClick(9)
        runCurrent()

        assertNull(controller.state.value.track)
        assertTrue(engine.played.isEmpty())
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun `playback failure shows the throwable message and fallback when blank`() = runTest {
        seedDefaultPlaylist()
        val viewModel = openPlaylist()

        trackRepository.signedUrlResults["a"] = Result.failure(IllegalStateException("Signed URL unavailable"))
        viewModel.onTrackClick(0)
        runCurrent()
        assertEquals("Signed URL unavailable", viewModel.uiState.value.error)

        trackRepository.signedUrlResults["a"] = Result.failure(IllegalStateException())
        viewModel.onTrackClick(0)
        runCurrent()
        assertEquals(PlaylistDetailViewModel.PLAYBACK_FAILED, viewModel.uiState.value.error)
    }

    // --- delete ---

    @Test
    fun `deleting the playlist calls deletePlaylist and marks it deleted`() = runTest {
        seedDefaultPlaylist()
        val viewModel = openPlaylist()

        viewModel.onDeletePlaylist()
        runCurrent()

        assertEquals(listOf("PL1"), playlistRepository.deletePlaylistCalls)
        val state = viewModel.uiState.value
        assertTrue(state.isDeleted)
        assertNull(state.error)
    }

    @Test
    fun `deleting the playlist failure shows DELETE_FAILED and keeps it`() = runTest {
        seedDefaultPlaylist()
        val viewModel = openPlaylist()
        playlistRepository.deletePlaylistFailure = IOException("offline")

        viewModel.onDeletePlaylist()
        runCurrent()

        val state = viewModel.uiState.value
        assertFalse(state.isDeleted)
        assertEquals(PlaylistDetailViewModel.DELETE_FAILED, state.error)
    }

    // --- dismiss ---

    @Test
    fun `error dismissal clears only error`() = runTest {
        seedDefaultPlaylist()
        val viewModel = openPlaylist()
        playlistRepository.deletePlaylistFailure = IOException("offline")
        viewModel.onDeletePlaylist()
        runCurrent()
        assertEquals(PlaylistDetailViewModel.DELETE_FAILED, viewModel.uiState.value.error)

        viewModel.onErrorDismissed()

        val state = viewModel.uiState.value
        assertNull(state.error)
        assertFalse(state.isDeleted)
        assertEquals(listOf("a", "b", "c"), state.tracks.map { it.videoId })
    }

    @Test
    fun `message dismissal clears only message`() = runTest {
        seedDefaultPlaylist()
        val viewModel = openPlaylist()
        viewModel.onRemoveTrack(viewModel.uiState.value.tracks[0])
        runCurrent()
        assertEquals(PlaylistDetailViewModel.REMOVED_MESSAGE, viewModel.uiState.value.message)

        viewModel.onMessageDismissed()

        val state = viewModel.uiState.value
        assertNull(state.message)
        assertEquals(listOf("b", "c"), state.tracks.map { it.videoId })
    }
}
