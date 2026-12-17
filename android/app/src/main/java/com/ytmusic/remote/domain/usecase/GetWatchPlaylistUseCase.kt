package com.ytmusic.remote.domain.usecase

import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.data.repository.PlaybackRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * The server's autoplay queue.
 *
 * `videoId = null` asks the server what the desktop is currently playing; with a
 * seed it starts a radio around that track. Both shapes come from the same
 * endpoint, so they share one use case instead of two near-identical wrappers.
 */
class GetWatchPlaylistUseCase @Inject constructor(
    private val repository: PlaybackRepository,
) {

    operator fun invoke(
        videoId: String?,
        radio: Boolean,
    ): Flow<Result<List<Track>>> = flow { emit(repository.getWatchPlaylist(videoId, radio)) }
}
