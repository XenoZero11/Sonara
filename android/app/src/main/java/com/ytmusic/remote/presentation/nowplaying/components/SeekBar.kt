package com.ytmusic.remote.presentation.nowplaying.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

/** Seekable progress bar with elapsed / total labels. */
@Composable
fun SeekBar(
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    onSeekFinished: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val enabled = durationMs > 0L
    val progress = if (enabled) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    // A tap fires onValueChange and onValueChangeFinished in the same input
    // event, before the ViewModel's pending scrub position has recomposed this
    // component. Remember the latest slider value locally so the finished
    // callback reports what the user picked, not the previous `positionMs`.
    var pendingProgress by remember { mutableStateOf<Float?>(null) }
    Column(modifier = modifier) {
        Slider(
            value = pendingProgress ?: progress,
            onValueChange = { value ->
                pendingProgress = value
                onSeek((value * durationMs).toLong())
            },
            onValueChangeFinished = {
                val chosen = pendingProgress ?: progress
                pendingProgress = null
                onSeekFinished((chosen * durationMs).toLong())
            },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatPosition(positionMs),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = formatPosition(durationMs),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

fun formatPosition(millis: Long): String {
    val safe = millis.coerceAtLeast(0L)
    val totalSeconds = safe / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%d:%02d".format(minutes, seconds)
}
