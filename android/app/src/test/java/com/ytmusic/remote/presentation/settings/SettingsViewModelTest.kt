package com.ytmusic.remote.presentation.settings

import com.ytmusic.remote.data.AppInfo
import com.ytmusic.remote.data.db.entities.SearchHistoryEntity
import com.ytmusic.remote.data.model.ConnectionState
import com.ytmusic.remote.data.prefs.FakePreferencesManager
import com.ytmusic.remote.domain.usecase.ClearCacheUseCase
import com.ytmusic.remote.fake.FakePairingSocket
import com.ytmusic.remote.fake.FakePlaylistDao
import com.ytmusic.remote.fake.FakeSearchHistoryDao
import com.ytmusic.remote.fake.FakeTrackDao
import com.ytmusic.remote.presentation.nowplaying.FakePlaybackServiceLauncher
import com.ytmusic.remote.util.MainDispatcherRule
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SettingsViewModelTest {

    @get:Rule
    val mainRule = MainDispatcherRule()

    private val prefs = FakePreferencesManager(
        serverUrl = "http://192.168.1.50:8765",
        roomId = "ytm_abc123",
        cookie = "SID=secret",
    )
    private val socket = FakePairingSocket()
    private val trackDao = FakeTrackDao()
    private val playlistDao = FakePlaylistDao()
    private val historyDao = FakeSearchHistoryDao()
    private val appInfo = AppInfo("1.0.0")
    private val serviceLauncher = FakePlaybackServiceLauncher()

    private fun buildVm(): SettingsViewModel {
        val vm = SettingsViewModel(
            prefs = prefs,
            socket = socket,
            clearCache = ClearCacheUseCase(trackDao, playlistDao, historyDao),
            serviceLauncher = serviceLauncher,
            appInfo = appInfo,
        )
        mainRule.dispatcher.scheduler.advanceUntilIdle()
        return vm
    }

    @Test
    fun `initial state shows the saved server room version and socket state`() {
        socket.setConnectionState(ConnectionState.Connected)

        val vm = buildVm()

        assertEquals("http://192.168.1.50:8765", vm.uiState.value.serverUrlInput)
        assertEquals("http://192.168.1.50:8765", vm.uiState.value.savedServerUrl)
        assertEquals("ytm_abc123", vm.uiState.value.roomId)
        assertEquals("1.0.0", vm.uiState.value.appVersion)
        assertEquals(ConnectionState.Connected, vm.uiState.value.connectionState)
        assertEquals("Connected", vm.uiState.value.connectionLabel)
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `connection state and label follow the socket`() = runTest {
        val vm = buildVm()

        socket.setConnectionState(ConnectionState.Connecting)
        advanceUntilIdle()
        assertEquals(ConnectionState.Connecting, vm.uiState.value.connectionState)
        assertEquals("Connecting…", vm.uiState.value.connectionLabel)

        socket.setConnectionState(ConnectionState.Reconnecting(3))
        advanceUntilIdle()
        assertEquals("Reconnecting… (attempt 3)", vm.uiState.value.connectionLabel)

        socket.setConnectionState(ConnectionState.Disconnected)
        advanceUntilIdle()
        assertEquals(ConnectionState.Disconnected, vm.uiState.value.connectionState)
        assertEquals("Disconnected", vm.uiState.value.connectionLabel)
    }

    @Test
    fun `a bare host is normalized saved and used to reconnect`() = runTest {
        val vm = buildVm()

        vm.onServerUrlChange("192.168.1.60")
        vm.onSaveServerUrl()
        advanceUntilIdle()

        assertEquals("http://192.168.1.60:8765", prefs.serverUrl)
        assertEquals("http://192.168.1.60:8765", vm.uiState.value.serverUrlInput)
        assertEquals("http://192.168.1.60:8765", vm.uiState.value.savedServerUrl)
        assertEquals(listOf("http://192.168.1.60:8765" to "ytm_abc123"), socket.connectCalls)
        assertNotNull(vm.uiState.value.message)
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `an https url keeps its scheme and has no forced port`() = runTest {
        val vm = buildVm()

        vm.onServerUrlChange("https://music.example.com")
        vm.onSaveServerUrl()
        advanceUntilIdle()

        assertEquals("https://music.example.com", prefs.serverUrl)
        assertEquals(
            listOf("https://music.example.com" to "ytm_abc123"),
            socket.connectCalls,
        )
    }

    @Test
    fun `an unparsable server url shows an error and changes nothing`() = runTest {
        val vm = buildVm()

        vm.onServerUrlChange("http://")
        vm.onSaveServerUrl()
        advanceUntilIdle()

        assertEquals(SettingsViewModel.INVALID_SERVER_URL, vm.uiState.value.error)
        assertEquals("http://192.168.1.50:8765", prefs.serverUrl)
        assertTrue(socket.connectCalls.isEmpty())
        assertNull(vm.uiState.value.message)
    }

    @Test
    fun `saving a server url without a paired room refuses to reconnect`() = runTest {
        prefs.roomId = null
        val vm = buildVm()

        vm.onServerUrlChange("192.168.1.60")
        vm.onSaveServerUrl()
        advanceUntilIdle()

        assertEquals(SettingsViewModel.NOT_PAIRED, vm.uiState.value.error)
        assertEquals("http://192.168.1.50:8765", prefs.serverUrl)
        assertTrue(socket.connectCalls.isEmpty())
    }

    @Test
    fun `editing the server url clears a previous error`() = runTest {
        val vm = buildVm()
        vm.onServerUrlChange("http://")
        vm.onSaveServerUrl()
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.error)

        vm.onServerUrlChange("192.168.1.60")

        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `clearing the cache empties tracks playlists and search history`() = runTest {
        kotlinx.coroutines.runBlocking {
            trackDao.insert(
                com.ytmusic.remote.data.db.entities.TrackEntity(
                    videoId = "a", title = "Song A", artist = "Artist", album = null,
                    durationMs = 1000, thumbnailUrl = null, isLiked = true, setVideoId = null,
                ),
            )
            playlistDao.insert(
                com.ytmusic.remote.data.db.entities.PlaylistEntity(
                    playlistId = "PL1", title = "Road Trip", description = null,
                    thumbnailUrl = null, trackCount = 1, isOwner = true,
                ),
            )
            historyDao.insert(SearchHistoryEntity(query = "test", timestamp = 1L))
        }
        val vm = buildVm()

        vm.onClearCache()
        advanceUntilIdle()

        assertTrue(trackDao.rows.isEmpty())
        assertTrue(playlistDao.rows.isEmpty())
        assertTrue(historyDao.rows.isEmpty())
        assertFalse(vm.uiState.value.isClearingCache)
        assertNotNull(vm.uiState.value.message)
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `logout clears the session disconnects and flags logged out once`() = runTest {
        val vm = buildVm()

        vm.onLogout()
        advanceUntilIdle()

        assertNull(prefs.cookie)
        assertNull(prefs.serverUrl)
        assertNull(prefs.roomId)
        assertEquals(1, socket.disconnectCalls)
        assertEquals(1, serviceLauncher.stops)
        assertTrue(vm.uiState.value.isLoggedOut)
        assertNull(vm.uiState.value.roomId)
        assertNull(vm.uiState.value.savedServerUrl)

        vm.onLogoutHandled()
        assertFalse(vm.uiState.value.isLoggedOut)
    }

    @Test
    fun `dismissing an error or a message clears only that field`() = runTest {
        val vm = buildVm()
        vm.onServerUrlChange("http://")
        vm.onSaveServerUrl()
        advanceUntilIdle()
        assertEquals(SettingsViewModel.INVALID_SERVER_URL, vm.uiState.value.error)

        vm.onErrorDismissed()
        assertNull(vm.uiState.value.error)

        vm.onServerUrlChange("192.168.1.60")
        vm.onSaveServerUrl()
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.message)

        vm.onMessageDismissed()
        assertNull(vm.uiState.value.message)
    }
}
