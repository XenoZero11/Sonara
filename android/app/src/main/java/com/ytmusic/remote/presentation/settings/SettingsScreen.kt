package com.ytmusic.remote.presentation.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ytmusic.remote.data.model.ConnectionState
import com.ytmusic.remote.presentation.library.OfflineBanner

/**
 * Settings: connection status and server-URL override, room id (read-only),
 * clear cache, logout and about. Every button delegates to [SettingsViewModel];
 * this file only renders state.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    onBack: () -> Unit = {},
    onLoggedOut: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showLicenses by remember { mutableStateOf(false) }

    LaunchedEffect(state.error) {
        val error = state.error ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message = error, actionLabel = "Dismiss")
        viewModel.onErrorDismissed()
    }
    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message = message)
        viewModel.onMessageDismissed()
    }
    LaunchedEffect(state.isLoggedOut) {
        if (!state.isLoggedOut) return@LaunchedEffect
        viewModel.onLogoutHandled()
        onLoggedOut()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            if (state.connectionState !is ConnectionState.Connected) {
                OfflineBanner()
            }

            SectionHeader("Connection")

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .background(statusColor(state.connectionState), CircleShape),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "Connection status",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = state.connectionLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            OutlinedTextField(
                value = state.serverUrlInput,
                onValueChange = viewModel::onServerUrlChange,
                singleLine = true,
                label = { Text("Server URL") },
                supportingText = {
                    Text("From QR pairing — edit to override the desktop address.")
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Button(
                onClick = viewModel::onSaveServerUrl,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                Text("Save & reconnect")
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text(
                    text = "Room ID",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = state.roomId ?: "Not paired",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = "Read-only — regenerate it from the extension popup.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            SectionHeader("Storage")

            ListItem(
                headlineContent = { Text("Clear cache") },
                supportingContent = {
                    Text("Removes cached songs, playlists and search history from this device.")
                },
                leadingContent = { Icon(Icons.Default.DeleteSweep, contentDescription = null) },
                trailingContent = {
                    OutlinedButton(
                        onClick = viewModel::onClearCache,
                        enabled = !state.isClearingCache,
                    ) {
                        Text(if (state.isClearingCache) "Clearing…" else "Clear")
                    }
                },
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            SectionHeader("Account")

            ListItem(
                headlineContent = { Text("Log out") },
                supportingContent = {
                    Text("Clears the saved cookie and pairing, disconnects, and returns to pairing.")
                },
                leadingContent = { Icon(Icons.Default.Logout, contentDescription = null) },
                trailingContent = {
                    Button(
                        onClick = viewModel::onLogout,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                    ) {
                        Text("Log out")
                    }
                },
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            SectionHeader("About")

            ListItem(
                headlineContent = { Text("Version") },
                trailingContent = { Text(state.appVersion) },
                leadingContent = { Icon(Icons.Default.Info, contentDescription = null) },
            )
            ListItem(
                headlineContent = { Text("Open-source licenses") },
                supportingContent = { Text("Libraries used by this app") },
                leadingContent = { Icon(Icons.Default.Info, contentDescription = null) },
                modifier = Modifier.clickable { showLicenses = true },
            )
        }
    }

    if (showLicenses) {
        AlertDialog(
            onDismissRequest = { showLicenses = false },
            title = { Text("Open-source licenses") },
            text = {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = LICENSES_TEXT,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showLicenses = false }) { Text("Close") }
            },
        )
    }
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

@Composable
private fun statusColor(state: ConnectionState): Color = when (state) {
    ConnectionState.Connected -> Color(0xFF2E7D32)
    ConnectionState.Connecting, is ConnectionState.Reconnecting -> Color(0xFFF9A825)
    ConnectionState.Disconnected -> MaterialTheme.colorScheme.error
}

/** Static attribution list; every dependency is Apache-2.0 (or compatible). */
internal const val LICENSES_TEXT =
    "This app is built with open-source software:\n\n" +
        "• Kotlin, kotlinx.coroutines — Apache License 2.0\n" +
        "• AndroidX / Jetpack Compose / Material 3 — Apache License 2.0\n" +
        "• Dagger Hilt — Apache License 2.0\n" +
        "• Room — Apache License 2.0\n" +
        "• OkHttp, Retrofit, Moshi — Apache License 2.0\n" +
        "• AndroidX Media3 (ExoPlayer) — Apache License 2.0\n" +
        "• Coil — Apache License 2.0\n" +
        "• ZXing Android Embedded — Apache License 2.0\n\n" +
        "Full license texts are available from each project's repository."
