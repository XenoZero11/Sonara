package com.ytmusic.remote.data.api.dto

import com.ytmusic.remote.data.model.LikeStatus
import com.ytmusic.remote.data.model.Playlist
import com.ytmusic.remote.data.model.Track

/**
 * Wire → domain mappers.
 *
 * Named `toTrack`/`toPlaylist` rather than `toDomain` on purpose: every
 * repository touches *both* a DTO and a cache entity, and
 * `com.ytmusic.remote.data.db.entities.toDomain` already exists. Two imports of
 * the same simple name are a compile error, so the DTO side gets a name of its
 * own instead of an alias at every call site.
 *
 * Kept separate from the entity mappers as well: `TrackDto.toTrack()` is about
 * tolerating the contract's optional fields, `Track.toEntity()` is about what
 * the cache can store.
 */

/**
 * [isLiked] is a parameter rather than a field read because the same DTO arrives
 * from `/api/library/liked-songs` (every row is liked, even though the payload
 * often omits `likeStatus`) and from `/api/search` (where the field is the only
 * signal).
 */
fun TrackDto.toTrack(isLiked: Boolean = LikeStatus.fromWire(likeStatus) == LikeStatus.LIKE): Track =
    Track(
        videoId = videoId,
        title = title,
        // Collaborations send several artists; the list row shows one string.
        artist = artists?.joinToString(", ") { it.name }.orEmpty(),
        album = album?.name,
        durationMs = durationMillis(),
        thumbnailUrl = largestThumbnail(thumbnails),
        isLiked = isLiked,
        setVideoId = setVideoId,
    )

fun PlaylistDto.toPlaylist(): Playlist = Playlist(
    playlistId = playlistId,
    title = title,
    description = description,
    thumbnailUrl = largestThumbnail(thumbnails),
    trackCount = trackCount ?: 0,
    isOwner = isOwner ?: false,
)

/**
 * The largest thumbnail is the one worth showing and caching; the contract sends
 * them smallest-first, so taking the first would blur the row's artwork.
 */
internal fun largestThumbnail(thumbnails: List<ThumbnailDto>?): String? =
    thumbnails?.maxByOrNull { (it.width ?: 0).toLong() * (it.height ?: 0) }?.url
        ?: thumbnails?.firstOrNull()?.url

/**
 * Payloads disagree on how they spell a length: the extension's STATE snapshot
 * sends `durationMs`, search results send `durationSeconds`, and playlist rows
 * send `duration` (`"3:32"`). All three are read; an absent duration is 0 and
 * the UI renders `0:00` rather than pretending a length it does not know.
 */
private fun TrackDto.durationMillis(): Long = when {
    durationMs != null -> durationMs
    durationSeconds != null -> durationSeconds.toLong() * 1_000L
    duration != null -> parseClock(duration)
    else -> 0L
}

private fun parseClock(clock: String): Long {
    val parts = clock.split(':')
    val (hours, minutes, seconds) = when (parts.size) {
        3 -> Triple(parts[0].toIntOrNull() ?: 0, parts[1].toIntOrNull() ?: 0, parts[2].toIntOrNull() ?: 0)
        2 -> Triple(0, parts[0].toIntOrNull() ?: 0, parts[1].toIntOrNull() ?: 0)
        else -> Triple(0, 0, 0)
    }
    return ((hours * 3_600L) + (minutes * 60L) + seconds) * 1_000L
}
