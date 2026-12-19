package com.ytmusic.remote.presentation.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.ytmusic.remote.domain.auth.AuthState
import com.ytmusic.remote.domain.auth.SessionManager
import com.ytmusic.remote.presentation.auth.AuthScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Owns the session bootstrap for [AppRoot]: exposes [SessionManager.authState]
 * and asks the session manager to restore any persisted session once per
 * ViewModel instance. `SupabaseSessionManager.initialize()` is idempotent.
 */
@HiltViewModel
class AppRootViewModel @Inject constructor(
    private val sessionManager: SessionManager,
) : ViewModel() {
    val authState: StateFlow<AuthState> = sessionManager.authState

    init {
        viewModelScope.launch { sessionManager.initialize() }
    }
}

/**
 * Auth gate for the whole app: shows a spinner while the session is loading,
 * the login/register form when signed out, and the main navigation graph when
 * signed in.
 */
@Composable
fun AppRoot(
    modifier: Modifier = Modifier,
    viewModel: AppRootViewModel = hiltViewModel(),
) {
    val authState by viewModel.authState.collectAsStateWithLifecycle()

    when (authState) {
        AuthState.Loading -> Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator()
        }
        AuthState.SignedOut -> AuthScreen(modifier = modifier)
        is AuthState.SignedIn -> AppNavHost()
    }
}
