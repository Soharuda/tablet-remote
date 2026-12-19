package com.example.tabletremote.client

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.example.tabletremote.AppPrefs
import com.example.tabletremote.PlayerSnapshot
import com.example.tabletremote.Playlist
import com.example.tabletremote.PlaylistStore
import com.example.tabletremote.Protocol
import com.example.tabletremote.nearby.LinkState
import com.example.tabletremote.nearby.NearbyClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import java.util.UUID

data class ClientUiState(
    val link: LinkState = LinkState.IDLE,
    val detail: String = "Not connected",
    val player: PlayerSnapshot = PlayerSnapshot(),
    /** Wall-clock time the last STATE arrived, used to interpolate the progress bar. */
    val stateReceivedAt: Long = 0L,
    val volume: Int = 0,
    val hostError: String? = null,
)

class ClientViewModel(app: Application) : AndroidViewModel(app), NearbyClient.Listener {
    private val prefs = AppPrefs(app)
    private val store = PlaylistStore(app)
    private val nearby = NearbyClient(app, { prefs.pin }, { prefs.deviceName }, this)

    private val _ui = MutableStateFlow(ClientUiState())
    val ui: StateFlow<ClientUiState> = _ui.asStateFlow()

    private val _playlists = MutableStateFlow(store.load())
    val playlists: StateFlow<List<Playlist>> = _playlists.asStateFlow()

    private var lastVolSent = 0L
    private var ignoreHostVolumeUntil = 0L

    // ---- connection ----
    fun connect() = nearby.start()
    fun disconnect() = nearby.stop()

    override fun onCleared() {
        nearby.stop()
        super.onCleared()
    }

    override fun onLinkState(state: LinkState, detail: String) {
        _ui.update { it.copy(link = state, detail = detail) }
        if (state == LinkState.CONNECTED) send(Protocol.cmd(Protocol.CMD_GET_STATE))
        if (state != LinkState.CONNECTED) {
            _ui.update { it.copy(player = it.player.copy(spotify = false)) }
        }
    }

    override fun onMessage(json: JSONObject) {
        when (json.optString("evt")) {
            Protocol.EVT_STATE -> _ui.update {
                it.copy(player = PlayerSnapshot.fromJson(json), stateReceivedAt = System.currentTimeMillis(), hostError = null)
            }
            Protocol.EVT_VOL -> if (System.currentTimeMillis() > ignoreHostVolumeUntil) {
                _ui.update { it.copy(volume = json.optInt("val")) }
            }
            Protocol.EVT_ERR -> _ui.update { it.copy(hostError = json.optString("msg")) }
        }
    }

    private fun send(bytes: ByteArray) {
        nearby.send(bytes)
    }

    // ---- commands ----
    /** Called continuously while dragging (throttled) and once more with [final] = true. */
    fun setVolume(percent: Int, final: Boolean) {
        val now = System.currentTimeMillis()
        ignoreHostVolumeUntil = now + 800
        _ui.update { it.copy(volume = percent) }
        if (final || now - lastVolSent >= 60) {
            lastVolSent = now
            send(Protocol.cmd(Protocol.CMD_SET_VOL) { put("val", percent) })
        }
    }

    fun volumeUp() = send(Protocol.cmd(Protocol.CMD_VOL_UP))
    fun volumeDown() = send(Protocol.cmd(Protocol.CMD_VOL_DOWN))

    fun togglePlayPause() {
        val paused = _ui.value.player.paused
        send(Protocol.cmd(if (paused) Protocol.CMD_PLAY else Protocol.CMD_PAUSE))
    }

    fun next() = send(Protocol.cmd(Protocol.CMD_NEXT))
    fun previous() = send(Protocol.cmd(Protocol.CMD_PREV))
    fun seekTo(ms: Long) = send(Protocol.cmd(Protocol.CMD_SEEK) { put("pos", ms) })
    fun setShuffle(on: Boolean) = send(Protocol.cmd(Protocol.CMD_SHUFFLE) { put("val", on) })
    fun playUri(uri: String) = send(Protocol.cmd(Protocol.CMD_PLAY_URI) { put("uri", uri) })

    // ---- playlist manager (offline, local) ----
    fun savePlaylist(existingId: String?, name: String, uri: String) {
        val list = _playlists.value.toMutableList()
        if (existingId == null) {
            list.add(Playlist(UUID.randomUUID().toString(), name, uri))
        } else {
            val i = list.indexOfFirst { it.id == existingId }
            if (i >= 0) list[i] = list[i].copy(name = name, uri = uri)
        }
        _playlists.value = list
        store.save(list)
    }

    fun deletePlaylist(id: String) {
        val list = _playlists.value.filterNot { it.id == id }
        _playlists.value = list
        store.save(list)
    }
}
