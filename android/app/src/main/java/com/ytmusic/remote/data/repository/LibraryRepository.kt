package com.ytmusic.remote.data.repository

import com.ytmusic.remote.data.api.YTMusicApi
import com.ytmusic.remote.data.api.dto.toPlaylist
import com.ytmusic.remote.data.api.dto.toTrack
import com.ytmusic.remote.data.db.dao.PlaylistDao
import com.ytmusic.remote.data.db.dao.TrackDao
import com.ytmusic.remote.data.db.entities.toDomain
import com.ytmusic.remote.data.db.entities.toEntity
import com.ytmusic.remote.data.model.Playlist
import com.ytmusic.remote.data.model.Track
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Liked songs and playlists: the app's offline-first surface.
 *
 * Both getters follow the same shape — try the server, cache what came back,
 * and on failure read the cache. The one difference is the playlist table: the
 * library endpoint returns the whole list at once, so it *replaces* the cache
 * instead of upserting, or playlists deleted on the desktop would linger on the
 * phone forever.
 */
@Singleton
class LibraryRepository @Inject constructor(
    private val api: YTMusicApi,
    private val trackDao: TrackDao,
    private val playlistDao: PlaylistDao,
) {

    /**
     * Every row of this endpoint is liked by definition, so [isLiked] is forced
     * rather than read from `likeStatus` — the payload frequently omits it.
     */
    suspend fun getLikedSongs(limit: Int = 50, page: Int = 1): Result<List<Track>> =
        fetchCached(
            fetch = {
                api.getLikedSongs(limit, page).tracks.orEmpty().map {
                    it.toTrack(isLiked = true).also { track -> trackDao.insert(track.toEntity()) }
                }
            },
            fallback = { trackDao.getLiked(limit).map { it.toDomain() } },
        )

    /** Cache-first view for the library screen while [getLikedSongs] revalidates. */
    fun observeLikedSongs(): Flow<List<Track>> =
        trackDao.observeLiked().map { rows -> rows.map { it.toDomain() } }

    suspend fun getPlaylists(): Result<List<Playlist>> = try {
        val playlists = api.getPlaylists().playlists.orEmpty().map { it.toPlaylist() }
        playlistDao.replaceAll(playlists.map { it.toEntity() })
        Result.success(playlists)
    } catch (e: Exception) {
        val cached = playlistDao.getAll()
        if (cached.isEmpty()) Result.failure(e) else Result.success(cached.map { it.toDomain() })
    }

    fun observePlaylists(): Flow<List<Playlist>> =
        playlistDao.observeAll().map { rows -> rows.map { it.toDomain() } }

    /**
     * Clears the cached like after the desktop accepted a dislike.
     *
     * Without this the offline library (which reads the cache) would keep
     * showing a song the user just swiped away, because the next refresh while
     * the desktop is closed never reaches the server.
     */
    suspend fun markUnliked(videoId: String) {
        val row = trackDao.getByVideoId(videoId) ?: return
        trackDao.insert(row.copy(isLiked = false))
    }

    /**
     * Shared network-then-cache logic. A cache hit is a success because the UI
     * cannot tell a stale list from an empty one; an empty cache rethrows, since
     * showing "0 liked songs" when the desktop app is simply closed would read
     * as data loss.
     */
    private suspend fun fetchCached(
        fetch: suspend () -> List<Track>,
        fallback: suspend () -> List<Track>,
    ): Result<List<Track>> = try {
        Result.success(fetch())
    } catch (e: Exception) {
        val cached = fallback()
        if (cached.isEmpty()) Result.failure(e) else Result.success(cached)
    }
}
