package com.example.tabletremote.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.example.tabletremote.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** On startup, asks the download site for version.json and offers the page if a newer build exists. */
@Composable
fun UpdatePrompt() {
    val ctx = LocalContext.current
    var checked by rememberSaveable { mutableStateOf(false) }
    var show by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (checked) return@LaunchedEffect
        checked = true
        val latest = fetchLatestBuild()
        if (latest != null && latest > BuildConfig.BUILD_NUMBER) show = true
    }

    if (show) {
        AlertDialog(
            onDismissRequest = { show = false },
            title = { Text("Update available") },
            text = { Text("A newer version of Tablet Remote is available. Open the download page?") },
            confirmButton = {
                TextButton(onClick = {
                    show = false
                    try {
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(BuildConfig.UPDATE_URL)))
                    } catch (_: ActivityNotFoundException) { }
                }) { Text("Open download page") }
            },
            dismissButton = { TextButton(onClick = { show = false }) { Text("Later") } },
        )
    }
}

/** Returns the latest published build number, or null when offline / unreachable (check is skipped). */
private suspend fun fetchLatestBuild(): Int? = withContext(Dispatchers.IO) {
    if (BuildConfig.UPDATE_URL.isEmpty()) return@withContext null
    try {
        val url = URL(BuildConfig.UPDATE_URL.trimEnd('/') + "/version.json?t=" + System.currentTimeMillis())
        val conn = url.openConnection() as HttpURLConnection
        conn.connectTimeout = 5000
        conn.readTimeout = 5000
        conn.useCaches = false
        if (conn.responseCode != 200) return@withContext null
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        JSONObject(body).optInt("build", -1).takeIf { it >= 0 }
    } catch (e: Exception) {
        null
    }
}
