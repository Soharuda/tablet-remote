package com.example.tabletremote.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.tabletremote.transport.NearbyCap
import com.example.tabletremote.transport.TransportInfo

/** Shown only when Nearby can't run on this device and the app will rely on Bluetooth alone. */
@Composable
fun TransportWarning() {
    val cap by TransportInfo.nearby.collectAsStateWithLifecycle()
    val c = cap
    if (c is NearbyCap.Unavailable) {
        val colors = MaterialTheme.colorScheme
        Card(
            Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = colors.errorContainer),
        ) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    "Bluetooth only on this device",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onErrorContainer,
                )
                Text(
                    "Nearby Connections isn't available here (${c.reason}). Pair the host and client once in " +
                        "Bluetooth settings; the client then connects over Bluetooth.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onErrorContainer,
                )
            }
        }
    }
}
