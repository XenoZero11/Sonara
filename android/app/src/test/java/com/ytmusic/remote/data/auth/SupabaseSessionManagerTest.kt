package com.ytmusic.remote.data.auth

import com.ytmusic.remote.domain.auth.AuthState
import com.ytmusic.remote.domain.auth.AuthSession
import com.ytmusic.remote.domain.auth.AuthUser
import com.ytmusic.remote.domain.auth.SessionManager
import com.ytmusic.remote.fake.FakeAuthGateway
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [SupabaseSessionManager] with a faked [FakeAuthGateway].
 * No real network access.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SupabaseSessionManagerTest {

    private val fake = FakeAuthGateway()
    private val manager = SupabaseSessionManager(fake) as SessionManager

    @Test
    fun `initialize with session SignedIn`() = runTest {
        // given
        fake.session = AuthSession(userId = "u1", email = "a@b.com")
        // when
        manager.initialize()
        // then
        assertEquals(AuthState.SignedIn(userId = "u1", email = "a@b.com"), manager.authState.value)
        assertEquals("u1", manager.currentUserId())
    }

    @Test
    fun `initialize without session SignedOut`() = runTest {
        // given
        // no session override → FakeAuthGateway returns null
        // when
        manager.initialize()
        // then
        assertEquals(AuthState.SignedOut, manager.authState.value)
        assertNull(manager.currentUserId())
    }

    @Test
    fun `initialize idempotent two calls currentSessionOnce`() = runTest {
        // given
        fake.session = AuthSession(userId = "u1", email = "a@b.com")
        // when
        manager.initialize()
        manager.initialize()
        // then
        assertEquals(1, fake.currentSessionCalls)
        assertEquals(AuthState.SignedIn(userId = "u1", email = "a@b.com"), manager.authState.value)
    }

    @Test
    fun signIn_success_SignedIn() = runTest {
        // given
        fake.signInResult = Result.success(AuthUser(userId = "u1", email = "x@y.com"))
        // when
        val result = manager.signIn(email = "x@y.com", password = "secret")
        // then
        assertTrue(result.isSuccess)
        assertEquals(AuthState.SignedIn(userId = "u1", email = "x@y.com"), manager.authState.value)
        assertEquals("u1", manager.currentUserId())
    }

    @Test
    fun signIn_failure_stateUnchanged() = runTest {
        // given
        fake.signInResult = Result.failure(Exception("invalid credentials"))
        // when
        val result = manager.signIn(email = "bad@com", password = "secret")
        // then
        assertFalse(result.isSuccess)
        // state stays SignedOut (no prior SignedIn to preserve)
        assertEquals(AuthState.SignedOut, manager.authState.value)
        assertNull(manager.currentUserId())
    }

    @Test
    fun signIn_shortPassword_LE6_gatewayNotCalled() = runTest {
        // when
        val result = manager.signIn(email = "a@b.com", password = "ab")
        // then
        assertFalse(result.isSuccess)
        assertEquals(0, fake.signInCalls)
        assertEquals(AuthState.SignedOut, manager.authState.value)
    }

    @Test
    fun signIn_emptyEmail_gatewayNotCalled() = runTest {
        // when
        val result = manager.signIn(email = "", password = "secret")
        // then
        assertFalse(result.isSuccess)
        assertEquals(0, fake.signInCalls)
    }

    @Test
    fun signUp_success_SignedIn() = runTest {
        // given
        fake.signUpResult = Result.success(AuthUser(userId = "u2", email = "new@c.com"))
        // when
        val result = manager.signUp(email = "new@c.com", password = "secret123")
        // then
        assertTrue(result.isSuccess)
        assertEquals(AuthState.SignedIn(userId = "u2", email = "new@c.com"), manager.authState.value)
        assertEquals("u2", manager.currentUserId())
    }

    @Test
    fun signUp_failure_stateUnchanged() = runTest {
        // given
        fake.signUpResult = Result.failure(Exception("email already in use"))
        // when
        val result = manager.signUp(email = "new@c.com", password = "secret123")
        // then
        assertFalse(result.isSuccess)
        // state stays SignedOut
        assertEquals(AuthState.SignedOut, manager.authState.value)
    }

    @Test
    fun signOut_callsGateway_transitionsToSignedOut() = runTest {
        // given
        fake.session = AuthSession(userId = "u1", email = "a@b.com")
        manager.initialize() // sets SignedIn
        // when
        val result = manager.signOut()
        // then
        assertEquals(AuthState.SignedOut, manager.authState.value)
        // signOut always calls gateway and always transitions state to SignedOut
        assertEquals(1, fake.signOutCalls)
        // result should be original gateway result (success in this case)
        assertTrue(result.isSuccess)
    }

    @Test
    fun signOut_gatewayFailure_stillSignedOut() = runTest {
        // given
        fake.session = AuthSession(userId = "u1", email = "a@b.com")
        fake.signOutResult = Result.failure(Exception("network error"))
        manager.initialize() // sets SignedIn
        // when
        val result = manager.signOut()
        // then
        // state becomes SignedOut regardless of gateway failure
        assertEquals(AuthState.SignedOut, manager.authState.value)
        // result reflects the gateway failure
        assertFalse(result.isSuccess)
    }

    @Test
    fun currentUserId_null_when_SignedOut() = runTest {
        // when
        // already SignedOut from initialize without session
        // then
        assertNull(manager.currentUserId())
    }

    @Test
    fun `initialize cancelled during currentSession remains retryable`() = runTest {
        // given
        fake.session = AuthSession(userId = "u1", email = "a@b.com")
        fake.currentSessionGate = CompletableDeferred()
        // when
        val first = launch { manager.initialize() }
        runCurrent()
        assertEquals(1, fake.currentSessionCalls)
        first.cancel()
        runCurrent()
        // then: the cancelled attempt leaves state uninitialized/SignedOut
        assertEquals(AuthState.SignedOut, manager.authState.value)
        // and a subsequent call retries and applies the session
        fake.currentSessionGate = null
        manager.initialize()
        assertEquals(2, fake.currentSessionCalls)
        assertEquals(AuthState.SignedIn(userId = "u1", email = "a@b.com"), manager.authState.value)
    }

    @Test
    fun `initialize failure during currentSession remains retryable`() = runTest {
        // given
        fake.session = AuthSession(userId = "u1", email = "a@b.com")
        fake.currentSessionThrowable = IllegalStateException("storage failure")
        // when
        val failed = runCatching { manager.initialize() }
        // then: the failure is not swallowed, state stays SignedOut
        assertTrue(failed.isFailure)
        assertEquals(AuthState.SignedOut, manager.authState.value)
        // and a subsequent call retries and applies the session
        fake.currentSessionThrowable = null
        manager.initialize()
        assertEquals(2, fake.currentSessionCalls)
        assertEquals(AuthState.SignedIn(userId = "u1", email = "a@b.com"), manager.authState.value)
    }

    @Test
    fun `initialize concurrent calls serialized currentSessionOnce`() = runTest {
        // given
        fake.session = AuthSession(userId = "u1", email = "a@b.com")
        val gate = CompletableDeferred<Unit>()
        fake.currentSessionGate = gate
        // when
        val first = launch { manager.initialize() }
        val second = launch { manager.initialize() }
        runCurrent()
        // the second call waits behind the in-flight first call
        assertEquals(1, fake.currentSessionCalls)
        assertFalse(second.isCompleted)
        gate.complete(Unit)
        first.join()
        second.join()
        // then
        assertEquals(1, fake.currentSessionCalls)
        assertEquals(AuthState.SignedIn(userId = "u1", email = "a@b.com"), manager.authState.value)
    }
}
