package com.ytmusic.remote.playback

import android.content.Context
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.HeartRating
import androidx.media3.common.Player
import androidx.media3.common.Rating
import androidx.media3.common.ThumbRating
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.ytmusic.remote.data.model.PlaybackCommand
import com.ytmusic.remote.domain.PlaybackTransport
import javax.inject.Inject
import javax.inject.Singleton

/** Rating vocabulary a lock-screen / notification controller can send us. */
enum class SessionRating {
    THUMB_UP,
    THUMB_DOWN,
    HEART,
}

/**
 * The callbacks a media session exposes, normalised away from media3 types so
 * the manager can be driven from a plain unit test.
 */
interface MediaSessionCallback {
    fun onPlay()
    fun onPause()
    fun onSeekTo(positionMs: Long)
    fun onSkipToNext()
    fun onSkipToPrevious()
    fun onSetRating(rating: SessionRating)
}

/**
 * Seam over media3's `MediaSession`.
 *
 * The real bridge ([Media3SessionBridge]) wires callbacks to a
 * `ForwardingPlayer` + `MediaSession.Callback`; unit tests use a fake that
 * records the callback and invokes it like a controller would.
 */
interface MediaSessionBridge {
    fun setCallback(callback: MediaSessionCallback)
    fun currentMediaId(): String?
    fun mediaSession(): MediaSession?
    fun release()
}

/**
 * Translates media-session controls into control-socket commands.
 *
 * Depends on [PlaybackTransport] rather than `WebSocketManager` directly (the
 * transport is bound to `WebSocketManager` in Hilt) so the mapping stays
 * testable without OkHttp. A rating needs the current track: the bridge reads
 * the player's current media id, and no id means nothing is sent.
 */
@Singleton
class MediaSessionManager @Inject constructor(
    private val transport: PlaybackTransport,
    private val bridge: MediaSessionBridge,
) {

    init {
        bridge.setCallback(object : MediaSessionCallback {
            override fun onPlay() {
                transport.send(PlaybackCommand.Play)
            }

            override fun onPause() {
                transport.send(PlaybackCommand.Pause)
            }

            override fun onSeekTo(positionMs: Long) {
                transport.send(PlaybackCommand.Seek(positionMs.coerceAtLeast(0L)))
            }

            override fun onSkipToNext() {
                transport.send(PlaybackCommand.Next)
            }

            override fun onSkipToPrevious() {
                transport.send(PlaybackCommand.Previous)
            }

            override fun onSetRating(rating: SessionRating) {
                val videoId = bridge.currentMediaId() ?: return
                when (rating) {
                    SessionRating.THUMB_UP, SessionRating.HEART ->
                        transport.send(PlaybackCommand.Like(videoId))
                    SessionRating.THUMB_DOWN ->
                        transport.send(PlaybackCommand.Dislike(videoId))
                }
            }
        })
    }

    /** The underlying session, needed by the MediaStyle notification. */
    fun mediaSession(): MediaSession? = bridge.mediaSession()

    fun release() = bridge.release()
}

/**
 * Real media3 session.
 *
 * Player commands arriving from a controller (lock screen, notification,
 * Bluetooth) are intercepted by a [ForwardingPlayer] and forwarded to the
 * manager; the [ForwardingPlayer] overrides play/pause/seek/next/previous to
 * only send the remote command via transport and never call `super` on the
 * local player. The local ExoPlayer is driven exclusively by the mirrored
 * desktop STATE (see `PlaybackService`), which prevents local/remote desync.
 */
class Media3SessionBridge(
    context: Context,
    player: Player,
) : MediaSessionBridge {

    private var callback: MediaSessionCallback? = null

    private val forwardingPlayer = object : ForwardingPlayer(player) {
        override fun play() {
            // Send remote command and let STATE mirror drive the local player.
            // Do NOT call super.play() — that would start a local playback that
            // could diverge from the desktop's state.
            callback?.onPlay()
        }

        override fun pause() {
            // Send remote command and let STATE mirror drive the local player.
            // Do NOT call super.pause() — that would stop a local playback that
            // could diverge from the desktop's state.
            callback?.onPause()
        }

        override fun seekTo(positionMs: Long) {
            // Remote-only: the mirrored desktop STATE drives the local player
            // position; calling super.seekTo would move local audio eagerly.
            callback?.onSeekTo(positionMs)
        }

        override fun seekToNext() {
            // Remote-only; do not call super.seekToNext on the local player.
            callback?.onSkipToNext()
        }

        override fun seekToPrevious() {
            // Remote-only; do not call super.seekToPrevious on the local player.
            callback?.onSkipToPrevious()
        }
    }

    private val session: MediaSession = MediaSession.Builder(context, forwardingPlayer)
        .setId(SESSION_ID)
        .setCallback(object : MediaSession.Callback {
            override fun onSetRating(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                rating: Rating,
            ): ListenableFuture<SessionResult> {
                val mapped = when {
                    rating is ThumbRating -> if (rating.isThumbsUp) SessionRating.THUMB_UP else SessionRating.THUMB_DOWN
                    rating is HeartRating -> if (rating.isHeart) SessionRating.HEART else null
                    else -> null
                }
                if (mapped != null) callback?.onSetRating(mapped)
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
        })
        .build()

    override fun setCallback(callback: MediaSessionCallback) {
        this.callback = callback
    }

    override fun currentMediaId(): String? = forwardingPlayer.currentMediaItem?.mediaId

    override fun mediaSession(): MediaSession = session

    override fun release() {
        session.release()
    }

    private companion object {
        const val SESSION_ID = "ytmusic_remote_session"
    }
}
