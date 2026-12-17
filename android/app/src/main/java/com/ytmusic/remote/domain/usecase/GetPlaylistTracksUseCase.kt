package com.ytmusic.remote.domain.usecase

import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.data.repository.PlaylistRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * The rows of one playlist.
 *
 * These rows carry `setVideoId`, which is what remove and reorder send, so the
 * detail screen has to load them through here rather than reusing a search
 * result list.
 */
class GetPlaylistTracksUseCase @Inject constructor(
    private val repository: PlaylistRepository,
) {

    operator fun invoke(playlistId: String): Flow<Result<List<Track>>> =
        flow { emit(repository.getPlaylistTracks(playlistId)) }
}
