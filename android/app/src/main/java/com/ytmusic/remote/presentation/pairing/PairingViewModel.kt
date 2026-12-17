package com.ytmusic.remote.presentation.pairing

import com.ytmusic.remote.data.model.ConnectionState
import com.ytmusic.remote.data.prefs.PreferencesManager
import com.ytmusic.remote.domain.PairingSocket
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class PairingUiState(
    val serverInput: String = "",
    val roomInput: String = "",
    val error: String? = null,
)

/**
 * Drives pairing: QR payload or manual host + room, validated, saved, then
 * connected. The screen navigates to Now Playing when [connectionState] is
 * [ConnectionState.Connected].
 */
@HiltViewModel
class PairingViewModel @Inject constructor(
    private val socket: PairingSocket,
    private val prefs: PreferencesManager,
) : ViewModel() {

    val connectionState: StateFlow<ConnectionState> = socket.connectionStateFlow

    private val _uiState = MutableStateFlow(
        PairingUiState(
            serverInput = prefs.serverUrl.orEmpty(),
            roomInput = prefs.roomId.orEmpty(),
        ),
    )
    val uiState: StateFlow<PairingUiState> = _uiState.asStateFlow()

    fun onQrScanned(raw: String) {
        val target = PairingPayloadParser.parseQr(raw)
        if (target == null) {
            _uiState.update { it.copy(error = INVALID_QR) }
            return
        }
        connect(target)
    }

    fun onServerInputChange(value: String) {
        _uiState.update { it.copy(serverInput = value, error = null) }
    }

    fun onRoomInputChange(value: String) {
        _uiState.update { it.copy(roomInput = value, error = null) }
    }

    fun onConnectClick() {
        val state = _uiState.value
        val target = PairingPayloadParser.parseManual(state.serverInput, state.roomInput)
        if (target == null) {
            _uiState.update { it.copy(error = INVALID_MANUAL) }
            return
        }
        connect(target)
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    private fun connect(target: PairingTarget) {
        prefs.saveServerUrl(target.baseUrl)
        prefs.saveRoomId(target.roomId)
        _uiState.update {
            it.copy(
                serverInput = target.baseUrl,
                roomInput = target.roomId,
                error = null,
            )
        }
        socket.connect(target.baseUrl, target.roomId)
    }

    companion object {
        const val INVALID_QR = "That QR code isn't a valid pairing link. Scan the code from the desktop extension, or enter the details manually."
        const val INVALID_MANUAL = "Enter the desktop's address and a room ID like ytm_abc123."
    }
}
