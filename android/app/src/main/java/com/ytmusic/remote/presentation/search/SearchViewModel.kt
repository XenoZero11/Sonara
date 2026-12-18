package com.ytmusic.remote.presentation.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ytmusic.remote.data.model.ConnectionState
import com.ytmusic.remote.data.model.PlaybackCommand
import com.ytmusic.remote.data.model.Playlist
import com.ytmusic.remote.data.model.Track
import com.ytmusic.remote.domain.ConnectionMonitor
import com.ytmusic.remote.domain.usecase.AddSearchHistoryUseCase
import com.ytmusic.remote.domain.usecase.AddTracksToPlaylistUseCase
import com.ytmusic.remote.domain.usecase.GetPlaylistsUseCase
import com.ytmusic.remote.domain.usecase.GetSearchHistoryUseCase
import com.ytmusic.remote.domain.usecase.SearchTracksUseCase
import com.ytmusic.remote.domain.usecase.SendPlaybackCommandUseCase
import com.ytmusic.remote.playback.PlaybackServiceLauncher
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The five filter chips; the strings are the server's `filter` query values. */
enum class SearchFilter(val wire: String, val label: String) {
    SONGS("songs", "Songs"),
    ARTISTS("artists", "Artists"),
    ALBUMS("albums", "Albums"),
    PLAYLISTS("playlists", "Playlists"),
    VIDEOS("videos", "Videos"),
}

data class SearchUiState(
    val query: String = "",
    val filter: SearchFilter = SearchFilter.SONGS,
    val results: List<Track> = emptyList(),
    val history: List<String> = emptyList(),
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasMore: Boolean = false,
    /** True while the control socket is not connected; drives the Offline banner. */
    val isOffline: Boolean = false,
    val error: String? = null,
    /** Non-null while the long-press context sheet is open for this track. */
    val menuTrack: Track? = null,
    val playlists: List<Playlist> = emptyList(),
    val message: String? = null,
) {
    /** The history list takes the place of results while the field is empty. */
    val showSuggestions: Boolean get() = query.isBlank()
}

