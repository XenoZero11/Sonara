package com.ytmusic.remote.di

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Singleton
import dagger.Module
import dagger.Provides
import android.content.Context
import com.ytmusic.remote.data.AppInfo
import com.ytmusic.remote.data.prefs.SharedPreferencesThemeRepository
import com.ytmusic.remote.domain.theme.ThemeRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlin.random.Random

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    /**
     * Version name for Settings > About, read from the installed package so it
     * always matches the APK (AGP 9 does not generate `BuildConfig` by default).
     */
    @Provides
    @Singleton
    fun provideAppInfo(@ApplicationContext context: Context): AppInfo {
        val version = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "1.0.0"
        return AppInfo(version)
    }

    /** IO dispatcher for disk/network-adjacent work, never hardcoded at call sites. */
    @Provides
    @IoDispatcher
    fun provideIoDispatcher(): CoroutineDispatcher = Dispatchers.IO

    /**
     * Survives every ViewModel: websocket reconnects and playback state updates
     * must outlive the screen that started them.
     */
    @Provides
    @Singleton
    @ApplicationScope
    fun provideApplicationScope(
        @IoDispatcher dispatcher: CoroutineDispatcher,
    ): CoroutineScope = CoroutineScope(SupervisorJob() + dispatcher)

    /** Shuffle randomness for [com.ytmusic.remote.playback.PlayerController]. */
    @Provides
    @Singleton
    fun provideRandom(): Random = Random.Default

    @Provides
    @Singleton
    fun provideThemeRepository(impl: SharedPreferencesThemeRepository): ThemeRepository = impl
}
