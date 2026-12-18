package com.ytmusic.remote.domain.auth

/**
 * Gateway for authentication operations — pure interface so it can be faked
 * in tests and eventually implemented by [SupabaseAuthGateway] (Task 4).
 */
interface AuthGateway {
    suspend fun currentSession(): AuthSession?
    suspend fun signUp(email: String, password: String): Result<AuthUser>
    suspend fun signIn(email: String, password: String): Result<AuthUser>
    suspend fun signOut(): Result<Unit>
}

data class AuthUser(val userId: String, val email: String)
data class AuthSession(val userId: String, val email: String)
