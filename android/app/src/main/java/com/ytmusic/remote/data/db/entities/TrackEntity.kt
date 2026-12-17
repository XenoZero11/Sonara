package com.ytmusic.remote.data.db.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.ytmusic.remote.data.model.Track

/**
 * The offline cache row for a track.
 *
 * The extra columns over the plan's snippet ([thumbnailUrl] nullable and
 * [setVideoId]) are not decoration: playlist rows carry `setVideoId` and the
 * remove/reorder calls cannot be built without it, so dropping it here would
 * force a refetch before any playlist edit. `addedAt` records when the row was
 * written so stale favourites can be aged out later.
 */
@Entity(tableName = "tracks", indices = [Index("videoId", unique = true)])
data class TrackEntity(
    @PrimaryKey val videoId: String,
    val title: String,
    val artist: String,
    val album: String?,
    val durationMs: Long,
    val thumbnailUrl: String? = null,
    val isLiked: Boolean = false,
    val setVideoId: String? = null,
    val addedAt: Long = System.currentTimeMillis(),
)

fun TrackEntity.toDomain(): Track = Track(
    videoId = videoId,
    title = title,
    artist = artist,
    album = album,
    durationMs = durationMs,
    thumbnailUrl = thumbnailUrl,
    isLiked = isLiked,
    setVideoId = setVideoId,
)

fun Track.toEntity(addedAt: Long = System.currentTimeMillis()): TrackEntity = TrackEntity(
    videoId = videoId,
    title = title,
    artist = artist,
    album = album,
    durationMs = durationMs,
    thumbnailUrl = thumbnailUrl,
    isLiked = isLiked,
    setVideoId = setVideoId,
    addedAt = addedAt,
)
