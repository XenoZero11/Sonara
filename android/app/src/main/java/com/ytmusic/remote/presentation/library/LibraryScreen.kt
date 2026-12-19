package com.ytmusic.remote.presentation.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ytmusic.remote.data.model.Playlist
import com.ytmusic.remote.data.model.Track

/**
 * Library hub: uploaded Songs, Liked Songs and Playlists.
 *
 * Refreshes from Supabase on every resume, forwards playback/deletion actions
 * to [LibraryViewModel], and surfaces playlist opening to the caller through
 * [onOpenPlaylist] so the navigation graph can route into
 * [PlaylistDetailScreen]. Deleting a song or playlist asks for confirmation
 * first.
 */
@Composable
fun LibraryScreen(
    modifier: Modifier = Modifier,
    onOpenPlaylist: (String) -> Unit = {},
    onUploadClick: () -> Unit = {},
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showCreateDialog by remember { mutableStateOf(false) }
    var pendingDeleteTrack by remember { mutableStateOf<Track?>(null) }
    var pendingDeletePlaylist by remember { mutableStateOf<Playlist?>(null) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refresh()
    }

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

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            // PlaylistsScreen owns the FAB corner on the Playlists tab.
            if (state.selectedTab != LibraryTab.PLAYLISTS) {
                FloatingActionButton(onClick = onUploadClick) {
                    Icon(Icons.Default.Upload, contentDescription = "Upload")
                }
            }
        },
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
                LibraryTab.SONGS -> SongsScreen(
                    tracks = state.tracks,
                    isLoading = state.isLoading,
                    onTrackClick = viewModel::onSongsTrackClick,
                    onDeleteTrack = { pendingDeleteTrack = it },
                    onPlayAll = viewModel::onPlaySongsAll,
                    onShuffle = viewModel::onShuffleSongs,
                )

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
                    onDeleteClick = { pendingDeletePlaylist = it },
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

    pendingDeleteTrack?.let { track ->
        AlertDialog(
            onDismissRequest = { pendingDeleteTrack = null },
            title = { Text("Delete song?") },
            text = {
                Text("\"${track.title}\" will be removed from your library, along with its audio file.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeleteTrack = null
                        viewModel.onDeleteTrack(track)
                    },
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteTrack = null }) { Text("Cancel") }
            },
        )
    }

    pendingDeletePlaylist?.let { playlist ->
        AlertDialog(
            onDismissRequest = { pendingDeletePlaylist = null },
            title = { Text("Delete playlist?") },
            text = {
                Text("\"${playlist.title}\" and its track list will be removed.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeletePlaylist = null
                        viewModel.onDeletePlaylist(playlist)
                    },
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeletePlaylist = null }) { Text("Cancel") }
            },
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
