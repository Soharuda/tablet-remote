package com.example.tabletremote.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.example.tabletremote.Permissions

/**
 * Returns a function that requests any missing Nearby permissions and then calls [onResult]
 * with true when everything essential is granted.
 */
@Composable
fun rememberPermissionGate(onResult: (Boolean) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val callback by rememberUpdatedState(onResult)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        callback(Permissions.essentialGranted(ctx))
    }
    return {
        val missing = Permissions.missing(ctx)
        if (missing.isEmpty()) callback(true) else launcher.launch(missing)
    }
}
