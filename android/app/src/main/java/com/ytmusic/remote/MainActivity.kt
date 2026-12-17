package com.ytmusic.remote

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.ytmusic.remote.data.prefs.PreferencesManager
import com.ytmusic.remote.domain.PairingSocket
import com.ytmusic.remote.presentation.common.AppNavHost
import com.ytmusic.remote.presentation.common.AppNavigation
import com.ytmusic.remote.presentation.common.YTMusicTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * The app's only Activity. Hosts the Compose navigation graph inside
 * [YTMusicTheme]; pairing, Now Playing, Search, Library, Playlist detail and
 * Settings are destinations, not separate activities.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var prefs: PreferencesManager

    @Inject
    lateinit var socket: PairingSocket

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            YTMusicTheme {
                AppNavHost(
                    autoConnect = AppNavigation.shouldAutoConnect(
                        serverUrl = prefs.serverUrl,
                        roomId = prefs.roomId,
                    ),
                    onAutoConnect = { socket.connect() },
                )
            }
        }
    }
}
