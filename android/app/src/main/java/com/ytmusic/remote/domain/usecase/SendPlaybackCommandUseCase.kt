package com.ytmusic.remote.domain.usecase

import com.ytmusic.remote.data.model.PlaybackCommand
import com.ytmusic.remote.domain.PlaybackTransport
import javax.inject.Inject

/**
 * Sends one command to the desktop app over the control socket.
 *
 * Deliberately not retried or queued here: the socket already reconnects with
 * backoff, and replaying a `SEEK` ten seconds late is worse than dropping it. A
 * failure surfaces as `Result.failure` so the ViewModel can show "not connected"
 * instead of a control that silently does nothing.
 */
class SendPlaybackCommandUseCase @Inject constructor(
    private val transport: PlaybackTransport,
) {

    operator fun invoke(command: PlaybackCommand): Result<Unit> = transport.send(command)
}
