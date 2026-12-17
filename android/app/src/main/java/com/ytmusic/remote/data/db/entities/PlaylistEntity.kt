package com.ytmusic.remote.data.db.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.ytmusic.remote.data.model.Playlist

/**
 * The offline cache row for a playlist header. Tracks live in [TrackEntity] and
 * are fetched per playlist on demand, so this table stays one row per playlist.
 * [updatedAt] lets the library screen prefer the cache while a refresh is in
 * flight without ever showing an older copy than the one it already had.
 */
@Entity(tableName = "playlists", indices = [Index("playlistId", unique = true)])
data class PlaylistEntity(
    @PrimaryKey val playlistId: String,
    val title: String,
    val description: String?,
    val thumbnailUrl: String?,
    val trackCount: Int,
    val isOwner: Boolean,
    val updatedAt: Long = System.currentTimeMillis(),
)

fun PlaylistEntity.toDomain(): Playlist = Playlist(
    playlistId = playlistId,
    title = title,
    description = description,
    thumbnailUrl = thumbnailUrl,
    trackCount = trackCount,
    isOwner = isOwner,
)

fun Playlist.toEntity(updatedAt: Long = System.currentTimeMillis()): PlaylistEntity = PlaylistEntity(
    playlistId = playlistId,
    title = title,
    description = description,
    thumbnailUrl = thumbnailUrl,
    trackCount = trackCount,
    isOwner = isOwner,
    updatedAt = updatedAt,
)
