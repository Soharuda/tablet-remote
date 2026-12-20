package com.example.tabletremote.ui

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.tabletremote.LibItem
import com.example.tabletremote.PlaylistStore
import com.example.tabletremote.client.ClientViewModel
import com.example.tabletremote.nearby.LinkState
import kotlinx.coroutines.delay
import kotlin.math.max
import kotlin.math.roundToInt

@Composable
fun ClientScreen(onBack: () -> Unit, vm: ClientViewModel = viewModel()) {
    val ctx = LocalContext.current
    val ui by vm.ui.collectAsStateWithLifecycle()
    val library by vm.library.collectAsStateWithLifecycle()
    val offlineOnly by vm.offlineOnly.collectAsStateWithLifecycle()
    val shown = if (offlineOnly) library.filter { it.downloaded } else library
    val connected = ui.link == LinkState.CONNECTED

    val connectGate = rememberPermissionGate { ok ->
        if (ok) vm.connect()
        else Toast.makeText(ctx, "Bluetooth / Nearby permissions are required", Toast.LENGTH_LONG).show()
    }
    // Auto-connect when the screen opens.
    LaunchedEffect(Unit) { if (ui.link == LinkState.IDLE) connectGate() }

    var dialogFor by remember { mutableStateOf<LibItem?>(null) }
    var showDialog by remember { mutableStateOf(false) }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                }
                Text("Client", style = MaterialTheme.typography.headlineSmall)
            }
        }

        item { ConnectionCard(ui.link, ui.detail, onConnect = connectGate, onDisconnect = vm::disconnect) }

        item { TransportWarning() }

        item { TabletCard(vm) }

        item { NowPlayingCard(vm) }

        item { VolumeCard(vm) }

        ui.hostError?.takeIf { it.isNotEmpty() }?.let { err ->
            item { Text(err, color = MaterialTheme.colorScheme.error) }
        }

        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Played on the host", style = MaterialTheme.typography.titleLarge)
                    Text("Most recent first", style = MaterialTheme.typography.bodySmall)
                }
                IconButton(onClick = { dialogFor = null; showDialog = true }, enabled = connected) {
                    Icon(Icons.Default.Add, "Add playlist")
                }
            }
        }

        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = offlineOnly, onCheckedChange = vm::setOfflineOnly)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Offline only", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Show only the ones you've marked as downloaded",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        if (shown.isEmpty()) {
            item {
                Text(
                    if (offlineOnly) {
                        "Nothing is marked as downloaded yet. Tap the download icon on an item to mark it, or turn this switch off."
                    } else {
                        "Nothing here yet. Play a playlist or album on the host (or add one with +) and it shows up here."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        items(shown, key = { it.uri }) { pl ->
            Card(
                onClick = { vm.playUri(pl.uri) },
                enabled = connected,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.PlayArrow, null)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(pl.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            subtitle(pl),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = { vm.toggleDownloaded(pl) }, enabled = connected) {
                        Icon(
                            if (pl.downloaded) Icons.Default.DownloadDone else Icons.Default.Download,
                            if (pl.downloaded) "Marked as downloaded" else "Mark as downloaded",
                            tint = if (pl.downloaded) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { dialogFor = pl; showDialog = true }, enabled = connected) {
                        Icon(Icons.Default.Edit, "Rename")
                    }
                    IconButton(onClick = { vm.removeItem(pl) }, enabled = connected) {
                        Icon(Icons.Default.Delete, "Remove from list")
                    }
                }
            }
        }

        item {
            Text(
                "This list lives on the host and fills itself with whatever plays there. " +
                    "The download mark is yours to set (Your Library → Downloaded in Spotify); the app can't verify it. " +
                    "Remove only hides an item until it's played again.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(bottom = 24.dp),
            )
        }
    }

    if (showDialog) {
        ItemDialog(
            initial = dialogFor,
            defaultDownloaded = offlineOnly,
            onDismiss = { showDialog = false },
            onSave = { name, uri, downloaded ->
                vm.addOrEdit(name, uri, downloaded)
                showDialog = false
            },
        )
    }
}

private fun subtitle(i: LibItem): String {
    val kind = i.type.replaceFirstChar { it.uppercase() }.ifEmpty { "Item" }
    val ts = i.lastPlayed
    if (ts <= 0L) return "$kind · saved"
    val m = ((System.currentTimeMillis() - ts) / 60_000).coerceAtLeast(0)
    val ago = when {
        m < 1 -> "just now"
        m < 60 -> "$m min ago"
        m < 60 * 24 -> "${m / 60} h ago"
        else -> "${m / (60 * 24)} d ago"
    }
    return "$kind · played $ago"
}

@Composable
private fun ConnectionCard(link: LinkState, detail: String, onConnect: () -> Unit, onDisconnect: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    when (link) {
                        LinkState.CONNECTED -> "Connected"
                        LinkState.CONNECTING -> "Connecting…"
                        LinkState.SEARCHING -> "Searching…"
                        LinkState.IDLE -> "Disconnected"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = if (link == LinkState.CONNECTED) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurface,
                )
                Text(detail, style = MaterialTheme.typography.bodySmall)
            }
            if (link == LinkState.IDLE) Button(onClick = onConnect) { Text("Connect") }
            else OutlinedButton(onClick = onDisconnect) { Text("Stop") }
        }
    }
}

