package com.ytmusic.remote.presentation.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ytmusic.remote.data.model.Playlist
import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.data.repository.MusicPlaylistRepository
import com.ytmusic.remote.data.repository.TrackRepository
import com.ytmusic.remote.playback.PlayerController
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The three library tabs: all uploaded songs, liked songs and playlists. */
enum class LibraryTab(val label: String) {
    SONGS("Songs"),
    LIKED("Liked"),
    PLAYLISTS("Playlists"),
}

data class LibraryUiState(
    val selectedTab: LibraryTab = LibraryTab.SONGS,
    val tracks: List<Track> = emptyList(),
    val likedSongs: List<Track> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val createdPlaylistId: String? = null,
)

/**
 * Library screen state machine backed by Supabase repositories: uploaded
 * songs, liked songs and playlists. Playback goes through the local
 * [PlayerController]; deleting tracks/playlists and liking are persisted
 * through the repositories.
 */
@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val trackRepository: TrackRepository,
    private val playlistRepository: MusicPlaylistRepository,
    private val playerController: PlayerController,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LibraryUiState())
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    fun refresh() {
        _uiState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            var failed = false
            trackRepository.getTracks().fold(
                onSuccess = { tracks -> _uiState.update { it.copy(tracks = tracks) } },
                onFailure = { failed = true },
            )
            trackRepository.getLikedTracks().fold(
                onSuccess = { liked -> _uiState.update { it.copy(likedSongs = liked) } },
                onFailure = { failed = true },
            )
            playlistRepository.getPlaylists().fold(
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

    fun onSongsTrackClick(track: Track) {
        val queue = _uiState.value.tracks
        val index = queue.indexOfFirst { it.videoId == track.videoId }
        playQueue(queue, index)
    }

    fun onLikedTrackClick(track: Track) {
        val queue = _uiState.value.likedSongs
        val index = queue.indexOfFirst { it.videoId == track.videoId }
        playQueue(queue, index)
    }

    fun onPlaySongsAll() {
        playQueue(_uiState.value.tracks, 0, shuffle = false)
    }

    fun onShuffleSongs() {
        playQueue(_uiState.value.tracks, 0, shuffle = true)
    }

    fun onPlayLikedAll() {
        playQueue(_uiState.value.likedSongs, 0, shuffle = false)
    }

    fun onShuffleLiked() {
        playQueue(_uiState.value.likedSongs, 0, shuffle = true)
    }

    fun onDeleteTrack(track: Track) {
        viewModelScope.launch {
            trackRepository.deleteTrack(track).fold(
                onSuccess = {
                    _uiState.update { state ->
                        state.copy(
                            tracks = state.tracks.filterNot { it.videoId == track.videoId },
                            likedSongs = state.likedSongs.filterNot { it.videoId == track.videoId },
                            message = "Deleted \"${track.title}\"",
                        )
                    }
                    refresh()
                },
                onFailure = { error ->
                    _uiState.update { it.copy(error = error.message ?: DELETE_TRACK_FAILED) }
                },
            )
        }
    }

    fun onRemoveLiked(track: Track) {
        viewModelScope.launch {
            trackRepository.setLiked(track.videoId, false).fold(
                onSuccess = {
                    _uiState.update { state ->
                        state.copy(
                            likedSongs = state.likedSongs.filterNot { it.videoId == track.videoId },
                            tracks = state.tracks.map { entry ->
                                if (entry.videoId == track.videoId) {
                                    entry.copy(isLiked = false)
                                } else {
                                    entry
                                }
                            },
                            message = REMOVED_MESSAGE,
                            error = null,
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update { it.copy(error = error.message ?: UPDATE_FAILED) }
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
            playlistRepository.createPlaylist(trimmedTitle, trimmedDescription).fold(
                onSuccess = { created ->
                    _uiState.update { state ->
                        state.copy(
                            playlists = (state.playlists + created)
                                .distinctBy { it.playlistId }
                                .sortedBy { it.title.lowercase() },
                            createdPlaylistId = created.playlistId,
                            message = "Created \"$trimmedTitle\"",
                            error = null,
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update { it.copy(error = error.message ?: CREATE_FAILED) }
                },
            )
        }
    }

    fun onDeletePlaylist(playlist: Playlist) {
        viewModelScope.launch {
            playlistRepository.deletePlaylist(playlist.playlistId).fold(
                onSuccess = {
                    _uiState.update { state ->
                        state.copy(
                            playlists = state.playlists.filterNot {
                                it.playlistId == playlist.playlistId
                            },
                            message = "Deleted \"${playlist.title}\"",
                            error = null,
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update { it.copy(error = error.message ?: DELETE_PLAYLIST_FAILED) }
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

    private fun playQueue(queue: List<Track>, index: Int, shuffle: Boolean? = null) {
        if (queue.isEmpty() || index !in queue.indices) return
        viewModelScope.launch {
            if (shuffle != null) playerController.setShuffle(shuffle)
            playerController.playTrack(queue[index], queue, index).fold(
                onSuccess = { _uiState.update { it.copy(error = null) } },
                onFailure = { error ->
                    _uiState.update { it.copy(error = error.message ?: PLAYBACK_FAILED) }
                },
            )
        }
    }

    companion object {
        const val LOAD_FAILED = "Could not load your library."
        const val TITLE_REQUIRED = "Playlist title can't be empty."
        const val CREATE_FAILED = "Could not create the playlist."
        const val DELETE_TRACK_FAILED = "Could not delete this track."
        const val DELETE_PLAYLIST_FAILED = "Could not delete this playlist."
        const val PLAYBACK_FAILED = "Could not play this song."
        const val UPDATE_FAILED = "Could not update liked songs."
        const val REMOVED_MESSAGE = "Removed from liked songs"
    }
}
