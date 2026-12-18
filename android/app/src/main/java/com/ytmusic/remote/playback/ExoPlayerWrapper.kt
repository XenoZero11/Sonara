package com.ytmusic.remote.playback

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.ytmusic.remote.data.model.StreamSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Where the local audio player is, independent of the desktop's state. */
enum class PlaybackState {
    IDLE,
    BUFFERING,
    READY,
    ENDED,
}

/**
 * The media3 surface behind [ExoPlayerWrapper].
 *
 * `ExoPlayer` cannot be constructed on a plain JVM, so the wrapper depends on
 * this seam: the real [ExoPlayerEngine] in the app, a fake in unit tests.
 */
interface PlaybackEngine {
    fun setListener(listener: (PlaybackState) -> Unit)
    fun prepareAndPlay(source: StreamSource)
    fun pause()
    fun resume()
    fun seekTo(positionMs: Long)
    fun setVolume(volume: Float)
    fun release()
    fun currentPositionMs(): Long
    fun durationMs(): Long
    fun stop()
}

/**
 * Holds the local `ExoPlayer` instance used for background audio.
 *
 * [play] takes a [StreamSource], not a bare URL: the stream URL and the
 * User-Agent it was signed for have to stay together, because googlevideo
 * rejects the URL with 403 when the header is missing.
 */
class ExoPlayerWrapper(private val engine: PlaybackEngine) {

    private val _playbackState = MutableStateFlow(PlaybackState.IDLE)
    val playbackStateFlow: StateFlow<PlaybackState> = _playbackState.asStateFlow()

    var currentSource: StreamSource? = null
        private set

    val currentVideoId: String? get() = currentSource?.videoId

    init {
        engine.setListener { state -> _playbackState.value = state }
    }

    fun play(source: StreamSource) {
        currentSource = source
        engine.prepareAndPlay(source)
    }

    fun pause() = engine.pause()

    fun resume() = engine.resume()

    fun seekTo(positionMs: Long) = engine.seekTo(positionMs.coerceAtLeast(0L))

    fun setVolume(volume: Float) = engine.setVolume(volume.coerceIn(0f, 1f))

    fun currentPositionMs(): Long = engine.currentPositionMs()

    fun durationMs(): Long = engine.durationMs()

    fun stop() {
        engine.stop()
        currentSource = null
        _playbackState.value = PlaybackState.IDLE
    }

    fun release() {
        engine.release()
        currentSource = null
        _playbackState.value = PlaybackState.IDLE
    }
}

/**
 * Real media3 engine.
 *
 * The HTTP data source is rebuilt per [prepareAndPlay] so the stream's own
 * `User-Agent` is applied to the request: yt-dlp URLs answer 403 without it.
 * `DefaultDataSource` wraps the HTTP source so local/file URIs (and cached
 * downloads later) still work through the same pipeline.
 */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class ExoPlayerEngine(
    private val context: Context,
    private val player: ExoPlayer,
) : PlaybackEngine {

    private var listener: ((PlaybackState) -> Unit)? = null

    init {
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                listener?.invoke(playbackState.toPlaybackState())
            }
        })
    }

    override fun setListener(listener: (PlaybackState) -> Unit) {
        this.listener = listener
        listener(player.playbackState.toPlaybackState())
    }

    override fun prepareAndPlay(source: StreamSource) {
        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(source.userAgent ?: "Sonara/1.0")
            .setAllowCrossProtocolRedirects(true)
        val dataSourceFactory = DefaultDataSource.Factory(context, httpDataSourceFactory)
        val mediaSource = DefaultMediaSourceFactory(context)
            .setDataSourceFactory(dataSourceFactory)
            .createMediaSource(
                MediaItem.Builder()
                    .setUri(source.url)
                    .setMediaId(source.videoId)
                    .build(),
            )
        // Stop the previous track before swapping the source: without this the
        // old item can keep playing for a moment under the new one (overlap)
        // and the timeline briefly shows two tracks.
        player.pause()
        player.clearMediaItems()
        player.setMediaSource(mediaSource)
        player.prepare()
        player.playWhenReady = true
    }

    override fun pause() {
        player.pause()
    }

    override fun resume() {
        player.play()
    }

    override fun seekTo(positionMs: Long) {
        player.seekTo(positionMs)
    }

    override fun setVolume(volume: Float) {
        player.volume = volume
    }

    override fun currentPositionMs(): Long = player.currentPosition.coerceAtLeast(0L)

    override fun durationMs(): Long =
        player.duration.takeIf { it != C.TIME_UNSET }?.coerceAtLeast(0L) ?: 0L

    override fun stop() {
        player.stop()
    }

    override fun release() {
        player.release()
    }
}

private fun Int.toPlaybackState(): PlaybackState = when (this) {
    Player.STATE_BUFFERING -> PlaybackState.BUFFERING
    Player.STATE_READY -> PlaybackState.READY
    Player.STATE_ENDED -> PlaybackState.ENDED
    else -> PlaybackState.IDLE
}
