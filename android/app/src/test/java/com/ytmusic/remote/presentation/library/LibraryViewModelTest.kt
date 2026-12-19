package com.ytmusic.remote.presentation.library

import com.ytmusic.remote.data.model.Playlist
import com.ytmusic.remote.data.model.StreamSource
import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.data.repository.TrackRepository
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
 * State and playback behaviour of [LibraryViewModel] over Supabase fakes.
 *
 * [PlayerController] is the real implementation wired to in-memory fakes.
 * Its application-scope ticker never idles, so tests advance virtual time with
 * `runCurrent()` and never call `advanceUntilIdle()`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModelTest {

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

    private fun newViewModel(controller: PlayerController): LibraryViewModel =
        LibraryViewModel(trackRepository, playlistRepository, controller)

    private fun track(
        videoId: String,
        title: String = "Song $videoId",
        isLiked: Boolean = false,
    ): Track = Track(
        videoId = videoId,
        title = title,
        artist = "Artist $videoId",
        album = null,
        durationMs = 180_000L,
        isLiked = isLiked,
    )

    private fun playlist(
        playlistId: String,
        title: String = "Playlist $playlistId",
    ): Playlist = Playlist(
        playlistId = playlistId,
        title = title,
        description = null,
        thumbnailUrl = null,
        trackCount = 0,
        isOwner = true,
    )

    // --- refresh ---

    @Test
    fun `refresh fills tracks liked songs and playlists`() = runTest {
        val a = track("A")
        val b = track("B")
        trackRepository.tracks.addAll(listOf(a, b))
        trackRepository.likedTrackIds.add("B")
        val p1 = playlist("P1")
        val p2 = playlist("P2")
        playlistRepository.playlists.addAll(listOf(p1, p2))
        val viewModel = newViewModel(newController())

        viewModel.refresh()
        runCurrent()

        val state = viewModel.uiState.value
        assertEquals(listOf(a, b), state.tracks)
        assertEquals(listOf(b.copy(isLiked = true)), state.likedSongs)
        assertEquals(listOf(p1, p2), state.playlists)
        assertFalse(state.isLoading)
        assertNull(state.error)
        assertEquals(1, trackRepository.getTracksCallCount)
        assertEquals(1, trackRepository.getLikedTracksCallCount)
        assertEquals(1, playlistRepository.getPlaylistsCallCount)
    }

    @Test
    fun `refresh calls tracks then liked songs then playlists in order`() = runTest {
        val calls = mutableListOf<String>()
        val orderedTracks = object : TrackRepository by trackRepository {
            override suspend fun getTracks(): Result<List<Track>> {
                calls += "tracks"
                return trackRepository.getTracks()
            }

            override suspend fun getLikedTracks(): Result<List<Track>> {
                calls += "liked"
                return trackRepository.getLikedTracks()
            }
        }
        val orderedPlaylists = object : com.ytmusic.remote.data.repository.MusicPlaylistRepository
            by playlistRepository {
            override suspend fun getPlaylists(): Result<List<Playlist>> {
                calls += "playlists"
                return playlistRepository.getPlaylists()
            }
        }
        val controller = newController()
        val viewModel = LibraryViewModel(orderedTracks, orderedPlaylists, controller)

        viewModel.refresh()
        runCurrent()

        assertEquals(listOf("tracks", "liked", "playlists"), calls)
        assertFalse(viewModel.uiState.value.isLoading)
    }

    @Test
    fun `partial refresh failure sets LOAD_FAILED and keeps the failed list and updates successful ones`() = runTest {
        val a = track("A")
        val b = track("B")
        trackRepository.tracks.add(a)
        trackRepository.likedTrackIds.add("A")
        val p1 = playlist("P1")
        playlistRepository.playlists.add(p1)
        val viewModel = newViewModel(newController())
        viewModel.refresh()
        runCurrent()
        assertEquals(listOf(a), viewModel.uiState.value.tracks)
        assertEquals(listOf(a.copy(isLiked = true)), viewModel.uiState.value.likedSongs)
        assertEquals(listOf(p1), viewModel.uiState.value.playlists)

        trackRepository.tracks.clear()
        trackRepository.tracks.add(b)
        trackRepository.getLikedTracksFailure = IOException("liked failed")
        val p2 = playlist("P2")
        playlistRepository.playlists.clear()
        playlistRepository.playlists.add(p2)

        viewModel.refresh()
        runCurrent()

        val state = viewModel.uiState.value
        assertEquals(LibraryViewModel.LOAD_FAILED, state.error)
        assertFalse(state.isLoading)
        assertEquals(listOf(b), state.tracks)
        assertEquals(listOf(a.copy(isLiked = true)), state.likedSongs)
        assertEquals(listOf(p2), state.playlists)
        assertEquals(2, trackRepository.getTracksCallCount)
        assertEquals(2, trackRepository.getLikedTracksCallCount)
        assertEquals(2, playlistRepository.getPlaylistsCallCount)
    }

    @Test
    fun `selecting a tab updates selectedTab`() = runTest {
        val viewModel = newViewModel(newController())
        assertEquals(LibraryTab.SONGS, viewModel.uiState.value.selectedTab)
        assertEquals("Songs", LibraryTab.SONGS.label)
        assertEquals("Liked", LibraryTab.LIKED.label)
        assertEquals("Playlists", LibraryTab.PLAYLISTS.label)

        viewModel.onTabSelected(LibraryTab.LIKED)
        assertEquals(LibraryTab.LIKED, viewModel.uiState.value.selectedTab)

        viewModel.onTabSelected(LibraryTab.PLAYLISTS)
        assertEquals(LibraryTab.PLAYLISTS, viewModel.uiState.value.selectedTab)
    }

    // --- playback ---

    @Test
    fun `clicking a song plays it with the songs list as queue at its index`() = runTest {
        val a = track("A")
        val b = track("B")
        val c = track("C")
        trackRepository.tracks.addAll(listOf(a, b, c))
        val controller = newController()
        val viewModel = newViewModel(controller)
        viewModel.refresh()
        runCurrent()
        val clicked = viewModel.uiState.value.tracks[1]

        viewModel.onSongsTrackClick(clicked)
        runCurrent()

        val state = controller.state.value
        assertEquals(b, state.track)
        assertEquals(listOf(a, b, c), state.queue)
        assertEquals(1, state.currentIndex)
        assertTrue(state.isPlaying)
        assertEquals(listOf(StreamSource("B", trackRepository.signedAudioUrl)), engine.played)
        assertEquals(listOf(b), trackRepository.getSignedAudioUrlCalls)
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun `clicking a liked song plays the liked list as queue at its index`() = runTest {
        val a = track("A")
        val b = track("B")
        trackRepository.tracks.addAll(listOf(a, b))
        trackRepository.likedTrackIds.addAll(listOf("A", "B"))
        val controller = newController()
        val viewModel = newViewModel(controller)
        viewModel.refresh()
        runCurrent()
        val clicked = viewModel.uiState.value.likedSongs[1]

        viewModel.onLikedTrackClick(clicked)
        runCurrent()

        val state = controller.state.value
        assertEquals(clicked, state.track)
        assertEquals(viewModel.uiState.value.likedSongs, state.queue)
        assertEquals(1, state.currentIndex)
        assertEquals(listOf(clicked), trackRepository.getSignedAudioUrlCalls)
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun `play all songs disables shuffle and plays the first song`() = runTest {
        val a = track("A")
        val b = track("B")
        trackRepository.tracks.addAll(listOf(a, b))
        val controller = newController()
        controller.setShuffle(true)
        val viewModel = newViewModel(controller)
        viewModel.refresh()
        runCurrent()

        viewModel.onPlaySongsAll()
        runCurrent()

        val state = controller.state.value
        assertFalse(state.shuffle)
        assertEquals(a, state.track)
        assertEquals(listOf(a, b), state.queue)
        assertEquals(0, state.currentIndex)
        assertTrue(state.isPlaying)
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun `shuffle songs enables shuffle and plays the first song`() = runTest {
        val a = track("A")
        val b = track("B")
        val c = track("C")
        trackRepository.tracks.addAll(listOf(a, b, c))
        val controller = newController()
        val viewModel = newViewModel(controller)
        viewModel.refresh()
        runCurrent()

        viewModel.onShuffleSongs()
        runCurrent()

        val state = controller.state.value
        assertTrue(state.shuffle)
        assertEquals(a, state.track)
        assertEquals(0, state.currentIndex)
        assertEquals(listOf(a, b, c), state.queue)
        assertTrue(state.isPlaying)
    }

    @Test
    fun `play all liked disables shuffle and plays the first liked song`() = runTest {
        val a = track("A")
        val b = track("B")
        trackRepository.tracks.addAll(listOf(a, b))
        trackRepository.likedTrackIds.addAll(listOf("A", "B"))
        val controller = newController()
        controller.setShuffle(true)
        val viewModel = newViewModel(controller)
        viewModel.refresh()
        runCurrent()

        viewModel.onPlayLikedAll()
        runCurrent()

        val state = controller.state.value
        assertFalse(state.shuffle)
        assertEquals(viewModel.uiState.value.likedSongs.first(), state.track)
        assertEquals(viewModel.uiState.value.likedSongs, state.queue)
        assertEquals(0, state.currentIndex)
        assertTrue(state.isPlaying)
    }

    @Test
    fun `shuffle liked enables shuffle and plays the first liked song`() = runTest {
        val a = track("A")
        val b = track("B")
        trackRepository.tracks.addAll(listOf(a, b))
        trackRepository.likedTrackIds.addAll(listOf("A", "B"))
        val controller = newController()
        val viewModel = newViewModel(controller)
        viewModel.refresh()
        runCurrent()
        val liked = viewModel.uiState.value.likedSongs

        viewModel.onShuffleLiked()
        runCurrent()

        val state = controller.state.value
        assertTrue(state.shuffle)
        assertEquals(liked.first(), state.track)
        assertEquals(liked.toSet(), state.queue.toSet())
        assertEquals(liked.first(), state.queue.first())
        assertEquals(0, state.currentIndex)
        assertTrue(state.isPlaying)
    }

    @Test
    fun `empty lists do not play anything`() = runTest {
        val controller = newController()
        val viewModel = newViewModel(controller)

        viewModel.onPlaySongsAll()
        viewModel.onShuffleSongs()
        viewModel.onPlayLikedAll()
        viewModel.onShuffleLiked()
        viewModel.onSongsTrackClick(track("A"))
        viewModel.onLikedTrackClick(track("A"))
        runCurrent()

        assertNull(controller.state.value.track)
        assertTrue(engine.played.isEmpty())
        assertTrue(trackRepository.getSignedAudioUrlCalls.isEmpty())
        assertFalse(controller.state.value.shuffle)
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun `playback failure shows the throwable message and fallback when blank`() = runTest {
        val a = track("A")
        trackRepository.tracks.add(a)
        val controller = newController()
        val viewModel = newViewModel(controller)
        viewModel.refresh()
        runCurrent()

        trackRepository.signedUrlResults["A"] = Result.failure(IllegalStateException("Signed URL unavailable"))
        viewModel.onSongsTrackClick(a)
        runCurrent()
        assertEquals("Signed URL unavailable", viewModel.uiState.value.error)

        trackRepository.signedUrlResults["A"] = Result.failure(IllegalStateException())
        viewModel.onSongsTrackClick(a)
        runCurrent()
        assertEquals(LibraryViewModel.PLAYBACK_FAILED, viewModel.uiState.value.error)
    }

    @Test
    fun `deleting a track removes it from tracks and likedSongs records the call and refreshes`() = runTest {
        val a = track("A", title = "Song A")
        val b = track("B", title = "Song B")
        trackRepository.tracks.addAll(listOf(a, b))
        trackRepository.likedTrackIds.addAll(listOf("A", "B"))
        val controller = newController()
        val viewModel = newViewModel(controller)
        viewModel.refresh()
        runCurrent()
        assertEquals(1, trackRepository.getTracksCallCount)

        viewModel.onDeleteTrack(a)
        runCurrent()

        val state = viewModel.uiState.value
        assertEquals(listOf(a), trackRepository.deleteTrackCalls)
        assertEquals(2, trackRepository.getTracksCallCount)
        assertEquals(2, trackRepository.getLikedTracksCallCount)
        assertEquals(listOf(b), state.tracks)
        assertEquals(listOf(b.copy(isLiked = true)), state.likedSongs)
        assertEquals("Deleted \"Song A\"", state.message)
        assertNull(state.error)
        assertFalse(state.isLoading)
    }

    @Test
    fun `delete track failure keeps lists untouched and shows error`() = runTest {
        val a = track("A")
        val b = track("B")
        trackRepository.tracks.addAll(listOf(a, b))
        trackRepository.likedTrackIds.addAll(listOf("A", "B"))
        val controller = newController()
        val viewModel = newViewModel(controller)
        viewModel.refresh()
        runCurrent()

        trackRepository.deleteTrackFailure = IllegalStateException()
        viewModel.onDeleteTrack(a)
        runCurrent()

        val state = viewModel.uiState.value
        assertEquals(LibraryViewModel.DELETE_TRACK_FAILED, state.error)
        assertEquals(listOf(a, b), state.tracks)
        assertEquals(2, state.likedSongs.size)
        assertEquals(1, trackRepository.getTracksCallCount)
        assertNull(state.message)
    }

    @Test
    fun `delete track failure with a message surfaces that message`() = runTest {
        val a = track("A")
        trackRepository.tracks.add(a)
        val viewModel = newViewModel(newController())
        viewModel.refresh()
        runCurrent()

        trackRepository.deleteTrackFailure = IOException("network down")
        viewModel.onDeleteTrack(a)
        runCurrent()

        assertEquals("network down", viewModel.uiState.value.error)
        assertEquals(listOf(a), viewModel.uiState.value.tracks)
    }

    @Test
    fun `removing liked calls setLiked false and updates both lists`() = runTest {
        val a = track("A", isLiked = true)
        val b = track("B")
        trackRepository.tracks.addAll(listOf(a, b))
        trackRepository.likedTrackIds.add("A")
        val viewModel = newViewModel(newController())
        viewModel.refresh()
        runCurrent()
        val liked = viewModel.uiState.value.likedSongs.single()

        viewModel.onRemoveLiked(liked)
        runCurrent()

        val state = viewModel.uiState.value
        assertEquals(listOf("A" to false), trackRepository.setLikedCalls)
        assertTrue(state.likedSongs.isEmpty())
        assertEquals(listOf(a.copy(isLiked = false), b), state.tracks)
        assertEquals(LibraryViewModel.REMOVED_MESSAGE, state.message)
        assertNull(state.error)
    }

    @Test
    fun `removing liked failure shows error and keeps both lists`() = runTest {
        val a = track("A", isLiked = true)
        trackRepository.tracks.add(a)
        trackRepository.likedTrackIds.add("A")
        val viewModel = newViewModel(newController())
        viewModel.refresh()
        runCurrent()

        trackRepository.setLikedFailure = IOException("offline")
        viewModel.onRemoveLiked(viewModel.uiState.value.likedSongs.single())
        runCurrent()
        assertEquals("offline", viewModel.uiState.value.error)
        assertEquals(1, viewModel.uiState.value.likedSongs.size)
        assertEquals(listOf(a), viewModel.uiState.value.tracks)

        viewModel.onErrorDismissed()
        trackRepository.setLikedFailure = IllegalStateException()
        viewModel.onRemoveLiked(viewModel.uiState.value.likedSongs.single())
        runCurrent()
        assertEquals(LibraryViewModel.UPDATE_FAILED, viewModel.uiState.value.error)
    }

    // --- playlists ---

    @Test
    fun `blank playlist title is rejected without calling the repository`() = runTest {
        val viewModel = newViewModel(newController())

        viewModel.onCreatePlaylist("   ", "anything")
        runCurrent()

        assertTrue(playlistRepository.createPlaylistCalls.isEmpty())
        assertEquals(LibraryViewModel.TITLE_REQUIRED, viewModel.uiState.value.error)
        assertNull(viewModel.uiState.value.createdPlaylistId)
        assertTrue(viewModel.uiState.value.playlists.isEmpty())
    }

    @Test
    fun `creating a playlist trims input adds it sorted and exposes its id`() = runTest {
        playlistRepository.playlists.addAll(
            listOf(playlist("Z", "Zeta"), playlist("A", "alpha")),
        )
        val viewModel = newViewModel(newController())
        viewModel.refresh()
        runCurrent()

        viewModel.onCreatePlaylist("  Road Trip  ", " Summer songs ")
        runCurrent()

        val state = viewModel.uiState.value
        assertEquals(listOf("Road Trip" to "Summer songs"), playlistRepository.createPlaylistCalls)
        assertEquals(listOf("alpha", "Road Trip", "Zeta"), state.playlists.map { it.title })
        assertEquals("PL1", state.createdPlaylistId)
        assertEquals("Road Trip", state.playlists.first { it.playlistId == "PL1" }.title)
        assertEquals("Summer songs", state.playlists.first { it.playlistId == "PL1" }.description)
        assertEquals("Created \"Road Trip\"", state.message)
        assertNull(state.error)
    }

    @Test
    fun `creating a playlist with an existing id keeps one entry per playlist id`() = runTest {
        val existing = playlist("P1", "Original")
        playlistRepository.playlists.add(existing)
        playlistRepository.createPlaylistResult = { _, _ -> playlist("P1", "Duplicate") }
        val viewModel = newViewModel(newController())
        viewModel.refresh()
        runCurrent()

        viewModel.onCreatePlaylist("  Duplicate  ", null)
        runCurrent()

        val state = viewModel.uiState.value
        assertEquals(listOf("P1"), state.playlists.map { it.playlistId })
        assertEquals("Original", state.playlists.single().title)
        assertEquals("P1", state.createdPlaylistId)
        assertEquals("Created \"Duplicate\"", state.message)
    }

    @Test
    fun `blank playlist description is sent as null`() = runTest {
        val viewModel = newViewModel(newController())

        viewModel.onCreatePlaylist("  Mix  ", "   ")
        runCurrent()

        assertEquals(listOf("Mix" to null), playlistRepository.createPlaylistCalls)
        assertEquals("PL1", viewModel.uiState.value.createdPlaylistId)
    }

    @Test
    fun `creating a playlist failure shows CREATE_FAILED without changing the list`() = runTest {
        val existing = playlist("P1")
        playlistRepository.playlists.add(existing)
        val viewModel = newViewModel(newController())
        viewModel.refresh()
        runCurrent()

        playlistRepository.createPlaylistFailure = IllegalStateException()
        viewModel.onCreatePlaylist("Road Trip", null)
        runCurrent()
        assertEquals(LibraryViewModel.CREATE_FAILED, viewModel.uiState.value.error)
        assertNull(viewModel.uiState.value.createdPlaylistId)
        assertEquals(listOf(existing), viewModel.uiState.value.playlists)

        viewModel.onErrorDismissed()
        playlistRepository.createPlaylistFailure = IOException("quota exceeded")
        viewModel.onCreatePlaylist("Road Trip", null)
        runCurrent()
        assertEquals("quota exceeded", viewModel.uiState.value.error)
    }

    @Test
    fun `deleting a playlist removes it and sets the message`() = runTest {
        val p1 = playlist("P1", "Road Trip")
        val p2 = playlist("P2", "Focus")
        playlistRepository.playlists.addAll(listOf(p1, p2))
        val viewModel = newViewModel(newController())
        viewModel.refresh()
        runCurrent()

        viewModel.onDeletePlaylist(p1)
        runCurrent()

        val state = viewModel.uiState.value
        assertEquals(listOf("P1"), playlistRepository.deletePlaylistCalls)
        assertEquals(listOf(p2), state.playlists)
        assertEquals("Deleted \"Road Trip\"", state.message)
        assertNull(state.error)
    }

    @Test
    fun `deleting a playlist failure keeps it and shows DELETE_PLAYLIST_FAILED`() = runTest {
        val p1 = playlist("P1")
        playlistRepository.playlists.add(p1)
        val viewModel = newViewModel(newController())
        viewModel.refresh()
        runCurrent()

        playlistRepository.deletePlaylistFailure = IllegalStateException()
        viewModel.onDeletePlaylist(p1)
        runCurrent()

        val state = viewModel.uiState.value
        assertEquals(LibraryViewModel.DELETE_PLAYLIST_FAILED, state.error)
        assertEquals(listOf(p1), state.playlists)
        assertNull(state.message)
    }

    @Test
    fun `created playlist id is consumed once without clearing message`() = runTest {
        val viewModel = newViewModel(newController())
        viewModel.onCreatePlaylist("Road Trip", null)
        runCurrent()
        assertEquals("PL1", viewModel.uiState.value.createdPlaylistId)

        viewModel.onCreatedPlaylistHandled()

        assertNull(viewModel.uiState.value.createdPlaylistId)
        assertEquals("Created \"Road Trip\"", viewModel.uiState.value.message)
        assertEquals(listOf("PL1"), viewModel.uiState.value.playlists.map { it.playlistId })
    }

    // --- dismiss ---

    @Test
    fun `error dismissal clears only error`() = runTest {
        trackRepository.getTracksFailure = IOException("down")
        val viewModel = newViewModel(newController())
        viewModel.refresh()
        runCurrent()
        assertEquals(LibraryViewModel.LOAD_FAILED, viewModel.uiState.value.error)

        viewModel.onErrorDismissed()
        runCurrent()

        assertNull(viewModel.uiState.value.error)
        assertFalse(viewModel.uiState.value.isLoading)
        assertTrue(viewModel.uiState.value.tracks.isEmpty())
    }

    @Test
    fun `message dismissal clears only message`() = runTest {
        val a = track("A", isLiked = true)
        trackRepository.tracks.add(a)
        trackRepository.likedTrackIds.add("A")
        val viewModel = newViewModel(newController())
        viewModel.refresh()
        runCurrent()
        viewModel.onRemoveLiked(viewModel.uiState.value.likedSongs.single())
        runCurrent()
        assertEquals(LibraryViewModel.REMOVED_MESSAGE, viewModel.uiState.value.message)

        viewModel.onMessageDismissed()
        runCurrent()

        assertNull(viewModel.uiState.value.message)
        assertTrue(viewModel.uiState.value.likedSongs.isEmpty())
        assertEquals(listOf(a.copy(isLiked = false)), viewModel.uiState.value.tracks)
    }
}
