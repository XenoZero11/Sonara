package com.ytmusic.remote.presentation.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ytmusic.remote.data.model.HistoryEntry
import com.ytmusic.remote.data.repository.HistoryRepository
import com.ytmusic.remote.playback.PlayerController
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HistoryUiState(
    val entries: List<HistoryEntry> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
)

/**
 * State holder for the History screen: loads the latest 100 playback-history
 * rows from Supabase and plays a clicked row using the displayed history as
 * the playback queue, starting at the clicked row's position.
 */
@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val historyRepository: HistoryRepository,
    private val playerController: PlayerController,
) : ViewModel() {

    private val _uiState = MutableStateFlow(HistoryUiState())
    val uiState: StateFlow<HistoryUiState> = _uiState.asStateFlow()

    fun refresh() {
        if (_uiState.value.isLoading) return
        _uiState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            historyRepository.getRecent(HISTORY_LIMIT).fold(
                onSuccess = { entries ->
                    _uiState.update { it.copy(entries = entries, isLoading = false) }
                },
                onFailure = {
                    _uiState.update {
                        it.copy(isLoading = false, error = LOAD_FAILED)
                    }
                },
            )
        }
    }

    fun onEntryClick(entry: HistoryEntry) {
        val snapshot = _uiState.value.entries
        val index = snapshot.indexOfFirst { it === entry }.let { found ->
            if (found >= 0) {
                found
            } else {
                val matched = snapshot.indexOfFirst {
                    it.playedAt == entry.playedAt && it.track.videoId == entry.track.videoId
                }
                if (matched >= 0) matched else 0
            }
        }
        val queue = snapshot.map { it.track }
        viewModelScope.launch {
            playerController.playTrack(entry.track, queue, index).fold(
                onSuccess = { _uiState.update { it.copy(error = null) } },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(error = error.message ?: PLAY_FAILED)
                    }
                },
            )
        }
    }

    fun onErrorDismissed() {
        _uiState.update { it.copy(error = null) }
    }

    companion object {
        private const val HISTORY_LIMIT = 100
        const val LOAD_FAILED = "Could not load your history."
        const val PLAY_FAILED = "Could not play that song."
    }
}
