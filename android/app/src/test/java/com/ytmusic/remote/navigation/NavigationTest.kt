package com.ytmusic.remote.navigation

import com.ytmusic.remote.presentation.common.AppNavigation
import com.ytmusic.remote.presentation.common.bottomBarItems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure navigation rules for the Supabase-backed app: seven destinations, five
 * bottom-bar tabs, upload and playlist detail as Library children, and the
 * playlist id escaping/decoding contract. The Compose wiring in [AppNavHost]
 * is compiled separately.
 */
class NavigationTest {

    @Test
    fun `library is the start destination and the graph declares all seven routes`() {
        assertEquals("library", AppNavigation.START_DESTINATION)
        assertEquals("library", AppNavigation.LIBRARY)
        assertEquals("nowplaying", AppNavigation.NOW_PLAYING)
        assertEquals("search", AppNavigation.SEARCH)
        assertEquals("history", AppNavigation.HISTORY)
        assertEquals("upload", AppNavigation.UPLOAD)
        assertEquals("settings", AppNavigation.SETTINGS)
        assertEquals("playlist_detail/{playlistId}", AppNavigation.PLAYLIST_DETAIL)
        assertEquals("playlistId", AppNavigation.PLAYLIST_ID_ARG)
        assertEquals(7, AppNavigation.allRoutes.size)
        assertEquals(
            setOf(
                AppNavigation.LIBRARY,
                AppNavigation.NOW_PLAYING,
                AppNavigation.SEARCH,
                AppNavigation.HISTORY,
                AppNavigation.UPLOAD,
                AppNavigation.SETTINGS,
                AppNavigation.PLAYLIST_DETAIL,
            ),
            AppNavigation.allRoutes,
        )
        assertFalse("pairing" in AppNavigation.allRoutes)
    }

    @Test
    fun `bottom bar has five top level routes in order`() {
        assertEquals(
            listOf("library", "nowplaying", "search", "history", "settings"),
            AppNavigation.topLevelRoutes,
        )
    }

    @Test
    fun `bottom bar labels are short single words so they never wrap`() {
        val labels = bottomBarItems.map { it.label }

        assertEquals(
            listOf("Library", "Playing", "Search", "History", "Settings"),
            labels,
        )
        assertTrue(
            "a label with spaces or longer than 8 chars wraps on 360dp phones",
            labels.all { label -> label.none { it.isWhitespace() } && label.length <= 8 },
        )
    }

    @Test
    fun `playlist detail route carries the id and round trips`() {
        assertEquals("playlist_detail/PL123", AppNavigation.playlistDetailRoute("PL123"))
        assertEquals("PL123", AppNavigation.playlistIdFromRoute("playlist_detail/PL123"))
        assertEquals("LM", AppNavigation.playlistIdFromRoute("playlist_detail/LM"))
    }

    @Test
    fun `playlist id with slash and space round trips through an encoded segment`() {
        val id = "abc/def 1"
        val route = AppNavigation.playlistDetailRoute(id)
        assertTrue(route.startsWith("playlist_detail/"))
        assertFalse(route.removePrefix("playlist_detail/").contains('/'))
        assertEquals(id, AppNavigation.playlistIdFromRoute(route))
    }

    @Test
    fun `playlist id is null for null wrong prefix template empty or raw slash segment`() {
        assertNull(AppNavigation.playlistIdFromRoute(null))
        assertNull(AppNavigation.playlistIdFromRoute(AppNavigation.LIBRARY))
        assertNull(AppNavigation.playlistIdFromRoute(AppNavigation.UPLOAD))
        assertNull(AppNavigation.playlistIdFromRoute(AppNavigation.PLAYLIST_DETAIL))
        assertNull(AppNavigation.playlistIdFromRoute("playlist_detail/{playlistId}"))
        assertNull(AppNavigation.playlistIdFromRoute("playlist_detail/"))
        assertNull(AppNavigation.playlistIdFromRoute("playlist_detail/a/b"))
    }

    @Test
    fun `bottom bar is shown on five tabs upload and playlist detail`() {
        assertTrue(AppNavigation.showBottomBar(AppNavigation.LIBRARY))
        assertTrue(AppNavigation.showBottomBar(AppNavigation.NOW_PLAYING))
        assertTrue(AppNavigation.showBottomBar(AppNavigation.SEARCH))
        assertTrue(AppNavigation.showBottomBar(AppNavigation.HISTORY))
        assertTrue(AppNavigation.showBottomBar(AppNavigation.SETTINGS))
        assertTrue(AppNavigation.showBottomBar(AppNavigation.UPLOAD))
        assertTrue(AppNavigation.showBottomBar("playlist_detail/x"))
        assertTrue(AppNavigation.showBottomBar(AppNavigation.PLAYLIST_DETAIL))
        assertFalse(AppNavigation.showBottomBar(null))
        assertFalse(AppNavigation.showBottomBar("pairing"))
        assertFalse(AppNavigation.showBottomBar("unknown"))
    }

    @Test
    fun `upload and playlist detail keep the library tab selected`() {
        assertEquals(AppNavigation.LIBRARY, AppNavigation.selectedTopLevelRoute(AppNavigation.LIBRARY))
        assertEquals(AppNavigation.NOW_PLAYING, AppNavigation.selectedTopLevelRoute(AppNavigation.NOW_PLAYING))
        assertEquals(AppNavigation.SEARCH, AppNavigation.selectedTopLevelRoute(AppNavigation.SEARCH))
        assertEquals(AppNavigation.HISTORY, AppNavigation.selectedTopLevelRoute(AppNavigation.HISTORY))
        assertEquals(AppNavigation.SETTINGS, AppNavigation.selectedTopLevelRoute(AppNavigation.SETTINGS))
        assertEquals(AppNavigation.LIBRARY, AppNavigation.selectedTopLevelRoute(AppNavigation.UPLOAD))
        assertEquals(AppNavigation.LIBRARY, AppNavigation.selectedTopLevelRoute("playlist_detail/x"))
        assertEquals(AppNavigation.LIBRARY, AppNavigation.selectedTopLevelRoute(AppNavigation.PLAYLIST_DETAIL))
        assertNull(AppNavigation.selectedTopLevelRoute("pairing"))
        assertNull(AppNavigation.selectedTopLevelRoute("unknown"))
        assertNull(AppNavigation.selectedTopLevelRoute(null))
    }
}
