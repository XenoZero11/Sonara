package com.ytmusic.remote.presentation.nowplaying

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Pure sizing policy for the Now Playing screen.
 *
 * The fixed controls under the artwork add up to [BASE_FIXED_HEIGHT] at the
 * default font scale, plus [SCALABLE_TEXT_HEIGHT] worth of text that grows
 * with the user's font scale setting. On short viewports the artwork shrinks
 * by the remaining height so the controls never overflow or overlap; on tall
 * phones it is capped at [ARTWORK_WIDTH_FRACTION] of the content width.
 */
internal object NowPlayingLayout {
    const val ARTWORK_WIDTH_FRACTION = 0.82f

    // Header 48 + gap 8 + gap 20 + 2-line title 64 + artist 24 + gap 8 +
    // like 48 + seek bar 64 + gap 4 + controls 68 + gap 4 + volume 48 +
    // gap 8 + queue button 40 + bottom gap 12.
    private val BASE_FIXED_HEIGHT = 468.dp

    // Title (2 lines x 32) + artist (24) + seek labels (16).
    private val SCALABLE_TEXT_HEIGHT = 104.dp

    fun fixedHeight(fontScale: Float): Dp =
        BASE_FIXED_HEIGHT + SCALABLE_TEXT_HEIGHT * (fontScale.coerceAtLeast(1f) - 1f)

    fun artworkSize(
        viewportWidth: Dp,
        viewportHeight: Dp,
        fontScale: Float,
    ): Dp {
        val widthCap = (viewportWidth * ARTWORK_WIDTH_FRACTION).coerceAtLeast(0.dp)
        val heightCap = (viewportHeight - fixedHeight(fontScale)).coerceAtLeast(0.dp)
        return if (widthCap < heightCap) widthCap else heightCap
    }
}
