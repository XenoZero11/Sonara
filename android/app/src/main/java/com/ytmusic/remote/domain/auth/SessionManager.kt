package com.ytmusic.remote.domain.auth

import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Core session manager contract. Implementations (currently
 * [SupabaseSessionManager]) handle state transitions and validation.
 */
interface SessionManager {
    val authState: StateFlow<AuthState>
    fun currentUserId(): String?
    suspend fun initialize()
    suspend fun signIn(email: String, password: String): Result<Unit>
    suspend fun signUp(email: String, password: String): Result<Unit>
    suspend fun signOut(): Result<Unit>
}