/**
 * Search screen state machine.
 *
 * Typing is debounced 300 ms so each keystroke does not hit the desktop's
 * Python bridge; picking a filter or a history suggestion searches immediately
 * because those are deliberate taps. Results paginate 20 at a time (the
 * server's default page size), and a result tap plays through the control
 * socket while starting the foreground playback service for local audio.
 *
 * The control socket's health is observed through [ConnectionMonitor] (same
 * pattern as `LibraryViewModel`) so the screen can show an offline banner
 * instead of pretending a failed search is just "no results".
 */
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val searchTracks: SearchTracksUseCase,
    private val getSearchHistory: GetSearchHistoryUseCase,
    private val addSearchHistory: AddSearchHistoryUseCase,
    private val sendCommand: SendPlaybackCommandUseCase,
    private val getPlaylists: GetPlaylistsUseCase,
    private val addTracksToPlaylist: AddTracksToPlaylistUseCase,
    private val serviceLauncher: PlaybackServiceLauncher,
    connectionMonitor: ConnectionMonitor,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null
    private var nextPage = 1

    init {
        viewModelScope.launch {
            getSearchHistory().collect { history ->
                _uiState.update { it.copy(history = history) }
            }
        }
        viewModelScope.launch {
            connectionMonitor.connectionState.collect { state ->
                _uiState.update { it.copy(isOffline = state !is ConnectionState.Connected) }
            }
        }
    }

    fun onQueryChange(query: String) {
        _uiState.update { it.copy(query = query, error = null) }
        scheduleSearch(debounceMs = DEBOUNCE_MS)
    }

    /**
     * Explicit submit: record in search history and trigger a page-1 search
     * with zero delay. Called from IME search action (KeyboardActions.onSearch)
     * and history-item clicks. This is the only path that should record
     * history — not the debounced auto-search in onQueryChange.
     */
    fun onSearchSubmit(query: String) {
        _uiState.update { it.copy(query = query, error = null) }
        viewModelScope.launch {
            recordHistory(query)
        }
        scheduleSearch(debounceMs = 0L)
    }

    fun onHistoryClick(query: String) {
        _uiState.update { it.copy(query = query, error = null) }
        viewModelScope.launch {
            recordHistory(query)
        }
        scheduleSearch(debounceMs = 0L)
    }

    fun onFilterChange(filter: SearchFilter) {
        if (_uiState.value.filter == filter) return
        _uiState.update { it.copy(filter = filter, error = null) }
        if (_uiState.value.query.isNotBlank()) {
            scheduleSearch(debounceMs = 0L)
        }
    }

    fun onLoadMore() {
        val state = _uiState.value
        if (state.isLoading || state.isLoadingMore || !state.hasMore) return
        val query = state.query.trim()
        if (query.isEmpty()) return
        val page = nextPage
        _uiState.update { it.copy(isLoadingMore = true, error = null) }
        searchJob = viewModelScope.launch {
            runSearch(query = query, filter = state.filter, page = page)
        }
    }

    fun onResultClick(track: Track) {
        val result = sendCommand(PlaybackCommand.PlayTrack(track.videoId))
        if (result.isSuccess) {
            _uiState.update { it.copy(menuTrack = null, error = null) }
            serviceLauncher.start()
        } else {
            _uiState.update { it.copy(menuTrack = null, error = NOT_CONNECTED) }
        }
    }

    fun onResultLongClick(track: Track) {
        _uiState.update { it.copy(menuTrack = track, playlists = emptyList()) }
        viewModelScope.launch {
            getPlaylists().first().fold(
                onSuccess = { playlists ->
                    _uiState.update { it.copy(playlists = playlists) }
                },
                onFailure = {
                    // The desktop is unreachable: surface the error instead of
                    // leaving the menu looking like an empty playlist list.
                    _uiState.update { it.copy(error = NOT_CONNECTED) }
                },
            )
        }
    }

    fun onAddToPlaylistClick(playlistId: String) {
        val track = _uiState.value.menuTrack ?: return
        val title = _uiState.value.playlists.firstOrNull { it.playlistId == playlistId }?.title
        viewModelScope.launch {
            addTracksToPlaylist(playlistId, listOf(track.videoId)).fold(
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

    fun onRadioClick() {
        val track = _uiState.value.menuTrack ?: return
        val result = sendCommand(PlaybackCommand.PlayRadio(track.videoId))
        if (result.isSuccess) {
            _uiState.update { it.copy(menuTrack = null, error = null) }
            serviceLauncher.start()
        } else {
            _uiState.update { it.copy(menuTrack = null, error = NOT_CONNECTED) }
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

    private fun scheduleSearch(debounceMs: Long) {
        searchJob?.cancel()
        val query = _uiState.value.query.trim()
        if (query.isEmpty()) {
            nextPage = 1
            _uiState.update {
                it.copy(
                    results = emptyList(),
                    isLoading = false,
                    isLoadingMore = false,
                    hasMore = false,
                )
            }
            return
        }
        // Reset the visible results and pagination for a new page-1 search so
        // the previous query's rows and page counter don't linger under the
        // new query while it is in flight or after a failed search.
        _uiState.update {
            it.copy(
                results = emptyList(),
                isLoading = true,
                isLoadingMore = false,
                hasMore = false,
            )
        }
        nextPage = 1
        val filter = _uiState.value.filter
        searchJob = viewModelScope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            runSearch(query = query, filter = filter, page = 1)
        }
    }

    private suspend fun runSearch(query: String, filter: SearchFilter, page: Int) {
        val reset = page == 1
        val result = searchTracks(query, filter.wire, page).first()
        result.fold(
            onSuccess = { tracks ->
                _uiState.update { state ->
                    val merged = if (reset) {
                        // YT Music repeats entries inside a page; the list keys
                        // rows by videoId, so a duplicate would crash Compose.
                        tracks.distinctBy { it.videoId }
                    } else {
                        (state.results + tracks).distinctBy { it.videoId }
                    }
                    state.copy(
                        results = merged,
                        isLoading = false,
                        isLoadingMore = false,
                        hasMore = tracks.size >= PAGE_SIZE,
                        error = null,
                    )
                }
                nextPage = page + 1
            },
            onFailure = {
                // A page-1 failure leaves the already-reset (empty) results in
                // place; a load-more failure keeps the existing results but
                // drops `hasMore` so no further mismatched page is ever
                // appended. `nextPage` only advances on success, so a failed
                // search never queues a stale follow-up page.
                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        isLoadingMore = false,
                        hasMore = false,
                        error = SEARCH_FAILED,
                    )
                }
            },
        )
    }

    private suspend fun recordHistory(query: String) {
        addSearchHistory(query)
        val history = getSearchHistory().first()
        _uiState.update { it.copy(history = history) }
    }

    companion object {
        const val DEBOUNCE_MS = 300L
        const val PAGE_SIZE = 20
        const val NOT_CONNECTED = "Not connected to the desktop — open the extension and try again."
        const val SEARCH_FAILED = "Search failed — the desktop app is not reachable."
        const val ADD_FAILED = "Could not add the track to that playlist."
    }
}
