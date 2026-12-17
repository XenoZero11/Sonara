package com.ytmusic.remote.domain

import com.ytmusic.remote.data.model.ConnectionState
import kotlinx.coroutines.flow.StateFlow

/**
 * Where the pairing UI may send a pairing attempt.
 *
 * `WebSocketManager` implements this; tests use [com.ytmusic.remote.fake.FakePairingSocket]
 * so the ViewModel's save-then-connect ordering is observable without a server.
 */
interface PairingSocket {
    val connectionStateFlow: StateFlow<ConnectionState>
    fun connect(baseUrl: String? = null, roomId: String? = null)
    fun disconnect()
}
