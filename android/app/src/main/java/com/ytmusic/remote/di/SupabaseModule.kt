package com.ytmusic.remote.di

import com.ytmusic.remote.data.auth.SupabaseAuthGateway
import com.ytmusic.remote.data.auth.SupabaseSessionManager
import com.ytmusic.remote.data.media.AndroidMediaFileReader
import com.ytmusic.remote.data.media.MediaFileReader
import com.ytmusic.remote.data.repository.HistoryRepository
import com.ytmusic.remote.data.repository.IdGenerator
import com.ytmusic.remote.data.repository.MusicPlaylistRepository
import com.ytmusic.remote.data.repository.SupabaseHistoryRepository
import com.ytmusic.remote.data.repository.SupabaseMusicPlaylistRepository
import com.ytmusic.remote.data.repository.SupabaseTrackRepository
import com.ytmusic.remote.data.repository.TrackRepository
import com.ytmusic.remote.data.supabase.HistoryRemoteDataSource
import com.ytmusic.remote.data.supabase.MusicPlaylistRemoteDataSource
import com.ytmusic.remote.data.supabase.StorageGateway
import com.ytmusic.remote.data.supabase.SupabaseConfig
import com.ytmusic.remote.data.supabase.SupabaseHistoryRemoteDataSource
import com.ytmusic.remote.data.supabase.SupabasePlaylistRemoteDataSource
import com.ytmusic.remote.data.supabase.SupabaseStorageGateway
import com.ytmusic.remote.data.supabase.SupabaseTrackRemoteDataSource
import com.ytmusic.remote.data.supabase.TrackRemoteDataSource
import com.ytmusic.remote.domain.auth.AuthGateway
import com.ytmusic.remote.domain.auth.SessionManager
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.UUID
import javax.inject.Singleton

/**
 * Initial Hilt module for Supabase auth wiring.
 *
 * Provides [SupabaseConfig] from BuildConfig (object) and binds the auth
 * gateway and session manager (abstract class). Repository bindings were
 * added in Task 8.
 */
@Module
@InstallIn(SingletonComponent::class)
object SupabaseModule {

    /**
     * Reads SUPABASE_URL / SUPABASE_ANON_KEY from BuildConfig.
     *
     * Falls back to empty strings when local.properties is absent — the
     * resulting unconfigured state is shown in the auth UI (Task 4/13).
     */
    @Provides
    @Singleton
    fun provideSupabaseConfig(): SupabaseConfig = SupabaseConfig.fromBuildConfig()

    /**
     * Random IDs for new track/playlist rows and their Storage paths.
     */
    @Provides
    @Singleton
    fun provideIdGenerator(): IdGenerator = IdGenerator { UUID.randomUUID().toString() }
}

/**
 * Binds Supabase data classes to their domain interfaces for Hilt injection.
 *
 * The @Binds declarations live in this separate abstract module because the
 * Hilt/KSP processor forbids mixing @Provides and @Binds in one module.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class SupabaseBindingsModule {

    /**
     * Binds the [SupabaseSessionManager] as the concrete [SessionManager]
     * implementation. Annotated @Singleton so Hilt resolves it at singleton
     * scope; the implementation uses an @Inject constructor.
     */
    @Binds
    @Singleton
    abstract fun bindSessionManager(
        impl: SupabaseSessionManager,
    ): SessionManager

    /**
     * Binds the [SupabaseAuthGateway] as the concrete [AuthGateway]
     * implementation. The implementation uses an @Inject constructor.
     */
    @Binds
    @Singleton
    abstract fun bindAuthGateway(
        impl: SupabaseAuthGateway,
    ): AuthGateway

    /** Binds [SupabaseTrackRemoteDataSource] as [TrackRemoteDataSource]. */
    @Binds
    @Singleton
    abstract fun bindTrackRemoteDataSource(
        impl: SupabaseTrackRemoteDataSource,
    ): TrackRemoteDataSource

    /** Binds [SupabasePlaylistRemoteDataSource] as [MusicPlaylistRemoteDataSource]. */
    @Binds
    @Singleton
    abstract fun bindMusicPlaylistRemoteDataSource(
        impl: SupabasePlaylistRemoteDataSource,
    ): MusicPlaylistRemoteDataSource

    /** Binds [SupabaseHistoryRemoteDataSource] as [HistoryRemoteDataSource]. */
    @Binds
    @Singleton
    abstract fun bindHistoryRemoteDataSource(
        impl: SupabaseHistoryRemoteDataSource,
    ): HistoryRemoteDataSource

    /** Binds [SupabaseStorageGateway] as [StorageGateway]. */
    @Binds
    @Singleton
    abstract fun bindStorageGateway(
        impl: SupabaseStorageGateway,
    ): StorageGateway

    /** Binds [SupabaseTrackRepository] as [TrackRepository]. */
    @Binds
    @Singleton
    abstract fun bindTrackRepository(
        impl: SupabaseTrackRepository,
    ): TrackRepository

    /** Binds [SupabaseMusicPlaylistRepository] as [MusicPlaylistRepository]. */
    @Binds
    @Singleton
    abstract fun bindMusicPlaylistRepository(
        impl: SupabaseMusicPlaylistRepository,
    ): MusicPlaylistRepository

    /** Binds [SupabaseHistoryRepository] as [HistoryRepository]. */
    @Binds
    @Singleton
    abstract fun bindHistoryRepository(
        impl: SupabaseHistoryRepository,
    ): HistoryRepository

    /** Binds [AndroidMediaFileReader] as [MediaFileReader]. */
    @Binds
    @Singleton
    abstract fun bindMediaFileReader(
        impl: AndroidMediaFileReader,
    ): MediaFileReader
}
