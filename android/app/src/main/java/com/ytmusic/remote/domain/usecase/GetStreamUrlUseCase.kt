package com.ytmusic.remote.domain.usecase

import com.ytmusic.remote.data.model.StreamSource
import com.ytmusic.remote.data.repository.PlaybackRepository
import javax.inject.Inject

/**
 * A signed stream (URL + resolver User-Agent) for ExoPlayer.
 *
 * Not a flow: the URL expires (~6h per the spec) and is fetched at the moment
 * playback starts, so caching or observing it would only serve stale links.
 * The `Result` keeps `ApiException`'s `TRACK_UNAVAILABLE` code reachable by the
 * player, which shows "unavailable" instead of a generic error.
 */
class GetStreamUrlUseCase @Inject constructor(
    private val repository: PlaybackRepository,
) {

    suspend operator fun invoke(videoId: String): Result<StreamSource> = repository.getStreamUrl(videoId)
}
