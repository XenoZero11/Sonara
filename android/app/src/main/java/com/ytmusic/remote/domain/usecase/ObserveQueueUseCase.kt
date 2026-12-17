package com.ytmusic.remote.domain.usecase

import com.ytmusic.remote.data.model.QueueState
import com.ytmusic.remote.domain.PlaybackTransport
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

/**
 * The queue, on its own event.
 *
 * Separate from [ObservePlaybackStateUseCase] so a queue reshuffle does not make
 * the now-playing bar rebuild its artwork and slider; the queue sheet collects
 * this on its own.
 */
class ObserveQueueUseCase @Inject constructor(
    private val transport: PlaybackTransport,
) {

    operator fun invoke(): Flow<QueueState> = transport.queue
}
