package com.ytmusic.remote.domain.usecase

import com.ytmusic.remote.data.repository.PlaylistRepository
import javax.inject.Inject

/**
 * Removes rows from a playlist.
 *
 * Takes `setVideoId`s, not `videoId`s: the same video can be in a playlist twice
 * and only the server-assigned row id says which copy to drop.
 */
class RemoveTracksFromPlaylistUseCase @Inject constructor(
    private val repository: PlaylistRepository,
) {

    suspend operator fun invoke(playlistId: String, setVideoIds: List<String>): Result<Unit> =
        repository.removeTracks(playlistId = playlistId, setVideoIds = setVideoIds)
}
