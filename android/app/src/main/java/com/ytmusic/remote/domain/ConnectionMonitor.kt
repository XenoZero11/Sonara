package com.ytmusic.remote.domain

import com.ytmusic.remote.data.model.ConnectionState
import kotlinx.coroutines.flow.StateFlow

/**
 * Read-only view of the control socket's health for screens that show an
 * "Offline" banner.
 *
 * Separate from [PairingSocket] on purpose: the library only needs to observe,
 * never to open or close the connection, and a narrow interface keeps the
 * ViewModel tests free of a fake socket implementation.
 */
interface ConnectionMonitor {
    val connectionState: StateFlow<ConnectionState>
}
