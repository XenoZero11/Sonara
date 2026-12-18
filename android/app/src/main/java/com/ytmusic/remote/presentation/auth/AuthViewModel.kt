package com.ytmusic.remote.presentation.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ytmusic.remote.domain.auth.SessionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AuthMode { SIGN_IN, SIGN_UP }

data class AuthUiState(
    val mode: AuthMode = AuthMode.SIGN_IN,
    val email: String = "",
    val password: String = "",
    val confirmPassword: String = "",
    val isLoading: Boolean = false,
    val error: String? = null,
)

/**
 * State holder for the login/register screen. Navigation is driven purely by
 * [com.ytmusic.remote.domain.auth.AuthState] observed in `AppRoot`; this
 * ViewModel has no navigation callbacks.
 */
@HiltViewModel
class AuthViewModel @Inject constructor(
    private val sessionManager: SessionManager,
) : ViewModel() {

    private val _uiState = MutableStateFlow(AuthUiState())
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    fun onModeChange(mode: AuthMode) {
        _uiState.update {
            it.copy(mode = mode, confirmPassword = "", error = null)
        }
    }

    fun onEmailChange(value: String) {
        _uiState.update { it.copy(email = value) }
    }

    fun onPasswordChange(value: String) {
        _uiState.update { it.copy(password = value) }
    }

    fun onConfirmPasswordChange(value: String) {
        _uiState.update { it.copy(confirmPassword = value) }
    }

    fun onSubmit() {
        val state = _uiState.value
        if (state.isLoading) return
        val email = state.email.trim()

        val validationError = when {
            email.isEmpty() -> EMAIL_REQUIRED
            state.password.length < MIN_PASSWORD_LENGTH -> PASSWORD_TOO_SHORT
            state.mode == AuthMode.SIGN_UP && state.confirmPassword != state.password ->
                PASSWORDS_DO_NOT_MATCH
            else -> null
        }
        if (validationError != null) {
            _uiState.update { it.copy(error = validationError) }
            return
        }

        _uiState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            val result = when (state.mode) {
                AuthMode.SIGN_IN -> sessionManager.signIn(email, state.password)
                AuthMode.SIGN_UP -> sessionManager.signUp(email, state.password)
            }
            result.fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            error = null,
                            password = "",
                            confirmPassword = "",
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            error = error.message ?: AUTH_FAILED,
                        )
                    }
                },
            )
        }
    }

    fun onErrorDismissed() {
        _uiState.update { it.copy(error = null) }
    }

    companion object {
        private const val MIN_PASSWORD_LENGTH = 6
        const val EMAIL_REQUIRED = "Email is required."
        const val PASSWORD_TOO_SHORT = "Password must be at least 6 characters."
        const val PASSWORDS_DO_NOT_MATCH = "Passwords do not match."
        const val AUTH_FAILED = "Authentication failed."
    }
}
