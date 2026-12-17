package com.ytmusic.remote.data.api.dto

import com.squareup.moshi.JsonClass

/** `GET /api/playback/stream/{videoId}`. */
@JsonClass(generateAdapter = true)
data class StreamUrlResponse(
    val url: String,
    /** Seconds until the signed URL expires; the spec says ~6h. */
    val expiresIn: Int? = null,
    val quality: String? = null,
    val mimeType: String? = null,
    /**
     * The User-Agent the resolver used. googlevideo rejects yt-dlp URLs with
     * 403 unless the request sends the same value, so ExoPlayer must apply it.
     */
    val userAgent: String? = null,
)

/** `GET /api/playback/watch-playlist`. */
@JsonClass(generateAdapter = true)
data class WatchPlaylistResponse(
    val tracks: List<TrackDto>? = null,
)

/** `GET /api/playback/state` — the polling fallback when the socket is down. */
@JsonClass(generateAdapter = true)
data class PlaybackStateResponse(
    val track: TrackDto? = null,
    val playback: PlaybackDto? = null,
    val queue: QueueDto? = null,
    val feedback: FeedbackDto? = null,
)

/** `{ "isPlaying": true, "positionMs": 45000, "volume": 0.8, ... }`. */
@JsonClass(generateAdapter = true)
data class PlaybackDto(
    val isPlaying: Boolean? = null,
    val positionMs: Long? = null,
    val volume: Float? = null,
    val muted: Boolean? = null,
    val shuffle: Boolean? = null,
    /** `NONE` | `ONE` | `ALL`. */
    val repeatMode: String? = null,
)

/** `{ "currentIndex": 0, "tracks": [...] }`. */
@JsonClass(generateAdapter = true)
data class QueueDto(
    val currentIndex: Int? = null,
    val tracks: List<TrackDto>? = null,
)

/** `{ "likeStatus": "INDIFFERENT" }`. */
@JsonClass(generateAdapter = true)
data class FeedbackDto(
    /** `LIKE` | `DISLIKE` | `INDIFFERENT`. */
    val likeStatus: String? = null,
)
