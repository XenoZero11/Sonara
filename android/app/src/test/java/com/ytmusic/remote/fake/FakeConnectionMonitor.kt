package com.ytmusic.remote.fake

import com.ytmusic.remote.data.model.ConnectionState
import com.ytmusic.remote.domain.ConnectionMonitor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Lets a ViewModel test flip the control socket between online and offline. */
class FakeConnectionMonitor(
    initial: ConnectionState = ConnectionState.Connected,
) : ConnectionMonitor {

    private val _connectionState = MutableStateFlow(initial)
    override val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    fun set(state: ConnectionState) {
        _connectionState.value = state
    }
}
