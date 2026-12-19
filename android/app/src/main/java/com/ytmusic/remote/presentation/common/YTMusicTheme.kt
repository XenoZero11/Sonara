package com.ytmusic.remote.presentation.common

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.ytmusic.remote.domain.theme.AppTheme

/** YouTube Music brand colors (red accent, near-black dark surface). */
object YTMusicColors {
    val RED = Color(0xFFFF0000)
    val DARK_SURFACE = Color(0xFF121212)
    val DARK_BACKGROUND = Color(0xFF121212)
    val DARK_SURFACE_VARIANT = Color(0xFF282828)
    val DARK_ON_SURFACE = Color(0xFFF1F1F1)
    val DARK_ON_SURFACE_VARIANT = Color(0xFFB3B3B3)
}

/** Pure theme decisions, testable without a Compose runtime. */
object YTMusicThemeDefaults {
    /** Material 3, dark by default (YouTube Music is a dark-first UI). */
    const val DEFAULT_DARK = true

    /**
     * Dynamic color (Material You) is only available on Android 12 / API 31+,
     * and can be turned off by the caller.
     */
    fun shouldUseDynamicColor(sdkInt: Int, dynamicColor: Boolean): Boolean =
        dynamicColor && sdkInt >= Build.VERSION_CODES.S
}

/**
 * Dark scheme pinned to the brand: red primary and `#121212` surfaces instead
 * of the purple Material baseline.
 */
private val YTMusicDarkColors = darkColorScheme(
    primary = YTMusicColors.RED,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF5C0000),
    onPrimaryContainer = Color(0xFFFFDAD6),
    secondary = Color(0xFFFF5252),
    onSecondary = Color.Black,
    background = YTMusicColors.DARK_BACKGROUND,
    onBackground = YTMusicColors.DARK_ON_SURFACE,
    surface = YTMusicColors.DARK_SURFACE,
    onSurface = YTMusicColors.DARK_ON_SURFACE,
    surfaceVariant = YTMusicColors.DARK_SURFACE_VARIANT,
    onSurfaceVariant = YTMusicColors.DARK_ON_SURFACE_VARIANT,
    outline = Color(0xFF8E8E8E),
)

/**
 * Dark theme without any red accents — cool blue primary, neutral surfaces.
 * Intentionally does not use dynamic color so it stays consistent everywhere.
 */
internal val SonaraDarkColors = darkColorScheme(
    primary = Color(0xFF8AB4F8),
    onPrimary = Color(0xFF0A1A2F),
    primaryContainer = Color(0xFF1F3A5F),
    onPrimaryContainer = Color(0xFFD6E4FF),
    secondary = Color(0xFFB0C4DE),
    onSecondary = Color(0xFF0A1A2F),
    background = Color(0xFF101214),
    onBackground = Color(0xFFE5E7EB),
    surface = Color(0xFF14171A),
    onSurface = Color(0xFFE8EAED),
    surfaceVariant = Color(0xFF262A2F),
    onSurfaceVariant = Color(0xFFAFB4BB),
    outline = Color(0xFF8A9099),
)

/**
 * App theme: Material 3, dark by default, YouTube Music brand colors, and
 * dynamic color on Android 12+ when enabled. Even on Android 12+ the brand
 * primary and dark surface stay pinned so the app still looks like YT Music.
 */
@Composable
fun YTMusicTheme(
    theme: AppTheme = AppTheme.DEFAULT,
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val sdkInt = Build.VERSION.SDK_INT
    val useDynamic = YTMusicThemeDefaults.shouldUseDynamicColor(sdkInt, dynamicColor)
    val colorScheme = when (theme) {
        AppTheme.YOUTUBE_MUSIC ->
            if (useDynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                dynamicDarkColorScheme(context).copy(
                    primary = YTMusicColors.RED,
                    onPrimary = Color.White,
                    background = YTMusicColors.DARK_BACKGROUND,
                    surface = YTMusicColors.DARK_SURFACE,
                )
            } else {
                YTMusicDarkColors
            }
        AppTheme.DARK_NO_RED -> SonaraDarkColors
    }
    MaterialTheme(colorScheme = colorScheme, content = content)
}
