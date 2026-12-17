package com.ytmusic.remote.domain

import com.ytmusic.remote.data.model.PlaybackCommand
import com.ytmusic.remote.data.model.PlaybackSnapshot
import com.ytmusic.remote.data.model.QueueState
import kotlinx.coroutines.flow.Flow

/**
 * The seam between the use-case layer and the control socket.
 *
 * The plan has the three socket-backed use cases depend on `WebSocketManager`
 * directly, but that class is Task 7's deliverable and everything here has to
 * compile and be testable *now*. An interface fixes both problems: the use cases
 * own the policy (what a failure means, which flow carries what) while the
 * transport owns reconnection, framing and JSON, and a fake can stand in for the
 * socket in a plain unit test.
 *
 * Task 7 gives `WebSocketManager` this interface plus the Hilt binding.
 *
 * [send] is not `suspend`: OkHttp enqueues the frame and returns immediately, so
 * a command that cannot be written (socket down) is reported as a `Result`
 * failure rather than by blocking the UI.
 */
interface PlaybackTransport {

    fun send(command: PlaybackCommand): Result<Unit>

    /** The shared snapshot shape: socket `STATE` and `/api/playback/state` agree. */
    val state: Flow<PlaybackSnapshot>

    val queue: Flow<QueueState>
}
