package com.ytmusic.remote.data.repository

import com.ytmusic.remote.data.api.YTMusicApi
import com.ytmusic.remote.data.api.dto.toTrack
import com.ytmusic.remote.data.db.dao.SearchHistoryDao
import com.ytmusic.remote.data.db.dao.TrackDao
import com.ytmusic.remote.data.db.entities.SearchHistoryEntity
import com.ytmusic.remote.data.db.entities.toDomain
import com.ytmusic.remote.data.db.entities.toEntity
import com.ytmusic.remote.data.model.Track
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Search, with a cache in front of a network that is frequently absent.
 *
 * The desktop app has to be running for the server to answer, so "offline" is
 * the normal case for this remote rather than an error state. That is why a
 * failed search returns cached matches as a *success*: the screen can show
 * results without deciding whether the emptiness is a bug.
 */
@Singleton
class SearchRepository @Inject constructor(
    private val api: YTMusicApi,
    private val trackDao: TrackDao,
    private val searchHistoryDao: SearchHistoryDao,
) {

    /**
     * Only a blank query short-circuits: an empty *result* from the server is a
     * real answer and must not be replaced by stale cache rows.
     */
    suspend fun search(
        query: String,
        filter: String = "songs",
        limit: Int = 20,
        page: Int = 1,
    ): Result<List<Track>> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return Result.success(emptyList())

        // The track cache powers the offline fallback for *song* searches only.
        // Other filters return entities (artists, albums, playlists) or a
        // different ranking (videos) that the flat track table cannot tell
        // apart from songs, so replaying cached rows under those chips used to
        // show a list of songs as if it were the answer to "Artists".
        val cacheable = filter == "songs"

        return try {
            val response = api.search(trimmed, filter, limit, page)
            val tracks = response.results.orEmpty().map { it.toTrack() }
            if (cacheable) {
                trackDao.insertAll(tracks.map { it.toEntity() })
            }
            Result.success(tracks)
        } catch (e: Exception) {
            // The cache is a single flat table with no notion of pages, so it
            // can only stand in for page 1. Replaying page-1 rows as page 2
            // would duplicate results on screen.
            if (page > 1) return Result.failure(e)
            if (!cacheable) return Result.failure(e)
            val cached = trackDao.searchByTitle(trimmed, limit)
            if (cached.isEmpty()) {
                Result.failure(e)
            } else {
                Result.success(cached.map { it.toDomain() })
            }
        }
    }

    /** Newest first, for the suggestion list under the empty search field. */
    fun getSearchHistory(): Flow<List<String>> = searchHistoryDao.getAll()

    /**
     * The row is keyed by query, so a repeat search bumps its timestamp instead
     * of adding a duplicate. Blank strings are dropped: they would occupy the
     * first slot of the history list forever.
     */
    suspend fun addToHistory(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        searchHistoryDao.insert(SearchHistoryEntity(trimmed))
    }
}
