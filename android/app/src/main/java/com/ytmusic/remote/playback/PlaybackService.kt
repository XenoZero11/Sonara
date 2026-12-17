package com.ytmusic.remote.playback

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.ytmusic.remote.data.model.PlaybackCommand
import com.ytmusic.remote.data.model.PlaybackSnapshot
import com.ytmusic.remote.domain.PlaybackTransport
import com.ytmusic.remote.domain.usecase.GetStreamUrlUseCase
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
 * Started with one of the notification actions (or [ACTION_PLAY] from a
 * resumed activity), it immediately promotes itself to a foreground service
 * with the MediaStyle notification, then turns the action into a control
 * command for the desktop. It also mirrors the desktop's state into the local
 * ExoPlayer: a new playing track fetches its signed [StreamSource] and starts
 * playback with the resolver's User-Agent; pausing pauses local audio.
 */
@AndroidEntryPoint
class PlaybackService : Service() {

    @Inject lateinit var transport: PlaybackTransport
    @Inject lateinit var notifications: NotificationManager
    @Inject lateinit var mediaSessionManager: MediaSessionManager
    @Inject lateinit var audioFocus: AudioFocusManager
    @Inject lateinit var player: ExoPlayerWrapper
    @Inject lateinit var getStreamUrl: GetStreamUrlUseCase

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var latestState = PlaybackSnapshot(track = null)
    private var stateArrived = false
    private var foregroundStarted = false
    private var loadingVideoId: String? = null

    override fun onCreate() {
        super.onCreate()
        notifications.createChannel()

        scope.launch {
            transport.state.collect { state ->
                val first = !stateArrived
                stateArrived = true
                latestState = state
                // The cold-start notification is built from an empty snapshot
                // (track null); refresh it as soon as the first real state lands.
                if (state.track != null) updateNotification()
                syncLocalPlayback(state)
            }
        }
        scope.launch {
            audioFocus.pauseRequests.collect {
                player.pause()
                transport.send(PlaybackCommand.Pause)
            }
        }
        scope.launch {
            audioFocus.isDucked.collect { ducked ->
                player.setVolume(if (ducked) DUCKED_VOLUME * latestState.volume else latestState.volume)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureForeground()
        when (intent?.action) {
            ACTION_PLAY -> {
                audioFocus.requestFocus()
                transport.send(PlaybackCommand.Play)
            }
            ACTION_PAUSE -> transport.send(PlaybackCommand.Pause)
            ACTION_TOGGLE_PLAY_PAUSE -> transport.send(PlaybackCommand.TogglePlay)
            ACTION_NEXT -> transport.send(PlaybackCommand.Next)
            ACTION_PREVIOUS -> transport.send(PlaybackCommand.Previous)
            ACTION_STOP -> {
                player.pause()
                audioFocus.abandonFocus()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                // The service is deliberately stopping: Android must not
                // restart it with a null intent.
                return START_NOT_STICKY
            }
            ACTION_START -> Unit
        }
        return START_STICKY
    }

    private fun ensureForeground() {
        val notification = notifications.build(latestState, session = mediaSessionManager.mediaSession())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        foregroundStarted = true
    }

    private fun updateNotification() {
        if (!foregroundStarted) return
        notifications.update(latestState, session = mediaSessionManager.mediaSession())
    }

    private fun syncLocalPlayback(state: PlaybackSnapshot) {
        val track = state.track
        if (track == null || !state.isPlaying) {
            player.pause()
            return
        }
        if (player.currentVideoId == track.videoId) {
            player.resume()
            return
        }
        if (loadingVideoId == track.videoId) return
        loadingVideoId = track.videoId
        scope.launch {
            try {
                getStreamUrl(track.videoId).onSuccess { source ->
                    audioFocus.requestFocus()
                    player.setVolume(
                        if (audioFocus.isDucked.value) DUCKED_VOLUME * state.volume else state.volume,
                    )
                    player.play(source)
                }
            } finally {
                if (loadingVideoId == track.videoId) loadingVideoId = null
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        player.pause()
        mediaSessionManager.release()
        // Do NOT call player.release() here — the ExoPlayer singleton is
        // app-scoped / Hilt @Singleton and releasing it would make the
        // wrapper inoperable after service restart. Pause only; ownership
        // belongs to the app or a dedicated scope elsewhere.
        // currentSource = null is handled in the wrapper's release() if called
        // at app shutdown, not per-service lifecycle.
        audioFocus.abandonFocus()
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

        /** Foreground only: used by NowPlaying when a command is sent from the UI. */
        const val ACTION_START = "com.ytmusic.remote.action.START"

        /** Shared by the notification builder and the instrumented smoke test. */
        const val NOTIFICATION_ID = 1001

        private const val DUCKED_VOLUME = 0.2f
    }
}
