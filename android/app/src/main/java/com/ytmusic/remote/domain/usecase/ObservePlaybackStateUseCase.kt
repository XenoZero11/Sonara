package com.ytmusic.remote.domain.usecase

import com.ytmusic.remote.data.model.PlaybackSnapshot
import com.ytmusic.remote.domain.PlaybackTransport
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

/**
 * The now-playing state, as pushed by the desktop app.
 *
 * No `Result` wrapper and no mapping: the transport already normalises both
 * sources (socket `STATE` and the REST polling fallback) into one
 * [PlaybackSnapshot], so there is nothing left for this layer to decide. The
 * flow is cold and shared upstream by the transport, which is what lets two
 * screens observe the same socket without opening two connections.
 */
class ObservePlaybackStateUseCase @Inject constructor(
    private val transport: PlaybackTransport,
) {

    operator fun invoke(): Flow<PlaybackSnapshot> = transport.state
}
