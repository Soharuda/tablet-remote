package com.example.tabletremote.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Card
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.tabletremote.BuildConfig
import com.example.tabletremote.host.HostService
import com.example.tabletremote.host.HostStatus
import com.example.tabletremote.host.SpotifyController
import com.example.tabletremote.transport.TransportInfo
import com.spotify.sdk.android.auth.AuthorizationClient
import com.spotify.sdk.android.auth.AuthorizationRequest
import com.spotify.sdk.android.auth.AuthorizationResponse

@Composable
fun HostScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val host by HostStatus.state.collectAsStateWithLifecycle()
    val spotify by SpotifyController.info.collectAsStateWithLifecycle()

    // Check up front: can Nearby run here, and is Spotify already authorised?
    LaunchedEffect(Unit) {
        TransportInfo.probe(ctx)
        SpotifyController.connect(ctx, showAuth = false)
    }
    DisposableEffect(Unit) {
        onDispose { if (!HostStatus.state.value.running) SpotifyController.disconnect() }
    }

    // Is the app already exempt from battery optimisation ("Unrestricted")?
    val pm = remember { ctx.getSystemService(Context.POWER_SERVICE) as PowerManager }
    var unrestricted by remember { mutableStateOf(pm.isIgnoringBatteryOptimizations(ctx.packageName)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        unrestricted = pm.isIgnoringBatteryOptimizations(ctx.packageName)
    }

    val startGate = rememberPermissionGate { ok ->
        if (ok) HostService.start(ctx)
        else Toast.makeText(ctx, "Bluetooth / Nearby permissions are required", Toast.LENGTH_LONG).show()
    }

    // Alternative sign-in through Spotify's login screen (needs internet).
    val authLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val resp = AuthorizationClient.getResponse(result.resultCode, result.data)
        when (resp.type) {
            AuthorizationResponse.Type.TOKEN -> SpotifyController.connect(ctx, showAuth = true)
            AuthorizationResponse.Type.ERROR ->
                Toast.makeText(ctx, "Spotify login failed: ${resp.error}", Toast.LENGTH_LONG).show()
            else -> Toast.makeText(ctx, "Spotify login cancelled", Toast.LENGTH_LONG).show()
        }
    }

    val err = spotify.error.orEmpty()
    val needsAuth = !spotify.connected && !spotify.connecting &&
        (err.contains("authorization is required", ignoreCase = true) ||
            err.contains("UserNotAuthorized", ignoreCase = true))
    val offlineTimeout = err.contains("Could not authenticate", ignoreCase = true)

    val spotifyLine = when {
        spotify.connected && spotify.track.isNotEmpty() ->
            "${spotify.track} – ${spotify.artist} · " + if (spotify.paused) "Paused" else "Playing"
        spotify.connected -> "Connected"
        spotify.connecting -> "Connecting…"
        needsAuth -> "Needs authorisation"
        else -> "Not connected"
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Text("Host", style = MaterialTheme.typography.headlineSmall)
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                StatusRow(Icons.Default.Router, if (host.running) host.message else "Service stopped", host.running)
                StatusRow(Icons.Default.Smartphone, host.clientName ?: "No device connected", host.clientName != null)
                StatusRow(Icons.AutoMirrored.Filled.VolumeUp, "Volume ${host.volumePct}%", true)
                StatusRow(Icons.Default.MusicNote, spotifyLine, spotify.connected)
            }
        }

        if (!needsAuth && err.isNotEmpty()) {
            Text(err.take(160), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        if (offlineTimeout) {
            Text(
                "Spotify can't verify the connection while offline. In Spotify, turn on Settings → Playback → Offline mode.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (!SpotifyController.isConfigured()) {
            Text(
                "SPOTIFY_CLIENT_ID is not set. Edit gradle.properties and rebuild (see README).",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        TransportWarning()

        // One main action: authorise Spotify only when it is needed, otherwise start/stop the service.
        val label = when {
            needsAuth -> "Authorise Spotify"
            host.running -> "Stop host service"
            else -> "Start host service"
        }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            FilledIconButton(
                onClick = {
                    when {
                        needsAuth -> SpotifyController.connect(ctx, showAuth = true)
                        host.running -> HostService.stop(ctx)
                        else -> startGate()
                    }
                },
                modifier = Modifier.size(88.dp),
            ) {
                Icon(
                    when {
                        needsAuth -> Icons.Default.MusicNote
                        host.running -> Icons.Default.Stop
                        else -> Icons.Default.PlayArrow
                    },
                    label,
                    Modifier.size(44.dp),
                )
            }
            Spacer(Modifier.size(8.dp))
            Text(label, style = MaterialTheme.typography.titleMedium)
            if (needsAuth) {
                TextButton(onClick = {
                    val act = ctx.findActivity()
                    if (act != null) {
                        val req = AuthorizationRequest.Builder(
                            BuildConfig.SPOTIFY_CLIENT_ID,
                            AuthorizationResponse.Type.TOKEN,
                            BuildConfig.SPOTIFY_REDIRECT_URI,
                        ).setScopes(arrayOf("app-remote-control", "streaming")).build()
                        authLauncher.launch(AuthorizationClient.createLoginActivityIntent(act, req))
                    }
                }) { Text("Trouble? Sign in with Spotify login instead") }
            }
        }

        // Secondary actions as symbols; Bluetooth pairing is always last.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            if (host.running && needsAuth) {
                IconAction(Icons.Default.Stop, "Stop service") { HostService.stop(ctx) }
            }
            if (!unrestricted) {
                IconAction(Icons.Default.BatteryAlert, "Battery") {
                    ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }
            }
            IconAction(Icons.Default.Bluetooth, "Pair Bluetooth") {
                ctx.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            }
        }
        if (!unrestricted) {
            Text(
                "Set this app to Unrestricted in battery settings so the link stays alive with the screen off.",
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun StatusRow(icon: ImageVector, text: String, ok: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            icon, null,
            tint = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun IconAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        FilledTonalIconButton(onClick = onClick) { Icon(icon, contentDescription = label) }
        Text(label, style = MaterialTheme.typography.labelSmall)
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
