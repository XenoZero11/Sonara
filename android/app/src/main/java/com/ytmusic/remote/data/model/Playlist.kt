package com.ytmusic.remote.data.model

/**
 * A playlist row: library list and detail header share this shape.
 *
 * [isOwner] matters to the UI because only an owned playlist can be edited;
 * the server also rejects track edits on playlists it does not own, so the flag
 * is not a guess but a mirror of `PlaylistDto.isOwner`.
 */
data class Playlist(
    val playlistId: String,
    val title: String,
    val description: String?,
    val thumbnailUrl: String?,
    val trackCount: Int,
    val isOwner: Boolean,
)
