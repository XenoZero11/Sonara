package com.ytmusic.remote.data.supabase

import com.ytmusic.remote.data.model.Playlist
import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.data.supabase.dto.NewTrackRow
import com.ytmusic.remote.data.supabase.dto.PlaylistRow
import com.ytmusic.remote.data.supabase.dto.TrackRow

/**
 * Maps Supabase rows into the domain models used by the rest of the app.
 *
 * These are pure functions so the row/domain contract can be tested on the
 * JVM without any network or Supabase client.
 */

fun TrackRow.toDomain(isLiked: Boolean, coverUrl: String?): Track = Track(
    videoId = id,
    title = title,
    artist = artist.orEmpty(),
    album = album,
    durationMs = (durationMs ?: 0).toLong().coerceAtLeast(0L),
    thumbnailUrl = coverUrl,
    isLiked = isLiked,
    setVideoId = null,
    audioPath = audioPath,
    coverPath = coverPath,
)

/** Domain result of a just-inserted upload row: unliked and without a signed cover. */
fun NewTrackRow.toDomain(): Track = Track(
    videoId = id,
    title = title,
    artist = artist.orEmpty(),
    album = album,
    durationMs = (durationMs ?: 0).toLong().coerceAtLeast(0L),
    thumbnailUrl = null,
    isLiked = false,
    setVideoId = null,
    audioPath = audioPath,
    coverPath = coverPath,
)

fun PlaylistRow.toDomain(trackCount: Int): Playlist = Playlist(
    playlistId = id,
    title = name,
    description = description,
    thumbnailUrl = null,
    trackCount = trackCount,
    isOwner = true,
)

/**
 * Escapes a user query for use inside a PostgREST `ilike` pattern.
 *
 * Backslash is replaced first so the escapes added for `%` and `_` are not
 * themselves doubled. Callers wrap the result in `%...%`.
 */
fun escapeLikePattern(raw: String): String = raw
    .replace("\\", "\\\\")
    .replace("%", "\\%")
    .replace("_", "\\_")
