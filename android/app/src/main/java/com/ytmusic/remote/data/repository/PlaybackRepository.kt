package com.ytmusic.remote.data.repository

import com.ytmusic.remote.data.api.YTMusicApi
import com.ytmusic.remote.data.api.dto.toTrack
import com.ytmusic.remote.data.model.LikeStatus
import com.ytmusic.remote.data.model.PlaybackSnapshot
import com.ytmusic.remote.data.model.RepeatMode
import com.ytmusic.remote.data.model.StreamSource
import com.ytmusic.remote.data.model.Track
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The REST half of playback: signed stream URLs, the queue the desktop would
 * play next, and the state snapshot used while the control socket is down.
 *
 * Commands (play/pause/seek/...) are *not* here — they travel over the
 * WebSocket, which Task 7 adds. This class deliberately depends on nothing but
 * the HTTP API so it stays testable on a plain JVM and so the socket work can
 * land without touching the REST paths.
 */
@Singleton
class PlaybackRepository @Inject constructor(
    private val api: YTMusicApi,
) {

    /**
     * `expiresIn` is carried through on [StreamSource] but not enforced with a
     * client-side clock: the URL is handed to ExoPlayer immediately and a stale
     * one fails at playback time with the server's own error, which is more
     * informative. [StreamSource.userAgent] must be applied to ExoPlayer's HTTP
     * data source or googlevideo answers 403.
     */
    suspend fun getStreamUrl(videoId: String): Result<StreamSource> = try {
        val response = api.getStreamUrl(videoId)
        Result.success(
            StreamSource(
                videoId = videoId,
                url = response.url,
                userAgent = response.userAgent,
                mimeType = response.mimeType,
                expiresInSeconds = response.expiresIn,
            ),
        )
    } catch (e: Exception) {
        Result.failure(e)
    }

    /**
     * The server's autoplay queue. [videoId] seeds the radio; passing `null`
     * asks for whatever the desktop is currently playing, and [radio] widens the
     * result beyond the current track.
     */
    suspend fun getWatchPlaylist(
        videoId: String? = null,
        radio: Boolean = false,
        limit: Int = 25,
    ): Result<List<Track>> = try {
        Result.success(api.getWatchPlaylist(videoId, radio, limit).tracks.orEmpty().map { it.toTrack() })
    } catch (e: Exception) {
        Result.failure(e)
    }

    /**
     * Normalises the polling payload into the same [PlaybackSnapshot] the socket
     * sends, including its fallbacks: an omitted volume is full volume (a
     * slider stuck at silence looks like a bug), and unknown repeat/like values
     * degrade to `NONE`/`INDIFFERENT` instead of throwing on a newer server.
     */
    suspend fun getPlaybackState(): Result<PlaybackSnapshot> = try {
        val response = api.getPlaybackState()
        val playback = response.playback
        Result.success(
            PlaybackSnapshot(
                track = response.track?.toTrack(),
                isPlaying = playback?.isPlaying ?: false,
                positionMs = playback?.positionMs ?: 0L,
                volume = playback?.volume ?: 1f,
                muted = playback?.muted ?: false,
                shuffle = playback?.shuffle ?: false,
                repeatMode = RepeatMode.fromWire(playback?.repeatMode),
                likeStatus = LikeStatus.fromWire(response.feedback?.likeStatus),
                queue = response.queue?.tracks.orEmpty().map { it.toTrack() },
                currentIndex = response.queue?.currentIndex ?: 0,
            ),
        )
    } catch (e: Exception) {
        Result.failure(e)
    }
}
