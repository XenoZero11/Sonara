package com.ytmusic.remote.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.ytmusic.remote.data.db.entities.SearchHistoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SearchHistoryDao {

    /**
     * Re-running a search replaces the row, which is what bumps it to the top of
     * the recent list without duplicating it.
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: SearchHistoryEntity)

    /** Newest first; the search screen shows these under the empty field. */
    @Query("SELECT query FROM search_history ORDER BY timestamp DESC LIMIT :limit")
    fun getAll(limit: Int = 20): Flow<List<String>>

    @Query("SELECT query FROM search_history ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecent(limit: Int = 20): List<String>

    @Query("DELETE FROM search_history WHERE query = :query")
    suspend fun delete(query: String)

    @Query("DELETE FROM search_history")
    suspend fun clear()
}
