package com.ytmusic.remote.data.supabase.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Row shapes for the Supabase tables in `supabase/migrations/0001_init.sql`.
 *
 * `*Row` types mirror what PostgREST returns (including DB-generated columns).
 * `New*Row` types are insert payloads that only carry client-supplied columns,
 * so DB defaults (timestamps, identity id) are never sent as null.
 */

@Serializable
data class TrackRow(
    val id: String,
    @SerialName("user_id") val userId: String,
    val title: String,
    val artist: String? = null,
    val album: String? = null,
    @SerialName("duration_ms") val durationMs: Int? = null,
    @SerialName("audio_path") val audioPath: String,
    @SerialName("cover_path") val coverPath: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
)

@Serializable
data class NewTrackRow(
    val id: String,
    @SerialName("user_id") val userId: String,
    val title: String,
    val artist: String? = null,
    val album: String? = null,
    @SerialName("duration_ms") val durationMs: Int? = null,
    @SerialName("audio_path") val audioPath: String,
    @SerialName("cover_path") val coverPath: String? = null,
)

@Serializable
data class PlaylistRow(
    val id: String,
    @SerialName("user_id") val userId: String,
    val name: String,
    val description: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
)

@Serializable
data class NewPlaylistRow(
    val id: String,
    @SerialName("user_id") val userId: String,
    val name: String,
    val description: String? = null,
)

@Serializable
data class PlaylistTrackRow(
    @SerialName("playlist_id") val playlistId: String,
    @SerialName("track_id") val trackId: String,
    val position: Int,
    @SerialName("added_at") val addedAt: String? = null,
)

@Serializable
data class NewPlaylistTrackRow(
    @SerialName("playlist_id") val playlistId: String,
    @SerialName("track_id") val trackId: String,
    val position: Int,
)

@Serializable
data class LikedSongRow(
    @SerialName("user_id") val userId: String,
    @SerialName("track_id") val trackId: String,
    @SerialName("liked_at") val likedAt: String? = null,
)

@Serializable
data class NewLikedSongRow(
    @SerialName("user_id") val userId: String,
    @SerialName("track_id") val trackId: String,
)

@Serializable
data class PlayHistoryRow(
    val id: Long = 0L,
    @SerialName("user_id") val userId: String,
    @SerialName("track_id") val trackId: String,
    @SerialName("played_at") val playedAt: String,
)

@Serializable
data class NewPlayHistoryRow(
    @SerialName("user_id") val userId: String,
    @SerialName("track_id") val trackId: String,
)
