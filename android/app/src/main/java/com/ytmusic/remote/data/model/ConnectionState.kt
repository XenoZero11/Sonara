package com.ytmusic.remote.data.model

/**
 * Where the control socket stands, as the UI and the pairing screen need it.
 *
 * [Reconnecting] carries the attempt number (1 for the first retry) so a
 * banner can say "Reconnecting… (attempt 2)" without the manager exposing its
 * backoff internals.
 */
sealed class ConnectionState {
    data object Disconnected : ConnectionState()
    data object Connecting : ConnectionState()
    data object Connected : ConnectionState()
    data class Reconnecting(val attempt: Int) : ConnectionState()
}
