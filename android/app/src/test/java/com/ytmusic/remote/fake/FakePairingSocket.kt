package com.ytmusic.remote.fake

import com.ytmusic.remote.data.model.ConnectionState
import com.ytmusic.remote.domain.PairingSocket
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Records every connect request; the test drives [connectionStateFlow] by hand. */
class FakePairingSocket : PairingSocket {

    val connectCalls = mutableListOf<Pair<String?, String?>>()
    var disconnectCalls = 0
        private set

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    override val connectionStateFlow: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    override fun connect(baseUrl: String?, roomId: String?) {
        connectCalls += baseUrl to roomId
    }

    override fun disconnect() {
        disconnectCalls++
    }

    fun setConnectionState(state: ConnectionState) {
        _connectionState.value = state
    }
}
