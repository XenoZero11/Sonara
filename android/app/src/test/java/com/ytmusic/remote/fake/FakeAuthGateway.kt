package com.ytmusic.remote.fake

import com.ytmusic.remote.domain.auth.AuthGateway
import com.ytmusic.remote.domain.auth.AuthSession
import com.ytmusic.remote.domain.auth.AuthUser
import kotlinx.coroutines.CompletableDeferred

/**
 * Hand-rolled double for [AuthGateway] — the version catalog has no mocking
 * framework, and these tests want recorded interactions rather than a
 * mocking library. No network access.
 */
class FakeAuthGateway(
    var session: AuthSession? = null,
) : AuthGateway {

    // Defaults so tests can override per-case without touching the network.
    var signInResult: Result<AuthUser> = Result.success(AuthUser(userId = "u1", email = "a@b.com"))
    var signUpResult: Result<AuthUser> = Result.success(AuthUser(userId = "u2", email = "c@d.com"))
    var signOutResult: Result<Unit> = Result.success(Unit)

    // Optional hooks for `currentSession()`: a suspension gate to hold the call
    // in flight and a throwable to simulate an unexpected failure.
    var currentSessionGate: CompletableDeferred<Unit>? = null
    var currentSessionThrowable: Throwable? = null

    var currentSessionCalls: Int = 0
        private set
    var signInCalls: Int = 0
        private set
    var signUpCalls: Int = 0
        private set
    var signOutCalls: Int = 0
        private set

    override suspend fun currentSession(): AuthSession? {
        currentSessionCalls++
        currentSessionGate?.await()
        currentSessionThrowable?.let { throw it }
        return session
    }

    override suspend fun signUp(email: String, password: String): Result<AuthUser> {
        signUpCalls++
        return signUpResult
    }

    override suspend fun signIn(email: String, password: String): Result<AuthUser> {
        signInCalls++
        return signInResult
    }

    override suspend fun signOut(): Result<Unit> {
        signOutCalls++
        return signOutResult
    }
}
