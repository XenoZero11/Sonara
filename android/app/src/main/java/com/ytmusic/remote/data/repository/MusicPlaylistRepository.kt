package com.ytmusic.remote.data.repository

import com.ytmusic.remote.data.model.Playlist
import com.ytmusic.remote.data.model.Track

/**
 * Playlist operations backed by Supabase Auth and Postgres.
 *
 * All operations require a signed-in user; without one they fail with
 * `IllegalStateException("Not signed in")` and touch neither remote nor
 * track repository.
 */
interface MusicPlaylistRepository {
    suspend fun getPlaylists(): Result<List<Playlist>>
    suspend fun getPlaylistTracks(playlistId: String): Result<List<Track>>
    suspend fun createPlaylist(name: String, description: String?): Result<Playlist>
    suspend fun deletePlaylist(playlistId: String): Result<Unit>
    suspend fun addTrack(playlistId: String, trackId: String): Result<Unit>
    suspend fun removeTrack(playlistId: String, trackId: String): Result<Unit>
    suspend fun reorderTracks(playlistId: String, orderedTrackIds: List<String>): Result<Unit>
}
