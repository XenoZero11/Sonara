package com.ytmusic.remote.data.ws.messages

import com.ytmusic.remote.data.api.dto.PlaybackDto
import com.ytmusic.remote.data.api.dto.PlaybackStateResponse
import com.ytmusic.remote.data.api.dto.QueueDto

/**
 * An `ERROR` frame's payload.
 *
 * The server's codes include `EXTENSION_OFFLINE` (nothing is listening in the
 * room), `INVALID_REQUEST`, `RATE_LIMITED` and `INTERNAL_ERROR`. Only the
 * first has an obvious next step for the user, so [hint] exists only for it;
 * the rest are shown as the server's own [message].
 */
data class WsError(
    val code: String,
    val message: String,
) {
    val isExtensionOffline: Boolean get() = code == CODE_EXTENSION_OFFLINE

    /**
     * `null` unless the user can act on it. "Open the desktop extension" is
     * the one failure a phone user can fix without guessing.
     */
    val hint: String?
        get() = if (isExtensionOffline) {
            "Open the YouTube Music Remote extension on your desktop and try again."
        } else {
            null
        }

    companion object {
        const val CODE_EXTENSION_OFFLINE = "EXTENSION_OFFLINE"
    }
}

/**
 * A frame the server can send to a mobile client, already parsed and typed.
 *
 * Unknown or malformed frames never become a value (see [WsMessageParser]):
 * a newer server must not be able to crash this one, and the socket has no
 * way to ask for a redelivery.
 */
sealed class WsMessage {

    /** Full state snapshot: sent on connect, on `REQUEST_STATE`, and on changes. */
    data class State(
        val payload: PlaybackStateResponse,
        val requestId: String? = null,
    ) : WsMessage()

    /** A partial playback delta; the server replaces its `playback` object with it. */
    data class PlaybackUpdate(
        val payload: PlaybackDto,
        val requestId: String? = null,
    ) : WsMessage()

    /** A partial queue delta: `currentIndex` and/or `tracks`. */
    data class QueueUpdate(
        val payload: QueueDto,
        val requestId: String? = null,
    ) : WsMessage()

    data class Error(
        val payload: WsError,
        val requestId: String? = null,
    ) : WsMessage()

    data class Pong(
        val timestamp: Long,
        val requestId: String? = null,
    ) : WsMessage()
}
