package com.ytmusic.remote.data.repository

import com.ytmusic.remote.data.api.dto.ArtistDto
import com.ytmusic.remote.data.api.dto.SearchResponse
import com.ytmusic.remote.data.api.dto.TrackDto
import com.ytmusic.remote.data.db.entities.TrackEntity
import com.ytmusic.remote.data.db.entities.toEntity
import com.ytmusic.remote.fake.FakeSearchHistoryDao
import com.ytmusic.remote.fake.FakeTrackDao
import com.ytmusic.remote.fake.FakeYTMusicApi
import com.ytmusic.remote.data.model.Track
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * Search has two jobs the plan's single `assertEquals(1, result.size)` does not
 * pin down: it must cache what it found (or the user is offline after one
 * screen), and it must fall back to that cache when the desktop app is closed,
 * which is the common case for this remote.
 */
class SearchRepositoryTest {

    private val api = FakeYTMusicApi()
    private val trackDao = FakeTrackDao()
    private val historyDao = FakeSearchHistoryDao()
    private val repo = SearchRepository(api, trackDao, historyDao)

    private val rick = TrackDto(
        videoId = "dQw4w9WgXcQ",
        title = "Never Gonna Give You Up",
        artists = listOf(ArtistDto("Rick Astley", "UCuAXFkgsw1L7xaCfnd5JJOw")),
        duration = "3:32",
        durationSeconds = 212,
    )

    @Test
    fun `search returns the server's tracks`() = runTest {
        api.searchResponse = SearchResponse(results = listOf(rick), totalResults = 1)

        val result = repo.search("test")

        assertTrue(result.isSuccess)
        val tracks = result.getOrThrow()
        assertEquals(1, tracks.size)
        assertEquals("dQw4w9WgXcQ", tracks[0].videoId)
        assertEquals("Rick Astley", tracks[0].artist)
        assertEquals(212_000L, tracks[0].durationMs)
    }

    @Test
    fun `search asks for the filter, limit and first page the caller wanted`() = runTest {
        api.searchResponse = SearchResponse(results = emptyList())

        repo.search("test", filter = "albums", limit = 5)

        assertEquals(
            FakeYTMusicApi.SearchCall("test", "albums", 5, 1),
            api.searchCalls.single(),
        )
    }

    @Test
    fun `search caches every hit so the result survives going offline`() = runTest {
        api.searchResponse = SearchResponse(results = listOf(rick))

        repo.search("never")

        val cached = trackDao.rows["dQw4w9WgXcQ"]
        assertEquals("Never Gonna Give You Up", cached?.title)
        assertEquals("Rick Astley", cached?.artist)
        assertEquals(212_000L, cached?.durationMs)
    }

    @Test
    fun `search falls back to the cache when the server is unreachable`() = runTest {
        trackDao.insert(
            Track(
                videoId = "cached1",
                title = "Never Gonna Cry Again",
                artist = "Someone",
                album = null,
                durationMs = 1_000,
            ).toEntity(),
        )
        api.failure = IOException("Connection refused")

        val result = repo.search("cry")

        assertTrue(result.isSuccess)
        assertEquals(listOf("cached1"), result.getOrThrow().map { it.videoId })
    }

    @Test
    fun `search forwards the requested page and does not mix cache rows into later pages`() = runTest {
        trackDao.insert(
            Track("cached1", "Never Gonna Cry Again", "Someone", null, 1_000).toEntity(),
        )
        api.failure = IOException("Connection refused")

        val result = repo.search("never", page = 2)

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IOException)
    }

    @Test
    fun `a later page is requested from the server with that page number`() = runTest {
        api.searchResponse = SearchResponse(results = emptyList())

        repo.search("test", page = 3)

        assertEquals(3, api.searchCalls.single().page)
    }

    @Test
    fun `a failed artists search never replays cached songs under the artists chip`() = runTest {
        trackDao.insert(
            Track("cached1", "Never Gonna Cry Again", "Someone", null, 1_000).toEntity(),
        )
        api.failure = IOException("Connection refused")

        val result = repo.search("cry", filter = "artists")

        assertTrue(result.isFailure)
    }

    @Test
    fun `results of a non-song filter are not written into the song cache`() = runTest {
        api.searchResponse = SearchResponse(results = listOf(rick))

        repo.search("test", filter = "videos")

        assertTrue(trackDao.rows.isEmpty())
    }

    @Test
    fun `search reports the failure when neither the server nor the cache has an answer`() = runTest {
        api.failure = IOException("Connection refused")

        val result = repo.search("nothing cached")

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IOException)
    }

    @Test
    fun `search treats LIKE wildcards as text instead of matching everything`() = runTest {
        trackDao.insertAll(
            listOf(
                Track("literal", "100% Pure Love", "Crystal Waters", null, 1_000).toEntity(),
                Track("other", "100 Percent", "Someone", null, 1_000).toEntity(),
            ),
        )
        api.failure = IOException("Connection refused")

        val result = repo.search("100%")

        assertEquals(listOf("literal"), result.getOrThrow().map { it.videoId })
    }

    @Test
    fun `a successful search is not silently replaced by stale cache rows`() = runTest {
        trackDao.insert(Track("old", "Old Hit", "Artist", null, 1_000).toEntity())
        api.searchResponse = SearchResponse(results = listOf(rick))

        val tracks = repo.search("hit").getOrThrow()

        assertEquals(listOf("dQw4w9WgXcQ"), tracks.map { it.videoId })
    }

    @Test
    fun `recent searches come back newest first`() = runTest {
        repo.addToHistory("first")
        repo.addToHistory("second")
        // Same wall clock in a test, so make the ordering explicit the way a
        // real user session would.
        historyDao.insert(
            com.ytmusic.remote.data.db.entities.SearchHistoryEntity("second", 2_000),
        )
        historyDao.insert(
            com.ytmusic.remote.data.db.entities.SearchHistoryEntity("first", 1_000),
        )

        assertEquals(listOf("second", "first"), repo.getSearchHistory().first())
    }

    @Test
    fun `repeating a search does not duplicate its history row`() = runTest {
        repo.addToHistory("same")
        repo.addToHistory("same")

        assertEquals(1, historyDao.rows.size)
        assertEquals(listOf("same"), repo.getSearchHistory().first())
    }

    @Test
    fun `blank queries never reach the server or the history`() = runTest {
        api.searchResponse = SearchResponse(results = listOf(rick))

        val result = repo.search("   ")
        repo.addToHistory("   ")

        assertTrue(result.isSuccess)
        assertTrue(result.getOrThrow().isEmpty())
        assertTrue(api.searchCalls.isEmpty())
        assertTrue(historyDao.rows.isEmpty())
    }
}
