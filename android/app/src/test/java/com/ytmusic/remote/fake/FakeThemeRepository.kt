package com.ytmusic.remote.fake

import com.ytmusic.remote.domain.theme.AppTheme
import com.ytmusic.remote.domain.theme.ThemeRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** In-memory [ThemeRepository] for ViewModel tests. */
class FakeThemeRepository(initial: AppTheme = AppTheme.DEFAULT) : ThemeRepository {

    private val state = MutableStateFlow(initial)
    override val theme: StateFlow<AppTheme> = state.asStateFlow()

    val setCalls = mutableListOf<AppTheme>()

    override fun setTheme(theme: AppTheme) {
        setCalls += theme
        state.value = theme
    }

    fun emit(theme: AppTheme) {
        state.value = theme
    }
}
