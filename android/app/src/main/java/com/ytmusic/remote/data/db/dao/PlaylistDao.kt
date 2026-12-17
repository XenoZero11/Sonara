package com.ytmusic.remote.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.ytmusic.remote.data.db.entities.PlaylistEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PlaylistDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(playlist: PlaylistEntity)

    /**
     * The library list arrives as one payload, so it replaces the table in one
     * transaction: a partially written list would briefly show playlists the
     * user has already deleted on the desktop side.
     */
    @Transaction
    suspend fun replaceAll(playlists: List<PlaylistEntity>) {
        clear()
        insertAll(playlists)
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(playlists: List<PlaylistEntity>)

    @Query("SELECT * FROM playlists ORDER BY title COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlists ORDER BY title COLLATE NOCASE ASC")
    suspend fun getAll(): List<PlaylistEntity>

    @Query("SELECT * FROM playlists WHERE playlistId = :playlistId")
    suspend fun getById(playlistId: String): PlaylistEntity?

    @Query("DELETE FROM playlists WHERE playlistId = :playlistId")
    suspend fun deleteById(playlistId: String)

    @Query("DELETE FROM playlists")
    suspend fun clear()
}
