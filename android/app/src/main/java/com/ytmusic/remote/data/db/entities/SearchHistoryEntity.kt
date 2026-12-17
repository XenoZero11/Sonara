package com.ytmusic.remote.data.db.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Recent searches, most recent first. The query is the primary key so the same
 * search is one row, not a growing log; re-searching only bumps [timestamp].
 */
@Entity(tableName = "search_history", indices = [Index("query", unique = true)])
data class SearchHistoryEntity(
    @PrimaryKey val query: String,
    val timestamp: Long = System.currentTimeMillis(),
)
