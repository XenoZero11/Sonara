package com.ytmusic.remote.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import com.ytmusic.remote.data.db.dao.PlaylistDao
import com.ytmusic.remote.data.db.dao.SearchHistoryDao
import com.ytmusic.remote.data.db.dao.TrackDao
import com.ytmusic.remote.data.db.entities.PlaylistEntity
import com.ytmusic.remote.data.db.entities.SearchHistoryEntity
import com.ytmusic.remote.data.db.entities.TrackEntity

@Database(
    entities = [TrackEntity::class, PlaylistEntity::class, SearchHistoryEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun trackDao(): TrackDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun searchHistoryDao(): SearchHistoryDao

    companion object {
        const val NAME = "ytmusic-remote.db"
    }
}
