package com.ytmusic.remote.presentation.common

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.ytmusic.remote.presentation.history.HistoryScreen
import com.ytmusic.remote.presentation.library.LibraryScreen
import com.ytmusic.remote.presentation.library.PlaylistDetailScreen
import com.ytmusic.remote.presentation.nowplaying.NowPlayingScreen
import com.ytmusic.remote.presentation.search.SearchScreen
import com.ytmusic.remote.presentation.settings.SettingsScreen
import com.ytmusic.remote.presentation.upload.UploadScreen
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Single-Activity navigation contract: route names plus the pure routing
 * decisions around them. The Compose host below is a thin translation of
 * these rules, which are unit-tested in `NavigationTest` without a device.
 */
object AppNavigation {

    const val LIBRARY = "library"
    const val NOW_PLAYING = "nowplaying"
    const val SEARCH = "search"
    const val HISTORY = "history"
    const val UPLOAD = "upload"
    const val SETTINGS = "settings"
    const val PLAYLIST_DETAIL = "playlist_detail/{playlistId}"
    const val PLAYLIST_ID_ARG = "playlistId"
    private const val PLAYLIST_DETAIL_PREFIX = "playlist_detail/"

    const val START_DESTINATION = LIBRARY

    val allRoutes: Set<String> = setOf(
        LIBRARY,
        NOW_PLAYING,
        SEARCH,
        HISTORY,
        UPLOAD,
        SETTINGS,
        PLAYLIST_DETAIL,
    )

    /** Destinations reachable from the bottom navigation bar. */
    val topLevelRoutes: List<String> = listOf(LIBRARY, NOW_PLAYING, SEARCH, HISTORY, SETTINGS)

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

    /** Bottom bar tampil di lima tab dan di layar anak Library (upload, playlist detail). */
    fun showBottomBar(route: String?): Boolean = selectedTopLevelRoute(route) != null

    /** Which bottom-bar tab is highlighted for a destination route, if any. */
    fun selectedTopLevelRoute(route: String?): String? = when {
        route == null -> null
        route in topLevelRoutes -> route
        route == UPLOAD || route == PLAYLIST_DETAIL -> LIBRARY
        route.startsWith(PLAYLIST_DETAIL_PREFIX) &&
            route.length > PLAYLIST_DETAIL_PREFIX.length -> LIBRARY
        else -> null
    }

    private fun encodeSegment(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")

    private fun decodeSegment(value: String): String? = runCatching {
        URLDecoder.decode(value, Charsets.UTF_8.name())
    }.getOrNull()
}

internal data class BottomBarItem(
    val route: String,
    val label: String,
    val icon: ImageVector,
)

internal val bottomBarItems = listOf(
    BottomBarItem(AppNavigation.LIBRARY, "Library", Icons.Filled.LibraryMusic),
    // Single word so the label never wraps on 360dp-wide phones with 5 tabs.
    BottomBarItem(AppNavigation.NOW_PLAYING, "Playing", Icons.Filled.PlayCircle),
    BottomBarItem(AppNavigation.SEARCH, "Search", Icons.Filled.Search),
    BottomBarItem(AppNavigation.HISTORY, "History", Icons.Filled.History),
    BottomBarItem(AppNavigation.SETTINGS, "Settings", Icons.Filled.Settings),
)

/**
 * Root composable for a signed-in session: bottom bar + [NavHost] over the
 * seven destinations. There is no pairing or auto-connect here; [AppRoot]
 * owns the login/session gate.
 */
@Composable
fun AppNavHost(
    navController: NavHostController = rememberNavController(),
) {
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
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(item.icon, contentDescription = item.label) },
                            label = {
                                Text(
                                    text = item.label,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                )
                            },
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
            composable(AppNavigation.LIBRARY) {
                LibraryScreen(
                    onOpenPlaylist = { playlistId ->
                        navController.navigate(AppNavigation.playlistDetailRoute(playlistId))
                    },
                    onUploadClick = {
                        navController.navigate(AppNavigation.UPLOAD)
                    },
                )
            }
            composable(AppNavigation.NOW_PLAYING) {
                NowPlayingScreen()
            }
            composable(AppNavigation.SEARCH) {
                SearchScreen()
            }
            composable(AppNavigation.HISTORY) {
                HistoryScreen()
            }
            composable(AppNavigation.UPLOAD) {
                UploadScreen(onBack = { navController.popBackStack() })
            }
            composable(AppNavigation.SETTINGS) {
                SettingsScreen()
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
        }
    }
}
