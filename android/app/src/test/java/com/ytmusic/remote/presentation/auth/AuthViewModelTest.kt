package com.ytmusic.remote.presentation.auth

import com.ytmusic.remote.fake.FakeSessionManager
import com.ytmusic.remote.util.MainDispatcherRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModelTest {

    @get:Rule
    val mainRule = MainDispatcherRule()

    private val session = FakeSessionManager()

    private fun buildVm() = AuthViewModel(sessionManager = session)

    @Test
    fun `sign in trims email calls session signIn and clears passwords on success`() = runTest {
        val vm = buildVm()
        vm.onEmailChange("  user@example.com  ")
        vm.onPasswordChange("secret1")

        vm.onSubmit()
        advanceUntilIdle()

        assertEquals(listOf("user@example.com" to "secret1"), session.signInCalls)
        assertTrue(session.signUpCalls.isEmpty())
        val state = vm.uiState.value
        assertEquals("", state.password)
        assertEquals("", state.confirmPassword)
        assertFalse(state.isLoading)
        assertNull(state.error)
        assertEquals(AuthMode.SIGN_IN, state.mode)
    }

    @Test
    fun `sign up calls session signUp and clears passwords on success`() = runTest {
        val vm = buildVm()
        vm.onModeChange(AuthMode.SIGN_UP)
        vm.onEmailChange("  new@example.com ")
        vm.onPasswordChange("secret1")
        vm.onConfirmPasswordChange("secret1")

        vm.onSubmit()
        advanceUntilIdle()

        assertEquals(listOf("new@example.com" to "secret1"), session.signUpCalls)
        assertTrue(session.signInCalls.isEmpty())
        val state = vm.uiState.value
        assertEquals("", state.password)
        assertEquals("", state.confirmPassword)
        assertFalse(state.isLoading)
        assertNull(state.error)
    }

    @Test
    fun `empty email fails validation without calling session manager`() = runTest {
        val vm = buildVm()
        vm.onEmailChange("   ")
        vm.onPasswordChange("secret1")

        vm.onSubmit()
        advanceUntilIdle()

        assertEquals("Email is required.", vm.uiState.value.error)
        assertTrue(session.signInCalls.isEmpty())
        assertTrue(session.signUpCalls.isEmpty())
        assertFalse(vm.uiState.value.isLoading)
    }

    @Test
    fun `short password fails validation without calling session manager`() = runTest {
        val vm = buildVm()
        vm.onEmailChange("user@example.com")
        vm.onPasswordChange("12345")

        vm.onSubmit()
        advanceUntilIdle()

        assertEquals("Password must be at least 6 characters.", vm.uiState.value.error)
        assertTrue(session.signInCalls.isEmpty())
        assertFalse(vm.uiState.value.isLoading)
    }

    @Test
    fun `validation follows email then password then confirmation order`() = runTest {
        val vm = buildVm()
        vm.onModeChange(AuthMode.SIGN_UP)

        vm.onEmailChange("")
        vm.onPasswordChange("123")
        vm.onConfirmPasswordChange("456")
        vm.onSubmit()
        assertEquals("Email is required.", vm.uiState.value.error)

        vm.onEmailChange("user@example.com")
        vm.onSubmit()
        assertEquals("Password must be at least 6 characters.", vm.uiState.value.error)

        vm.onPasswordChange("secret1")
        vm.onSubmit()
        assertEquals("Passwords do not match.", vm.uiState.value.error)

        assertTrue(session.signInCalls.isEmpty())
        assertTrue(session.signUpCalls.isEmpty())
    }

    @Test
    fun `sign up with mismatched confirmation does not call session manager`() = runTest {
        val vm = buildVm()
        vm.onModeChange(AuthMode.SIGN_UP)
        vm.onEmailChange("user@example.com")
        vm.onPasswordChange("secret1")
        vm.onConfirmPasswordChange("secret2")

        vm.onSubmit()
        advanceUntilIdle()

        assertEquals("Passwords do not match.", vm.uiState.value.error)
        assertTrue(session.signUpCalls.isEmpty())
        assertFalse(vm.uiState.value.isLoading)
    }

    @Test
    fun `failure shows exception message and clears loading`() = runTest {
        session.signInResult = Result.failure(IllegalStateException("Invalid credentials"))
        val vm = buildVm()
        vm.onEmailChange("user@example.com")
        vm.onPasswordChange("secret1")

        vm.onSubmit()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("Invalid credentials", state.error)
        assertFalse(state.isLoading)
        assertEquals("secret1", state.password)
    }

    @Test
    fun `failure without message falls back to generic error`() = runTest {
        session.signUpResult = Result.failure(RuntimeException())
        val vm = buildVm()
        vm.onModeChange(AuthMode.SIGN_UP)
        vm.onEmailChange("user@example.com")
        vm.onPasswordChange("secret1")
        vm.onConfirmPasswordChange("secret1")

        vm.onSubmit()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("Authentication failed.", state.error)
        assertFalse(state.isLoading)
    }

    @Test
    fun `second submit while in flight is ignored`() = runTest {
        val gate = CompletableDeferred<Unit>()
        session.signInGate = gate
        val vm = buildVm()
        vm.onEmailChange("user@example.com")
        vm.onPasswordChange("secret1")

        vm.onSubmit()
        vm.onSubmit()
        advanceUntilIdle()

        assertEquals(1, session.signInCalls.size)
        assertTrue(vm.uiState.value.isLoading)

        gate.complete(Unit)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(1, session.signInCalls.size)
        assertFalse(state.isLoading)
        assertNull(state.error)
        assertEquals("", state.password)
    }

    @Test
    fun `mode change clears error and confirm password but keeps email`() = runTest {
        val vm = buildVm()
        vm.onEmailChange("user@example.com")
        vm.onPasswordChange("123")
        vm.onSubmit()
        assertTrue(vm.uiState.value.error != null)

        vm.onModeChange(AuthMode.SIGN_UP)
        vm.onConfirmPasswordChange("secret1")

        vm.onModeChange(AuthMode.SIGN_IN)

        val state = vm.uiState.value
        assertEquals(AuthMode.SIGN_IN, state.mode)
        assertNull(state.error)
        assertEquals("", state.confirmPassword)
        assertEquals("user@example.com", state.email)
    }

    @Test
    fun `dismissing error clears only the error`() = runTest {
        val vm = buildVm()
        vm.onEmailChange("user@example.com")
        vm.onPasswordChange("123")
        vm.onSubmit()
        assertEquals("Password must be at least 6 characters.", vm.uiState.value.error)

        vm.onErrorDismissed()

        val state = vm.uiState.value
        assertNull(state.error)
        assertEquals("user@example.com", state.email)
        assertEquals("123", state.password)
    }
}
