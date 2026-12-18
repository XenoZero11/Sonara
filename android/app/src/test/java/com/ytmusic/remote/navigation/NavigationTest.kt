package com.ytmusic.remote.navigation

import com.ytmusic.remote.data.model.ConnectionState
import com.ytmusic.remote.presentation.common.AppNavigation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Navigation decisions as plain functions.
 *
 * The plan's example test drove a real `NavController` inside `MainActivity`
 * with `launchFragment`, which needs an instrumented device/Robolectric. The
 * routing rules themselves (which destinations exist, where pairing and logout
 * land, how a playlist id travels through the route, which tab is highlighted,
 * whether the bottom bar is visible) are pure Kotlin and are verified here;
 * the Compose wiring in [AppNavigation] is compiled and checked by hand only.
 */
class NavigationTest {

    @Test
    fun `pairing is the start destination and the graph declares all six routes`() {
        assertEquals("pairing", AppNavigation.START_DESTINATION)
        assertEquals("pairing", AppNavigation.PAIRING)
        assertEquals("nowplaying", AppNavigation.NOW_PLAYING)
        assertEquals("search", AppNavigation.SEARCH)
        assertEquals("library", AppNavigation.LIBRARY)
        assertEquals("playlist_detail/{playlistId}", AppNavigation.PLAYLIST_DETAIL)
        assertEquals("settings", AppNavigation.SETTINGS)
        assertEquals(
            setOf(
                AppNavigation.PAIRING,
                AppNavigation.NOW_PLAYING,
                AppNavigation.SEARCH,
                AppNavigation.LIBRARY,
                AppNavigation.PLAYLIST_DETAIL,
                AppNavigation.SETTINGS,
            ),
            AppNavigation.allRoutes,
        )
    }

    @Test
    fun `pairing navigates to now playing once the socket is connected`() {
        assertEquals("nowplaying", AppNavigation.routeAfterConnect())
        assertTrue(AppNavigation.shouldNavigateToNowPlaying(ConnectionState.Connected))
    }

    @Test
    fun `pairing does not navigate while connecting reconnecting or disconnected`() {
        assertFalse(AppNavigation.shouldNavigateToNowPlaying(ConnectionState.Connecting))
        assertFalse(AppNavigation.shouldNavigateToNowPlaying(ConnectionState.Reconnecting(1)))
        assertFalse(AppNavigation.shouldNavigateToNowPlaying(ConnectionState.Disconnected))
    }

    @Test
    fun `logout returns to pairing`() {
        assertEquals("pairing", AppNavigation.routeAfterLogout())
        assertTrue(AppNavigation.shouldNavigateToPairing(isLoggedOut = true))
        assertFalse(AppNavigation.shouldNavigateToPairing(isLoggedOut = false))
    }

    @Test
    fun `auto connect only when both a server url and a room id were saved`() {
        assertTrue(AppNavigation.shouldAutoConnect("http://192.168.1.50:8766", "ytm_abc123"))
        assertFalse(AppNavigation.shouldAutoConnect(null, "ytm_abc123"))
        assertFalse(AppNavigation.shouldAutoConnect("http://192.168.1.50:8766", null))
        assertFalse(AppNavigation.shouldAutoConnect("  ", "ytm_abc123"))
        assertFalse(AppNavigation.shouldAutoConnect("http://192.168.1.50:8766", ""))
    }

    @Test
    fun `playlist detail route carries the id and round trips`() {
        assertEquals("playlist_detail/PL123", AppNavigation.playlistDetailRoute("PL123"))
        assertEquals("PL123", AppNavigation.playlistIdFromRoute("playlist_detail/PL123"))
        assertEquals("LM", AppNavigation.playlistIdFromRoute("playlist_detail/LM"))
    }

    @Test
    fun `playlist ids with slashes and spaces are escaped in the route`() {
        val id = "PL/a b+c?d"
        val route = AppNavigation.playlistDetailRoute(id)
        assertFalse(route.substringAfter("playlist_detail/").contains('/'))
        assertEquals(id, AppNavigation.playlistIdFromRoute(route))
    }

    @Test
    fun `playlist id is null for the pattern route or unrelated routes`() {
        assertNull(AppNavigation.playlistIdFromRoute(AppNavigation.PLAYLIST_DETAIL))
        assertNull(AppNavigation.playlistIdFromRoute(AppNavigation.LIBRARY))
        assertNull(AppNavigation.playlistIdFromRoute("playlist_detail/"))
        assertNull(AppNavigation.playlistIdFromRoute(null))
    }

    @Test
    fun `bottom bar items are the four top level tabs`() {
        assertEquals(
            listOf("nowplaying", "search", "library", "settings"),
            AppNavigation.topLevelRoutes,
        )
    }

    @Test
    fun `bottom bar is shown on top level screens and playlist detail but not pairing`() {
        assertTrue(AppNavigation.showBottomBar(AppNavigation.NOW_PLAYING))
        assertTrue(AppNavigation.showBottomBar(AppNavigation.SEARCH))
        assertTrue(AppNavigation.showBottomBar(AppNavigation.LIBRARY))
        assertTrue(AppNavigation.showBottomBar(AppNavigation.SETTINGS))
        assertTrue(AppNavigation.showBottomBar(AppNavigation.PLAYLIST_DETAIL))
        assertFalse(AppNavigation.showBottomBar(AppNavigation.PAIRING))
        assertFalse(AppNavigation.showBottomBar(null))
    }

    @Test
    fun `playlist detail keeps the library tab highlighted`() {
        assertEquals(AppNavigation.LIBRARY, AppNavigation.selectedTopLevelRoute(AppNavigation.PLAYLIST_DETAIL))
        assertEquals(AppNavigation.NOW_PLAYING, AppNavigation.selectedTopLevelRoute(AppNavigation.NOW_PLAYING))
        assertEquals(AppNavigation.SEARCH, AppNavigation.selectedTopLevelRoute(AppNavigation.SEARCH))
        assertEquals(AppNavigation.LIBRARY, AppNavigation.selectedTopLevelRoute(AppNavigation.LIBRARY))
        assertEquals(AppNavigation.SETTINGS, AppNavigation.selectedTopLevelRoute(AppNavigation.SETTINGS))
        assertNull(AppNavigation.selectedTopLevelRoute(AppNavigation.PAIRING))
        assertNull(AppNavigation.selectedTopLevelRoute("unknown"))
        assertNull(AppNavigation.selectedTopLevelRoute(null))
    }
}
