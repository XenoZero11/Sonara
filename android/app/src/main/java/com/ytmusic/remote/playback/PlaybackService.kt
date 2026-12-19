package com.ytmusic.remote.playback

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.ytmusic.remote.data.model.PlaybackSnapshot
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground playback service.
 *
 * Started with one of the notification actions (or [ACTION_START] from the
 * controller), it immediately promotes itself to a foreground service with
 * the MediaStyle notification, then turns the action into a [PlayerController]
 * call. It mirrors [PlayerController.state] into the notification so the
 * position ticker keeps the progress bar fresh.
 *
 * Ownership: the service does *not* own the ExoPlayer, the media session or
 * playback state. They are Hilt `@Singleton`s (see `PlaybackModule`) and live
 * for the whole app process, not for the service instance. [onDestroy]
 * therefore only cancels its own collectors and clears foreground state;
 * releasing a singleton here would break playback for the rest of the process.
 */
@AndroidEntryPoint
class PlaybackService : Service() {

    @Inject lateinit var notifications: NotificationManager
    @Inject lateinit var mediaSessionManager: MediaSessionManager
    @Inject lateinit var controller: PlayerController

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var latestState = PlaybackSnapshot(track = null)
    private var foregroundStarted = false

    override fun onCreate() {
        super.onCreate()
        notifications.createChannel()

        scope.launch {
            controller.state.collect { state ->
                latestState = state
                if (foregroundStarted && state.track != null) updateNotification(state)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android requires a foreground promotion within a few seconds of
        // startForegroundService(), so this runs for every action including
        // ACTION_STOP (which immediately demotes and stops the service).
        latestState = controller.state.value
        ensureForeground()
        when (intent?.action) {
            ACTION_PLAY -> scope.launch { controller.resume() }
            ACTION_PAUSE -> scope.launch { controller.pause() }
            ACTION_TOGGLE_PLAY_PAUSE -> scope.launch { controller.togglePlayPause() }
            ACTION_NEXT -> scope.launch { controller.next() }
            ACTION_PREVIOUS -> scope.launch { controller.previous() }
            ACTION_STOP -> {
                // The controller's stop() sends ACTION_STOP through the
                // launcher, so calling controller.stop() here would loop.
                stopForeground(STOP_FOREGROUND_REMOVE)
                notifications.cancel()
                stopSelf()
            }
            ACTION_START -> Unit
        }
        // Playback state lives in the singleton controller; a null intent on
        // restart would build an empty notification. Returning START_NOT_STICKY
        // prevents Android from re-creating the service with no track context
        // after a stop.
        return START_NOT_STICKY
    }

    private fun ensureForeground() {
        val notification = notifications.build(
            latestState,
            latestState.positionMs,
            mediaSessionManager.mediaSession(),
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        foregroundStarted = true
    }

    private fun updateNotification(state: PlaybackSnapshot) {
        if (!foregroundStarted) return
        notifications.update(state, state.positionMs, mediaSessionManager.mediaSession())
    }

    override fun onDestroy() {
        scope.cancel()
        // Do not release the singleton ExoPlayer/media session here: ownership
        // is app-scoped, release is left to process death.
        foregroundStarted = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_PLAY = "com.ytmusic.remote.action.PLAY"
        const val ACTION_PAUSE = "com.ytmusic.remote.action.PAUSE"
        const val ACTION_TOGGLE_PLAY_PAUSE = "com.ytmusic.remote.action.TOGGLE_PLAY_PAUSE"
        const val ACTION_NEXT = "com.ytmusic.remote.action.NEXT"
        const val ACTION_PREVIOUS = "com.ytmusic.remote.action.PREVIOUS"
        const val ACTION_STOP = "com.ytmusic.remote.action.STOP"

        /** Foreground only: used by the controller when playback starts. */
        const val ACTION_START = "com.ytmusic.remote.action.START"

        /** Shared by the notification builder and the instrumented smoke test. */
        const val NOTIFICATION_ID = 1001
    }
}
