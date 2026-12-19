package com.ytmusic.remote.presentation.history

import com.ytmusic.remote.data.model.HistoryEntry
import com.ytmusic.remote.data.model.StreamSource
import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.fake.FakeAudioFocusHandle
import com.ytmusic.remote.fake.FakeHistoryRepository
import com.ytmusic.remote.fake.FakePlaybackEngine
import com.ytmusic.remote.fake.FakeTrackRepository
import com.ytmusic.remote.playback.AudioFocusManager
import com.ytmusic.remote.playback.ExoPlayerWrapper
import com.ytmusic.remote.playback.PlayerController
import com.ytmusic.remote.presentation.nowplaying.FakePlaybackServiceLauncher
import com.ytmusic.remote.util.MainDispatcherRule
import kotlin.random.Random
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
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
 * State and playback behaviour of [HistoryViewModel]. The controller is the
 * real one wired to in-memory fakes; because its application-scope ticker
 * runs forever, tests drive virtual time with `runCurrent()` and never call
 * `advanceUntilIdle()`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HistoryViewModelTest {

    @get:Rule
    val mainRule = MainDispatcherRule()

    private val engine = FakePlaybackEngine()
    private val player = ExoPlayerWrapper(engine)
    private val trackRepository = FakeTrackRepository()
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

    private fun TestScope.newViewModel(): HistoryViewModel =
        HistoryViewModel(historyRepository, newController())

    private fun track(videoId: String, title: String = "Song $videoId"): Track = Track(
        videoId = videoId,
        title = title,
        artist = "Artist $videoId",
        album = null,
        durationMs = 180_000L,
    )

    private fun entry(
        videoId: String,
        playedAt: String = "2026-12-18T10:30:00Z",
    ): HistoryEntry = HistoryEntry(track = track(videoId), playedAt = playedAt)

    // --- refresh ---

    @Test
    fun `refresh success fills entries from the repository`() = runTest {
        val entries = listOf(
            entry("A", "2026-12-18T10:30:00Z"),
            entry("B", "2026-12-18T10:29:00Z"),
        )
        historyRepository.entries.addAll(entries)
        val viewModel = newViewModel()
        runCurrent()

        viewModel.refresh()
        runCurrent()

        val state = viewModel.uiState.value
        assertEquals(entries, state.entries)
        assertFalse(state.isLoading)
        assertNull(state.error)
        assertEquals(listOf(100), historyRepository.getRecentCalls)
    }

    @Test
    fun `refresh failure keeps old entries and shows error`() = runTest {
        val entries = listOf(entry("A"), entry("B"))
        historyRepository.entries.addAll(entries)
        val viewModel = newViewModel()
        runCurrent()
        viewModel.refresh()
        runCurrent()

        historyRepository.getRecentFailure = IllegalStateException("network down")
        viewModel.refresh()
        runCurrent()

        val state = viewModel.uiState.value
        assertEquals(entries, state.entries)
        assertFalse(state.isLoading)
        assertEquals("Could not load your history.", state.error)
        assertEquals(listOf(100, 100), historyRepository.getRecentCalls)
    }

    @Test
    fun `refresh keeps entries as returned without display deduplication`() = runTest {
        val repeated = entry("A", "2026-12-18T10:30:00Z")
        val entries = listOf(repeated, repeated.copy(playedAt = "2026-12-18T10:29:00Z"))
        historyRepository.entries.addAll(entries)
        val viewModel = newViewModel()
        runCurrent()

        viewModel.refresh()
        runCurrent()

        assertEquals(entries, viewModel.uiState.value.entries)
    }

    @Test
    fun `refresh calls repository with limit 100`() = runTest {
        val viewModel = newViewModel()
        runCurrent()

        viewModel.refresh()
        runCurrent()

        assertEquals(listOf(100), historyRepository.getRecentCalls)
        assertTrue(viewModel.uiState.value.entries.isEmpty())
    }

    @Test
    fun `second refresh while first is in flight is ignored`() = runTest {
        val gate = CompletableDeferred<Unit>()
        historyRepository.getRecentGate = gate
        historyRepository.entries.add(entry("A"))
        val viewModel = newViewModel()
        runCurrent()

        viewModel.refresh()
        runCurrent()
        assertTrue(viewModel.uiState.value.isLoading)
        assertNull(viewModel.uiState.value.error)

        viewModel.refresh()
        runCurrent()
        assertEquals(listOf(100), historyRepository.getRecentCalls)
        assertTrue(viewModel.uiState.value.isLoading)

        gate.complete(Unit)
        runCurrent()

        val state = viewModel.uiState.value
        assertFalse(state.isLoading)
        assertEquals(listOf(entry("A")), state.entries)

        historyRepository.getRecentGate = null
        viewModel.refresh()
        runCurrent()
        assertEquals(listOf(100, 100), historyRepository.getRecentCalls)
    }

    // --- onEntryClick ---

    @Test
    fun `onEntryClick plays clicked track with queue in history order`() = runTest {
        val entries = listOf(
            entry("A", "2026-12-18T10:30:00Z"),
            entry("B", "2026-12-18T10:29:00Z"),
            entry("C", "2026-12-18T10:28:00Z"),
        )
        historyRepository.entries.addAll(entries)
        val controller = newController()
        val viewModel = HistoryViewModel(historyRepository, controller)
        runCurrent()
        viewModel.refresh()
        runCurrent()

        val clicked = viewModel.uiState.value.entries[1]
        viewModel.onEntryClick(clicked)
        runCurrent()

        val state = controller.state.value
        assertEquals(clicked.track, state.track)
        assertEquals(entries.map { it.track }, state.queue)
        assertEquals(1, state.currentIndex)
        assertEquals(listOf(clicked.track), trackRepository.getSignedAudioUrlCalls)
        assertEquals(
            listOf(StreamSource(clicked.track.videoId, trackRepository.signedAudioUrl)),
            engine.played,
        )
        assertEquals(listOf("B"), historyRepository.recordPlayCalls)
        assertTrue(state.isPlaying)
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun `onEntryClick with duplicate tracks selects the clicked occurrence index`() = runTest {
        val first = entry("A", "2026-12-18T10:30:00Z")
        val second = entry("A", "2026-12-18T10:29:00Z")
        val third = entry("B", "2026-12-18T10:28:00Z")
        val entries = listOf(first, second, third)
        historyRepository.entries.addAll(entries)
        val controller = newController()
        val viewModel = HistoryViewModel(historyRepository, controller)
        runCurrent()
        viewModel.refresh()
        runCurrent()

        val clicked = viewModel.uiState.value.entries[1]
        viewModel.onEntryClick(clicked)
        runCurrent()

        val state = controller.state.value
        assertEquals(1, state.currentIndex)
        assertEquals(entries.map { it.track }, state.queue)
        assertEquals("A", state.track?.videoId)
        assertEquals(listOf("A"), historyRepository.recordPlayCalls)
    }

    @Test
    fun `onEntryClick matches an equal entry by playedAt and videoId when identity differs`() = runTest {
        val entries = listOf(
            entry("A", "2026-12-18T10:30:00Z"),
            entry("B", "2026-12-18T10:29:00Z"),
            entry("C", "2026-12-18T10:28:00Z"),
        )
        historyRepository.entries.addAll(entries)
        val controller = newController()
        val viewModel = HistoryViewModel(historyRepository, controller)
        runCurrent()
        viewModel.refresh()
        runCurrent()

        val copy = HistoryEntry(
            track = track("B"),
            playedAt = "2026-12-18T10:29:00Z",
        )
        viewModel.onEntryClick(copy)
        runCurrent()

        val state = controller.state.value
        assertEquals(1, state.currentIndex)
        assertEquals(entries.map { it.track }, state.queue)
        assertEquals("B", state.track?.videoId)
        assertEquals(listOf("B"), historyRepository.recordPlayCalls)
    }

    @Test
    fun `signed url failure shows error and does not start playback`() = runTest {
        val entries = listOf(entry("A"), entry("B"))
        historyRepository.entries.addAll(entries)
        trackRepository.signedUrlResults["B"] = Result.failure(
            IllegalStateException("Signed URL unavailable"),
        )
        val controller = newController()
        val viewModel = HistoryViewModel(historyRepository, controller)
        runCurrent()
        viewModel.refresh()
        runCurrent()

        viewModel.onEntryClick(viewModel.uiState.value.entries[1])
        runCurrent()

        val state = viewModel.uiState.value
        assertEquals("Signed URL unavailable", state.error)
        assertEquals(entries, state.entries)
        assertFalse(controller.state.value.isPlaying)
        assertTrue(engine.played.isEmpty())
        assertTrue(historyRepository.recordPlayCalls.isEmpty())
    }

    @Test
    fun `playback failure without a message uses the fallback error`() = runTest {
        historyRepository.entries.add(entry("A"))
        trackRepository.signedUrlResults["A"] = Result.failure(IllegalStateException())
        val controller = newController()
        val viewModel = HistoryViewModel(historyRepository, controller)
        runCurrent()
        viewModel.refresh()
        runCurrent()

        viewModel.onEntryClick(viewModel.uiState.value.entries[0])
        runCurrent()

        assertEquals("Could not play that song.", viewModel.uiState.value.error)
    }

    @Test
    fun `onEntryClick success clears a previous error`() = runTest {
        val entries = listOf(entry("A"), entry("B"))
        historyRepository.entries.addAll(entries)
        val controller = newController()
        val viewModel = HistoryViewModel(historyRepository, controller)
        runCurrent()
        viewModel.refresh()
        runCurrent()

        trackRepository.signedUrlResults["A"] = Result.failure(IllegalStateException("nope"))
        viewModel.onEntryClick(viewModel.uiState.value.entries[0])
        runCurrent()
        assertEquals("nope", viewModel.uiState.value.error)

        trackRepository.signedUrlResults.remove("A")
        viewModel.onEntryClick(viewModel.uiState.value.entries[1])
        runCurrent()

        assertNull(viewModel.uiState.value.error)
        assertEquals(entries, viewModel.uiState.value.entries)
    }

    @Test
    fun `onErrorDismissed clears the error and keeps entries`() = runTest {
        val entries = listOf(entry("A"))
        historyRepository.entries.addAll(entries)
        val viewModel = newViewModel()
        runCurrent()
        viewModel.refresh()
        runCurrent()

        historyRepository.getRecentFailure = IllegalStateException("boom")
        viewModel.refresh()
        runCurrent()
        assertEquals("Could not load your history.", viewModel.uiState.value.error)

        viewModel.onErrorDismissed()

        val state = viewModel.uiState.value
        assertNull(state.error)
        assertEquals(entries, state.entries)
        assertFalse(state.isLoading)
    }

    // --- formatHistoryTimestamp ---

    @Test
    fun `formatHistoryTimestamp formats iso timestamps to minute precision`() {
        assertEquals("2026-12-18 10:30", formatHistoryTimestamp("2026-12-18T10:30:45Z"))
        assertEquals("2026-12-18 10:30", formatHistoryTimestamp("2026-12-18T10:30:45+07:00"))
        assertEquals("2026-12-18", formatHistoryTimestamp("2026-12-18"))
        assertEquals("", formatHistoryTimestamp(""))
    }
}
