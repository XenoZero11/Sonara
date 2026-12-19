package com.ytmusic.remote.presentation.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.data.repository.MusicPlaylistRepository
import com.ytmusic.remote.data.repository.TrackRepository
import com.ytmusic.remote.playback.PlayerController
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PlaylistDetailUiState(
    val playlistId: String = "",
    val title: String = "",
    val description: String? = null,
    val tracks: List<Track> = emptyList(),
    val availableTracks: List<Track> = emptyList(),
    val isLoading: Boolean = false,
    val isLoadingAvailable: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val isDeleted: Boolean = false,
)

/**
 * One playlist's tracks backed by Supabase, with optimistic drag-and-drop
 * reordering, row add/remove and playlist deletion.
 */
@HiltViewModel
class PlaylistDetailViewModel @Inject constructor(
    private val playlistRepository: MusicPlaylistRepository,
    private val trackRepository: TrackRepository,
    private val playerController: PlayerController,
) : ViewModel() {

    private val _uiState = MutableStateFlow(PlaylistDetailUiState())
    val uiState: StateFlow<PlaylistDetailUiState> = _uiState.asStateFlow()

    private var reorderJob: Job? = null
    private var loadedId: String? = null

    /** Called by the screen with the navigation argument; repeat calls reload. */
    fun load(playlistId: String) {
        loadedId = playlistId
        _uiState.update {
            it.copy(playlistId = playlistId, isLoading = true, error = null)
        }
        viewModelScope.launch {
            playlistRepository.getPlaylists().onSuccess { playlists ->
                if (loadedId != playlistId) return@onSuccess
                val playlist = playlists.firstOrNull { it.playlistId == playlistId }
                if (playlist != null) {
                    _uiState.update {
                        it.copy(title = playlist.title, description = playlist.description)
                    }
                }
            }
            playlistRepository.getPlaylistTracks(playlistId).fold(
                onSuccess = { tracks ->
                    if (loadedId != playlistId) return@fold
                    _uiState.update {
                        it.copy(tracks = tracks, isLoading = false, error = null)
                    }
                },
                onFailure = {
                    if (loadedId != playlistId) return@fold
                    _uiState.update { it.copy(isLoading = false, error = LOAD_FAILED) }
                },
            )
        }
    }

    fun onTrackMoved(fromIndex: Int, toIndex: Int) {
        val state = _uiState.value
        val current = state.tracks
        if (fromIndex == toIndex) return
        if (fromIndex !in current.indices || toIndex !in current.indices) return
        if (reorderJob?.isActive == true) return

        val reordered = current.toMutableList().apply {
            add(toIndex, removeAt(fromIndex))
        }
        _uiState.update { it.copy(tracks = reordered, error = null) }
        reorderJob = viewModelScope.launch {
            playlistRepository.reorderTracks(
                state.playlistId,
                reordered.map { it.videoId },
            ).fold(
                onSuccess = {
                    _uiState.update { it.copy(error = null) }
                },
                onFailure = {
                    if (loadedId == state.playlistId) {
                        _uiState.update { it.copy(tracks = current, error = REORDER_FAILED) }
                    }
                },
            )
        }
    }

    fun onRemoveTrack(track: Track) {
        val playlistId = _uiState.value.playlistId
        viewModelScope.launch {
            playlistRepository.removeTrack(playlistId, track.videoId).fold(
                onSuccess = {
                    _uiState.update { state ->
                        state.copy(
                            tracks = state.tracks.filterNot { it.videoId == track.videoId },
                            message = REMOVED_MESSAGE,
                            error = null,
                        )
                    }
                },
                onFailure = {
                    _uiState.update { it.copy(error = REMOVE_FAILED) }
                },
            )
        }
    }

    fun onAddSongsOpen() {
        _uiState.update { it.copy(isLoadingAvailable = true, error = null) }
        viewModelScope.launch {
            trackRepository.getTracks().fold(
                onSuccess = { tracks ->
                    _uiState.update { state ->
                        val currentTrackIds = state.tracks.map { it.videoId }.toSet()
                        state.copy(
                            availableTracks = tracks.filterNot { it.videoId in currentTrackIds },
                            isLoadingAvailable = false,
                        )
                    }
                },
                onFailure = {
                    _uiState.update {
                        it.copy(isLoadingAvailable = false, error = LOAD_AVAILABLE_FAILED)
                    }
                },
            )
        }
    }

    fun onAddTrack(track: Track) {
        val playlistId = _uiState.value.playlistId
        viewModelScope.launch {
            playlistRepository.addTrack(playlistId, track.videoId).fold(
                onSuccess = {
                    _uiState.update { state ->
                        state.copy(
                            tracks = if (state.tracks.any { it.videoId == track.videoId }) {
                                state.tracks
                            } else {
                                state.tracks + track
                            },
                            availableTracks = state.availableTracks.filterNot {
                                it.videoId == track.videoId
                            },
                            message = ADDED_MESSAGE,
                            error = null,
                        )
                    }
                },
                onFailure = {
                    _uiState.update { it.copy(error = ADD_FAILED) }
                },
            )
        }
    }

    fun onTrackClick(index: Int) {
        playQueue(_uiState.value.tracks, index)
    }

    fun onPlayAllClick() {
        playQueue(_uiState.value.tracks, 0, shuffle = false)
    }

    fun onShuffleClick() {
        playQueue(_uiState.value.tracks, 0, shuffle = true)
    }

    fun onDeletePlaylist() {
        val playlistId = _uiState.value.playlistId
        viewModelScope.launch {
            playlistRepository.deletePlaylist(playlistId).fold(
                onSuccess = {
                    _uiState.update { it.copy(isDeleted = true, error = null) }
                },
                onFailure = {
                    _uiState.update { it.copy(error = DELETE_FAILED) }
                },
            )
        }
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
        const val LOAD_FAILED = "Could not load this playlist."
        const val LOAD_AVAILABLE_FAILED = "Could not load your library."
        const val ADD_FAILED = "Could not add the track to this playlist."
        const val REMOVE_FAILED = "Could not remove the track from this playlist."
        const val REORDER_FAILED = "Could not reorder this playlist."
        const val DELETE_FAILED = "Could not delete this playlist."
        const val PLAYBACK_FAILED = "Could not play this song."
        const val ADDED_MESSAGE = "Added to playlist"
        const val REMOVED_MESSAGE = "Removed from playlist"
    }
}
