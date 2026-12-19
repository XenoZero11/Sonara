package com.ytmusic.remote.di

import android.content.Context
import androidx.media3.exoplayer.ExoPlayer
import com.ytmusic.remote.playback.AndroidAudioFocusHandle
import com.ytmusic.remote.playback.AndroidMainThread
import com.ytmusic.remote.playback.AudioFocusHandle
import com.ytmusic.remote.playback.AndroidPlaybackServiceLauncher
import com.ytmusic.remote.playback.ExoPlayerEngine
import com.ytmusic.remote.playback.ExoPlayerWrapper
import com.ytmusic.remote.playback.MainThread
import com.ytmusic.remote.playback.MainThreadPlaybackEngine
import com.ytmusic.remote.playback.Media3SessionBridge
import com.ytmusic.remote.playback.MediaSessionBridge
import com.ytmusic.remote.playback.PlaybackEngine
import com.ytmusic.remote.playback.PlaybackServiceLauncher
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Playback graph: one ExoPlayer instance for the app, shared by the wrapper and
 * the media session, plus the audio-focus handle.
 *
 * [com.ytmusic.remote.playback.MediaSessionManager] and
 * [com.ytmusic.remote.playback.NotificationManager] use `@Inject` constructors;
 * they resolve automatically once the bridge below is bound.
 */
@Module
@InstallIn(SingletonComponent::class)
object PlaybackModule {

    @Provides
    @Singleton
    fun provideAudioFocusHandle(@ApplicationContext context: Context): AudioFocusHandle =
        AndroidAudioFocusHandle(context)

    @Provides
    @Singleton
    fun provideExoPlayer(@ApplicationContext context: Context): ExoPlayer =
        ExoPlayer.Builder(context).build()

    @Provides
    @Singleton
    fun provideMainThread(): MainThread = AndroidMainThread()

    @Provides
    @Singleton
    fun providePlaybackEngine(
        @ApplicationContext context: Context,
        player: ExoPlayer,
        mainThread: MainThread,
    ): PlaybackEngine = MainThreadPlaybackEngine(ExoPlayerEngine(context, player), mainThread)

    @Provides
    @Singleton
    fun provideExoPlayerWrapper(engine: PlaybackEngine): ExoPlayerWrapper = ExoPlayerWrapper(engine)

    @Provides
    @Singleton
    fun provideMediaSessionBridge(
        @ApplicationContext context: Context,
        player: ExoPlayer,
    ): MediaSessionBridge = Media3SessionBridge(context, player)

    @Provides
    @Singleton
    fun providePlaybackServiceLauncher(impl: AndroidPlaybackServiceLauncher): PlaybackServiceLauncher =
        impl
}
