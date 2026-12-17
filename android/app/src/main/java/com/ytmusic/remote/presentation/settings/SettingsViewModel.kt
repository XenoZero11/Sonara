package com.ytmusic.remote.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ytmusic.remote.data.AppInfo
import com.ytmusic.remote.data.model.ConnectionState
import com.ytmusic.remote.data.prefs.PreferencesManager
import com.ytmusic.remote.domain.PairingSocket
import com.ytmusic.remote.domain.usecase.ClearCacheUseCase
import com.ytmusic.remote.playback.PlaybackServiceLauncher
import com.ytmusic.remote.presentation.pairing.PairingPayloadParser
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val serverUrlInput: String = "",
    val savedServerUrl: String? = null,
    val roomId: String? = null,
    val connectionState: ConnectionState = ConnectionState.Disconnected,
    val appVersion: String = "",
    val isClearingCache: Boolean = false,
    /** One-shot flag: the screen returns to pairing and acknowledges it. */
    val isLoggedOut: Boolean = false,
    val error: String? = null,
    val message: String? = null,
) {
    val connectionLabel: String
        get() = when (val state = connectionState) {
            ConnectionState.Connected -> "Connected"
            ConnectionState.Connecting -> "Connecting…"
            is ConnectionState.Reconnecting -> "Reconnecting… (attempt ${state.attempt})"
            ConnectionState.Disconnected -> "Disconnected"
        }
}

/**
 * Settings: connection info and manual server-URL override, clear-cache,
 * logout and about.
 *
 * - The server URL shown normally comes from QR pairing; editing it here
 *   normalizes the address (same parser as manual pairing) and reconnects the
 *   control socket with the saved room id. Room ids are read-only because only
 *   the extension can generate them.
 * - Logout clears the stored cookie and pairing session
 *   ([PreferencesManager.clearSession]) and closes the socket; [isLoggedOut]
 *   tells the navigation layer to return to pairing.
 * - Clear cache only wipes the Room cache; pairing stays.
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val prefs: PreferencesManager,
    private val socket: PairingSocket,
    private val clearCache: ClearCacheUseCase,
    private val serviceLauncher: PlaybackServiceLauncher,
    appInfo: AppInfo,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        SettingsUiState(
            serverUrlInput = prefs.serverUrl.orEmpty(),
            savedServerUrl = prefs.serverUrl,
            roomId = prefs.roomId,
            connectionState = socket.connectionStateFlow.value,
            appVersion = appInfo.versionName,
        ),
    )
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            socket.connectionStateFlow.collect { state ->
                _uiState.update { it.copy(connectionState = state) }
            }
        }
    }

    fun onServerUrlChange(value: String) {
        _uiState.update { it.copy(serverUrlInput = value, error = null) }
    }

    fun onSaveServerUrl() {
        val normalized = PairingPayloadParser.normalizeServerUrl(_uiState.value.serverUrlInput)
        if (normalized == null) {
            _uiState.update { it.copy(error = INVALID_SERVER_URL) }
            return
        }
        val roomId = prefs.roomId ?: _uiState.value.roomId
        if (roomId.isNullOrBlank()) {
            _uiState.update { it.copy(error = NOT_PAIRED) }
            return
        }
        prefs.saveServerUrl(normalized)
        _uiState.update {
            it.copy(
                serverUrlInput = normalized,
                savedServerUrl = normalized,
                error = null,
                message = SAVED_MESSAGE,
            )
        }
        socket.connect(normalized, roomId)
    }

    fun onClearCache() {
        if (_uiState.value.isClearingCache) return
        _uiState.update { it.copy(isClearingCache = true, error = null) }
        viewModelScope.launch {
            runCatching { clearCache() }
                .onSuccess {
                    _uiState.update {
                        it.copy(isClearingCache = false, message = CACHE_CLEARED_MESSAGE)
                    }
                }
                .onFailure {
                    _uiState.update {
                        it.copy(isClearingCache = false, error = CACHE_FAILED)
                    }
                }
        }
    }

    fun onLogout() {
        prefs.clearSession()
        socket.disconnect()
        serviceLauncher.stop()
        _uiState.update {
            it.copy(
                serverUrlInput = "",
                savedServerUrl = null,
                roomId = null,
                isLoggedOut = true,
                error = null,
                message = null,
            )
        }
    }

    fun onLogoutHandled() {
        _uiState.update { it.copy(isLoggedOut = false) }
    }

    fun onErrorDismissed() {
        _uiState.update { it.copy(error = null) }
    }

    fun onMessageDismissed() {
        _uiState.update { it.copy(message = null) }
    }

    companion object {
        const val INVALID_SERVER_URL = "That doesn't look like a server address. Use something like 192.168.1.50 or http://host:8765."
        const val NOT_PAIRED = "Pair with the desktop extension first — there is no room ID saved."
        const val SAVED_MESSAGE = "Server URL saved and reconnecting."
        const val CACHE_CLEARED_MESSAGE = "Cache cleared."
        const val CACHE_FAILED = "Could not clear the cache."
    }
}
