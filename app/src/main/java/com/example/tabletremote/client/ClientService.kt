package com.example.tabletremote.client

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.MediaMetadata
import android.media.VolumeProvider
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.tabletremote.MainActivity
import com.example.tabletremote.R
import com.example.tabletremote.nearby.LinkState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.max

/**
 * Keeps the client's link to the host alive in the background and shows a media notification
 * (also on the lock screen) with album art and: volume down, previous, play/pause, next, volume up.
 *
 * If "Use this device's volume keys" is switched on (off by default), the media session also acts
 * as a *remote volume* control while connected, so the hardware volume keys and the system volume
 * slider change the host's volume.
 */
class ClientService : Service() {

    companion object {
        private const val CHANNEL_ID = "client_remote"
        private const val NOTIF_ID = 2
        private const val A_PREV = "com.example.tabletremote.client.PREV"
        private const val A_PLAY_PAUSE = "com.example.tabletremote.client.PLAY_PAUSE"
        private const val A_NEXT = "com.example.tabletremote.client.NEXT"
        private const val A_VOL_UP = "com.example.tabletremote.client.VOL_UP"
        private const val A_VOL_DOWN = "com.example.tabletremote.client.VOL_DOWN"
        private const val A_STOP = "com.example.tabletremote.client.STOP"
        private const val CUSTOM_VOL_UP = "vol_up"
        private const val CUSTOM_VOL_DOWN = "vol_down"

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, ClientService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ClientService::class.java))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var session: MediaSession
    private var foregroundStarted = false
    private var remoteMode = false

    /** Makes the system volume UI / hardware keys control the host's volume (0..100). */
    private val volumeProvider = object : VolumeProvider(VolumeProvider.VOLUME_CONTROL_ABSOLUTE, 100, 0) {
        override fun onSetVolumeTo(volume: Int) {
            RemoteClient.setVolume(volume.coerceIn(0, 100), true)
        }

        override fun onAdjustVolume(direction: Int) {
            val cur = RemoteClient.ui.value.volume
            RemoteClient.setVolume((cur + direction * 5).coerceIn(0, 100), true)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        RemoteClient.init(application)
        createChannel()
        session = MediaSession(this, "TabletRemote").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = RemoteClient.play()
                override fun onPause() = RemoteClient.pause()
                override fun onSkipToNext() = RemoteClient.next()
                override fun onSkipToPrevious() = RemoteClient.previous()
                override fun onSeekTo(pos: Long) = RemoteClient.seekTo(pos)
                override fun onCustomAction(action: String, extras: Bundle?) {
                    when (action) {
                        CUSTOM_VOL_UP -> RemoteClient.volumeUp()
                        CUSTOM_VOL_DOWN -> RemoteClient.volumeDown()
                    }
                }
            })
            isActive = true
        }
        scope.launch {
            RemoteClient.ui.collectLatest { state ->
                delay(250) // coalesce quick bursts (e.g. dragging a volume slider)
                refresh(state)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!foregroundStarted) {
            foregroundStarted = true
            val state = RemoteClient.ui.value
            updateSession(state)
            val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
            ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(state), type)
        }
        when (intent?.action) {
            A_PREV -> RemoteClient.previous()
            A_PLAY_PAUSE -> RemoteClient.togglePlayPause()
            A_NEXT -> RemoteClient.next()
            A_VOL_UP -> RemoteClient.volumeUp()
            A_VOL_DOWN -> RemoteClient.volumeDown()
            A_STOP -> RemoteClient.disconnect()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        session.isActive = false
        session.release()
        super.onDestroy()
    }

    // ---------- notification + media session ----------

    private fun refresh(state: ClientUiState) {
        updateSession(state)
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification(state))
    }

    private fun updateSession(s: ClientUiState) {
        val p = s.player
        val connected = s.link == LinkState.CONNECTED

        // Remote volume only when connected AND the user switched the setting on.
        val wantRemote = connected && s.hwVolumeKeys
        if (wantRemote && !remoteMode) {
            session.setPlaybackToRemote(volumeProvider)
            remoteMode = true
        } else if (!wantRemote && remoteMode) {
            session.setPlaybackToLocal(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            remoteMode = false
        }
        if (wantRemote) volumeProvider.currentVolume = s.volume

        val meta = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, p.track.ifEmpty { "Tablet Remote" })
            .putString(MediaMetadata.METADATA_KEY_ARTIST, p.artist)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, p.durMs)
        s.art?.let { meta.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) }
        session.setMetadata(meta.build())

        val state = when {
            !connected -> PlaybackState.STATE_NONE
            p.paused -> PlaybackState.STATE_PAUSED
            else -> PlaybackState.STATE_PLAYING
        }
        val pos = if (p.paused) p.posMs else p.posMs + max(0L, System.currentTimeMillis() - s.stateReceivedAt)
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackState.ACTION_SEEK_TO
                )
                .addCustomAction(CUSTOM_VOL_DOWN, "Volume down", R.drawable.ic_vol_down)
                .addCustomAction(CUSTOM_VOL_UP, "Volume up", R.drawable.ic_vol_up)
                .setState(state, pos, if (state == PlaybackState.STATE_PLAYING) 1f else 0f)
                .build()
        )
    }

    private fun buildNotification(s: ClientUiState): Notification {
        val connected = s.link == LinkState.CONNECTED
        val p = s.player
        val title = when {
            connected && p.track.isNotEmpty() -> p.track
            connected -> if (p.spotify) "Nothing playing" else "Spotify not connected on the host"
            else -> "Tablet Remote"
        }
        val text = if (connected) p.artist.ifEmpty { "—" } else s.detail.lineSequence().firstOrNull().orEmpty()
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_remote)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(open)
        if (connected) {
            s.art?.let { b.setLargeIcon(it) }
            b.setSubText("${s.detail} · Volume ${s.volume}%")
            b.addAction(action(R.drawable.ic_vol_down, "Volume down", A_VOL_DOWN))
            b.addAction(action(android.R.drawable.ic_media_previous, "Previous", A_PREV))
            b.addAction(
                if (p.paused) action(android.R.drawable.ic_media_play, "Play", A_PLAY_PAUSE)
                else action(android.R.drawable.ic_media_pause, "Pause", A_PLAY_PAUSE)
            )
            b.addAction(action(android.R.drawable.ic_media_next, "Next", A_NEXT))
            b.addAction(action(R.drawable.ic_vol_up, "Volume up", A_VOL_UP))
            b.setStyle(
                Notification.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(1, 2, 3)
            )
        } else {
            b.addAction(action(R.drawable.ic_stop, "Stop", A_STOP))
        }
        return b.build()
    }

    private fun action(icon: Int, title: String, action: String): Notification.Action {
        val pi = PendingIntent.getService(
            this, action.hashCode(),
            Intent(this, ClientService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Action.Builder(Icon.createWithResource(this, icon), title, pi).build()
    }

    private fun createChannel() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Remote controls", NotificationManager.IMPORTANCE_LOW)
        )
    }
}
