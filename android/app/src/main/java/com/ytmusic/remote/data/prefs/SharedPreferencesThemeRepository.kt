package com.ytmusic.remote.data.prefs

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.ytmusic.remote.domain.theme.AppTheme
import com.ytmusic.remote.domain.theme.ThemeRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@Singleton
class SharedPreferencesThemeRepository @Inject constructor(
    @ApplicationContext context: Context,
) : ThemeRepository {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("sonara_theme_prefs", Context.MODE_PRIVATE)

    private val state = MutableStateFlow(AppTheme.fromStorage(prefs.getString(KEY, null)))
    override val theme: StateFlow<AppTheme> = state.asStateFlow()

    override fun setTheme(theme: AppTheme) {
        prefs.edit { putString(KEY, theme.storageKey) }
        state.value = theme
    }

    companion object {
        private const val KEY = "theme"
    }
}
