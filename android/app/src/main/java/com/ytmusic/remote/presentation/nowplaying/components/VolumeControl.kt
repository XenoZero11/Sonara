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
            value = volume.coerceIn(0f, 1f),
            onValueChange = onVolumeChange,
            onValueChangeFinished = { onVolumeChangeFinished(volume) },
            modifier = Modifier.weight(1f),
        )
    }
}
