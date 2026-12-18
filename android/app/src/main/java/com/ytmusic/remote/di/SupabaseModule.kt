package com.ytmusic.remote.di

import com.ytmusic.remote.data.auth.SupabaseAuthGateway
import com.ytmusic.remote.data.auth.SupabaseSessionManager
import com.ytmusic.remote.data.supabase.SupabaseConfig
import com.ytmusic.remote.domain.auth.AuthGateway
import com.ytmusic.remote.domain.auth.SessionManager
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Initial Hilt module for Supabase auth wiring.
 *
 * Provides [SupabaseConfig] from BuildConfig (object) and binds the auth
 * gateway and session manager (abstract class). Repository bindings will be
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
}

/**
 * Binds Supabase data classes to their domain interfaces for Hilt injection.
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
    abstract fun bindAuthGateway(
        impl: SupabaseAuthGateway,
    ): AuthGateway
}
