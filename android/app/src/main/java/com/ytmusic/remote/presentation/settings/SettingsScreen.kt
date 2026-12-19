package com.ytmusic.remote.presentation.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ytmusic.remote.domain.theme.AppTheme

/**
 * Settings: account info, app version, and logout. Every action delegates to
 * [SettingsViewModel]; this file only renders state.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.error) {
        val error = state.error ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message = error, actionLabel = "Dismiss")
        viewModel.onErrorDismissed()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(title = { Text("Settings") })
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            SectionHeader("Account")

            ListItem(
                headlineContent = { Text(state.email ?: "Not signed in") },
                supportingContent = { Text("Signed in with Supabase") },
                leadingContent = { Icon(Icons.Default.AccountCircle, contentDescription = null) },
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            SectionHeader("Theme")

            AppTheme.entries.forEach { theme ->
                ListItem(
                    headlineContent = { Text(theme.displayName()) },
                    supportingContent = { Text(theme.description()) },
                    trailingContent = {
                        RadioButton(
                            selected = state.theme == theme,
                            onClick = { viewModel.onThemeSelected(theme) },
                        )
                    },
                    modifier = Modifier.selectable(
                        selected = state.theme == theme,
                        onClick = { viewModel.onThemeSelected(theme) },
                        role = Role.RadioButton,
                    ),
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            SectionHeader("About")

            ListItem(
                headlineContent = { Text("Sonara") },
                supportingContent = { Text("Version ${state.appVersion}") },
                leadingContent = { Icon(Icons.Default.Info, contentDescription = null) },
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            Button(
                onClick = viewModel::onLogout,
                enabled = !state.isLoggingOut,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Icon(Icons.Default.Logout, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (state.isLoggingOut) "Logging out…" else "Log out")
            }
        }
    }
}

private fun AppTheme.displayName(): String = when (this) {
    AppTheme.YOUTUBE_MUSIC -> "YouTube Music"
    AppTheme.DARK_NO_RED -> "Dark"
}

private fun AppTheme.description(): String = when (this) {
    AppTheme.YOUTUBE_MUSIC -> "Dark theme with YouTube Music red accents"
    AppTheme.DARK_NO_RED -> "Dark theme without red accents"
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}
