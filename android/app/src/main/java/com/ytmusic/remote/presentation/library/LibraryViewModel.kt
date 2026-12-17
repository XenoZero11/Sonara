package com.ytmusic.remote.presentation.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ytmusic.remote.data.model.ConnectionState
import com.ytmusic.remote.data.model.PlaybackCommand
import com.ytmusic.remote.data.model.Playlist
import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.domain.ConnectionMonitor
import com.ytmusic.remote.domain.usecase.CreatePlaylistUseCase
import com.ytmusic.remote.domain.usecase.GetLikedSongsUseCase
import com.ytmusic.remote.domain.usecase.GetPlaylistsUseCase
import com.ytmusic.remote.domain.usecase.RemoveLikedSongUseCase
import com.ytmusic.remote.domain.usecase.SendPlaybackCommandUseCase
import com.ytmusic.remote.playback.PlaybackServiceLauncher
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The four library tabs. Artists/Albums are browse-only placeholders (see screen). */
enum class LibraryTab(val label: String) {
    LIKED("Liked Songs"),
    PLAYLISTS("Playlists"),
    ARTISTS("Artists"),
    ALBUMS("Albums"),
}

data class LibraryUiState(
    val selectedTab: LibraryTab = LibraryTab.LIKED,
    val likedSongs: List<Track> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val isLoading: Boolean = false,
    /** True while the control socket is not connected; drives the Offline banner. */
    val isOffline: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    /** Set after a successful create so the screen can navigate into the new playlist. */
    val createdPlaylistId: String? = null,
)

/**
 * Library screen state machine: liked songs + playlists.
 *
 * Both lists are loaded network-first through their use cases (which fall back
 * to the Room cache when the desktop is unreachable). Playback actions go over
 * the control socket and start [com.ytmusic.remote.playback.PlaybackService] for
 * local audio, mirroring the Now Playing and Search screens. Artists and Albums
 * are present as tabs but have no endpoint in the contract; the screen explains
 * that instead of inventing data.
 */
@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val getLikedSongs: GetLikedSongsUseCase,
    private val getPlaylists: GetPlaylistsUseCase,
    private val createPlaylist: CreatePlaylistUseCase,
    private val removeLikedSong: RemoveLikedSongUseCase,
    private val sendCommand: SendPlaybackCommandUseCase,
    private val serviceLauncher: PlaybackServiceLauncher,
    connectionMonitor: ConnectionMonitor,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LibraryUiState())
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            connectionMonitor.connectionState.collect { state ->
                _uiState.update { it.copy(isOffline = state !is ConnectionState.Connected) }
            }
        }
        refresh()
    }

    fun refresh() {
        _uiState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            var failed = false
            getLikedSongs().first().fold(
                onSuccess = { tracks -> _uiState.update { it.copy(likedSongs = tracks) } },
                onFailure = { failed = true },
            )
            getPlaylists().first().fold(
                onSuccess = { playlists -> _uiState.update { it.copy(playlists = playlists) } },
                onFailure = { failed = true },
            )
            _uiState.update {
                it.copy(
                    isLoading = false,
                    error = if (failed) LOAD_FAILED else it.error,
                )
            }
        }
    }

    fun onTabSelected(tab: LibraryTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun onPlayLikedAll() {
        play(PlaybackCommand.PlayPlaylist(LIKED_PLAYLIST_ID))
    }

    fun onShuffleLiked() {
        play(PlaybackCommand.PlayPlaylist(LIKED_PLAYLIST_ID, shuffle = true))
    }

    fun onLikedTrackClick(track: Track) {
        val index = _uiState.value.likedSongs
            .indexOfFirst { it.videoId == track.videoId }
            .takeIf { it >= 0 }
        play(PlaybackCommand.PlayTrack(track.videoId, playlistId = LIKED_PLAYLIST_ID, index = index))
    }

    fun onRemoveLiked(track: Track) {
        viewModelScope.launch {
            removeLikedSong(track).fold(
                onSuccess = {
                    _uiState.update { state ->
                        state.copy(
                            likedSongs = state.likedSongs.filterNot { it.videoId == track.videoId },
                            message = REMOVED_MESSAGE,
                            error = null,
                        )
                    }
                },
                onFailure = {
                    _uiState.update { it.copy(error = NOT_CONNECTED) }
                },
            )
        }
    }

    fun onCreatePlaylist(title: String, description: String?) {
        val trimmedTitle = title.trim()
        if (trimmedTitle.isEmpty()) {
            _uiState.update { it.copy(error = TITLE_REQUIRED) }
            return
        }
        val trimmedDescription = description?.trim()?.takeIf { it.isNotEmpty() }
        viewModelScope.launch {
            createPlaylist(trimmedTitle, trimmedDescription).fold(
                onSuccess = { id ->
                    val created = Playlist(
                        playlistId = id,
                        title = trimmedTitle,
                        description = trimmedDescription,
                        thumbnailUrl = null,
                        trackCount = 0,
                        isOwner = true,
                    )
                    _uiState.update { state ->
                        state.copy(
                            playlists = (state.playlists + created)
                                .distinctBy { it.playlistId }
                                .sortedBy { it.title.lowercase() },
                            createdPlaylistId = id,
                            message = "Created \"$trimmedTitle\"",
                            error = null,
                        )
                    }
                },
                onFailure = {
                    _uiState.update { it.copy(error = CREATE_FAILED) }
                },
            )
        }
    }

    fun onCreatedPlaylistHandled() {
        _uiState.update { it.copy(createdPlaylistId = null) }
    }

    fun onErrorDismissed() {
        _uiState.update { it.copy(error = null) }
    }

    fun onMessageDismissed() {
        _uiState.update { it.copy(message = null) }
    }

    private fun play(command: PlaybackCommand) {
        if (sendCommand(command).isSuccess) {
            _uiState.update { it.copy(error = null) }
            serviceLauncher.start()
        } else {
            _uiState.update { it.copy(error = NOT_CONNECTED) }
        }
    }

    companion object {
        /** YouTube Music's reserved playlist id for the signed-in user's liked songs. */
        const val LIKED_PLAYLIST_ID = "LM"
        const val LOAD_FAILED = "Could not load your library — the desktop app is not reachable."
        const val NOT_CONNECTED = "Not connected to the desktop — open the extension and try again."
        const val TITLE_REQUIRED = "Playlist title can't be empty."
        const val CREATE_FAILED = "Could not create the playlist."
        const val REMOVED_MESSAGE = "Removed from liked songs"
    }
}
