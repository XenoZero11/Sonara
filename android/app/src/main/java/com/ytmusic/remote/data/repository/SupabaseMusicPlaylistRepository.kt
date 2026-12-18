package com.ytmusic.remote.data.repository

import com.ytmusic.remote.data.model.Playlist
import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.data.supabase.MusicPlaylistRemoteDataSource
import com.ytmusic.remote.data.supabase.dto.NewPlaylistRow
import com.ytmusic.remote.data.supabase.dto.NewPlaylistTrackRow
import com.ytmusic.remote.data.supabase.safeSupabaseCall
import com.ytmusic.remote.data.supabase.toDomain
import com.ytmusic.remote.domain.auth.SessionManager
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Supabase-backed [MusicPlaylistRepository].
 *
 * Playlist track positions are kept dense (`0..n-1`): removal re-fetches the
 * remaining rows ordered by position and rewrites each position; reordering
 * validates that the requested order is a permutation of the current tracks
 * before any update is written.
 */
@Singleton
class SupabaseMusicPlaylistRepository @Inject constructor(
    private val remote: MusicPlaylistRemoteDataSource,
    private val trackRepository: TrackRepository,
    private val sessionManager: SessionManager,
    private val idGenerator: IdGenerator,
) : MusicPlaylistRepository {

    override suspend fun getPlaylists(): Result<List<Playlist>> {
        val userId = sessionManager.currentUserId() ?: return notSignedIn()
        return safeSupabaseCall {
            val rows = remote.listPlaylists(userId)
            val countsByPlaylistId = remote.listAllPlaylistTracks()
                .groupingBy { it.playlistId }
                .eachCount()
            rows.map { row -> row.toDomain(countsByPlaylistId[row.id] ?: 0) }
        }
    }

    override suspend fun getPlaylistTracks(playlistId: String): Result<List<Track>> {
        sessionManager.currentUserId() ?: return notSignedIn()
        return safeSupabaseCall {
            val rows = remote.listPlaylistTracks(playlistId).sortedBy { it.position }
            val tracksById = trackRepository.getTracks().getOrThrow().associateBy { it.videoId }
            rows.mapNotNull { row -> tracksById[row.trackId] }
        }
    }

    override suspend fun createPlaylist(name: String, description: String?): Result<Playlist> {
        val userId = sessionManager.currentUserId() ?: return notSignedIn()
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) {
            return Result.failure(IllegalArgumentException("Playlist name is required"))
        }
        val normalizedDescription = description?.trim()?.takeIf { it.isNotEmpty() }
        return safeSupabaseCall {
            val playlistId = idGenerator.newId()
            remote.insertPlaylist(
                NewPlaylistRow(
                    id = playlistId,
                    userId = userId,
                    name = trimmedName,
                    description = normalizedDescription,
                ),
            )
            Playlist(
                playlistId = playlistId,
                title = trimmedName,
                description = normalizedDescription,
                thumbnailUrl = null,
                trackCount = 0,
                isOwner = true,
            )
        }
    }

    override suspend fun deletePlaylist(playlistId: String): Result<Unit> {
        val userId = sessionManager.currentUserId() ?: return notSignedIn()
        return safeSupabaseCall {
            remote.deletePlaylist(userId, playlistId)
        }
    }

    override suspend fun addTrack(playlistId: String, trackId: String): Result<Unit> {
        sessionManager.currentUserId() ?: return notSignedIn()
        return safeSupabaseCall {
            val rows = remote.listPlaylistTracks(playlistId)
            if (rows.any { it.trackId == trackId }) {
                return@safeSupabaseCall
            }
            val nextPosition = (rows.maxOfOrNull { it.position } ?: -1) + 1
            remote.insertPlaylistTrack(
                NewPlaylistTrackRow(
                    playlistId = playlistId,
                    trackId = trackId,
                    position = nextPosition,
                ),
            )
        }
    }

    override suspend fun removeTrack(playlistId: String, trackId: String): Result<Unit> {
        sessionManager.currentUserId() ?: return notSignedIn()
        return safeSupabaseCall {
            remote.deletePlaylistTrack(playlistId, trackId)
            val remaining = remote.listPlaylistTracks(playlistId).sortedBy { it.position }
            remaining.forEachIndexed { index, row ->
                remote.updatePlaylistTrackPosition(playlistId, row.trackId, index)
            }
        }
    }

    override suspend fun reorderTracks(
        playlistId: String,
        orderedTrackIds: List<String>,
    ): Result<Unit> {
        sessionManager.currentUserId() ?: return notSignedIn()
        return safeSupabaseCall {
            val rows = remote.listPlaylistTracks(playlistId)
            val currentIds = rows.map { it.trackId }
            if (orderedTrackIds.size != rows.size ||
                orderedTrackIds.toSet() != currentIds.toSet()
            ) {
                throw IllegalArgumentException("Track order does not match playlist tracks")
            }
            orderedTrackIds.forEachIndexed { index, trackId ->
                remote.updatePlaylistTrackPosition(playlistId, trackId, index)
            }
        }
    }

    private fun <T> notSignedIn(): Result<T> =
        Result.failure(IllegalStateException("Not signed in"))
}
