package com.example.tabletremote.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.tabletremote.client.ClientViewModel

/** Lets the phone pick which paired Bluetooth device is the tablet (used by the Bluetooth fallback). */
@Composable
fun TabletCard(vm: ClientViewModel) {
    val ctx = LocalContext.current
    val name by vm.tabletName.collectAsStateWithLifecycle()
    var showPicker by remember { mutableStateOf(false) }

    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Host device (for the Bluetooth fallback)", style = MaterialTheme.typography.titleMedium)
                Text(name ?: "Not chosen yet", style = MaterialTheme.typography.bodyMedium)
            }
            OutlinedButton(onClick = { showPicker = true }) { Text("Choose") }
        }
    }

    if (showPicker) {
        val devices = remember { vm.pairedDevices() }
        AlertDialog(
            onDismissRequest = { showPicker = false },
            title = { Text("Paired Bluetooth devices") },
            text = {
                Column {
                    if (devices.isEmpty()) {
                        Text("Nothing paired yet. Open Bluetooth settings and pair the other device first.")
                    }
                    devices.forEach { d ->
                        TextButton(
                            onClick = {
                                vm.chooseTablet(d.first, d.second)
                                showPicker = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(d.first) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showPicker = false
                    ctx.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                }) { Text("Bluetooth settings") }
            },
            dismissButton = { TextButton(onClick = { showPicker = false }) { Text("Cancel") } },
        )
    }
}
