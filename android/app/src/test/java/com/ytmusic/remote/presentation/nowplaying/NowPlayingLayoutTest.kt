package com.ytmusic.remote.presentation.nowplaying

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure sizing policy for Now Playing: the artwork must shrink on short
 * viewports so the fixed controls below it never overflow or overlap.
 */
class NowPlayingLayoutTest {

    @Test
    fun `tall phone caps artwork at the width fraction`() {
        val viewportWidth = 363.dp
        val viewportHeight = 786.dp

        val artwork = NowPlayingLayout.artworkSize(viewportWidth, viewportHeight, fontScale = 1f)

        assertEquals(viewportWidth.value * 0.82f, artwork.value, 0.01f)
        assertTrue(NowPlayingLayout.fixedHeight(1f) + artwork <= viewportHeight)
    }

    @Test
    fun `short 360x800 phone shrinks artwork so all controls fit`() {
        // 360dp wide screen minus 24dp horizontal padding per side, and the
        // viewport left after status bar + 3-button bottom navigation bar.
        val viewportWidth = 312.dp
        val viewportHeight = 652.dp

        val artwork = NowPlayingLayout.artworkSize(viewportWidth, viewportHeight, fontScale = 1f)

        assertTrue("artwork should be positive on a normal phone", artwork > 0.dp)
        assertTrue("artwork should shrink below the 82% width cap", artwork < viewportWidth * 0.82f)
        assertTrue(
            "fixed controls plus artwork must fit inside the viewport",
            NowPlayingLayout.fixedHeight(1f) + artwork <= viewportHeight,
        )
    }

    @Test
    fun `larger font scale shrinks artwork further`() {
        val viewportWidth = 312.dp
        val viewportHeight = 652.dp

        val normal = NowPlayingLayout.artworkSize(viewportWidth, viewportHeight, fontScale = 1f)
        val large = NowPlayingLayout.artworkSize(viewportWidth, viewportHeight, fontScale = 1.3f)

        assertTrue(large < normal)
        assertTrue(
            "larger text controls must still fit inside the viewport",
            NowPlayingLayout.fixedHeight(1.3f) + large <= viewportHeight,
        )
    }

    @Test
    fun `very short viewport collapses artwork instead of going negative`() {
        val artwork = NowPlayingLayout.artworkSize(
            viewportWidth = 300.dp,
            viewportHeight = 200.dp,
            fontScale = 1f,
        )

        assertEquals(0.dp, artwork)
    }

    @Test
    fun `font scale below one does not shrink the fixed budget`() {
        assertEquals(NowPlayingLayout.fixedHeight(1f), NowPlayingLayout.fixedHeight(0.85f))
    }
}
