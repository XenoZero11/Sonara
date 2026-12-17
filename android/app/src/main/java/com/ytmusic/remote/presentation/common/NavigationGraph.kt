package com.ytmusic.remote.presentation.common

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.ytmusic.remote.data.model.ConnectionState
import com.ytmusic.remote.presentation.library.LibraryScreen
import com.ytmusic.remote.presentation.library.PlaylistDetailScreen
import com.ytmusic.remote.presentation.nowplaying.NowPlayingScreen
import com.ytmusic.remote.presentation.pairing.PairingScreen
import com.ytmusic.remote.presentation.search.SearchScreen
import com.ytmusic.remote.presentation.settings.SettingsScreen
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Single-Activity navigation contract: route names plus the pure routing
 * decisions around them. The Compose host below is a thin translation of
 * these rules, which are unit-tested in `NavigationTest` without a device.
 */
object AppNavigation {

    const val PAIRING = "pairing"
    const val NOW_PLAYING = "nowplaying"
    const val SEARCH = "search"
    const val LIBRARY = "library"
    const val SETTINGS = "settings"
    const val PLAYLIST_DETAIL = "playlist_detail/{playlistId}"
    const val PLAYLIST_ID_ARG = "playlistId"
    private const val PLAYLIST_DETAIL_PREFIX = "playlist_detail/"

    /** Pairing is the start destination; connecting moves on to Now Playing. */
    const val START_DESTINATION = PAIRING

    val allRoutes: Set<String> = setOf(
        PAIRING,
        NOW_PLAYING,
        SEARCH,
        LIBRARY,
        SETTINGS,
        PLAYLIST_DETAIL,
    )

    /** Destinations reachable from the bottom navigation bar. */
    val topLevelRoutes: List<String> = listOf(NOW_PLAYING, SEARCH, LIBRARY, SETTINGS)

    /** Pairing -> Now Playing only once the control socket is really connected. */
    fun shouldNavigateToNowPlaying(state: ConnectionState): Boolean =
        state is ConnectionState.Connected

    fun routeAfterConnect(): String = NOW_PLAYING

    /** Logout drops back to pairing so the user re-scans or re-enters the room. */
    fun shouldNavigateToPairing(isLoggedOut: Boolean): Boolean = isLoggedOut

    fun routeAfterLogout(): String = PAIRING

    /**
     * On a cold start with a saved pairing, reconnect automatically instead of
     * making the user tap "Connect" again on the prefilled pairing form.
     */
    fun shouldAutoConnect(serverUrl: String?, roomId: String?): Boolean =
        !serverUrl.isNullOrBlank() && !roomId.isNullOrBlank()

    /** Builds the concrete playlist-detail route, escaping the id as one path segment. */
    fun playlistDetailRoute(playlistId: String): String =
        PLAYLIST_DETAIL_PREFIX + encodeSegment(playlistId)

    /** Extracts the playlist id from a concrete `playlist_detail/<id>` route, or null. */
    fun playlistIdFromRoute(route: String?): String? {
        if (route == null || !route.startsWith(PLAYLIST_DETAIL_PREFIX)) return null
        val raw = route.removePrefix(PLAYLIST_DETAIL_PREFIX)
        if (raw.isEmpty() || raw.contains('/')) return null
        if (raw == "{$PLAYLIST_ID_ARG}") return null
        return decodeSegment(raw)
    }

    /** Bottom bar shows on the four tabs and on playlist detail (a library child). */
    fun showBottomBar(route: String?): Boolean = selectedTopLevelRoute(route) != null

    /** Which bottom-bar tab is highlighted for a destination route, if any. */
    fun selectedTopLevelRoute(route: String?): String? = when (route) {
        NOW_PLAYING, SEARCH, LIBRARY, SETTINGS -> route
        PLAYLIST_DETAIL -> LIBRARY
        else -> null
    }

