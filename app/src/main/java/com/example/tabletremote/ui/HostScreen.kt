package com.example.tabletremote.ui

import android.content.Intent
import android.provider.Settings
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.widget.Toast
import androidx.compose.runtime.LaunchedEffect
import com.example.tabletremote.transport.TransportInfo
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.example.tabletremote.BuildConfig
import com.spotify.sdk.android.auth.AuthorizationClient
import com.spotify.sdk.android.auth.AuthorizationRequest
import com.spotify.sdk.android.auth.AuthorizationResponse
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.tabletremote.host.HostService
import com.example.tabletremote.host.HostStatus
import com.example.tabletremote.host.SpotifyController

@Composable
fun HostScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val host by HostStatus.state.collectAsStateWithLifecycle()
    val spotify by SpotifyController.info.collectAsStateWithLifecycle()

    // Check up front whether Nearby can run on this tablet
    LaunchedEffect(Unit) { TransportInfo.probe(ctx) }

    val startGate = rememberPermissionGate { ok ->
        if (ok) HostService.start(ctx)
        else Toast.makeText(ctx, "Bluetooth / Nearby permissions are required", Toast.LENGTH_LONG).show()
    }

    val authLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val resp = AuthorizationClient.getResponse(result.resultCode, result.data)
        when (resp.type) {
            AuthorizationResponse.Type.TOKEN -> SpotifyController.connect(ctx, showAuth = true)
            AuthorizationResponse.Type.ERROR ->
                Toast.makeText(ctx, "Spotify login failed: ${resp.error}", Toast.LENGTH_LONG).show()
            else -> Toast.makeText(ctx, "Spotify login cancelled", Toast.LENGTH_LONG).show()
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Text("Host (Tablet)", style = MaterialTheme.typography.headlineSmall)
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Service", style = MaterialTheme.typography.titleMedium)
                Text(if (host.running) "Running – ${host.message}" else "Stopped")
                Text("Phone: ${host.clientName ?: "not connected"}")
                Text("Volume: ${host.volumePct}%")
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Spotify", style = MaterialTheme.typography.titleMedium)
                Text(
                    when {
                        spotify.connected -> "Connected"
                        spotify.connecting -> "Connecting…"
                        else -> "Not connected"
                    }
                )
                if (spotify.connected && spotify.track.isNotEmpty()) {
                    Text("${spotify.track} – ${spotify.artist}")
                    Text(if (spotify.paused) "Paused" else "Playing")
                }
                spotify.error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                }
                if (!SpotifyController.isConfigured()) {
                    Text(
                        "SPOTIFY_CLIENT_ID is not set. Edit gradle.properties and rebuild (see README).",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

        TransportWarning()

        OutlinedButton(
            onClick = { ctx.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Pair with the other device (Bluetooth settings)") }

        if (host.running) {
            OutlinedButton(onClick = { HostService.stop(ctx) }, modifier = Modifier.fillMaxWidth()) {
                Text("Stop host service")
            }
        } else {
            Button(onClick = startGate, modifier = Modifier.fillMaxWidth()) {
                Text("Start host service")
            }
        }

        Button(
            onClick = {
                val act = ctx.findActivity()
                if (act != null) {
                    val req = AuthorizationRequest.Builder(
                        BuildConfig.SPOTIFY_CLIENT_ID,
                        AuthorizationResponse.Type.TOKEN,
                        BuildConfig.SPOTIFY_REDIRECT_URI,
                    ).setScopes(arrayOf("app-remote-control", "streaming")).build()
                    authLauncher.launch(AuthorizationClient.createLoginActivityIntent(act, req))
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Connect / authorise Spotify (do once)") }

        OutlinedButton(
            onClick = {
                ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Battery optimisation settings") }

        Text(
            "Tip: exempt this app from battery optimisation so the tablet keeps the link alive with the screen off.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

private fun Context.findActivity(): Activity? {
    var c: Context = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}
