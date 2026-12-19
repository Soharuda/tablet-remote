package com.example.tabletremote.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.TabletAndroid
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.example.tabletremote.AppPrefs

@Composable
fun ModeSelectScreen(prefs: AppPrefs, onPick: (String) -> Unit) {
    var pin by remember { mutableStateOf(prefs.pin) }
    val last = prefs.lastMode

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Tablet Remote", style = MaterialTheme.typography.headlineLarge)
        Text(
            "Choose what this device does. Everything works offline over Bluetooth / Wi-Fi Direct.",
            style = MaterialTheme.typography.bodyLarge,
        )

        ModeCard(
            icon = Icons.Default.TabletAndroid,
            title = "Host mode (Tablet)",
            body = "Runs a background service that controls this device's volume and Spotify.",
            highlight = last == "host",
            onClick = { onPick("host") },
        )
        ModeCard(
            icon = Icons.Default.PhoneAndroid,
            title = "Client mode (Phone)",
            body = "Remote control: connect to the tablet, change volume, pick playlists.",
            highlight = last == "client",
            onClick = { onPick("client") },
        )

        OutlinedTextField(
            value = pin,
            onValueChange = {
                pin = it.filter { c -> c.isLetterOrDigit() }.take(12)
                prefs.pin = pin
            },
            label = { Text("Pairing PIN (same on both devices)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ModeCard(
    icon: ImageVector,
    title: String,
    body: String,
    highlight: Boolean,
    onClick: () -> Unit,
) {
    ElevatedCard(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(48.dp))
            Spacer(Modifier.width(16.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Text(body, style = MaterialTheme.typography.bodyMedium)
                if (highlight) {
                    Text("Last used", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}
