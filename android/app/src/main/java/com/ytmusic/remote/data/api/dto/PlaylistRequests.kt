package com.ytmusic.remote.data.api.dto

import com.squareup.moshi.JsonClass

/** `POST /api/playlists`. */
@JsonClass(generateAdapter = true)
data class CreatePlaylistRequest(
    val title: String,
    val description: String? = null,
    /** `PRIVATE` | `PUBLIC` | `UNLISTED`. */
    val privacyStatus: String = "PRIVATE",
    /** Optional: clone an existing playlist's tracks into the new one. */
    val sourcePlaylistId: String? = null,
)

@JsonClass(generateAdapter = true)
data class CreatePlaylistResponse(
    val playlistId: String,
    val title: String,
)

/** `POST /api/playlists/{playlistId}/tracks`. */
@JsonClass(generateAdapter = true)
data class AddTracksRequest(
    val videoIds: List<String>,
    /** Optional: move the tracks out of a source playlist instead of copying. */
    val sourcePlaylistId: String? = null,
)

/** `DELETE /api/playlists/{playlistId}/tracks`. */
@JsonClass(generateAdapter = true)
data class RemoveTracksRequest(
    val setVideoIds: List<String>,
)

/** `PATCH /api/playlists/{playlistId}/reorder`. */
@JsonClass(generateAdapter = true)
data class ReorderRequest(
    val trackMoves: List<TrackMove>,
)

@JsonClass(generateAdapter = true)
data class TrackMove(
    val setVideoId: String,
    val newIndex: Int,
)

/** Shared `{ "success": true }` body of add/remove/reorder. */
@JsonClass(generateAdapter = true)
data class UnitResponse(
    val success: Boolean = false,
)
