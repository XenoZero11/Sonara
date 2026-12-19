package com.ytmusic.remote.presentation.settings

import com.ytmusic.remote.data.AppInfo
import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.domain.auth.AuthState
import com.ytmusic.remote.domain.theme.AppTheme
import com.ytmusic.remote.fake.FakeAudioFocusHandle
import com.ytmusic.remote.fake.FakeHistoryRepository
import com.ytmusic.remote.fake.FakePlaybackEngine
import com.ytmusic.remote.fake.FakeSessionManager
import com.ytmusic.remote.fake.FakeThemeRepository
import com.ytmusic.remote.fake.FakeTrackRepository
import com.ytmusic.remote.playback.AudioFocusManager
import com.ytmusic.remote.playback.ExoPlayerWrapper
import com.ytmusic.remote.playback.PlayerController
import com.ytmusic.remote.presentation.nowplaying.FakePlaybackServiceLauncher
import com.ytmusic.remote.util.MainDispatcherRule
import kotlin.random.Random
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * State and logout behaviour of [SettingsViewModel]. The controller is the real
 * one wired to in-memory fakes; because its application-scope ticker runs
 * forever, tests drive virtual time with `runCurrent()` and never call
 * `advanceUntilIdle()`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    @get:Rule
    val mainRule = MainDispatcherRule()

    private val appInfo = AppInfo("1.2.3")
    private val engine = FakePlaybackEngine()
    private val player = ExoPlayerWrapper(engine)
    private val trackRepository = FakeTrackRepository()
    private val historyRepository = FakeHistoryRepository()
    private val focusHandle = FakeAudioFocusHandle()
    private val audioFocus = AudioFocusManager(focusHandle)
    private val launcher = FakePlaybackServiceLauncher()

    private lateinit var session: FakeSessionManager
    private lateinit var themes: FakeThemeRepository

    private val sampleTrack = Track(
        videoId = "dQw4w9WgXcQ",
        title = "Never Gonna Give You Up",
        artist = "Rick Astley",
        album = "Whenever You Need Somebody",
        durationMs = 212_000L,
    )

    private fun TestScope.newController(): PlayerController = PlayerController(
        player = player,
        trackRepository = trackRepository,
        historyRepository = historyRepository,
        audioFocus = audioFocus,
        serviceLauncher = launcher,
        random = Random(0),
        scope = backgroundScope,
    )

    private fun TestScope.buildVm(
        initialState: AuthState = AuthState.SignedIn("user-1", "user@example.com"),
        initialTheme: AppTheme = AppTheme.DEFAULT,
    ): Pair<PlayerController, SettingsViewModel> {
        session = FakeSessionManager(initialState)
        themes = FakeThemeRepository(initialTheme)
        val controller = newController()
        val viewModel = SettingsViewModel(session, controller, appInfo, themes)
        runCurrent()
        return controller to viewModel
    }

    private suspend fun TestScope.startPlayback(controller: PlayerController) {
        val result = controller.playTrack(sampleTrack)
        assertTrue(result.isSuccess)
        assertNotNull(controller.state.value.track)
        runCurrent()
    }

    @Test
    fun `initial state shows the signed in email and app version`() = runTest {
        val (_, vm) = buildVm()

        val state = vm.uiState.value
        assertEquals("user@example.com", state.email)
        assertEquals("1.2.3", state.appVersion)
        assertFalse(state.isLoggingOut)
        assertNull(state.error)
    }

    @Test
    fun `initial state shows the stored theme and defaults to youtube music`() = runTest {
        val (_, defaultVm) = buildVm()
        assertEquals(AppTheme.YOUTUBE_MUSIC, defaultVm.uiState.value.theme)

        val (_, darkVm) = buildVm(initialTheme = AppTheme.DARK_NO_RED)
        assertEquals(AppTheme.DARK_NO_RED, darkVm.uiState.value.theme)
    }

    @Test
    fun `selecting a theme persists it and updates the state`() = runTest {
        val (_, vm) = buildVm()
        assertEquals(AppTheme.YOUTUBE_MUSIC, vm.uiState.value.theme)

        vm.onThemeSelected(AppTheme.DARK_NO_RED)
        runCurrent()

        assertEquals(listOf(AppTheme.DARK_NO_RED), themes.setCalls)
        assertEquals(AppTheme.DARK_NO_RED, vm.uiState.value.theme)

        vm.onThemeSelected(AppTheme.YOUTUBE_MUSIC)
        runCurrent()

        assertEquals(
            listOf(AppTheme.DARK_NO_RED, AppTheme.YOUTUBE_MUSIC),
            themes.setCalls,
        )
        assertEquals(AppTheme.YOUTUBE_MUSIC, vm.uiState.value.theme)
    }

    @Test
    fun `theme repository changes are reflected in the ui state`() = runTest {
        val (_, vm) = buildVm()

        themes.emit(AppTheme.DARK_NO_RED)
        runCurrent()

        assertEquals(AppTheme.DARK_NO_RED, vm.uiState.value.theme)
        assertEquals("user@example.com", vm.uiState.value.email)
        assertEquals("1.2.3", vm.uiState.value.appVersion)
    }

    @Test
    fun `initial state with a signed out session has no email`() = runTest {
        val (_, vm) = buildVm(AuthState.SignedOut)

        val state = vm.uiState.value
        assertNull(state.email)
        assertEquals("1.2.3", state.appVersion)
        assertFalse(state.isLoggingOut)
        assertNull(state.error)
    }

    @Test
    fun `auth state changes update or clear the email`() = runTest {
        val (_, vm) = buildVm()

        session.setAuthState(AuthState.SignedIn("user-2", "other@example.com"))
        runCurrent()
        assertEquals("other@example.com", vm.uiState.value.email)
        assertEquals("1.2.3", vm.uiState.value.appVersion)

        session.setAuthState(AuthState.SignedOut)
        runCurrent()
        assertNull(vm.uiState.value.email)
        assertEquals("1.2.3", vm.uiState.value.appVersion)

        session.setAuthState(AuthState.SignedIn("user-1", "user@example.com"))
        runCurrent()
        assertEquals("user@example.com", vm.uiState.value.email)

        session.setAuthState(AuthState.Loading)
        runCurrent()
        assertNull(vm.uiState.value.email)
        assertEquals("1.2.3", vm.uiState.value.appVersion)
    }

    @Test
    fun `logout stops playback signs out and clears the logging out flag`() = runTest {
        val (controller, vm) = buildVm()
        startPlayback(controller)

        vm.onLogout()
        runCurrent()

        assertEquals(1, session.signOutCalls)
        assertNull(controller.state.value.track)
        assertTrue(controller.state.value.queue.isEmpty())
        assertEquals(1, engine.stopCalls)
        assertEquals(1, launcher.stops)
        assertFalse(audioFocus.hasFocus)
        assertFalse(vm.uiState.value.isLoggingOut)
        assertNull(vm.uiState.value.error)
        assertEquals("user@example.com", vm.uiState.value.email)
    }

    @Test
    fun `logout stops the player before sign out completes`() = runTest {
        val (controller, vm) = buildVm()
        startPlayback(controller)
        val gate = CompletableDeferred<Unit>()
        session.signOutGate = gate

        vm.onLogout()
        runCurrent()

        assertTrue(vm.uiState.value.isLoggingOut)
        assertNull(vm.uiState.value.error)
        assertEquals(1, session.signOutCalls)
        assertNull(controller.state.value.track)
        assertEquals(1, engine.stopCalls)
        assertEquals(1, launcher.stops)

        gate.complete(Unit)
        runCurrent()

        assertFalse(vm.uiState.value.isLoggingOut)
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `logout failure still stops playback and shows the exception message`() = runTest {
        val (controller, vm) = buildVm()
        startPlayback(controller)
        session.signOutResult = Result.failure(IllegalStateException("Network down"))

        vm.onLogout()
        runCurrent()

        assertEquals(1, session.signOutCalls)
        assertNull(controller.state.value.track)
        assertEquals(1, engine.stopCalls)
        assertFalse(vm.uiState.value.isLoggingOut)
        assertEquals("Network down", vm.uiState.value.error)
        assertEquals("user@example.com", vm.uiState.value.email)
    }

    @Test
    fun `logout failure without a message falls back to the generic error`() = runTest {
        val (controller, vm) = buildVm()
        startPlayback(controller)
        session.signOutResult = Result.failure(RuntimeException())

        vm.onLogout()
        runCurrent()

        assertNull(controller.state.value.track)
        assertEquals(1, engine.stopCalls)
        assertFalse(vm.uiState.value.isLoggingOut)
        assertEquals(SettingsViewModel.LOGOUT_FAILED, vm.uiState.value.error)
        assertEquals("Could not log out.", SettingsViewModel.LOGOUT_FAILED)
    }

    @Test
    fun `second logout while in flight is ignored`() = runTest {
        val (controller, vm) = buildVm()
        startPlayback(controller)
        val gate = CompletableDeferred<Unit>()
        session.signOutGate = gate

        vm.onLogout()
        vm.onLogout()
        runCurrent()

        assertTrue(vm.uiState.value.isLoggingOut)
        assertEquals(1, session.signOutCalls)
        assertEquals(1, engine.stopCalls)
        assertNull(controller.state.value.track)

        gate.complete(Unit)
        runCurrent()

        assertEquals(1, session.signOutCalls)
        assertFalse(vm.uiState.value.isLoggingOut)
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `dismissing the error clears it and keeps the rest of the state`() = runTest {
        val (_, vm) = buildVm()
        session.signOutResult = Result.failure(IllegalStateException("Network down"))
        vm.onLogout()
        runCurrent()
        assertEquals("Network down", vm.uiState.value.error)

        vm.onErrorDismissed()

        val state = vm.uiState.value
        assertNull(state.error)
        assertEquals("user@example.com", state.email)
        assertEquals("1.2.3", state.appVersion)
        assertFalse(state.isLoggingOut)
    }

    @Test
    fun `retrying logout clears the previous error while in flight`() = runTest {
        val (_, vm) = buildVm()
        session.signOutResult = Result.failure(IllegalStateException("Network down"))
        vm.onLogout()
        runCurrent()
        assertEquals("Network down", vm.uiState.value.error)

        session.signOutResult = Result.success(Unit)
        val gate = CompletableDeferred<Unit>()
        session.signOutGate = gate
        vm.onLogout()
        runCurrent()

        assertTrue(vm.uiState.value.isLoggingOut)
        assertNull(vm.uiState.value.error)
        assertEquals(2, session.signOutCalls)

        gate.complete(Unit)
        runCurrent()

        assertFalse(vm.uiState.value.isLoggingOut)
        assertNull(vm.uiState.value.error)
    }
}
