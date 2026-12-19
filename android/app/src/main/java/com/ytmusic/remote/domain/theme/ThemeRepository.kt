package com.ytmusic.remote.domain.theme

import kotlinx.coroutines.flow.StateFlow

/** Persisted, app-wide theme selection. */
interface ThemeRepository {
    val theme: StateFlow<AppTheme>
    fun setTheme(theme: AppTheme)
}
