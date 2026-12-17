package com.ytmusic.remote.data

/**
 * Static app metadata shown in Settings > About.
 *
 * A tiny value holder instead of injecting `BuildConfig` or a `Context`: unit
 * tests construct it directly and Hilt fills it from the package manager in
 * `AppModule` (AGP 9 does not generate `BuildConfig` unless asked).
 */
data class AppInfo(
    val versionName: String,
)
