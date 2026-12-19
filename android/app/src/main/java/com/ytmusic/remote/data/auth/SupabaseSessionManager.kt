package com.ytmusic.remote.data.auth

import com.ytmusic.remote.domain.auth.AuthGateway
import com.ytmusic.remote.domain.auth.AuthSession
import com.ytmusic.remote.domain.auth.AuthState
import com.ytmusic.remote.domain.auth.AuthUser
import com.ytmusic.remote.domain.auth.SessionManager
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * [SessionManager] implementation on top of an [AuthGateway].
 *
 * Contract:
 *  - [initialize] is idempotent and serialized: once an attempt succeeds,
 *    `currentSession()` is called at most once and repeated/concurrent calls
 *    are no-ops. A cancelled or failed attempt does not mark the manager as
 *    initialized, so a later call retries.
 *  - [signIn] / [signUp] validate the email (trimmed, non-blank) and the
 *    password (at least 6 characters) *before* touching the gateway.
 *  - A successful sign in/up moves the state to [AuthState.SignedIn]; a failure
 *    returns `Result.failure` and leaves a previous [AuthState.SignedIn] alone.
 *  - [signOut] always calls the gateway and always moves the state to
 *    [AuthState.SignedOut] (local logout always succeeds), while returning the
 *    gateway's original result so the UI can surface a remote error.
 */
@Singleton
class SupabaseSessionManager @Inject constructor(
    private val authGateway: AuthGateway,
) : SessionManager {

    private val _authState = MutableStateFlow<AuthState>(AuthState.SignedOut)
    override val authState: StateFlow<AuthState> = _authState.asStateFlow()

    private val initMutex = Mutex()

    @Volatile
    private var initialized = false

    override suspend fun initialize() {
        if (initialized) return
        initMutex.withLock {
            if (initialized) return
            val session = authGateway.currentSession()
            _authState.value = if (session == null) {
                AuthState.SignedOut
            } else {
                AuthState.SignedIn(userId = session.userId, email = session.email)
            }
            initialized = true
        }
    }

    override suspend fun signIn(email: String, password: String): Result<Unit> {
        val validationError = validate(email, password)
        if (validationError != null) return Result.failure(validationError)

        val result = authGateway.signIn(email.trim(), password)
        result.onSuccess { user -> setSignedIn(user) }
        return result.map { }
    }

    override suspend fun signUp(email: String, password: String): Result<Unit> {
        val validationError = validate(email, password)
        if (validationError != null) return Result.failure(validationError)

        val result = authGateway.signUp(email.trim(), password)
        result.onSuccess { user -> setSignedIn(user) }
        return result.map { }
    }

    override suspend fun signOut(): Result<Unit> {
        val result = authGateway.signOut()
        // Local logout always succeeds, even when the remote call failed.
        _authState.value = AuthState.SignedOut
        return result
    }

    override fun currentUserId(): String? =
        (authState.value as? AuthState.SignedIn)?.userId

    private fun validate(email: String, password: String): IllegalArgumentException? = when {
        email.trim().isBlank() -> IllegalArgumentException("Email is required")
        password.length < MIN_PASSWORD_LENGTH ->
            IllegalArgumentException("Password must be at least $MIN_PASSWORD_LENGTH characters")
        else -> null
    }

    private fun setSignedIn(user: AuthUser) {
        _authState.value = AuthState.SignedIn(userId = user.userId, email = user.email)
    }

    private companion object {
        const val MIN_PASSWORD_LENGTH = 6
    }
}
