package com.ytmusic.remote.domain.theme

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Theme option contract: YouTube Music (red) stays the default, the no-red
 * dark theme is selectable, and unknown persisted values fall back safely.
 */
class AppThemeTest {

    @Test
    fun `youtube music is the default theme`() {
        assertEquals(AppTheme.YOUTUBE_MUSIC, AppTheme.DEFAULT)
    }

    @Test
    fun `theme options round trip through their storage keys`() {
        AppTheme.entries.forEach { theme ->
            assertEquals(theme, AppTheme.fromStorage(theme.storageKey))
        }
        assertEquals(AppTheme.DARK_NO_RED, AppTheme.fromStorage("dark_no_red"))
    }

    @Test
    fun `missing or unknown stored value falls back to the default`() {
        assertEquals(AppTheme.YOUTUBE_MUSIC, AppTheme.fromStorage(null))
        assertEquals(AppTheme.YOUTUBE_MUSIC, AppTheme.fromStorage(""))
        assertEquals(AppTheme.YOUTUBE_MUSIC, AppTheme.fromStorage("purple"))
    }
}
