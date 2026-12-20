package com.example.tabletremote.host

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.tabletremote.AppPrefs
import com.example.tabletremote.ArtProtocol
import com.example.tabletremote.LibraryProtocol
import com.example.tabletremote.LibraryStore
import com.example.tabletremote.MainActivity
import com.example.tabletremote.PlayerSnapshot
import com.example.tabletremote.Protocol
import com.example.tabletremote.transport.HostEvents
import com.example.tabletremote.transport.HostLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Tablet-side foreground service. Keeps the phone link alive with the screen off, applies
 * volume/Spotify commands, remembers what it has played, and pushes state + that list to the phone.
 */
class HostService : Service(), HostEvents {

    companion object {
        private const val ACTION_STOP = "com.example.tabletremote.STOP"
        private const val CHANNEL_ID = "host_service"
        private const val NOTIF_ID = 1

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, HostService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, HostService::class.java))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var nearby: HostLink
    private lateinit var volume: VolumeController
    private lateinit var library: LibraryStore
    private var wakeLock: PowerManager.WakeLock? = null
    private var started = false
    private var lastVolume = -1

    private val volumeObserver = object : ContentObserver(mainHandler) {
        override fun onChange(selfChange: Boolean) {
            checkVolume()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        volume = VolumeController(this)
        library = LibraryStore(this, "host_library")
        val prefs = AppPrefs(this)
        nearby = HostLink(
            context = this,
            pin = { prefs.pin },
            hostName = { prefs.deviceName },
            listener = this,
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!started) {
            started = true
            enterForeground("Starting…")
            acquireWakeLock()
            HostStatus.state.value = HostUiState(running = true, message = "Starting…", volumePct = volume.percent())
            lastVolume = volume.percent()
            contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, volumeObserver)
            nearby.start()
            SpotifyController.connect(this, showAuth = false)
            scope.launch {
                SpotifyController.info.collect { pushState() }
            }
            scope.launch { // remember every playlist/album that plays on this tablet
                SpotifyController.playContext.collect { c ->
                    if (c != null && c.uri.isNotEmpty() && library.recordPlayed(c.uri, c.title, c.type)) {
                        pushLibrary()
                    }
                }
            }
            scope.launch {
                SpotifyController.art.collect { pushArt() }
            }
            scope.launch { // keep trying to (re)connect to Spotify while running
                while (true) {
                    delay(15_000)
                    if (!SpotifyController.info.value.connected) {
                        SpotifyController.connect(this@HostService, showAuth = false)
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        nearby.stop()
        contentResolver.unregisterContentObserver(volumeObserver)
        SpotifyController.disconnect()
        wakeLock?.let { if (it.isHeld) it.release() }
        HostStatus.state.value = HostUiState(running = false, message = "Stopped")
        super.onDestroy()
    }

    // ---------- HostEvents ----------

    override fun onStatus(message: String) {
        HostStatus.state.value = HostStatus.state.value.copy(running = true, message = message)
        if (!nearby.isConnected) updateNotification(message)
    }

    override fun onClientConnected(name: String) {
        HostStatus.state.value = HostStatus.state.value.copy(clientName = name, message = "Connected to $name")
        updateNotification("Connected to $name")
        if (!SpotifyController.info.value.connected) SpotifyController.connect(this, showAuth = false)
        lastVolume = volume.percent()
        nearby.send(Protocol.volEvent(lastVolume))
        pushState()
        pushLibrary()
        pushArt()
    }

    override fun onClientDisconnected() {
        HostStatus.state.value = HostStatus.state.value.copy(clientName = null, message = "Client disconnected – waiting")
        updateNotification("Waiting for a client…")
    }

    override fun onCommand(json: JSONObject) {
        when (json.optString("cmd")) {
            Protocol.CMD_SET_VOL -> {
                volume.setPercent(json.optInt("val"))
                checkVolume()
            }
            Protocol.CMD_VOL_UP -> { volume.adjust(true); checkVolume() }
            Protocol.CMD_VOL_DOWN -> { volume.adjust(false); checkVolume() }
            Protocol.CMD_PLAY -> spotify { it.resume() }
            Protocol.CMD_PAUSE -> spotify { it.pause() }
            Protocol.CMD_NEXT -> spotify { it.skipNext() }
            Protocol.CMD_PREV -> spotify { it.skipPrevious() }
            Protocol.CMD_SEEK -> spotify { it.seekTo(json.optLong("pos")) }
            Protocol.CMD_SHUFFLE -> spotify { it.setShuffle(json.optBoolean("val")) }
            Protocol.CMD_PLAY_URI -> {
                val uri = json.optString("uri")
                if (uri.startsWith("spotify:")) spotify { it.play(uri) }
                else nearby.send(Protocol.errEvent("Invalid Spotify URI"))
            }
            LibraryProtocol.CMD_LIST -> pushLibrary()
            LibraryProtocol.CMD_ADD -> {
                val uri = json.optString("uri")
                if (uri.startsWith("spotify:") && uri.length < 200) {
                    library.upsert(uri, json.optString("name"), json.optBoolean("dl"))
                    pushLibrary()
                }
            }
            LibraryProtocol.CMD_DL -> {
                library.setDownloaded(json.optString("uri"), json.optBoolean("val"))
                pushLibrary()
            }
            LibraryProtocol.CMD_RM -> {
                library.remove(json.optString("uri"))
                pushLibrary()
            }
            Protocol.CMD_GET_STATE -> {
                nearby.send(Protocol.volEvent(volume.percent()))
                pushState()
            }
        }
    }

    // ---------- helpers ----------

    private fun spotify(block: (com.spotify.android.appremote.api.PlayerApi) -> Unit) {
        if (!SpotifyController.withPlayer(this, block)) {
            nearby.send(Protocol.errEvent("Spotify isn't connected on the host – reconnecting…"))
        }
    }

    private fun pushArt() {
        if (!nearby.isConnected) return
        val a = SpotifyController.art.value ?: return
        nearby.send(ArtProtocol.event(a.trackUri, a.jpegBase64))
    }

    private fun pushLibrary() {
        if (!nearby.isConnected) return
        nearby.send(LibraryProtocol.listEvent(library.all()))
    }

    private fun checkVolume() {
        val p = volume.percent()
        if (p != lastVolume) {
            lastVolume = p
            HostStatus.state.value = HostStatus.state.value.copy(volumePct = p)
            nearby.send(Protocol.volEvent(p))
        }
    }

    private fun pushState() {
        if (!nearby.isConnected) return
        val i = SpotifyController.info.value
        val snap = PlayerSnapshot(
            spotify = i.connected,
            track = i.track,
            artist = i.artist,
            paused = i.paused,
            posMs = i.posMs,
            durMs = i.durMs,
            shuffle = i.shuffle,
            error = i.error,
        )
        nearby.send(Protocol.encode(snap.toJson()))
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tabletremote:host").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun enterForeground(text: String) {
        createChannel()
        val type = if (Build.VERSION.SDK_INT >= 29) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else 0
        ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(text), type)
    }

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification(text))
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Remote host", NotificationManager.IMPORTANCE_LOW)
        )
    }

    private fun buildNotification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, HostService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("Remote host")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .build()
    }
}
