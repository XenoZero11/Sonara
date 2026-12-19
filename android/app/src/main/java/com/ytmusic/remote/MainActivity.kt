package com.ytmusic.remote

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.ytmusic.remote.presentation.common.AppRoot
import com.ytmusic.remote.presentation.common.YTMusicTheme
import dagger.hilt.android.AndroidEntryPoint

/**
 * The app's only Activity. Hosts the auth-gated [AppRoot] inside
 * [YTMusicTheme]; login/register, Now Playing, Search, Library, Playlist
 * detail, Upload and Settings are destinations, not separate activities.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            YTMusicTheme {
                RequestNotificationPermission()
                AppRoot()
            }
        }
    }
}

/**
 * Requests POST_NOTIFICATIONS once on Android 13+ so MediaStyle playback
 * controls can appear in the notification drawer. Denial is handled
 * gracefully: playback keeps working, only the notification stays hidden.
 */
@Composable
private fun RequestNotificationPermission() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val context = LocalContext.current
        var requested by rememberSaveable { mutableStateOf(false) }
        val launcher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission(),
        ) { /* Granted or denied: playback works either way. */ }
        LaunchedEffect(Unit) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted && !requested) {
                requested = true
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
