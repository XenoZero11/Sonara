package com.ytmusic.remote.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.ytmusic.remote.data.db.entities.TrackEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackDao {

    /**
     * Upsert on the video id. Search results, liked songs and playlist rows are
     * the same track seen from different endpoints, so REPLACE keeps one row per
     * track instead of three that disagree.
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(track: TrackEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(tracks: List<TrackEntity>)

    @Query("SELECT * FROM tracks WHERE videoId = :videoId")
    suspend fun getByVideoId(videoId: String): TrackEntity?

    @Query("SELECT * FROM tracks WHERE videoId IN (:videoIds)")
    suspend fun getByVideoIds(videoIds: List<String>): List<TrackEntity>

    @Query("SELECT * FROM tracks ORDER BY addedAt DESC LIMIT :limit")
    suspend fun getRecent(limit: Int = 50): List<TrackEntity>

    /**
     * Offline fallback for a failed search. A substring match, because the user
     * may have typed a word from the middle of a title; `%` is a legal character
     * in a song title, so the repository escapes wildcards before calling.
     */
    @Query("SELECT * FROM tracks WHERE title LIKE '%' || :query || '%' ORDER BY addedAt DESC LIMIT :limit")
    suspend fun searchByTitle(query: String, limit: Int = 20): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE isLiked = 1 ORDER BY addedAt DESC")
    fun observeLiked(): Flow<List<TrackEntity>>

    /**
     * The suspend twin of [observeLiked], used as the offline fallback for the
     * library screen. Deliberately not `getRecent(...).filter { isLiked }`: that
     * would drop favourites older than the "recent" window.
     */
    @Query("SELECT * FROM tracks WHERE isLiked = 1 ORDER BY addedAt DESC LIMIT :limit")
    suspend fun getLiked(limit: Int = 50): List<TrackEntity>

    @Query("DELETE FROM tracks")
    suspend fun clear()

    @Query("DELETE FROM tracks WHERE videoId = :videoId")
    suspend fun deleteByVideoId(videoId: String)
}
