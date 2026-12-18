package com.ytmusic.remote.fake

import com.ytmusic.remote.domain.auth.AuthGateway
import com.ytmusic.remote.domain.auth.AuthSession
import com.ytmusic.remote.domain.auth.AuthUser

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
