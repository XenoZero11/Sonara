package com.ytmusic.remote.domain.theme

/** Application theme option. */
enum class AppTheme(val storageKey: String) {
    /** Dark theme with YouTube Music red accents (default). */
    YOUTUBE_MUSIC("youtube_music"),
    /** Dark theme without red accents. */
    DARK_NO_RED("dark_no_red");

    companion object {
        val DEFAULT = YOUTUBE_MUSIC

        fun fromStorage(value: String?): AppTheme = value?.let { stored ->
            entries.firstOrNull { it.storageKey == stored }
        } ?: DEFAULT
    }
}