@Composable
private fun NowPlayingCard(vm: ClientViewModel) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val p = ui.player
    val connected = ui.link == LinkState.CONNECTED

    // Tick while playing so the progress bar advances between host updates.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(p.paused, ui.stateReceivedAt) {
        now = System.currentTimeMillis()
        while (!p.paused) {
            delay(500)
            now = System.currentTimeMillis()
        }
    }
    val livePos = if (p.paused) p.posMs else p.posMs + max(0L, now - ui.stateReceivedAt)
    val dur = p.durMs
    var seekDrag by remember { mutableStateOf<Float?>(null) }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ui.art?.let { bmp ->
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Album art",
                    modifier = Modifier.size(200.dp).align(Alignment.CenterHorizontally).clip(RoundedCornerShape(12.dp)),
                )
            }
            Text(
                if (p.track.isNotEmpty()) p.track else if (p.spotify) "Nothing playing" else "Spotify not connected on host",
                style = MaterialTheme.typography.titleLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(p.artist.ifEmpty { "—" }, style = MaterialTheme.typography.bodyMedium)

            Slider(
                value = (seekDrag ?: livePos.toFloat()).coerceIn(0f, max(1f, dur.toFloat())),
                onValueChange = { seekDrag = it },
                onValueChangeFinished = {
                    seekDrag?.let { vm.seekTo(it.toLong()) }
                    seekDrag = null
                },
                valueRange = 0f..max(1f, dur.toFloat()),
                enabled = connected && dur > 0,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(fmt((seekDrag ?: livePos.toFloat()).toLong()), style = MaterialTheme.typography.labelSmall)
                Text(fmt(dur), style = MaterialTheme.typography.labelSmall)
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { vm.setShuffle(!p.shuffle) }, enabled = connected) {
                    Icon(
                        Icons.Default.Shuffle, "Shuffle",
                        tint = if (p.shuffle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = vm::previous, enabled = connected) {
                    Icon(Icons.Default.SkipPrevious, "Previous", Modifier.size(36.dp))
                }
                FilledIconButton(
                    onClick = vm::togglePlayPause,
                    enabled = connected,
                    modifier = Modifier.size(64.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(),
                ) {
                    Icon(
                        if (p.paused) Icons.Default.PlayArrow else Icons.Default.Pause,
                        if (p.paused) "Play" else "Pause",
                        Modifier.size(36.dp),
                    )
                }
                IconButton(onClick = vm::next, enabled = connected) {
                    Icon(Icons.Default.SkipNext, "Next", Modifier.size(36.dp))
                }
                Spacer(Modifier.size(48.dp))
            }
        }
    }
}

@Composable
private fun VolumeCard(vm: ClientViewModel) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    var drag by remember { mutableStateOf<Float?>(null) }
    val connected = ui.link == LinkState.CONNECTED

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("Host volume: ${(drag ?: ui.volume.toFloat()).roundToInt()}%", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = vm::volumeDown, enabled = connected) { Icon(Icons.AutoMirrored.Filled.VolumeDown, "Volume down") }
                Slider(
                    value = drag ?: ui.volume.toFloat(),
                    onValueChange = {
                        drag = it
                        vm.setVolume(it.roundToInt(), final = false)
                    },
                    onValueChangeFinished = {
                        drag?.let { vm.setVolume(it.roundToInt(), final = true) }
                        drag = null
                    },
                    valueRange = 0f..100f,
                    enabled = connected,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = vm::volumeUp, enabled = connected) { Icon(Icons.AutoMirrored.Filled.VolumeUp, "Volume up") }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = ui.hwVolumeKeys, onCheckedChange = vm::setHwVolumeKeys)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Use this device's volume keys", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "While connected, the volume buttons and system volume slider change the host's volume.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun ItemDialog(
    initial: LibItem?,
    defaultDownloaded: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String, Boolean) -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var uri by remember { mutableStateOf(initial?.uri ?: "") }
    var downloaded by remember { mutableStateOf(initial?.downloaded ?: defaultDownloaded) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add to the host's list" else "Rename") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(
                    uri, { uri = it; error = null },
                    label = { Text("spotify:playlist:… or share link") },
                    enabled = initial == null,
                    isError = error != null,
                    supportingText = error?.let { { Text(it) } },
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = downloaded, onCheckedChange = { downloaded = it })
                    Text("Downloaded for offline use")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val normalized = if (initial != null) initial.uri else PlaylistStore.normalizeUri(uri)
                when {
                    name.isBlank() -> error = "Enter a name"
                    normalized == null -> error = "Not a valid Spotify URI or link"
                    else -> onSave(name.trim(), normalized, downloaded)
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun fmt(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}