    private fun encodeSegment(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")

    private fun decodeSegment(value: String): String? = runCatching {
        URLDecoder.decode(value, Charsets.UTF_8.name())
    }.getOrNull()
}

private data class BottomBarItem(
    val route: String,
    val label: String,
    val icon: ImageVector,
)

private val bottomBarItems = listOf(
    BottomBarItem(AppNavigation.NOW_PLAYING, "Now playing", Icons.Filled.PlayCircle),
    BottomBarItem(AppNavigation.SEARCH, "Search", Icons.Filled.Search),
    BottomBarItem(AppNavigation.LIBRARY, "Library", Icons.Filled.LibraryMusic),
    BottomBarItem(AppNavigation.SETTINGS, "Settings", Icons.Filled.Settings),
)

/**
 * Root composable: bottom bar + [NavHost] over all six destinations.
 *
 * [autoConnect] is a *one-shot* trigger, not a live state: the caller decides
 * whether the cold-start reconnect should happen at all (see
 * [MainActivity][com.ytmusic.remote.MainActivity], which derives it from the
 * stored pairing). The [LaunchedEffect] fires on first composition of each
 * Activity instance, so rotation and process-death restore both re-run it.
 * That is safe because `WebSocketManager.connect()` is idempotent: connecting
 * again with the same base URL + room id while the socket is
 * Connecting/Connected keeps the existing socket open (rotation), while a
 * fresh process after system-initiated death reconnects the restored back
 * stack instead of leaving the app permanently offline.
 *
 * [PairingScreen] itself navigates to Now Playing when the socket reports
 * Connected, so both a fresh pairing and an auto-reconnect land on the same
 * route.
 */
@Composable
fun AppNavHost(
    autoConnect: Boolean = false,
    onAutoConnect: () -> Unit = {},
    navController: NavHostController = rememberNavController(),
) {
    LaunchedEffect(autoConnect) {
        if (autoConnect) onAutoConnect()
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val selectedTab = AppNavigation.selectedTopLevelRoute(currentRoute)

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (AppNavigation.showBottomBar(currentRoute)) {
                NavigationBar {
                    bottomBarItems.forEach { item ->
                        NavigationBarItem(
                            selected = selectedTab == item.route,
                            onClick = {
                                navController.navigate(item.route) {
                                    // The graph's start destination is PAIRING,
                                    // but pairing removes *itself* from the
                                    // back stack once a connection succeeds, so
                                    // `popUpTo(startDestination)` matches
                                    // nothing and the tabs would stack up.
                                    // Popping to the graph id keeps a single
                                    // copy of every tab on the stack.
                                    popUpTo(navController.graph.id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(item.icon, contentDescription = item.label) },
                            label = { Text(item.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = AppNavigation.START_DESTINATION,
            modifier = Modifier.padding(padding),
        ) {
            composable(AppNavigation.PAIRING) {
                PairingScreen(
                    onPaired = {
                        navController.navigate(AppNavigation.routeAfterConnect()) {
                            popUpTo(AppNavigation.PAIRING) { inclusive = true }
                            launchSingleTop = true
                        }
                    },
                )
            }
            composable(AppNavigation.NOW_PLAYING) {
                NowPlayingScreen()
            }
            composable(AppNavigation.SEARCH) {
                SearchScreen()
            }
            composable(AppNavigation.LIBRARY) {
                LibraryScreen(
                    onOpenPlaylist = { playlistId ->
                        navController.navigate(AppNavigation.playlistDetailRoute(playlistId))
                    },
                )
            }
            composable(
                route = AppNavigation.PLAYLIST_DETAIL,
                arguments = listOf(
                    navArgument(AppNavigation.PLAYLIST_ID_ARG) { type = NavType.StringType },
                ),
            ) { entry ->
                val playlistId = entry.arguments
                    ?.getString(AppNavigation.PLAYLIST_ID_ARG)
                    .orEmpty()
                PlaylistDetailScreen(
                    playlistId = playlistId,
                    onBack = { navController.popBackStack() },
                )
            }
            composable(AppNavigation.SETTINGS) {
                SettingsScreen(
                    onBack = {
                        if (!navController.popBackStack()) {
                            navController.navigate(AppNavigation.NOW_PLAYING)
                        }
                    },
                    onLoggedOut = {
                        navController.navigate(AppNavigation.routeAfterLogout()) {
                            popUpTo(navController.graph.id) { inclusive = true }
                            launchSingleTop = true
                        }
                    },
                )
            }
        }
    }
}
