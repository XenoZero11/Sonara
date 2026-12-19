package com.ytmusic.remote.fake

import com.ytmusic.remote.domain.auth.AuthState
import com.ytmusic.remote.domain.auth.SessionManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Hand-rolled [SessionManager] for JVM tests. Starts signed out by default;
 * pass an [AuthState.SignedIn] to exercise repositories that require a user.
 */
class FakeSessionManager(
    initialState: AuthState = AuthState.SignedOut,
) : SessionManager {

    private val state = MutableStateFlow(initialState)
    override val authState: StateFlow<AuthState> = state

    var initializeResult: Result<Unit> = Result.success(Unit)
    var signInResult: Result<Unit> = Result.success(Unit)
    var signUpResult: Result<Unit> = Result.success(Unit)
    var signOutResult: Result<Unit> = Result.success(Unit)

    /** Optional suspension gates so tests can exercise in-flight states. */
    var initializeGate: CompletableDeferred<Unit>? = null
    var signInGate: CompletableDeferred<Unit>? = null
    var signUpGate: CompletableDeferred<Unit>? = null
    var signOutGate: CompletableDeferred<Unit>? = null

    var initializeCalls: Int = 0
        private set
    var signInCalls: MutableList<Pair<String, String>> = mutableListOf()
        private set
    var signUpCalls: MutableList<Pair<String, String>> = mutableListOf()
        private set
    var signOutCalls: Int = 0
        private set

    fun setAuthState(newState: AuthState) {
        state.value = newState
    }

    override fun currentUserId(): String? = (state.value as? AuthState.SignedIn)?.userId

    override suspend fun initialize() {
        initializeCalls++
        initializeGate?.await()
        initializeResult.getOrThrow()
    }

    override suspend fun signIn(email: String, password: String): Result<Unit> {
        signInCalls += email to password
        signInGate?.await()
        return signInResult
    }

    override suspend fun signUp(email: String, password: String): Result<Unit> {
        signUpCalls += email to password
        signUpGate?.await()
        return signUpResult
    }

    override suspend fun signOut(): Result<Unit> {
        signOutCalls++
        signOutGate?.await()
        return signOutResult
    }
}
