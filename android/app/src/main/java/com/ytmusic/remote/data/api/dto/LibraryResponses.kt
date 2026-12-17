package com.ytmusic.remote.data.api.dto

import com.squareup.moshi.JsonClass

/**
 * Nullable collections on purpose: Moshi's codegen does not honour Kotlin
 * default values for absent JSON keys, so a nullable field degrades to null
 * where a non-null `emptyList()` default would instead be overwritten. Callers
 * use `.orEmpty()`.
 */
@JsonClass(generateAdapter = true)
data class LibraryTracksResponse(
    val tracks: List<TrackDto>? = null,
    val total: Int? = null,
)

@JsonClass(generateAdapter = true)
data class PlaylistsResponse(
    val playlists: List<PlaylistDto>? = null,
)

@JsonClass(generateAdapter = true)
data class PlaylistDto(
    val playlistId: String,
    val title: String,
    val description: String? = null,
    val thumbnails: List<ThumbnailDto>? = null,
    val trackCount: Int? = null,
    val author: String? = null,
    val isOwner: Boolean? = null,
)

@JsonClass(generateAdapter = true)
data class PlaylistDetailResponse(
    val playlistId: String,
    val title: String,
    val tracks: List<TrackDto>? = null,
    val totalTracks: Int? = null,
)
