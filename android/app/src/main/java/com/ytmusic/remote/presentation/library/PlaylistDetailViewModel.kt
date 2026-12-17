package com.ytmusic.remote.presentation.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ytmusic.remote.data.model.ConnectionState
import com.ytmusic.remote.data.model.PlaybackCommand
import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.data.model.TrackMove
import com.ytmusic.remote.domain.ConnectionMonitor
import com.ytmusic.remote.domain.usecase.GetPlaylistTracksUseCase
import com.ytmusic.remote.domain.usecase.GetPlaylistsUseCase
import com.ytmusic.remote.domain.usecase.RemoveTracksFromPlaylistUseCase
import com.ytmusic.remote.domain.usecase.ReorderPlaylistUseCase
import com.ytmusic.remote.domain.usecase.SendPlaybackCommandUseCase
import com.ytmusic.remote.playback.PlaybackServiceLauncher
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PlaylistDetailUiState(
    val playlistId: String = "",
    val title: String = "",
    val description: String? = null,
    val tracks: List<Track> = emptyList(),
    val isLoading: Boolean = false,
    val isOffline: Boolean = false,
    val error: String? = null,
    val message: String? = null,
)

/**
 * One playlist's tracks, with optimistic drag-and-drop reordering and row
 * removal.
 *
 * Reorder sends the *whole* new order as `TrackMove(setVideoId, newIndex)`
 * pairs because the server rebuilds the playlist by moving each row after the
 * previous one in `newIndex` order; a single from/to pair would leave the rows
 * in between where they were. Every row of a playlist carries a `setVideoId`,
 * so a row without one blocks the edit rather than sending an incomplete order
 * that would shuffle the desktop playlist.
 *
 * Playlist title/description are read-only: the contract has create/add/
 * remove/reorder endpoints only, so "edit metadata" and "delete playlist" have
 * nothing to call.
 */
@HiltViewModel
class PlaylistDetailViewModel @Inject constructor(
    private val getPlaylists: GetPlaylistsUseCase,
    private val getPlaylistTracks: GetPlaylistTracksUseCase,
    private val reorderPlaylist: ReorderPlaylistUseCase,
    private val removeTracks: RemoveTracksFromPlaylistUseCase,
    private val sendCommand: SendPlaybackCommandUseCase,
    private val serviceLauncher: PlaybackServiceLauncher,
    connectionMonitor: ConnectionMonitor,
) : ViewModel() {

    private val _uiState = MutableStateFlow(PlaylistDetailUiState())
    val uiState: StateFlow<PlaylistDetailUiState> = _uiState.asStateFlow()

    private var reorderJob: Job? = null
    private var loadedId: String? = null

    init {
        viewModelScope.launch {
            connectionMonitor.connectionState.collect { state ->
                _uiState.update { it.copy(isOffline = state !is ConnectionState.Connected) }
            }
        }
    }

    /** Called by the screen with the navigation argument; repeat calls reload. */
    fun load(playlistId: String) {
        loadedId = playlistId
        _uiState.update {
            it.copy(playlistId = playlistId, isLoading = true, error = null)
        }
        viewModelScope.launch {
            getPlaylists().first().onSuccess { playlists ->
                val playlist = playlists.firstOrNull { it.playlistId == playlistId }
                if (playlist != null) {
                    _uiState.update {
                        it.copy(title = playlist.title, description = playlist.description)
                    }
                }
            }
            getPlaylistTracks(playlistId).first().fold(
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
        val moves = reordered.mapIndexed { index, track ->
            val setVideoId = track.setVideoId
            if (setVideoId == null) {
                _uiState.update { it.copy(error = REORDER_FAILED) }
                return
            }
            TrackMove(setVideoId = setVideoId, newIndex = index)
        }

        _uiState.update { it.copy(tracks = reordered, error = null) }
        reorderJob = viewModelScope.launch {
            reorderPlaylist(state.playlistId, moves).fold(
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
        val setVideoId = track.setVideoId
        if (setVideoId == null) {
            _uiState.update { it.copy(error = REMOVE_FAILED) }
            return
        }
        viewModelScope.launch {
            removeTracks(playlistId, listOf(setVideoId)).fold(
                onSuccess = {
                    _uiState.update { state ->
                        state.copy(
                            tracks = state.tracks.filterNot { it.setVideoId == setVideoId },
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

    fun onTrackClick(index: Int) {
        val track = _uiState.value.tracks.getOrNull(index) ?: return
        play(PlaybackCommand.PlayTrack(track.videoId, playlistId = _uiState.value.playlistId, index = index))
    }

    fun onPlayAllClick() {
        play(PlaybackCommand.PlayPlaylist(_uiState.value.playlistId, shuffle = false, index = 0))
    }

    fun onShuffleClick() {
        play(PlaybackCommand.PlayPlaylist(_uiState.value.playlistId, shuffle = true))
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
        const val LOAD_FAILED = "Could not load this playlist — the desktop app is not reachable."
        const val NOT_CONNECTED = "Not connected to the desktop — open the extension and try again."
        const val REORDER_FAILED = "Could not reorder this playlist."
        const val REMOVE_FAILED = "Could not remove the track from this playlist."
        const val REMOVED_MESSAGE = "Removed from playlist"
    }
}
