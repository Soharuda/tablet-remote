package com.example.tabletremote.client

import android.app.Application
import android.bluetooth.BluetoothManager
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import com.example.tabletremote.AppPrefs
import com.example.tabletremote.LibItem
import com.example.tabletremote.LibraryProtocol
import com.example.tabletremote.LibraryStore
import com.example.tabletremote.PlayerSnapshot
import com.example.tabletremote.PlaylistStore
import com.example.tabletremote.Protocol
import com.example.tabletremote.nearby.LinkState
import com.example.tabletremote.transport.ClientEvents
import com.example.tabletremote.transport.ClientLink
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject

data class ClientUiState(
    val link: LinkState = LinkState.IDLE,
    val detail: String = "Not connected",
    val player: PlayerSnapshot = PlayerSnapshot(),
    /** Wall-clock time the last STATE arrived, used to interpolate the progress bar. */
    val stateReceivedAt: Long = 0L,
    val volume: Int = 0,
    val hostError: String? = null,
)

class ClientViewModel(app: Application) : AndroidViewModel(app), ClientEvents {
    private val prefs = AppPrefs(app)
    private val cache = LibraryStore(app, "client_library_cache")
    private val link = ClientLink(app, { prefs.btAddress }, { prefs.pin }, { prefs.deviceName }, this)

    private val _ui = MutableStateFlow(ClientUiState())
    val ui: StateFlow<ClientUiState> = _ui.asStateFlow()

    /** The tablet's list (last copy is cached so it still shows when disconnected). */
    private val _library = MutableStateFlow(cache.all())
    val library: StateFlow<List<LibItem>> = _library.asStateFlow()

    private val _offlineOnly = MutableStateFlow(prefs.offlineOnly)
    val offlineOnly: StateFlow<Boolean> = _offlineOnly.asStateFlow()

    private val _tabletName = MutableStateFlow(prefs.btName)
    val tabletName: StateFlow<String?> = _tabletName.asStateFlow()

    private var lastVolSent = 0L
    private var ignoreHostVolumeUntil = 0L

    // ---- connection ----
    fun connect() = link.start()
    fun disconnect() = link.stop()

    /** (name, address) of Bluetooth devices already paired with this phone. */
    fun pairedDevices(): List<Pair<String, String>> = try {
        val adapter = (getApplication<Application>().getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        adapter?.bondedDevices
            ?.map { (it.name ?: it.address) to it.address }
            ?.sortedBy { it.first.lowercase() }
            ?: emptyList()
    } catch (e: SecurityException) {
        emptyList()
    }

    fun chooseTablet(name: String, address: String) {
        prefs.btAddress = address
        prefs.btName = name
        _tabletName.value = name
        link.onTabletChosen()
    }

    override fun onCleared() {
        link.stop()
        super.onCleared()
    }

    override fun onLinkState(state: LinkState, detail: String) {
        _ui.update { it.copy(link = state, detail = detail) }
        if (state == LinkState.CONNECTED) {
            send(Protocol.cmd(Protocol.CMD_GET_STATE))
            send(Protocol.cmd(LibraryProtocol.CMD_LIST))
        }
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
            LibraryProtocol.EVT_LIST -> {
                cache.replaceAll(LibraryProtocol.parseList(json))
                _library.value = cache.all()
                migrateOldPlaylists()
            }
        }
    }

    private fun send(bytes: ByteArray) {
        link.send(bytes)
    }

    /** One time: hand playlists you saved on this phone (older versions) over to the tablet. */
    private fun migrateOldPlaylists() {
        if (prefs.libMigrated) return
        prefs.libMigrated = true
        PlaylistStore(getApplication<Application>()).load()
            .filterNot { it.id.startsWith("preset") }
            .forEach { p ->
                send(
                    Protocol.cmd(LibraryProtocol.CMD_ADD) {
                        put("uri", p.uri)
                        put("name", p.name)
                        put("dl", p.downloaded)
                    }
                )
            }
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

    // ---- the tablet's list ----
    fun setOfflineOnly(on: Boolean) {
        prefs.offlineOnly = on
        _offlineOnly.value = on
    }

    fun toggleDownloaded(item: LibItem) {
        val on = !item.downloaded
        send(Protocol.cmd(LibraryProtocol.CMD_DL) {
            put("uri", item.uri)
            put("val", on)
        })
        cache.setDownloaded(item.uri, on)
        _library.value = cache.all()
    }

    fun removeItem(item: LibItem) {
        send(Protocol.cmd(LibraryProtocol.CMD_RM) { put("uri", item.uri) })
        cache.remove(item.uri)
        _library.value = cache.all()
    }

    fun addOrEdit(name: String, uri: String, downloaded: Boolean) {
        send(Protocol.cmd(LibraryProtocol.CMD_ADD) {
            put("uri", uri)
            put("name", name)
            put("dl", downloaded)
        })
        cache.upsert(uri, name, downloaded)
        _library.value = cache.all()
    }
}
