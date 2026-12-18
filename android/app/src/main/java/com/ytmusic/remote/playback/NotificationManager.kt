package com.ytmusic.remote.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager as AndroidNotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaStyleNotificationHelper
import com.ytmusic.remote.data.model.PlaybackSnapshot
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** The three transport buttons, in compact-view order. */
enum class PlaybackNotificationAction {
    PREVIOUS,
    TOGGLE_PLAY_PAUSE,
    NEXT,
}

data class NotificationProgress(
    val positionMs: Long,
    val durationMs: Long,
)

/**
 * Pure view-model of the media notification.
 *
 * Kept free of Android types so the mapping (placeholders, progress clamping,
 * action order, toggle label) is unit-testable on the JVM; [NotificationManager]
 * is the thin renderer that turns it into a `NotificationCompat` builder.
 */
data class NotificationContent(
    val title: String,
    val artist: String,
    val isPlaying: Boolean,
    val actions: List<PlaybackNotificationAction>,
    val progress: NotificationProgress?,
    val artworkUrl: String?,
) {
    val toggleLabel: String get() = if (isPlaying) "Pause" else "Play"

    companion object {
        val ACTIONS: List<PlaybackNotificationAction> = listOf(
            PlaybackNotificationAction.PREVIOUS,
            PlaybackNotificationAction.TOGGLE_PLAY_PAUSE,
            PlaybackNotificationAction.NEXT,
        )

        fun from(state: PlaybackSnapshot, positionMs: Long = state.positionMs): NotificationContent {
            val track = state.track
            val duration = track?.durationMs ?: 0L
            val progress = if (track != null && duration > 0L) {
                NotificationProgress(
                    positionMs = positionMs.coerceIn(0L, duration),
                    durationMs = duration,
                )
            } else {
                null
            }
            return NotificationContent(
                title = track?.title?.takeIf { it.isNotBlank() } ?: "Nothing playing",
                artist = track?.artist?.takeIf { it.isNotBlank() } ?: "Sonara",
                isPlaying = state.isPlaying,
                actions = ACTIONS,
                progress = progress,
                artworkUrl = track?.thumbnailUrl,
            )
        }
    }
}

/**
 * Builds and posts the MediaStyle playback notification.
 *
 * Actions target [PlaybackService] explicitly (prev / play-pause / next), so a
 * tap works even when the app's task is gone; the service turns each action
 * into the matching [PlayerController] call.
 */
@Singleton
class NotificationManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val systemManager = context.getSystemService(AndroidNotificationManager::class.java) ?: return
        if (systemManager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Playback",
            AndroidNotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Playback controls and the current track"
            setShowBadge(false)
        }
        systemManager.createNotificationChannel(channel)
    }

    fun build(
        state: PlaybackSnapshot,
        positionMs: Long = state.positionMs,
        session: MediaSession? = null,
    ): Notification {
        val content = NotificationContent.from(state, positionMs)
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(content.title)
            .setContentText(content.artist)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(content.isPlaying)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        contentIntent()?.let { builder.setContentIntent(it) }

        content.actions.forEach { action ->
            builder.addAction(
                actionIcon(action, content.isPlaying),
                actionLabel(action, content.isPlaying),
                actionIntent(action),
            )
        }

        content.progress?.let { progress ->
            builder.setProgress(
                progress.durationMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                progress.positionMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                false,
            )
        }

        if (session != null) {
            builder.setStyle(
                MediaStyleNotificationHelper.MediaStyle(session)
                    .setShowActionsInCompactView(0, 1, 2),
            )
        }
        return builder.build()
    }

    fun update(
        state: PlaybackSnapshot,
        positionMs: Long = state.positionMs,
        session: MediaSession? = null,
    ) {
        val systemManager = context.getSystemService(AndroidNotificationManager::class.java) ?: return
        systemManager.notify(PlaybackService.NOTIFICATION_ID, build(state, positionMs, session))
    }

    fun cancel() {
        context.getSystemService(AndroidNotificationManager::class.java)
            ?.cancel(PlaybackService.NOTIFICATION_ID)
    }

    private fun contentIntent(): PendingIntent? {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        return PendingIntent.getActivity(
            context,
            0,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun actionIntent(action: PlaybackNotificationAction): PendingIntent {
        val intent = Intent(context, PlaybackService::class.java).setAction(
            when (action) {
                PlaybackNotificationAction.PREVIOUS -> PlaybackService.ACTION_PREVIOUS
                PlaybackNotificationAction.TOGGLE_PLAY_PAUSE -> PlaybackService.ACTION_TOGGLE_PLAY_PAUSE
                PlaybackNotificationAction.NEXT -> PlaybackService.ACTION_NEXT
            },
        )
        return PendingIntent.getService(
            context,
            action.ordinal,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun actionIcon(action: PlaybackNotificationAction, isPlaying: Boolean): Int = when (action) {
        PlaybackNotificationAction.PREVIOUS -> android.R.drawable.ic_media_previous
        PlaybackNotificationAction.TOGGLE_PLAY_PAUSE ->
            if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        PlaybackNotificationAction.NEXT -> android.R.drawable.ic_media_next
    }

    private fun actionLabel(action: PlaybackNotificationAction, isPlaying: Boolean): String = when (action) {
        PlaybackNotificationAction.PREVIOUS -> "Previous"
        PlaybackNotificationAction.TOGGLE_PLAY_PAUSE -> if (isPlaying) "Pause" else "Play"
        PlaybackNotificationAction.NEXT -> "Next"
    }

    companion object {
        const val CHANNEL_ID = "playback"
    }
}
