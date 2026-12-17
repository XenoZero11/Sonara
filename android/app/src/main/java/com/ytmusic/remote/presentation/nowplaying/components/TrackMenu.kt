package com.ytmusic.remote.presentation.nowplaying.components

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

/**
 * Three-dot overflow menu: start a radio from the current track and open the
 * queue. Playlist actions live in the Library tab, where there is a playlist
 * to act on.
 */
@Composable
fun TrackMenu(
    enabled: Boolean,
    onRadioClick: () -> Unit,
    onQueueClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        IconButton(onClick = { expanded = true }, enabled = enabled) {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = "More options",
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("Start radio") },
                leadingIcon = { Icon(Icons.Default.Radio, contentDescription = null) },
                onClick = {
                    expanded = false
                    onRadioClick()
                },
            )
            DropdownMenuItem(
                text = { Text("Queue") },
                leadingIcon = { Icon(Icons.Default.QueueMusic, contentDescription = null) },
                onClick = {
                    expanded = false
                    onQueueClick()
                },
            )
        }
    }
}
