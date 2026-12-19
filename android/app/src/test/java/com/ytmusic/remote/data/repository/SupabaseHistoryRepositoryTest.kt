package com.ytmusic.remote.data.repository

import com.ytmusic.remote.data.model.HistoryEntry
import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.data.supabase.dto.NewPlayHistoryRow
import com.ytmusic.remote.data.supabase.dto.PlayHistoryRow
import com.ytmusic.remote.domain.auth.AuthState
import com.ytmusic.remote.fake.FakeHistoryRemoteDataSource
import com.ytmusic.remote.fake.FakeSessionManager
import com.ytmusic.remote.fake.FakeTrackRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SupabaseHistoryRepositoryTest {

    private val session = FakeSessionManager(AuthState.SignedIn("u1", "u1@example.com"))
    private val remote = FakeHistoryRemoteDataSource()
    private val trackRepository = FakeTrackRepository()
    private val repository: HistoryRepository = SupabaseHistoryRepository(
        remote = remote,
        trackRepository = trackRepository,
        sessionManager = session,
    )

    // --- signed out ---

    @Test
    fun `signed out fails recordPlay and getRecent without touching remote or tracks`() = runTest {
        val remote = FakeHistoryRemoteDataSource()
        val tracks = FakeTrackRepository()
        val repository = SupabaseHistoryRepository(
            remote = remote,
            trackRepository = tracks,
            sessionManager = FakeSessionManager(AuthState.SignedOut),
        )

        val recordResult = repository.recordPlay("t1")
        val recentResult = repository.getRecent()

        listOf(recordResult, recentResult).forEach { result ->
            assertTrue(result.isFailure)
            val error = result.exceptionOrNull()
            assertTrue(error is IllegalStateException)
            assertEquals("Not signed in", error?.message)
        }
        assertTrue(remote.insertPlayHistoryCalls.isEmpty())
        assertTrue(remote.listPlayHistoryCalls.isEmpty())
        assertEquals(0, tracks.getTracksCallCount)
    }

    // --- recordPlay ---

    @Test
    fun `recordPlay inserts history rows without deduplication`() = runTest {
        val first = repository.recordPlay("t1")
        val second = repository.recordPlay("t1")

        assertTrue(first.isSuccess)
        assertTrue(second.isSuccess)
        assertEquals(
            listOf(
                NewPlayHistoryRow("u1", "t1"),
                NewPlayHistoryRow("u1", "t1"),
            ),
            remote.insertPlayHistoryCalls,
        )
        assertEquals(2, remote.history.size)
    }

    @Test
    fun `recordPlay propagates remote failure`() = runTest {
        remote.insertPlayHistoryFailure = IllegalStateException("insert boom")

        val result = repository.recordPlay("t1")

        assertTrue(result.isFailure)
        assertEquals("insert boom", result.exceptionOrNull()?.message)
    }

    // --- getRecent ---

    @Test
    fun `getRecent keeps history order skips missing tracks and maps entries`() = runTest {
        trackRepository.tracks += track("t1", "Song 1")
        trackRepository.tracks += track("t2", "Song 2")
        remote.history += historyRow("t2", "2026-01-01T00:00:02Z")
        remote.history += historyRow("ghost", "2026-01-01T00:00:01Z")
        remote.history += historyRow("t1", "2026-01-01T00:00:00Z")

        val entries = repository.getRecent().getOrThrow()

        assertEquals(
            listOf(
                HistoryEntry(track("t2", "Song 2"), "2026-01-01T00:00:02Z"),
                HistoryEntry(track("t1", "Song 1"), "2026-01-01T00:00:00Z"),
            ),
            entries,
        )
        assertEquals(listOf("u1" to 100), remote.listPlayHistoryCalls)
        assertEquals(1, trackRepository.getTracksCallCount)
    }

    @Test
    fun `getRecent clamps limit between 1 and 100`() = runTest {
        repository.getRecent(limit = 0)
        repository.getRecent(limit = -5)
        repository.getRecent(limit = 500)
        repository.getRecent(limit = 25)

        assertEquals(
            listOf("u1" to 1, "u1" to 1, "u1" to 100, "u1" to 25),
            remote.listPlayHistoryCalls,
        )
    }

    @Test
    fun `getRecent propagates remote failure`() = runTest {
        remote.listPlayHistoryFailure = IllegalStateException("history boom")

        val result = repository.getRecent()

        assertTrue(result.isFailure)
        assertEquals("history boom", result.exceptionOrNull()?.message)
        assertEquals(0, trackRepository.getTracksCallCount)
    }

    @Test
    fun `getRecent propagates track repository failure`() = runTest {
        remote.history += historyRow("t1", "2026-01-01T00:00:00Z")
        trackRepository.getTracksFailure = IllegalStateException("tracks boom")

        val result = repository.getRecent()

        assertTrue(result.isFailure)
        assertEquals("tracks boom", result.exceptionOrNull()?.message)
    }

    // --- helpers ---

    private fun historyRow(
        trackId: String,
        playedAt: String,
        userId: String = "u1",
    ) = PlayHistoryRow(
        userId = userId,
        trackId = trackId,
        playedAt = playedAt,
    )

    private fun track(id: String, title: String) = Track(
        videoId = id,
        title = title,
        artist = "Artist",
        album = "Album",
        durationMs = 120_000L,
    )
}
