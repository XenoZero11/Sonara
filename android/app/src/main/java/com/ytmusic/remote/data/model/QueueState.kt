package com.ytmusic.remote.data.model

/**
 * The queue as the socket's `QUEUE_UPDATE` describes it.
 *
 * Kept apart from [PlaybackSnapshot] because the queue arrives on its own event,
 * far more often than the full snapshot: reordering the queue must not force the
 * now-playing bar to re-render its track, position and volume.
 */
data class QueueState(
    val tracks: List<Track> = emptyList(),
    val currentIndex: Int = 0,
) {
    val currentTrack: Track? get() = tracks.getOrNull(currentIndex)
}
