package com.ytmusic.remote.data.model

/**
 * The playback snapshot both transports produce.
 *
 * The control socket's `STATE` message and the REST `/api/playback/state`
 * fallback carry the same fields, so they share one shape and one mapper: if
 * the two were modelled separately, the now-playing screen would need two code
 * paths that drift apart the first time the server adds a field.
 *
 * [volume] defaults to 1.0 rather than 0.0: an omitted volume means "we don't
 * know", and a slider stuck at silence looks like a broken app.
 */
data class PlaybackSnapshot(
    val track: Track?,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val volume: Float = 1f,
    val muted: Boolean = false,
    val shuffle: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.NONE,
    val likeStatus: LikeStatus = LikeStatus.INDIFFERENT,
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = 0,
) {
    val hasTrack: Boolean get() = track != null
}

/** The spec's `repeatMode`: `NONE` | `ONE` | `ALL`. */
enum class RepeatMode {
    NONE,
    ONE,
    ALL,
    ;

    companion object {
        /**
         * Unknown values degrade to [NONE] instead of throwing: a new server
         * mode must not take the whole now-playing screen down.
         */
        fun fromWire(value: String?): RepeatMode = when (value?.uppercase()) {
            "ONE" -> ONE
            "ALL" -> ALL
            else -> NONE
        }
    }
}

/** The spec's `feedback.likeStatus`: `LIKE` | `DISLIKE` | `INDIFFERENT`. */
enum class LikeStatus {
    LIKE,
    DISLIKE,
    INDIFFERENT,
    ;

    companion object {
        fun fromWire(value: String?): LikeStatus = when (value?.uppercase()) {
            "LIKE" -> LIKE
            "DISLIKE" -> DISLIKE
            else -> INDIFFERENT
        }
    }
}

/** One row of `PATCH /api/playlists/{playlistId}/reorder`. */
data class TrackMove(
    val setVideoId: String,
    val newIndex: Int,
)
