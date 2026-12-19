package com.ytmusic.remote.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ytmusic.remote.data.AppInfo
import com.ytmusic.remote.domain.auth.AuthState
import com.ytmusic.remote.domain.auth.SessionManager
import com.ytmusic.remote.domain.theme.AppTheme
import com.ytmusic.remote.domain.theme.ThemeRepository
import com.ytmusic.remote.playback.PlayerController
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val email: String? = null,
    val appVersion: String = "",
    val theme: AppTheme = AppTheme.DEFAULT,
    val isLoggingOut: Boolean = false,
    val error: String? = null,
)

/**
 * Settings: account info (email), app version, and logging out of Supabase.
 *
 * - [uiState] mirrors the email of the current [AuthState.SignedIn] session so
 *   the screen stays in sync while the session changes.
 * - Logout stops local playback first, then calls [SessionManager.signOut].
 *   Navigation is driven purely by [AuthState] observed in `AppRoot`; this
 *   ViewModel has no navigation callbacks.
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val sessionManager: SessionManager,
    private val playerController: PlayerController,
    appInfo: AppInfo,
    private val themeRepository: ThemeRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        SettingsUiState(
            email = (sessionManager.authState.value as? AuthState.SignedIn)?.email,
            appVersion = appInfo.versionName,
            theme = themeRepository.theme.value,
        ),
    )
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            themeRepository.theme.collect { theme ->
                _uiState.update { it.copy(theme = theme) }
            }
        }
        viewModelScope.launch {
            sessionManager.authState.collect { state ->
                _uiState.update {
                    it.copy(
                        email = when (state) {
                            is AuthState.SignedIn -> state.email
                            AuthState.SignedOut, AuthState.Loading -> null
                        },
                    )
                }
            }
        }
    }

    fun onLogout() {
        if (_uiState.value.isLoggingOut) return
        _uiState.update { it.copy(isLoggingOut = true, error = null) }
        viewModelScope.launch {
            playerController.stop()
            sessionManager.signOut().fold(
                onSuccess = {
                    _uiState.update { it.copy(isLoggingOut = false) }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isLoggingOut = false,
                            error = error.message ?: LOGOUT_FAILED,
                        )
                    }
                },
            )
        }
    }

    fun onThemeSelected(theme: AppTheme) {
        themeRepository.setTheme(theme)
    }

    fun onErrorDismissed() {
        _uiState.update { it.copy(error = null) }
    }

    companion object {
        const val LOGOUT_FAILED = "Could not log out."
    }
}
