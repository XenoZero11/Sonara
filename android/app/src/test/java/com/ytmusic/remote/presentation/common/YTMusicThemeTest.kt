package com.ytmusic.remote.presentation.common

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Theme decisions that do not need a Compose runtime: the YouTube Music brand
 * colors, that dark is the default, and the Android 12+ gate for dynamic color
 * (Build.VERSION is 0 under `isReturnDefaultValues`, so the SDK check is a pure
 * function of the integer passed in).
 */
class YTMusicThemeTest {

    @Test
    fun `brand colors match YouTube Music`() {
        assertEquals(Color(0xFFFF0000), YTMusicColors.RED)
        assertEquals(Color(0xFF121212), YTMusicColors.DARK_SURFACE)
    }

    @Test
    fun `dark theme is the default`() {
        assertEquals(true, YTMusicThemeDefaults.DEFAULT_DARK)
    }

    @Test
    fun `dynamic color is gated on android 12 and on being requested`() {
        assertTrue(YTMusicThemeDefaults.shouldUseDynamicColor(sdkInt = 31, dynamicColor = true))
        assertTrue(YTMusicThemeDefaults.shouldUseDynamicColor(sdkInt = 34, dynamicColor = true))
        assertFalse(YTMusicThemeDefaults.shouldUseDynamicColor(sdkInt = 30, dynamicColor = true))
        assertFalse(YTMusicThemeDefaults.shouldUseDynamicColor(sdkInt = 24, dynamicColor = true))
        assertFalse(YTMusicThemeDefaults.shouldUseDynamicColor(sdkInt = 34, dynamicColor = false))
        assertFalse(YTMusicThemeDefaults.shouldUseDynamicColor(sdkInt = 30, dynamicColor = false))
    }
}
