package com.ytmusic.remote.presentation.upload

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ytmusic.remote.data.media.MediaFileReader
import com.ytmusic.remote.data.media.PickedAudio
import com.ytmusic.remote.data.media.PickedImage
import com.ytmusic.remote.data.media.defaultTitleFromFileName
import com.ytmusic.remote.data.model.UploadTrackInput
import com.ytmusic.remote.data.repository.TrackRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class UploadUiState(
    val hasAudio: Boolean = false,
    val fileName: String? = null,
    val durationMs: Long = 0L,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val hasCover: Boolean = false,
    val coverName: String? = null,
    val isUploading: Boolean = false,
    val error: String? = null,
    val isUploaded: Boolean = false,
)

/**
 * State machine for uploading a user-owned MP3 (plus optional cover) to
 * Supabase Storage through [TrackRepository].
 *
 * Files are read through [MediaFileReader] from SAF content URIs handed in by
 * the screen; the raw bytes stay private here until [onSubmit] builds the
 * [UploadTrackInput] payload.
 */
@HiltViewModel
class UploadViewModel @Inject constructor(
    private val reader: MediaFileReader,
    private val trackRepository: TrackRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(UploadUiState())
    val uiState: StateFlow<UploadUiState> = _uiState.asStateFlow()

    private var pickedAudio: PickedAudio? = null
    private var pickedCover: PickedImage? = null

    fun onAudioPicked(uriString: String) {
        reader.readAudio(uriString).fold(
            onSuccess = { audio ->
                pickedAudio = audio
                _uiState.update { state ->
                    state.copy(
                        hasAudio = true,
                        fileName = audio.fileName,
                        durationMs = audio.durationMs,
                        title = if (state.title.isBlank()) {
                            defaultTitleFromFileName(audio.fileName)
                        } else {
                            state.title
                        },
                        error = null,
                    )
                }
            },
            onFailure = {
                _uiState.update { it.copy(error = AUDIO_READ_FAILED) }
            },
        )
    }

    fun onCoverPicked(uriString: String) {
        reader.readImage(uriString).fold(
            onSuccess = { image ->
                pickedCover = image
                _uiState.update {
                    it.copy(
                        hasCover = true,
                        coverName = "cover.${image.extension}",
                        error = null,
                    )
                }
            },
            onFailure = {
                _uiState.update { it.copy(error = COVER_READ_FAILED) }
            },
        )
    }

    fun onTitleChange(value: String) {
        _uiState.update { it.copy(title = value) }
    }

    fun onArtistChange(value: String) {
        _uiState.update { it.copy(artist = value) }
    }

    fun onAlbumChange(value: String) {
        _uiState.update { it.copy(album = value) }
    }

    fun onSubmit() {
        val state = _uiState.value
        val audio = pickedAudio
        if (state.isUploading || audio == null || state.title.isBlank()) return

        _uiState.update { it.copy(isUploading = true, error = null) }
        viewModelScope.launch {
            try {
                val input = UploadTrackInput(
                    title = state.title.trim(),
                    artist = state.artist.trim().takeIf { it.isNotEmpty() },
                    album = state.album.trim().takeIf { it.isNotEmpty() },
                    durationMs = state.durationMs,
                    audioBytes = audio.bytes,
                    coverBytes = pickedCover?.bytes,
                    coverExtension = pickedCover?.extension,
                )
                trackRepository.uploadTrack(input).fold(
                    onSuccess = {
                        _uiState.update { it.copy(isUploaded = true) }
                    },
                    onFailure = { error ->
                        _uiState.update {
                            it.copy(error = error.message ?: UPLOAD_FAILED)
                        }
                    },
                )
            } finally {
                _uiState.update { it.copy(isUploading = false) }
            }
        }
    }

    fun onErrorDismissed() {
        _uiState.update { it.copy(error = null) }
    }

    companion object {
        const val AUDIO_READ_FAILED = "Could not read that audio file."
        const val COVER_READ_FAILED = "Could not read that cover image."
        const val UPLOAD_FAILED = "Upload failed."
    }
}
