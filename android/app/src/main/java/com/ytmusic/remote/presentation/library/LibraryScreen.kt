package com.ytmusic.remote.presentation.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * Library hub: Liked Songs, Playlists, Artists and Albums.
 *
 * Artists and Albums have no endpoint in the server contract (search only
 * returns tracks for every filter), so those tabs explain where to find the
 * data instead of inventing a list. Playlists opening/creating is surfaced to
 * the caller through [onOpenPlaylist] so the navigation graph (Task 14) can
 * route into [PlaylistDetailScreen].
 */
@Composable
fun LibraryScreen(
    modifier: Modifier = Modifier,
    onOpenPlaylist: (String) -> Unit = {},
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showCreateDialog by remember { mutableStateOf(false) }

    LaunchedEffect(state.error) {
        val error = state.error ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message = error, actionLabel = "Dismiss")
        viewModel.onErrorDismissed()
    }
    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message = message)
        viewModel.onMessageDismissed()
    }
    LaunchedEffect(state.createdPlaylistId) {
        val id = state.createdPlaylistId ?: return@LaunchedEffect
        onOpenPlaylist(id)
        viewModel.onCreatedPlaylistHandled()
    }

    androidx.compose.material3.Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Text(
                text = "Library",
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )

            if (state.isOffline) {
                OfflineBanner()
            }

            TabRow(selectedTabIndex = state.selectedTab.ordinal) {
                LibraryTab.entries.forEach { tab ->
                    Tab(
                        selected = state.selectedTab == tab,
                        onClick = { viewModel.onTabSelected(tab) },
                        text = { Text(tab.label, maxLines = 1) },
                    )
                }
            }

            when (state.selectedTab) {
                LibraryTab.LIKED -> LikedSongsScreen(
                    tracks = state.likedSongs,
                    isLoading = state.isLoading,
                    onTrackClick = viewModel::onLikedTrackClick,
                    onRemoveLiked = viewModel::onRemoveLiked,
                    onPlayAll = viewModel::onPlayLikedAll,
                    onShuffle = viewModel::onShuffleLiked,
                )

                LibraryTab.PLAYLISTS -> PlaylistsScreen(
                    playlists = state.playlists,
                    isLoading = state.isLoading,
                    onPlaylistClick = { playlist -> onOpenPlaylist(playlist.playlistId) },
                    onCreateClick = { showCreateDialog = true },
                )

                LibraryTab.ARTISTS -> UnavailableTab(
                    text = "Artists aren't available in the library API yet — find them with Search.",
                )

                LibraryTab.ALBUMS -> UnavailableTab(
                    text = "Albums aren't available in the library API yet — find them with Search.",
                )
            }
        }
    }

    if (showCreateDialog) {
        PlaylistEditorDialog(
            onDismiss = { showCreateDialog = false },
            onCreate = { title, description ->
                showCreateDialog = false
                viewModel.onCreatePlaylist(title, description)
            },
        )
    }
}

@Composable
internal fun OfflineBanner(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.errorContainer)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Default.CloudOff,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onErrorContainer,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = "Offline — showing cached library. Playback needs the desktop app.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
        )
    }
}

@Composable
private fun UnavailableTab(text: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Centered spinner used while a tab has no rows to show yet. */
@Composable
internal fun LibraryLoading(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}
