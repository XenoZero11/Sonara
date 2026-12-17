package com.ytmusic.remote.data.ws

import com.ytmusic.remote.data.api.dto.PlaybackStateResponse
import com.ytmusic.remote.data.api.dto.toTrack
import com.ytmusic.remote.data.model.LikeStatus
import com.ytmusic.remote.data.model.PlaybackSnapshot
import com.ytmusic.remote.data.model.RepeatMode

/**
 * Maps a `STATE` payload — or its REST twin from `/api/playback/state` — into
 * the shared snapshot.
 *
 * The fallbacks mirror `PlaybackRepository.getPlaybackState()` exactly: an
 * omitted volume is full volume, an unknown repeat/like value degrades instead
 * of throwing, and an empty snapshot's `currentIndex: -1` is passed through
 * rather than clamped (the UI renders "nothing playing" from it).
 */
internal fun PlaybackStateResponse.toPlaybackSnapshot(): PlaybackSnapshot {
    val currentPlayback = playback
    return PlaybackSnapshot(
        track = track?.toTrack(),
        isPlaying = currentPlayback?.isPlaying ?: false,
        positionMs = currentPlayback?.positionMs ?: 0L,
        volume = currentPlayback?.volume ?: 1f,
        muted = currentPlayback?.muted ?: false,
        shuffle = currentPlayback?.shuffle ?: false,
        repeatMode = RepeatMode.fromWire(currentPlayback?.repeatMode),
        likeStatus = LikeStatus.fromWire(feedback?.likeStatus),
        queue = queue?.tracks.orEmpty().map { it.toTrack() },
        currentIndex = queue?.currentIndex ?: 0,
    )
}
