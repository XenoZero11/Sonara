package com.ytmusic.remote

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.ytmusic.remote.presentation.common.AppRoot
import com.ytmusic.remote.presentation.common.YTMusicTheme
import dagger.hilt.android.AndroidEntryPoint

/**
 * The app's only Activity. Hosts the auth-gated [AppRoot] inside
 * [YTMusicTheme]; login/register, pairing, Now Playing, Search, Library,
 * Playlist detail and Settings are destinations, not separate activities.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            YTMusicTheme {
                AppRoot()
            }
        }
    }
}
