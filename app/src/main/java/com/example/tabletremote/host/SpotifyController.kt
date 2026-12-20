package com.example.tabletremote.host

import android.content.Context
import android.graphics.Bitmap
import com.example.tabletremote.ArtCodec
import com.example.tabletremote.BuildConfig
import com.spotify.android.appremote.api.ConnectionParams
import com.spotify.android.appremote.api.Connector
import com.spotify.android.appremote.api.PlayerApi
import com.spotify.android.appremote.api.SpotifyAppRemote
import com.spotify.protocol.client.Subscription
import com.spotify.protocol.types.ImageUri
import com.spotify.protocol.types.PlayerContext
import com.spotify.protocol.types.PlayerState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Singleton wrapper around the Spotify App Remote SDK.
 *
 * The first connection must be started from the visible Activity (showAuth = true) so Spotify can
 * show its one-time "allow this app" dialog. Afterwards the foreground service reconnects silently.
 */
object SpotifyController {
    data class Info(
        val connected: Boolean = false,
        val connecting: Boolean = false,
        val track: String = "",
        val artist: String = "",
        val paused: Boolean = true,
        val posMs: Long = 0,
        val durMs: Long = 0,
        val shuffle: Boolean = false,
        val error: String? = null,
    )

    /** The playlist / album / artist that is currently playing. */
    data class PlayContext(val uri: String, val title: String, val type: String)

    /** Cover art of the current track as a small base64 JPEG (empty string = no art). */
    data class Art(val trackUri: String, val jpegBase64: String)

    private val _info = MutableStateFlow(Info())
    val info = _info.asStateFlow()

    private val _playContext = MutableStateFlow<PlayContext?>(null)
    val playContext = _playContext.asStateFlow()

    private val _art = MutableStateFlow<Art?>(null)
    val art = _art.asStateFlow()

    private var remote: SpotifyAppRemote? = null
    private var subscription: Subscription<PlayerState>? = null
    private var contextSubscription: Subscription<PlayerContext>? = null
    private var lastArtTrack = ""

    fun isConfigured() = !BuildConfig.SPOTIFY_CLIENT_ID.startsWith("YOUR_")

    fun connect(context: Context, showAuth: Boolean) {
        if (remote?.isConnected == true || _info.value.connecting) return
        if (!isConfigured()) {
            _info.update { it.copy(error = "Set SPOTIFY_CLIENT_ID in gradle.properties") }
            return
        }
        if (!SpotifyAppRemote.isSpotifyInstalled(context)) {
            _info.update { it.copy(error = "Spotify app is not installed on this device") }
            return
        }
        _info.update { it.copy(connecting = true, error = null) }
        val params = ConnectionParams.Builder(BuildConfig.SPOTIFY_CLIENT_ID)
            .setRedirectUri(BuildConfig.SPOTIFY_REDIRECT_URI)
            .showAuthView(showAuth)
            .build()
        val ctx = if (showAuth) context else context.applicationContext
        SpotifyAppRemote.connect(ctx, params, object : Connector.ConnectionListener {
            override fun onConnected(appRemote: SpotifyAppRemote) {
                remote = appRemote
                _info.update { it.copy(connected = true, connecting = false, error = null) }
                subscribe(appRemote)
            }

            override fun onFailure(error: Throwable) {
                remote = null
                _info.update {
                    it.copy(
                        connected = false,
                        connecting = false,
                        error = error.message ?: error.javaClass.simpleName,
                    )
                }
            }
        })
    }

    private fun subscribe(r: SpotifyAppRemote) {
        subscription?.cancel()
        val sub = r.playerApi.subscribeToPlayerState()
        sub.setEventCallback { s: PlayerState ->
            _info.update {
                it.copy(
                    track = s.track?.name ?: "",
                    artist = s.track?.artist?.name ?: "",
                    paused = s.isPaused,
                    posMs = s.playbackPosition,
                    durMs = s.track?.duration ?: 0L,
                    shuffle = s.playbackOptions.isShuffling,
                )
            }
            val t = s.track
            if (t != null && t.uri != lastArtTrack) {
                lastArtTrack = t.uri
                loadArt(r, t.uri, t.imageUri)
            }
        }
        sub.setErrorCallback { t ->
            // Typically means the Spotify app was closed; the service will reconnect.
            remote = null
            _info.update { it.copy(connected = false, error = t.message) }
        }
        subscription = sub

        contextSubscription?.cancel()
        val csub = r.playerApi.subscribeToPlayerContext()
        csub.setEventCallback { c: PlayerContext ->
            _playContext.value = PlayContext(c.uri ?: "", c.title ?: "", c.type ?: "")
        }
        contextSubscription = csub
    }

    private fun loadArt(r: SpotifyAppRemote, trackUri: String, imageUri: ImageUri?) {
        if (imageUri == null) {
            _art.value = Art(trackUri, "")
            return
        }
        r.imagesApi.getImage(imageUri)
            .setResultCallback { bmp: Bitmap -> _art.value = Art(trackUri, ArtCodec.encode(bmp)) }
            .setErrorCallback { _art.value = Art(trackUri, "") }
    }

    /** Runs [block] against the PlayerApi. Returns false when Spotify isn't connected. */
    fun withPlayer(context: Context, block: (PlayerApi) -> Unit): Boolean {
        val r = remote
        if (r == null || !r.isConnected) {
            connect(context, showAuth = false)
            return false
        }
        block(r.playerApi)
        return true
    }

    fun disconnect() {
        subscription?.cancel()
        subscription = null
        contextSubscription?.cancel()
        contextSubscription = null
        remote?.let { SpotifyAppRemote.disconnect(it) }
        remote = null
        lastArtTrack = ""
        _art.value = null
        _info.value = Info()
    }
}
