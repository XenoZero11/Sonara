package com.ytmusic.remote.di

import com.ytmusic.remote.data.prefs.PreferencesManager
import com.ytmusic.remote.data.prefs.SharedPreferencesManager
import com.ytmusic.remote.data.ws.BackoffSleeper
import com.ytmusic.remote.data.ws.WebSocketManager
import com.ytmusic.remote.domain.ConnectionMonitor
import com.ytmusic.remote.domain.PairingSocket
import com.ytmusic.remote.domain.PlaybackTransport
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import okhttp3.WebSocket

/**
 * Bindings for the control socket and the preferences it shares with the REST
 * interceptors.
 *
 * [PreferencesManager] had no binding before this task because nothing
 * reachable from a Hilt entry point consumed it; `WebSocketManager` is the first
 * consumer, so it is provided here alongside the socket's own collaborators.
 */
@Module
@InstallIn(SingletonComponent::class)
object WebSocketModule {

    @Provides
    @Singleton
    fun providePreferencesManager(impl: SharedPreferencesManager): PreferencesManager = impl

    /**
     * The same [OkHttpClient] that backs REST: connection pool, timeouts and
     * ping interval (30s, which keeps NAT mappings alive between server pings)
     * are shared, and `OkHttpClient` itself implements `WebSocket.Factory`.
     */
    @Provides
    @Singleton
    fun provideWebSocketFactory(client: OkHttpClient): WebSocket.Factory = client

    @Provides
    @Singleton
    fun provideBackoffSleeper(): BackoffSleeper = BackoffSleeper { millis -> delay(millis) }

    @Provides
    @Singleton
    fun providePlaybackTransport(impl: WebSocketManager): PlaybackTransport = impl

    @Provides
    @Singleton
    fun provideConnectionMonitor(impl: WebSocketManager): ConnectionMonitor = object : ConnectionMonitor {
        override val connectionState = impl.connectionStateFlow
    }

    @Provides
    @Singleton
    fun providePairingSocket(impl: WebSocketManager): PairingSocket = object : PairingSocket {
        override val connectionStateFlow = impl.connectionStateFlow
        override fun connect(baseUrl: String?, roomId: String?) = impl.connect(baseUrl, roomId)
        override fun disconnect() = impl.disconnect()
    }
}
