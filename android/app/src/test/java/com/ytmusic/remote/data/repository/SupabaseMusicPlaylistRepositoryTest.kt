package com.ytmusic.remote.data.repository

import com.ytmusic.remote.data.model.Playlist
import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.data.supabase.dto.NewPlaylistRow
import com.ytmusic.remote.data.supabase.dto.NewPlaylistTrackRow
import com.ytmusic.remote.data.supabase.dto.PlaylistRow
import com.ytmusic.remote.data.supabase.dto.PlaylistTrackRow
import com.ytmusic.remote.domain.auth.AuthState
import com.ytmusic.remote.fake.FakeMusicPlaylistRemoteDataSource
import com.ytmusic.remote.fake.FakeSessionManager
import com.ytmusic.remote.fake.FakeTrackRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SupabaseMusicPlaylistRepositoryTest {

    private val events = mutableListOf<String>()
    private val session = FakeSessionManager(AuthState.SignedIn("u1", "u1@example.com"))
    private val remote = FakeMusicPlaylistRemoteDataSource(events)
    private val trackRepository = FakeTrackRepository()
    private var nextId = "p-new"
    private var idCalls = 0
    private val idGenerator = IdGenerator {
        idCalls++
        nextId
    }
    private val repository: MusicPlaylistRepository = SupabaseMusicPlaylistRepository(
        remote = remote,
        trackRepository = trackRepository,
        sessionManager = session,
        idGenerator = idGenerator,
    )

    // --- signed out ---

    @Test
    fun `signed out fails all operations without touching remote or track repository`() = runTest {
        val remote = FakeMusicPlaylistRemoteDataSource()
        val tracks = FakeTrackRepository()
        var idCalls = 0
        val repository = SupabaseMusicPlaylistRepository(
            remote = remote,
            trackRepository = tracks,
            sessionManager = FakeSessionManager(AuthState.SignedOut),
            idGenerator = IdGenerator {
                idCalls++
                "p-new"
            },
        )

        val results = listOf(
            repository.getPlaylists(),
            repository.getPlaylistTracks("p1"),
            repository.createPlaylist("Chill", null),
            repository.deletePlaylist("p1"),
            repository.addTrack("p1", "t1"),
            repository.removeTrack("p1", "t1"),
            repository.reorderTracks("p1", emptyList()),
        )

        results.forEach { result ->
            assertTrue(result.isFailure)
            val error = result.exceptionOrNull()
            assertTrue(error is IllegalStateException)
            assertEquals("Not signed in", error?.message)
        }
        assertTrue(remote.listPlaylistsCalls.isEmpty())
        assertEquals(0, remote.listAllPlaylistTracksCallCount)
        assertTrue(remote.listPlaylistTracksCalls.isEmpty())
        assertTrue(remote.insertPlaylistCalls.isEmpty())
        assertTrue(remote.deletePlaylistCalls.isEmpty())
        assertTrue(remote.insertPlaylistTrackCalls.isEmpty())
        assertTrue(remote.deletePlaylistTrackCalls.isEmpty())
        assertTrue(remote.updatePlaylistTrackPositionCalls.isEmpty())
        assertEquals(0, tracks.getTracksCallCount)
        assertEquals(0, idCalls)
    }

    // --- getPlaylists ---

    @Test
    fun `getPlaylists counts tracks per playlist and maps rows`() = runTest {
        remote.playlists += playlistRow("p1", name = "Road Trip", description = "Mix")
        remote.playlists += playlistRow("p2")
        remote.playlists += playlistRow("p3")
        remote.playlistTracks += playlistTrack("p1", "t1", 0)
        remote.playlistTracks += playlistTrack("p1", "t2", 1)
        remote.playlistTracks += playlistTrack("p2", "t9", 0)
        remote.playlistTracks += playlistTrack("other", "t8", 0)

        val playlists = repository.getPlaylists().getOrThrow()

        assertEquals(listOf("p1", "p2", "p3"), playlists.map { it.playlistId })
        assertEquals(
            Playlist("p1", "Road Trip", "Mix", null, 2, true),
            playlists[0],
        )
        assertEquals(
            Playlist("p2", "Playlist p2", null, null, 1, true),
            playlists[1],
        )
        assertEquals(
            Playlist("p3", "Playlist p3", null, null, 0, true),
            playlists[2],
        )
        assertEquals(listOf("u1"), remote.listPlaylistsCalls)
        assertEquals(1, remote.listAllPlaylistTracksCallCount)
    }

    @Test
    fun `getPlaylists propagates listPlaylists failure`() = runTest {
        remote.listPlaylistsFailure = IllegalStateException("playlists boom")

        val result = repository.getPlaylists()

        assertTrue(result.isFailure)
        assertEquals("playlists boom", result.exceptionOrNull()?.message)
        assertEquals(0, remote.listAllPlaylistTracksCallCount)
    }

    @Test
    fun `getPlaylists propagates listAllPlaylistTracks failure`() = runTest {
        remote.playlists += playlistRow("p1")
        remote.listAllPlaylistTracksFailure = IllegalStateException("tracks boom")

        val result = repository.getPlaylists()

        assertTrue(result.isFailure)
        assertEquals("tracks boom", result.exceptionOrNull()?.message)
    }

    // --- getPlaylistTracks ---

    @Test
    fun `getPlaylistTracks sorts by position maps tracks and skips missing`() = runTest {
        trackRepository.tracks += track("t1")
        trackRepository.tracks += track("t2")
        trackRepository.tracks += track("t3")
        remote.playlistTracks += playlistTrack("p1", "ghost", 0)
        remote.playlistTracks += playlistTrack("p1", "t2", 2)
        remote.playlistTracks += playlistTrack("p1", "t1", 1)
        remote.playlistTracks += playlistTrack("other", "t3", 0)

        val tracks = repository.getPlaylistTracks("p1").getOrThrow()

        assertEquals(listOf("t1", "t2"), tracks.map { it.videoId })
        assertEquals("Song t1", tracks[0].title)
        assertEquals(listOf("p1"), remote.listPlaylistTracksCalls)
        assertEquals(1, trackRepository.getTracksCallCount)
    }

    @Test
    fun `getPlaylistTracks propagates remote failure`() = runTest {
        remote.listPlaylistTracksFailure = IllegalStateException("playlist tracks boom")

        val result = repository.getPlaylistTracks("p1")

        assertTrue(result.isFailure)
        assertEquals("playlist tracks boom", result.exceptionOrNull()?.message)
        assertEquals(0, trackRepository.getTracksCallCount)
    }

    @Test
    fun `getPlaylistTracks propagates track repository failure`() = runTest {
        val boom = IllegalStateException("tracks boom")
        trackRepository.getTracksFailure = boom

        val result = repository.getPlaylistTracks("p1")

        assertTrue(result.isFailure)
        assertEquals("tracks boom", result.exceptionOrNull()?.message)
    }

    // --- createPlaylist ---

    @Test
    fun `createPlaylist trims fields inserts row and returns playlist`() = runTest {
        val result = repository.createPlaylist("  Chill  ", "  Evening mix  ")

        assertEquals(
            Playlist("p-new", "Chill", "Evening mix", null, 0, true),
            result.getOrThrow(),
        )
        assertEquals(
            listOf(NewPlaylistRow("p-new", "u1", "Chill", "Evening mix")),
            remote.insertPlaylistCalls,
        )
        assertEquals(1, idCalls)
    }

    @Test
    fun `createPlaylist normalizes blank description to null`() = runTest {
        val blank = repository.createPlaylist("Chill", "   ").getOrThrow()
        nextId = "p-2"
        val missing = repository.createPlaylist("Chill", null).getOrThrow()

        assertEquals("p-new", blank.playlistId)
        assertEquals("Chill", blank.title)
        assertEquals(null, blank.description)
        assertEquals(null, missing.description)
        assertEquals(
            listOf(
                NewPlaylistRow("p-new", "u1", "Chill", null),
                NewPlaylistRow("p-2", "u1", "Chill", null),
            ),
            remote.insertPlaylistCalls,
        )
    }

    @Test
    fun `createPlaylist rejects blank name without inserting`() = runTest {
        val result = repository.createPlaylist("   ", "desc")

        assertTrue(result.isFailure)
        assertTrue(remote.insertPlaylistCalls.isEmpty())
        assertEquals(0, idCalls)
    }

    @Test
    fun `createPlaylist propagates insert failure`() = runTest {
        remote.insertPlaylistFailure = IllegalStateException("insert boom")

        val result = repository.createPlaylist("Chill", null)

        assertTrue(result.isFailure)
        assertEquals("insert boom", result.exceptionOrNull()?.message)
        assertEquals(1, idCalls)
    }

    // --- deletePlaylist ---

    @Test
    fun `deletePlaylist calls remote delete`() = runTest {
        val result = repository.deletePlaylist("p1")

        assertTrue(result.isSuccess)
        assertEquals(listOf("u1" to "p1"), remote.deletePlaylistCalls)
    }

    @Test
    fun `deletePlaylist propagates failure`() = runTest {
        remote.deletePlaylistFailure = IllegalStateException("delete boom")

        val result = repository.deletePlaylist("p1")

        assertTrue(result.isFailure)
        assertEquals("delete boom", result.exceptionOrNull()?.message)
    }

    // --- addTrack ---

    @Test
    fun `addTrack to empty playlist uses position zero`() = runTest {
        val result = repository.addTrack("p1", "t1")

        assertTrue(result.isSuccess)
        assertEquals(
            listOf(NewPlaylistTrackRow("p1", "t1", 0)),
            remote.insertPlaylistTrackCalls,
        )
        assertEquals(listOf("p1"), remote.listPlaylistTracksCalls)
    }

    @Test
    fun `addTrack appends after current max position`() = runTest {
        remote.playlistTracks += playlistTrack("p1", "t1", 0)
        remote.playlistTracks += playlistTrack("p1", "t2", 5)
        remote.playlistTracks += playlistTrack("other", "t9", 99)

        val result = repository.addTrack("p1", "t3")

        assertTrue(result.isSuccess)
        assertEquals(
            listOf(NewPlaylistTrackRow("p1", "t3", 6)),
            remote.insertPlaylistTrackCalls,
        )
    }

    @Test
    fun `addTrack existing track is idempotent without insert`() = runTest {
        remote.playlistTracks += playlistTrack("p1", "t1", 0)
        remote.playlistTracks += playlistTrack("p1", "t2", 1)

        val result = repository.addTrack("p1", "t1")

        assertTrue(result.isSuccess)
        assertTrue(remote.insertPlaylistTrackCalls.isEmpty())
        assertEquals(listOf("p1"), remote.listPlaylistTracksCalls)
    }

    @Test
    fun `addTrack propagates list and insert failures`() = runTest {
        remote.listPlaylistTracksFailure = IllegalStateException("list boom")
        val listResult = repository.addTrack("p1", "t1")
        assertTrue(listResult.isFailure)
        assertEquals("list boom", listResult.exceptionOrNull()?.message)

        remote.listPlaylistTracksFailure = null
        remote.insertPlaylistTrackFailure = IllegalStateException("insert boom")
        val insertResult = repository.addTrack("p1", "t1")
        assertTrue(insertResult.isFailure)
        assertEquals("insert boom", insertResult.exceptionOrNull()?.message)
    }

    // --- removeTrack ---

    @Test
    fun `removeTrack deletes row then compacts positions in order`() = runTest {
        remote.playlistTracks += playlistTrack("p1", "t1", 0)
        remote.playlistTracks += playlistTrack("p1", "t2", 1)
        remote.playlistTracks += playlistTrack("p1", "t3", 2)
        remote.playlistTracks += playlistTrack("other", "t8", 0)

        val result = repository.removeTrack("p1", "t2")

        assertTrue(result.isSuccess)
        assertEquals(listOf("p1" to "t2"), remote.deletePlaylistTrackCalls)
        assertEquals(
            listOf(
                Triple("p1", "t1", 0),
                Triple("p1", "t3", 1),
            ),
            remote.updatePlaylistTrackPositionCalls,
        )
        assertEquals(
            listOf(
                "remote.deletePlaylistTrack:p1:t2",
                "remote.listPlaylistTracks:p1",
                "remote.updatePlaylistTrackPosition:p1:t1:0",
                "remote.updatePlaylistTrackPosition:p1:t3:1",
            ),
            events,
        )
        assertEquals(
            listOf(0, 1),
            remote.playlistTracks.filter { it.playlistId == "p1" }.map { it.position },
        )
    }

    @Test
    fun `removeTrack update failure returns failure`() = runTest {
        remote.playlistTracks += playlistTrack("p1", "t1", 0)
        remote.playlistTracks += playlistTrack("p1", "t2", 1)
        remote.playlistTracks += playlistTrack("p1", "t3", 2)
        remote.shouldFailUpdatePosition = { _, trackId, _ -> trackId == "t3" }
        remote.updatePositionFailure = IllegalStateException("update boom")

        val result = repository.removeTrack("p1", "t1")

        assertTrue(result.isFailure)
        assertEquals("update boom", result.exceptionOrNull()?.message)
        assertEquals(
            listOf(
                Triple("p1", "t2", 0),
                Triple("p1", "t3", 1),
            ),
            remote.updatePlaylistTrackPositionCalls,
        )
    }

    @Test
    fun `removeTrack propagates delete failure without updating positions`() = runTest {
        remote.deletePlaylistTrackFailure = IllegalStateException("delete boom")

        val result = repository.removeTrack("p1", "t2")

        assertTrue(result.isFailure)
        assertEquals("delete boom", result.exceptionOrNull()?.message)
        assertTrue(remote.listPlaylistTracksCalls.isEmpty())
        assertTrue(remote.updatePlaylistTrackPositionCalls.isEmpty())
    }

    // --- reorderTracks ---

    @Test
    fun `reorderTracks updates positions according to ordered ids`() = runTest {
        remote.playlistTracks += playlistTrack("p1", "t1", 0)
        remote.playlistTracks += playlistTrack("p1", "t2", 1)
        remote.playlistTracks += playlistTrack("p1", "t3", 2)

        val result = repository.reorderTracks("p1", listOf("t3", "t1", "t2"))

        assertTrue(result.isSuccess)
        assertEquals(
            listOf(
                Triple("p1", "t3", 0),
                Triple("p1", "t1", 1),
                Triple("p1", "t2", 2),
            ),
            remote.updatePlaylistTrackPositionCalls,
        )
    }

    @Test
    fun `reorderTracks rejects mismatched id set without updating`() = runTest {
        remote.playlistTracks += playlistTrack("p1", "t1", 0)
        remote.playlistTracks += playlistTrack("p1", "t2", 1)

        val result = repository.reorderTracks("p1", listOf("t1", "t3"))

        assertTrue(result.isFailure)
        assertTrue(remote.updatePlaylistTrackPositionCalls.isEmpty())
    }

    @Test
    fun `reorderTracks rejects wrong size or duplicate ids without updating`() = runTest {
        remote.playlistTracks += playlistTrack("p1", "t1", 0)
        remote.playlistTracks += playlistTrack("p1", "t2", 1)

        val shorter = repository.reorderTracks("p1", listOf("t1"))
        val duplicate = repository.reorderTracks("p1", listOf("t1", "t1"))

        assertTrue(shorter.isFailure)
        assertTrue(duplicate.isFailure)
        assertTrue(remote.updatePlaylistTrackPositionCalls.isEmpty())
    }

    @Test
    fun `reorderTracks propagates list and update failures`() = runTest {
        remote.playlistTracks += playlistTrack("p1", "t1", 0)
        remote.listPlaylistTracksFailure = IllegalStateException("list boom")
        val listResult = repository.reorderTracks("p1", listOf("t1"))
        assertTrue(listResult.isFailure)
        assertEquals("list boom", listResult.exceptionOrNull()?.message)

        remote.listPlaylistTracksFailure = null
        remote.shouldFailUpdatePosition = { _, _, _ -> true }
        remote.updatePositionFailure = IllegalStateException("update boom")
        val updateResult = repository.reorderTracks("p1", listOf("t1"))
        assertTrue(updateResult.isFailure)
        assertEquals("update boom", updateResult.exceptionOrNull()?.message)
    }

    // --- helpers ---

    private fun playlistRow(
        id: String,
        name: String = "Playlist $id",
        userId: String = "u1",
        description: String? = null,
    ) = PlaylistRow(
        id = id,
        userId = userId,
        name = name,
        description = description,
    )

    private fun playlistTrack(
        playlistId: String,
        trackId: String,
        position: Int,
    ) = PlaylistTrackRow(
        playlistId = playlistId,
        trackId = trackId,
        position = position,
    )

    private fun track(id: String) = Track(
        videoId = id,
        title = "Song $id",
        artist = "Artist",
        album = "Album",
        durationMs = 120_000L,
    )
}
