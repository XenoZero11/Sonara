package com.ytmusic.remote.presentation.nowplaying

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ytmusic.remote.presentation.nowplaying.components.AmbientBackground
import com.ytmusic.remote.presentation.nowplaying.components.LikeButton
import com.ytmusic.remote.presentation.nowplaying.components.PlaybackControls
import com.ytmusic.remote.presentation.nowplaying.components.QueueSheet
import com.ytmusic.remote.presentation.nowplaying.components.SeekBar
import com.ytmusic.remote.presentation.nowplaying.components.TrackArtwork
import com.ytmusic.remote.presentation.nowplaying.components.TrackMenu
import com.ytmusic.remote.presentation.nowplaying.components.VolumeControl

@Composable
fun NowPlayingScreen(
    modifier: Modifier = Modifier,
    viewModel: NowPlayingViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showQueue by remember { mutableStateOf(false) }

    Box(modifier = modifier.fillMaxSize()) {
        AmbientBackground(artworkUrl = state.track?.thumbnailUrl)

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(
                        WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
                    ),
                )
                .padding(horizontal = 24.dp),
        ) {
            val artworkSize = NowPlayingLayout.artworkSize(
                viewportWidth = maxWidth,
                viewportHeight = maxHeight,
                fontScale = LocalDensity.current.fontScale,
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Now Playing",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    TrackMenu(
                        enabled = state.hasTrack,
                        onQueueClick = { showQueue = true },
                    )
                }

                Spacer(Modifier.height(8.dp))

                TrackArtwork(
                    artworkUrl = state.track?.thumbnailUrl,
                    title = state.track?.title,
                    modifier = Modifier.size(artworkSize),
                )

                Spacer(Modifier.height(20.dp))

                Text(
                    text = state.track?.title ?: "Nothing playing",
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = state.track?.artist ?: "Pick a song from your library",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(8.dp))

                LikeButton(
                    likeStatus = state.likeStatus,
                    enabled = state.hasTrack,
                    onLikeClick = viewModel::onLikeClick,
                )

                SeekBar(
                    positionMs = state.positionMs,
                    durationMs = state.durationMs,
                    onSeek = viewModel::onSeek,
                    onSeekFinished = viewModel::onSeekFinished,
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(4.dp))

                PlaybackControls(
                    shuffle = state.shuffle,
                    repeatMode = state.repeatMode,
                    isPlaying = state.isPlaying,
                    onShuffleClick = viewModel::onShuffleClick,
                    onPreviousClick = viewModel::onPreviousClick,
                    onPlayPauseClick = {
                        if (state.isPlaying) viewModel.onPauseClick() else viewModel.onPlayClick()
                    },
                    onNextClick = viewModel::onNextClick,
                    onRepeatClick = viewModel::onRepeatClick,
                )

                Spacer(Modifier.height(4.dp))

                VolumeControl(
                    volume = state.volume,
                    muted = state.muted,
                    onVolumeChange = viewModel::onVolumeChange,
                    onVolumeChangeFinished = viewModel::onVolumeChangeFinished,
                    onMuteClick = viewModel::onMuteClick,
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(8.dp))

                Surface(
                    onClick = { showQueue = true },
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    shape = MaterialTheme.shapes.large,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Default.QueueMusic, contentDescription = null)
                        Text(
                            text = "Queue",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
            }
        }

        if (showQueue) {
            QueueSheet(
                queue = state.queue,
                currentIndex = state.currentIndex,
                onDismiss = { showQueue = false },
                onTrackClick = { index ->
                    showQueue = false
                    viewModel.onQueueTrackClick(index)
                },
            )
        }

        val error = state.error
        if (error != null) {
            Snackbar(
                action = {
                    IconButton(onClick = viewModel::onErrorDismissed) {
                        Icon(Icons.Default.Close, contentDescription = "Dismiss error")
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
                    )
                    .padding(16.dp),
            ) {
                Text(error)
            }
        }
    }
}
