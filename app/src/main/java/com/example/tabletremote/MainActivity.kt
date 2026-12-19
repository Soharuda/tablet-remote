package com.example.tabletremote

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.example.tabletremote.ui.ClientScreen
import com.example.tabletremote.ui.HostScreen
import com.example.tabletremote.ui.ModeSelectScreen
import com.example.tabletremote.ui.TabletRemoteTheme
import com.example.tabletremote.ui.UpdatePrompt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TabletRemoteTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                        AppRoot()
                    }
                }
            }
        }
    }
}

@Composable
private fun AppRoot() {
    val context = LocalContext.current
    val prefs = remember { AppPrefs(context) }
    var mode by rememberSaveable { mutableStateOf<String?>(null) }

    UpdatePrompt()

    when (mode) {
        "host" -> HostScreen(onBack = { mode = null })
        "client" -> ClientScreen(onBack = { mode = null })
        else -> ModeSelectScreen(
            prefs = prefs,
            onPick = {
                prefs.lastMode = it
                mode = it
            },
        )
    }
}
