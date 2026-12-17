package com.ytmusic.remote.data.repository

import com.ytmusic.remote.data.api.YTMusicApi
import com.ytmusic.remote.data.api.dto.AddTracksRequest
import com.ytmusic.remote.data.api.dto.CreatePlaylistRequest
import com.ytmusic.remote.data.api.dto.RemoveTracksRequest
import com.ytmusic.remote.data.api.dto.ReorderRequest
import com.ytmusic.remote.data.api.dto.TrackMove as TrackMoveDto
import com.ytmusic.remote.data.api.dto.UnitResponse
import com.ytmusic.remote.data.api.dto.toTrack
import com.ytmusic.remote.data.db.dao.PlaylistDao
import com.ytmusic.remote.data.db.dao.TrackDao
import com.ytmusic.remote.data.db.entities.PlaylistEntity
import com.ytmusic.remote.data.db.entities.toEntity
import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.data.model.TrackMove
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Playlist reads and edits.
 *
 * Track rows are cached on read because the edits that follow — remove, reorder
 * — address them by `setVideoId`, which only the server sends. Without the
 * cache every edit would need a fresh round trip before it could be built.
 *
 * The write endpoints answer `{success: boolean}` rather than an error status
 * for some refusals, so a `success = false` body is turned into a failure here;
 * otherwise the UI would report an edit that the desktop ignored.
 */
@Singleton
class PlaylistRepository @Inject constructor(
    private val api: YTMusicApi,
    private val trackDao: TrackDao,
    private val playlistDao: PlaylistDao,
) {

    suspend fun getPlaylistTracks(
        playlistId: String,
        limit: Int = 100,
        page: Int = 1,
    ): Result<List<Track>> = try {
        val tracks = api.getPlaylistTracks(playlistId, limit, page).tracks.orEmpty()
            .map { it.toTrack() }
        trackDao.insertAll(tracks.map { it.toEntity() })
        Result.success(tracks)
    } catch (e: Exception) {
        Result.failure(e)
    }

    /**
     * The new playlist is written to the cache immediately with `trackCount = 0`
     * and `isOwner = true`: the user just created it, and waiting for a library
     * refresh would bounce them back to a list that does not contain their own
     * playlist yet.
     */
    suspend fun createPlaylist(
        title: String,
        description: String? = null,
        privacyStatus: String = PRIVACY_PRIVATE,
        sourcePlaylistId: String? = null,
    ): Result<String> = try {
        val response = api.createPlaylist(
            CreatePlaylistRequest(
                title = title,
                description = description,
                privacyStatus = privacyStatus,
                sourcePlaylistId = sourcePlaylistId,
            ),
        )
        playlistDao.insert(
            PlaylistEntity(
                playlistId = response.playlistId,
                title = response.title,
                description = description,
                thumbnailUrl = null,
                trackCount = 0,
                isOwner = true,
            ),
        )
        Result.success(response.playlistId)
    } catch (e: Exception) {
        Result.failure(e)
    }

    /** [sourcePlaylistId] moves the tracks out of the source instead of copying. */
    suspend fun addTracks(
        playlistId: String,
        videoIds: List<String>,
        sourcePlaylistId: String? = null,
    ): Result<Unit> {
        if (videoIds.isEmpty()) return Result.success(Unit)
        return respond {
            api.addPlaylistTracks(playlistId, AddTracksRequest(videoIds, sourcePlaylistId))
        }
    }

    /** Addressed by `setVideoId`, not `videoId`: one video can appear twice. */
    suspend fun removeTracks(playlistId: String, setVideoIds: List<String>): Result<Unit> {
        if (setVideoIds.isEmpty()) return Result.success(Unit)
        return respond {
            api.removePlaylistTracks(playlistId, RemoveTracksRequest(setVideoIds))
        }
    }

    suspend fun reorderTracks(playlistId: String, moves: List<TrackMove>): Result<Unit> {
        if (moves.isEmpty()) return Result.success(Unit)
        return respond {
            api.reorderPlaylist(
                playlistId,
                ReorderRequest(moves.map { TrackMoveDto(it.setVideoId, it.newIndex) }),
            )
        }
    }

    /**
     * All three edits share the same envelope, so they share the same
     * `success` check: `false` means the server declined without an HTTP error.
     */
    private suspend fun respond(call: suspend () -> UnitResponse): Result<Unit> = try {
        val response = call()
        if (response.success) {
            Result.success(Unit)
        } else {
            Result.failure(IllegalStateException("Server rejected the playlist edit (success=false)"))
        }
    } catch (e: Exception) {
        Result.failure(e)
    }

    private companion object {
        const val PRIVACY_PRIVATE = "PRIVATE"
    }
}
