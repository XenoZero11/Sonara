package com.ytmusic.remote.domain.usecase

import com.ytmusic.remote.data.repository.PlaylistRepository
import javax.inject.Inject

/** Adds videos (by `videoId`) to an existing playlist. */
class AddTracksToPlaylistUseCase @Inject constructor(
    private val repository: PlaylistRepository,
) {

    suspend operator fun invoke(playlistId: String, videoIds: List<String>): Result<Unit> =
        repository.addTracks(playlistId = playlistId, videoIds = videoIds)
}
