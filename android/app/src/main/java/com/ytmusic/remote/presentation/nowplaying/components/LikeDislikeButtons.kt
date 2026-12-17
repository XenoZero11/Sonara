package com.ytmusic.remote.presentation.nowplaying.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ytmusic.remote.data.model.LikeStatus

/** Thumbs up / thumbs down, filled when the desktop reports that rating. */
@Composable
fun LikeDislikeButtons(
    likeStatus: LikeStatus,
    enabled: Boolean,
    onLikeClick: () -> Unit,
    onDislikeClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        IconButton(onClick = onLikeClick, enabled = enabled) {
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
        IconButton(onClick = onDislikeClick, enabled = enabled) {
            Icon(
                imageVector = if (likeStatus == LikeStatus.DISLIKE) {
                    Icons.Filled.ThumbDown
                } else {
                    Icons.Outlined.ThumbDown
                },
                contentDescription = if (likeStatus == LikeStatus.DISLIKE) "Disliked" else "Dislike",
                tint = if (likeStatus == LikeStatus.DISLIKE) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}
