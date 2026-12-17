package com.ytmusic.remote.playback

import android.content.Context
import android.content.Intent
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/**
 * Starts [PlaybackService] in the foreground without sending a command.
 *
 * Kept behind an interface so the Now Playing ViewModel can be unit-tested on
 * the JVM; the Android implementation uses `startForegroundService` on O+.
 */
interface PlaybackServiceLauncher {
    fun start()
    fun stop()
}

class AndroidPlaybackServiceLauncher @Inject constructor(
    @ApplicationContext private val context: Context,
) : PlaybackServiceLauncher {

    override fun start() {
        val intent = Intent(context, PlaybackService::class.java)
            .setAction(PlaybackService.ACTION_START)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
    }

    override fun stop() {
        val intent = Intent(context, PlaybackService::class.java)
            .setAction(PlaybackService.ACTION_STOP)
        // Logout runs from the foreground UI; if the app is backgrounded
        // startService can throw, in which case there is nothing to tear down
        // beyond the service already being stopped by the system.
        runCatching { context.startService(intent) }
    }
}
