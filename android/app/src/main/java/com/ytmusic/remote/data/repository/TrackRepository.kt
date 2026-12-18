package com.ytmusic.remote.data.repository

import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.data.model.UploadTrackInput

/**
 * Track library operations backed by Supabase Auth, Postgres and Storage.
 *
 * All operations require a signed-in user; without one they fail with
 * `IllegalStateException("Not signed in")` and touch neither remote nor storage.
 */
interface TrackRepository {
    suspend fun getTracks(): Result<List<Track>>
    suspend fun searchTracks(query: String): Result<List<Track>>
    suspend fun uploadTrack(input: UploadTrackInput): Result<Track>
    suspend fun deleteTrack(track: Track): Result<Unit>
    suspend fun getSignedAudioUrl(track: Track): Result<String>
    suspend fun getLikedTracks(): Result<List<Track>>
    suspend fun setLiked(trackId: String, liked: Boolean): Result<Unit>
}
