package com.ytmusic.remote.fake

import com.ytmusic.remote.data.db.dao.PlaylistDao
import com.ytmusic.remote.data.db.dao.SearchHistoryDao
import com.ytmusic.remote.data.db.dao.TrackDao
import com.ytmusic.remote.data.db.entities.PlaylistEntity
import com.ytmusic.remote.data.db.entities.SearchHistoryEntity
import com.ytmusic.remote.data.db.entities.TrackEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * In-memory stand-ins for the Room DAOs: Room itself needs an Android runtime,
 * but every repository decision about the cache (write on success, read on
 * failure) is ordinary Kotlin that these fakes exercise for real.
 *
 * Rows are kept in a [LinkedHashMap] keyed like the real primary key, so the
 * REPLACE conflict strategy is reproduced by the `put` itself.
 */
class FakeTrackDao : TrackDao {

    val rows = LinkedHashMap<String, TrackEntity>()
    private val state = MutableStateFlow<List<TrackEntity>>(emptyList())

    private fun publish() {
        state.value = rows.values.toList()
    }

    override suspend fun insert(track: TrackEntity) {
        rows[track.videoId] = track
        publish()
    }

    override suspend fun insertAll(tracks: List<TrackEntity>) {
        tracks.forEach { rows[it.videoId] = it }
        publish()
    }

    override suspend fun getByVideoId(videoId: String): TrackEntity? = rows[videoId]

    override suspend fun getByVideoIds(videoIds: List<String>): List<TrackEntity> =
        videoIds.mapNotNull { rows[it] }

    override suspend fun getLiked(limit: Int): List<TrackEntity> =
        rows.values.filter { it.isLiked }.sortedByDescending { it.addedAt }.take(limit)

    override suspend fun getRecent(limit: Int): List<TrackEntity> =
        rows.values.sortedByDescending { it.addedAt }.take(limit)

    /** Mirrors the DAO's `LIKE '%' || :query || '%'` with the same case folding. */
    override suspend fun searchByTitle(query: String, limit: Int): List<TrackEntity> =
        rows.values
            .filter { it.title.contains(query, ignoreCase = true) }
            .sortedByDescending { it.addedAt }
            .take(limit)

    override fun observeLiked(): Flow<List<TrackEntity>> =
        state.asStateFlow().map { rows -> rows.filter { it.isLiked } }

    override suspend fun clear() {
        rows.clear()
        publish()
    }

    override suspend fun deleteByVideoId(videoId: String) {
        rows.remove(videoId)
        publish()
    }
}

class FakePlaylistDao : PlaylistDao {

    val rows = LinkedHashMap<String, PlaylistEntity>()
    private val state = MutableStateFlow<List<PlaylistEntity>>(emptyList())

    private fun publish() {
        state.value = sorted()
    }

    private fun sorted(): List<PlaylistEntity> = rows.values.sortedBy { it.title.lowercase() }

    override suspend fun insert(playlist: PlaylistEntity) {
        rows[playlist.playlistId] = playlist
        publish()
    }

    override suspend fun insertAll(playlists: List<PlaylistEntity>) {
        playlists.forEach { rows[it.playlistId] = it }
        publish()
    }

    override fun observeAll(): Flow<List<PlaylistEntity>> = state.asStateFlow()

    override suspend fun getAll(): List<PlaylistEntity> = sorted()

    override suspend fun getById(playlistId: String): PlaylistEntity? = rows[playlistId]

    override suspend fun deleteById(playlistId: String) {
        rows.remove(playlistId)
        publish()
    }

    override suspend fun clear() {
        rows.clear()
        publish()
    }
}

class FakeSearchHistoryDao : SearchHistoryDao {

    val rows = LinkedHashMap<String, SearchHistoryEntity>()

    override suspend fun insert(entry: SearchHistoryEntity) {
        rows[entry.query] = entry
    }

    override fun getAll(limit: Int): Flow<List<String>> = flowOf(recent(limit))

    override suspend fun getRecent(limit: Int): List<String> = recent(limit)

    private fun recent(limit: Int): List<String> =
        rows.values.sortedByDescending { it.timestamp }.take(limit).map { it.query }

    override suspend fun delete(query: String) {
        rows.remove(query)
    }

    override suspend fun clear() {
        rows.clear()
    }
}
