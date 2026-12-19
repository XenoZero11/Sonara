package com.ytmusic.remote.presentation.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ytmusic.remote.data.model.Playlist
import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.data.repository.MusicPlaylistRepository
import com.ytmusic.remote.data.repository.TrackRepository
import com.ytmusic.remote.playback.PlayerController
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SearchUiState(
    val query: String = "",
    val results: List<Track> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
    /** Non-null while the long-press context sheet is open for this track. */
    val menuTrack: Track? = null,
    val playlists: List<Playlist> = emptyList(),
    val message: String? = null,
) {
    val showSuggestions: Boolean get() = query.isBlank()
}

/**
 * Search screen state machine over the user's own Supabase track library.
 *
 * Typing is debounced 300 ms so each keystroke does not hit Postgres; explicit
 * submit searches immediately. Picking a result plays it through the shared
 * [PlayerController] with the visible results as the playback queue.
 */
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val trackRepository: TrackRepository,
    private val playlistRepository: MusicPlaylistRepository,
    private val playerController: PlayerController,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null

    fun onQueryChange(query: String) {
        _uiState.update { it.copy(query = query, error = null) }
        searchJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(results = emptyList(), isLoading = false) }
            return
        }
        _uiState.update { it.copy(results = emptyList(), isLoading = true) }
        searchJob = viewModelScope.launch {
            delay(DEBOUNCE_MS)
            runSearch(trimmed)
        }
    }

    fun onSearchSubmit(query: String) {
        _uiState.update { it.copy(query = query, error = null) }
        searchJob?.cancel()
        val trimmed = query.trim()
        searchJob = viewModelScope.launch {
            runSearch(trimmed)
        }
    }

    fun onResultClick(track: Track) {
        val results = _uiState.value.results
        val index = results.indexOfFirst { it.videoId == track.videoId }
            .takeIf { it >= 0 }
            ?: 0
        val queue = if (results.isEmpty()) listOf(track) else results
        viewModelScope.launch {
            playerController.playTrack(track, queue, index).fold(
                onSuccess = {
                    _uiState.update { it.copy(menuTrack = null, error = null) }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(menuTrack = null, error = error.message ?: PLAYBACK_FAILED)
                    }
                },
            )
        }
    }

    fun onResultLongClick(track: Track) {
        _uiState.update { it.copy(menuTrack = track, playlists = emptyList()) }
        viewModelScope.launch {
            playlistRepository.getPlaylists().fold(
                onSuccess = { playlists ->
                    _uiState.update { it.copy(playlists = playlists) }
                },
                onFailure = { error ->
                    // Keep the sheet open so the error snackbar explains why
                    // the playlist list is empty.
                    _uiState.update {
                        it.copy(error = error.message ?: PLAYLISTS_FAILED)
                    }
                },
            )
        }
    }

    fun onAddToPlaylistClick(playlistId: String) {
        val track = _uiState.value.menuTrack ?: return
        val title = _uiState.value.playlists
            .firstOrNull { it.playlistId == playlistId }
            ?.title
        viewModelScope.launch {
            playlistRepository.addTrack(playlistId, track.videoId).fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            menuTrack = null,
                            message = if (title != null) "Added to $title" else "Added to playlist",
                        )
                    }
                },
                onFailure = {
                    _uiState.update { it.copy(menuTrack = null, error = ADD_FAILED) }
                },
            )
        }
    }

    fun onMenuDismissed() {
        _uiState.update { it.copy(menuTrack = null) }
    }

    fun onErrorDismissed() {
        _uiState.update { it.copy(error = null) }
    }

    fun onMessageDismissed() {
        _uiState.update { it.copy(message = null) }
    }

    private suspend fun runSearch(query: String) {
        if (query.isEmpty()) {
            currentCoroutineContext().ensureActive()
            _uiState.update { it.copy(results = emptyList(), isLoading = false) }
            return
        }
        val result = try {
            trackRepository.searchTracks(query)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            Result.failure(error)
        }
        // A cancelled job must never overwrite the newer query's state.
        currentCoroutineContext().ensureActive()
        result.fold(
            onSuccess = { tracks ->
                _uiState.update {
                    it.copy(
                        results = tracks.distinctBy { track -> track.videoId },
                        isLoading = false,
                        error = null,
                    )
                }
            },
            onFailure = { error ->
                if (error is CancellationException) throw error
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        results = emptyList(),
                        error = SEARCH_FAILED,
                    )
                }
            },
        )
    }

    companion object {
        const val DEBOUNCE_MS = 300L
        const val SEARCH_FAILED = "Could not search your library."
        const val PLAYBACK_FAILED = "Could not play this song."
        const val PLAYLISTS_FAILED = "Could not load your playlists."
        const val ADD_FAILED = "Could not add the track to that playlist."
    }
}
