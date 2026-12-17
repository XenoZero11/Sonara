package com.ytmusic.remote.di

import android.content.Context
import androidx.room.Room
import com.ytmusic.remote.data.db.AppDatabase
import com.ytmusic.remote.data.db.dao.PlaylistDao
import com.ytmusic.remote.data.db.dao.SearchHistoryDao
import com.ytmusic.remote.data.db.dao.TrackDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    /**
     * No `fallbackToDestructiveMigration`: the cache is rebuilt from the server
     * on the next successful sync, and silently wiping a user's offline library
     * on an app update is worse than a visible, one-time rebuild. Version 1 is
     * the only schema shipped so far, so there is nothing to migrate yet.
     */
    @Provides
    @Singleton
    fun provideAppDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.NAME).build()

    /** DAOs are exposed by type so repositories never depend on the whole database. */
    @Provides
    fun provideTrackDao(db: AppDatabase): TrackDao = db.trackDao()

    @Provides
    fun providePlaylistDao(db: AppDatabase): PlaylistDao = db.playlistDao()

    @Provides
    fun provideSearchHistoryDao(db: AppDatabase): SearchHistoryDao = db.searchHistoryDao()
}
