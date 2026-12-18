package com.ytmusic.remote.presentation.upload

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private val AUDIO_MIME_TYPES = arrayOf("audio/mpeg", "audio/mp3")
private val IMAGE_MIME_TYPES = arrayOf("image/jpeg", "image/png", "image/webp")

/**
 * Upload screen: pick an MP3 and an optional cover through the Storage Access
 * Framework, fill in metadata, and submit. No storage permission is requested;
 * SAF grants per-URI read access.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UploadScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: UploadViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    val audioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.onAudioPicked(uri.toString())
    }
    val coverPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.onCoverPicked(uri.toString())
    }

    LaunchedEffect(state.isUploaded) {
        if (state.isUploaded) onBack()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("Upload") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Button(
                onClick = { audioPicker.launch(AUDIO_MIME_TYPES) },
                enabled = !state.isUploading,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Choose MP3")
            }

            if (state.hasAudio) {
                Text(
                    text = state.fileName.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = formatDuration(state.durationMs),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            OutlinedTextField(
                value = state.title,
                onValueChange = viewModel::onTitleChange,
                label = { Text("Judul") },
                singleLine = true,
                enabled = !state.isUploading,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state.artist,
                onValueChange = viewModel::onArtistChange,
                label = { Text("Artis") },
                singleLine = true,
                enabled = !state.isUploading,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state.album,
                onValueChange = viewModel::onAlbumChange,
                label = { Text("Album") },
                singleLine = true,
                enabled = !state.isUploading,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedButton(
                onClick = { coverPicker.launch(IMAGE_MIME_TYPES) },
                enabled = !state.isUploading,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Choose cover (optional)")
            }

            if (state.hasCover) {
                Text(
                    text = state.coverName.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            state.error?.let { error ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = viewModel::onErrorDismissed) {
                        Text("Dismiss")
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Button(
                onClick = viewModel::onSubmit,
                enabled = !state.isUploading && state.hasAudio,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Upload")
            }

            if (state.isUploading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

private fun formatDuration(durationMs: Long): String {
    val totalSeconds = durationMs.coerceAtLeast(0L) / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}
