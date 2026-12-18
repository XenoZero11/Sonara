package com.ytmusic.remote.presentation.nowplaying.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/** Mute toggle + volume slider, both mirrored to the local player as they move. */
@Composable
fun VolumeControl(
    volume: Float,
    muted: Boolean,
    onVolumeChange: (Float) -> Unit,
    onVolumeChangeFinished: (Float) -> Unit,
    onMuteClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Same tap-vs-recomposition race as SeekBar: the finished callback can run
    // before the ViewModel's override recomposes this row, so the chosen value
    // is remembered locally instead of read from the `volume` parameter.
    var pendingVolume by remember { mutableStateOf<Float?>(null) }
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onMuteClick) {
            Icon(
                imageVector = if (muted || volume <= 0f) {
                    Icons.Default.VolumeOff
                } else {
                    Icons.Default.VolumeUp
                },
                contentDescription = if (muted) "Unmute" else "Mute",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Slider(
            value = (pendingVolume ?: volume).coerceIn(0f, 1f),
            onValueChange = { value ->
                pendingVolume = value
                onVolumeChange(value)
            },
            onValueChangeFinished = {
                val chosen = (pendingVolume ?: volume).coerceIn(0f, 1f)
                pendingVolume = null
                onVolumeChangeFinished(chosen)
            },
            modifier = Modifier.weight(1f),
        )
    }
}
