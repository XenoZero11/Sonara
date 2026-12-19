package com.ytmusic.remote.presentation.nowplaying.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.ytmusic.remote.data.model.LikeStatus

/** Thumbs up, filled and tinted when the current track is liked. */
@Composable
fun LikeButton(
    likeStatus: LikeStatus,
    enabled: Boolean,
    onLikeClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    IconButton(
        onClick = onLikeClick,
        enabled = enabled,
        modifier = modifier,
    ) {
        Icon(
            imageVector = if (likeStatus == LikeStatus.LIKE) {
                Icons.Filled.ThumbUp
            } else {
                Icons.Outlined.ThumbUp
            },
            contentDescription = if (likeStatus == LikeStatus.LIKE) "Liked" else "Like",
            tint = if (likeStatus == LikeStatus.LIKE) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}
