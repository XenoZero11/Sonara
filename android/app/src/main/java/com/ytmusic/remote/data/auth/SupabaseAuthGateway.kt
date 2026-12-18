package com.ytmusic.remote.data.auth

import com.ytmusic.remote.data.supabase.SupabaseClientProvider
import com.ytmusic.remote.data.supabase.safeSupabaseCall
import com.ytmusic.remote.domain.auth.AuthGateway
import com.ytmusic.remote.domain.auth.AuthSession
import com.ytmusic.remote.domain.auth.AuthUser
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [AuthGateway] backed by a real Supabase Auth client.
 *
 * All calls are safe to invoke when Supabase is not configured: they surface
 * a [Result.failure] (or `null` for [currentSession]) with a displayable
 * message instead of throwing, so the auth UI can keep working.
 *
 * [kotlinx.coroutines.CancellationException] is the only exception that
 * propagates out of [safeSupabaseCall]; all other exceptions are wrapped in
 * [Result.failure] with a displayable message.
 */
@Singleton
class SupabaseAuthGateway @Inject constructor(
    private val clientProvider: SupabaseClientProvider,
) : AuthGateway {

    /**
     * Returns the current Supabase session or null.
     *
     * - If Supabase is not configured, returns null (SignedOut state).
     * - Calls `awaitInitialization()` so the session status is resolved
     *   before the session is read.
     * - Any exception from the underlying client is caught and null is
     *   returned, never crashing the auth state machine.
     */
    override suspend fun currentSession(): AuthSession? {
        return try {
            val client = clientProvider.client().getOrNull() ?: return null
            client.auth.awaitInitialization()
            val user = client.auth.currentSessionOrNull()?.user
            if (user != null) {
                AuthSession(
                    userId = user.id,
                    email = user.email.orEmpty()
                )
            } else {
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A failure here means "signed out" for the local state; don't crash.
            null
        }
    }

    /**
     * Signs up a new user with email/password.
     *
     * @return [Result.success] with the created user, or [Result.failure] with
     *   a displayable message when Supabase is not configured or the request
     *   fails.
     */
    override suspend fun signUp(email: String, password: String): Result<AuthUser> {
        return safeSupabaseCall {
            val client = requireClient()

            val userInfo = client.auth.signUpWith(Email) {
                this.email = email
                this.password = password
            }
            if (userInfo == null) {
                throw IllegalStateException(
                    "Sign up did not return a user. Please confirm your email and sign in."
                )
            }
            AuthUser(
                userId = userInfo.id,
                email = userInfo.email ?: email
            )
        }
    }

    /**
     * Signs in an existing user with email/password.
     *
     * @return [Result.success] with the signed-in user, or [Result.failure]
     *   with a displayable message when Supabase is not configured or the
     *   credentials are invalid.
     */
    override suspend fun signIn(email: String, password: String): Result<AuthUser> {
        return safeSupabaseCall {
            val client = requireClient()

            client.auth.signInWith(Email) {
                this.email = email
                this.password = password
            }
            // signInWith returns Unit; after success, read the current user.
            val user = client.auth.currentUserOrNull()
                ?: throw IllegalStateException("Sign in did not produce a user session.")
            AuthUser(
                userId = user.id,
                email = user.email ?: email
            )
        }
    }

    /**
     * Signs the user out of the current Supabase session.
     *
     * If Supabase is not configured, returns [Result.success] so the user can
     * still exit the local SignedIn state.
     */
    override suspend fun signOut(): Result<Unit> {
        val client = clientProvider.client().getOrNull()
            ?: return Result.success(Unit)

        return safeSupabaseCall {
            client.auth.signOut()
        }
    }

    /**
     * Returns the Supabase client, rethrowing the provider's own failure so
     * the "not configured" / malformed-config message has a single source of
     * truth in [SupabaseClientProvider]. The exception is caught by
     * [safeSupabaseCall] and turned into a [Result.failure].
     */
    private fun requireClient(): SupabaseClient =
        clientProvider.client().getOrElse { throw it }
}
