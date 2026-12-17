package com.ytmusic.remote.domain.usecase

import com.ytmusic.remote.data.api.dto.ArtistDto
import com.ytmusic.remote.data.api.dto.SearchResponse
import com.ytmusic.remote.data.api.dto.TrackDto
import com.ytmusic.remote.data.db.entities.TrackEntity
import com.ytmusic.remote.data.repository.SearchRepository
import com.ytmusic.remote.fake.FakeSearchHistoryDao
import com.ytmusic.remote.fake.FakeTrackDao
import com.ytmusic.remote.fake.FakeYTMusicApi
import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The search use case is the screen's only door to [SearchRepository]: it has to
 * hand back the results *and* keep the failure channel the repository opened,
 * because "no results" and "the desktop app is closed" look identical to a UI
 * that only sees a list.
 */
class SearchUseCasesTest {

    private val api = FakeYTMusicApi()
    private val trackDao = FakeTrackDao()
    private val repo = SearchRepository(api, trackDao, FakeSearchHistoryDao())
    private val searchTracks = SearchTracksUseCase(repo)

    private val song = TrackDto(
        videoId = "dQw4w9WgXcQ",
        title = "Never Gonna Give You Up",
        artists = listOf(ArtistDto("Rick Astley")),
        durationSeconds = 212,
    )

    @Test
    fun `search emits the results inside a success`() = runTest {
        api.searchResponse = SearchResponse(results = listOf(song), totalResults = 1)

        val result = searchTracks("rick").first()

        assertTrue(result.isSuccess)
        assertEquals(listOf("dQw4w9WgXcQ"), result.getOrThrow().map { it.videoId })
        assertEquals(
            FakeYTMusicApi.SearchCall(query = "rick", filter = "songs", limit = 20, page = 1),
            api.searchCalls.single(),
        )
    }

    @Test
    fun `search emits the repository failure instead of an empty list`() = runTest {
        api.failure = IOException("Connection refused")

        val result = searchTracks("rick").first()

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IOException)
    }

    @Test
    fun `search forwards the page to the repository`() = runTest {
        api.searchResponse = SearchResponse(results = emptyList())

        searchTracks("rick", filter = "videos", page = 2).first()

        assertEquals(
            FakeYTMusicApi.SearchCall(query = "rick", filter = "videos", limit = 20, page = 2),
            api.searchCalls.single(),
        )
    }

    @Test
    fun `search still emits a success when the repository answers from its cache`() = runTest {
        trackDao.insert(
            TrackEntity(
                videoId = "cached",
                title = "Rick Astley - Together Forever",
                artist = "Rick Astley",
                album = null,
                durationMs = 200_000,
            ),
        )
        api.failure = IOException("Connection refused")

        val result = searchTracks("rick").first()

        assertTrue(result.isSuccess)
        assertEquals(listOf("cached"), result.getOrThrow().map { it.videoId })
    }
}
