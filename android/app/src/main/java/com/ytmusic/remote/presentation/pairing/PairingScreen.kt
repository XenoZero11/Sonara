package com.ytmusic.remote.presentation.pairing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.journeyapps.barcodescanner.ScanContract
import com.ytmusic.remote.data.model.ConnectionState
import com.ytmusic.remote.util.QRCodeScanner

/**
 * First-run pairing: scan the desktop extension's QR code, or type the
 * desktop address and room id by hand. [onPaired] fires once the control socket
 * reports [ConnectionState.Connected].
 */
@Composable
fun PairingScreen(
    onPaired: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PairingViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val connectionState by viewModel.connectionState.collectAsStateWithLifecycle()

    val scanLauncher = androidx.activity.compose.rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let(viewModel::onQrScanned)
    }

    LaunchedEffect(connectionState) {
        if (connectionState is ConnectionState.Connected) onPaired()
    }

    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = "Pair your desktop",
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(
                text = "Open YT Music Remote on your computer and scan its QR code. " +
                    "Keep the phone on the same Wi-Fi network.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Button(
                onClick = { scanLauncher.launch(QRCodeScanner.options()) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Scan QR code")
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            Text(
                text = "Or enter the details manually",
                style = MaterialTheme.typography.titleMedium,
            )
            OutlinedTextField(
                value = uiState.serverInput,
                onValueChange = viewModel::onServerInputChange,
                label = { Text("Desktop address") },
                placeholder = { Text("192.168.1.50:8766") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Next,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = uiState.roomInput,
                onValueChange = viewModel::onRoomInputChange,
                label = { Text("Room ID") },
                placeholder = { Text("ytm_abc123") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Done,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = viewModel::onConnectClick,
                enabled = uiState.serverInput.isNotBlank() && uiState.roomInput.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Connect")
            }

            ConnectionStatus(connectionState)

            uiState.error?.let { error ->
                Text(
                    text = error,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun ConnectionStatus(state: ConnectionState) {
    when (state) {
        ConnectionState.Disconnected -> Unit
        ConnectionState.Connecting -> RowWithProgress("Connecting…")
        ConnectionState.Connected -> Text(
            text = "Connected",
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.bodyMedium,
        )
        is ConnectionState.Reconnecting -> RowWithProgress(
            "Reconnecting… (attempt ${state.attempt})",
        )
    }
}

@Composable
private fun RowWithProgress(label: String) {
    androidx.compose.foundation.layout.Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CircularProgressIndicator(modifier = Modifier.height(20.dp))
        Text(text = label, style = MaterialTheme.typography.bodyMedium)
    }
}
