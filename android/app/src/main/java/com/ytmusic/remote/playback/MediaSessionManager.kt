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
import com.ytmusic.remote.di.ApplicationScope
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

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
 * Translates media-session controls into actions on the local
 * [PlayerController].
 *
 * A rating applies to the controller's current track via
 * [PlayerController.setLiked]; with no track loaded the controller fails
 * harmlessly and nothing is persisted.
 */
@Singleton
class MediaSessionManager @Inject constructor(
    private val controller: PlayerController,
    private val bridge: MediaSessionBridge,
    @param:ApplicationScope private val scope: CoroutineScope,
) {

    init {
        bridge.setCallback(object : MediaSessionCallback {
            override fun onPlay() {
                scope.launch { controller.resume() }
            }

            override fun onPause() {
                scope.launch { controller.pause() }
            }

            override fun onSeekTo(positionMs: Long) {
                controller.seekTo(positionMs.coerceAtLeast(0L))
            }

            override fun onSkipToNext() {
                scope.launch { controller.next() }
            }

            override fun onSkipToPrevious() {
                scope.launch { controller.previous() }
            }

            override fun onSetRating(rating: SessionRating) {
                when (rating) {
                    SessionRating.THUMB_UP, SessionRating.HEART ->
                        scope.launch { controller.setLiked(true) }
                    SessionRating.THUMB_DOWN ->
                        scope.launch { controller.setLiked(false) }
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
 * only invoke the callback and never call `super` on the local player. The
 * callback drives [PlayerController] → [ExoPlayerWrapper] → the same
 * ExoPlayer, so local playback stays in one place.
 */
class Media3SessionBridge(
    context: Context,
    player: Player,
) : MediaSessionBridge {

    private var callback: MediaSessionCallback? = null

    private val forwardingPlayer = object : ForwardingPlayer(player) {
        override fun play() {
            // Local controller bridge: delegate to PlayerController through the
            // callback. Do NOT call super.play() — the controller decides when
            // the local player starts.
            callback?.onPlay()
        }

        override fun pause() {
            // Local controller bridge: delegate to PlayerController through the
            // callback. Do NOT call super.pause().
            callback?.onPause()
        }

        override fun seekTo(positionMs: Long) {
            // Local controller bridge: PlayerController.seekTo drives the
            // local player position; calling super.seekTo would move it twice.
            callback?.onSeekTo(positionMs)
        }

        override fun seekToNext() {
            // Local controller bridge; do not call super.seekToNext directly.
            callback?.onSkipToNext()
        }

        override fun seekToPrevious() {
            // Local controller bridge; do not call super.seekToPrevious directly.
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
