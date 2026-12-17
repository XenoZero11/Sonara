package com.ytmusic.remote.fake

import com.ytmusic.remote.data.model.PlaybackCommand
import com.ytmusic.remote.data.model.PlaybackSnapshot
import com.ytmusic.remote.data.model.QueueState
import com.ytmusic.remote.domain.PlaybackTransport
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Stands in for Task 7's `WebSocketManager`.
 *
 * The socket itself needs a real OkHttp connection, but everything the use cases
 * do with it — forward the command, expose the shared state flow — is plain
 * Kotlin, so this fake proves the delegation and the "socket is down" branch
 * without a server.
 */
class FakePlaybackTransport : PlaybackTransport {

    val sent = mutableListOf<PlaybackCommand>()

    /** Flipped by a test to emulate a closed socket. */
    var connected = true

    private val stateFlow = MutableSharedFlow<PlaybackSnapshot>(replay = 1)
    private val queueFlow = MutableSharedFlow<QueueState>(replay = 1)

    override fun send(command: PlaybackCommand): Result<Unit> =
        if (connected) {
            sent += command
            Result.success(Unit)
        } else {
            Result.failure(IllegalStateException("Socket is not connected"))
        }

    override val state: Flow<PlaybackSnapshot> = stateFlow.asSharedFlow()

    override val queue: Flow<QueueState> = queueFlow.asSharedFlow()

    suspend fun emitState(snapshot: PlaybackSnapshot) {
        stateFlow.emit(snapshot)
    }

    suspend fun emitQueue(queue: QueueState) {
        queueFlow.emit(queue)
    }
}
