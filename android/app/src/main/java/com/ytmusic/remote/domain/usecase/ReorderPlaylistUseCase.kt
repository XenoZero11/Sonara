package com.ytmusic.remote.domain.usecase

import com.ytmusic.remote.data.model.TrackMove
import com.ytmusic.remote.data.repository.PlaylistRepository
import javax.inject.Inject

/**
 * Moves rows inside a playlist.
 *
 * A drag-and-drop produces the whole new order, so the caller sends every move
 * (each one addressed by `setVideoId` + its new index) in a single request.
 */
class ReorderPlaylistUseCase @Inject constructor(
    private val repository: PlaylistRepository,
) {

    suspend operator fun invoke(playlistId: String, moves: List<TrackMove>): Result<Unit> =
        repository.reorderTracks(playlistId = playlistId, moves = moves)
}
