package com.ytmusic.remote.presentation.pairing

import com.ytmusic.remote.data.model.ConnectionState
import com.ytmusic.remote.data.prefs.FakePreferencesManager
import com.ytmusic.remote.fake.FakePairingSocket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingViewModelTest {

    private val socket = FakePairingSocket()
    private val prefs = FakePreferencesManager()
    private val vm = PairingViewModel(socket, prefs)

    @Test
    fun `qr parse extracts url and room then saves and connects`() {
        vm.onQrScanned("http://192.168.1.50:8766/#room=ytm_abc123")

        assertEquals("http://192.168.1.50:8766", prefs.serverUrl)
        assertEquals("ytm_abc123", prefs.roomId)
        assertEquals(listOf("http://192.168.1.50:8766" to "ytm_abc123"), socket.connectCalls)
        assertNull(vm.uiState.value.error)
        assertEquals("http://192.168.1.50:8766", vm.uiState.value.serverInput)
        assertEquals("ytm_abc123", vm.uiState.value.roomInput)
    }

    @Test
    fun `invalid qr shows an error and changes nothing`() {
        vm.onQrScanned("http://192.168.1.50:8766/#room=nope")

        assertEquals(PairingViewModel.INVALID_QR, vm.uiState.value.error)
        assertNull(prefs.serverUrl)
        assertNull(prefs.roomId)
        assertTrue(socket.connectCalls.isEmpty())
    }

    @Test
    fun `manual entry normalizes the host and connects`() {
        vm.onServerInputChange("192.168.1.50")
        vm.onRoomInputChange("ytm_abc123")
        vm.onConnectClick()

        assertEquals("http://192.168.1.50:8766", prefs.serverUrl)
        assertEquals("ytm_abc123", prefs.roomId)
        assertEquals(listOf("http://192.168.1.50:8766" to "ytm_abc123"), socket.connectCalls)
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `manual entry with an invalid room keeps the connection closed`() {
        vm.onServerInputChange("192.168.1.50")
        vm.onRoomInputChange("bad")
        vm.onConnectClick()

        assertEquals(PairingViewModel.INVALID_MANUAL, vm.uiState.value.error)
        assertNull(prefs.serverUrl)
        assertTrue(socket.connectCalls.isEmpty())
    }

    @Test
    fun `editing inputs clears a previous error`() {
        vm.onQrScanned("garbage")
        assertNotNull(vm.uiState.value.error)

        vm.onServerInputChange("192.168.1.50")

        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `saved pairing details prefill the form`() {
        val restored = PairingViewModel(
            FakePairingSocket(),
            FakePreferencesManager(serverUrl = "http://10.0.0.2:8766", roomId = "ytm_abc123"),
        )

        assertEquals("http://10.0.0.2:8766", restored.uiState.value.serverInput)
        assertEquals("ytm_abc123", restored.uiState.value.roomInput)
    }

    @Test
    fun `connection state mirrors the socket and connected is observable`() {
        assertEquals(ConnectionState.Disconnected, vm.connectionState.value)

        socket.setConnectionState(ConnectionState.Connecting)
        assertEquals(ConnectionState.Connecting, vm.connectionState.value)

        socket.setConnectionState(ConnectionState.Connected)
        assertEquals(ConnectionState.Connected, vm.connectionState.value)
    }

    @Test
    fun `a second scan replaces the previous pairing`() {
        vm.onQrScanned("http://192.168.1.50:8766/#room=ytm_abc123")
        vm.onQrScanned("http://192.168.1.60:8766/#room=ytm_zzz999")

        assertEquals("http://192.168.1.60:8766", prefs.serverUrl)
        assertEquals("ytm_zzz999", prefs.roomId)
        assertEquals(2, socket.connectCalls.size)
    }
}
