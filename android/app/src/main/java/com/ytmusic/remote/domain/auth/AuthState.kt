package com.ytmusic.remote.domain.auth

/**
 * Authentication state following the session status of the user.
 */
sealed interface AuthState {
    data object Loading : AuthState
    data object SignedOut : AuthState
    data class SignedIn(val userId: String, val email: String) : AuthState
}
