package com.ytmusic.remote.data.supabase

import com.ytmusic.remote.data.supabase.dto.NewLikedSongRow
import com.ytmusic.remote.data.supabase.dto.NewPlayHistoryRow
import com.ytmusic.remote.data.supabase.dto.NewPlaylistRow
import com.ytmusic.remote.data.supabase.dto.NewPlaylistTrackRow
import com.ytmusic.remote.data.supabase.dto.NewTrackRow
import com.ytmusic.remote.data.supabase.dto.PlayHistoryRow
import com.ytmusic.remote.data.supabase.dto.PlaylistRow
import com.ytmusic.remote.data.supabase.dto.PlaylistTrackRow
import com.ytmusic.remote.data.supabase.dto.TrackRow

/**
 * Remote data source contracts for the PostgREST tables.
 *
 * Implementations talk to Supabase and wrap failures in [Result]; repositories
 * (Task 6/7) depend on these interfaces so they can be unit-tested with fakes.
 */
interface TrackRemoteDataSource {
    suspend fun listTracks(userId: String): List<TrackRow>
    suspend fun searchTracks(userId: String, likePattern: String): List<TrackRow>
    suspend fun insertTrack(row: NewTrackRow)
    suspend fun deleteTrack(userId: String, trackId: String)
    suspend fun listLikedSongIds(userId: String): List<String>
    suspend fun insertLikedSong(userId: String, trackId: String)
    suspend fun deleteLikedSong(userId: String, trackId: String)
}

interface MusicPlaylistRemoteDataSource {
    suspend fun listPlaylists(userId: String): List<PlaylistRow>
    suspend fun listAllPlaylistTracks(): List<PlaylistTrackRow>
    suspend fun listPlaylistTracks(playlistId: String): List<PlaylistTrackRow>
    suspend fun insertPlaylist(row: NewPlaylistRow)
    suspend fun deletePlaylist(userId: String, playlistId: String)
    suspend fun insertPlaylistTrack(row: NewPlaylistTrackRow)
    suspend fun deletePlaylistTrack(playlistId: String, trackId: String)
    suspend fun updatePlaylistTrackPosition(playlistId: String, trackId: String, position: Int)
}

interface HistoryRemoteDataSource {
    suspend fun insertPlayHistory(row: NewPlayHistoryRow)
    suspend fun listPlayHistory(userId: String, limit: Int): List<PlayHistoryRow>
}

/** Private bucket names configured by `supabase/migrations/0001_init.sql`. */
object SupabaseBuckets {
    const val AUDIO = "audio"
    const val COVERS = "covers"
}
