package com.example.tabletremote.client

import android.app.Application
import android.bluetooth.BluetoothManager
import android.content.Context
import android.graphics.Bitmap
import com.example.tabletremote.AppPrefs
import com.example.tabletremote.ArtCodec
import com.example.tabletremote.ArtProtocol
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
    /** Cover art of the current track, sent by the host. */
    val art: Bitmap? = null,
    /** Use this device's hardware volume keys / system volume slider for the host (off by default). */
    val hwVolumeKeys: Boolean = false,
)

/**
 * The client's connection to the host. It lives for the whole process, so the link (and the
 * notification controls in [ClientService]) keep working after you leave the screen.
 */
object RemoteClient : ClientEvents {
    private lateinit var app: Application
    private lateinit var prefs: AppPrefs
    private lateinit var cache: LibraryStore
    private lateinit var link: ClientLink
    private var started = false

    private val _ui = MutableStateFlow(ClientUiState())
    val ui: StateFlow<ClientUiState> = _ui.asStateFlow()

    private val _library = MutableStateFlow<List<LibItem>>(emptyList())
    val library: StateFlow<List<LibItem>> = _library.asStateFlow()

    private val _offlineOnly = MutableStateFlow(false)
    val offlineOnly: StateFlow<Boolean> = _offlineOnly.asStateFlow()

    private val _tabletName = MutableStateFlow<String?>(null)
    val tabletName: StateFlow<String?> = _tabletName.asStateFlow()

    private var lastVolSent = 0L
    private var ignoreHostVolumeUntil = 0L

    fun init(application: Application) {
        if (started) return
        started = true
        app = application
        prefs = AppPrefs(app)
        cache = LibraryStore(app, "client_library_cache")
        link = ClientLink(app, { prefs.btAddress }, { prefs.pin }, { prefs.deviceName }, this)
        _library.value = cache.all()
        _offlineOnly.value = prefs.offlineOnly
        _tabletName.value = prefs.btName
        _ui.update { it.copy(hwVolumeKeys = prefs.hwVolumeKeys) }
    }

    // ---- connection ----
    fun connect() {
        ClientService.start(app)
        link.start()
    }

    fun disconnect() {
        link.stop()
        ClientService.stop(app)
    }

    /** (name, address) of Bluetooth devices already paired with this device. */
    fun pairedDevices(): List<Pair<String, String>> = try {
        val adapter = (app.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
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
        ClientService.start(app)
        link.onTabletChosen()
    }

    override fun onLinkState(state: LinkState, detail: String) {
        _ui.update { it.copy(link = state, detail = detail) }
        if (state == LinkState.CONNECTED) {
            send(Protocol.cmd(Protocol.CMD_GET_STATE))
            send(Protocol.cmd(LibraryProtocol.CMD_LIST))
        } else {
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
            ArtProtocol.EVT_ART -> {
                val b64 = json.optString("img")
                val bmp = if (b64.isEmpty()) null else ArtCodec.decode(b64)
                _ui.update { it.copy(art = bmp) }
            }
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

    /** One time: hand playlists you saved on this device (older versions) over to the host. */
    private fun migrateOldPlaylists() {
        if (prefs.libMigrated) return
        prefs.libMigrated = true
        PlaylistStore(app).load()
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
    fun play() = send(Protocol.cmd(Protocol.CMD_PLAY))
    fun pause() = send(Protocol.cmd(Protocol.CMD_PAUSE))

    fun togglePlayPause() {
        val paused = _ui.value.player.paused
        send(Protocol.cmd(if (paused) Protocol.CMD_PLAY else Protocol.CMD_PAUSE))
    }

    fun next() = send(Protocol.cmd(Protocol.CMD_NEXT))
    fun previous() = send(Protocol.cmd(Protocol.CMD_PREV))
    fun seekTo(ms: Long) = send(Protocol.cmd(Protocol.CMD_SEEK) { put("pos", ms) })
    fun setShuffle(on: Boolean) = send(Protocol.cmd(Protocol.CMD_SHUFFLE) { put("val", on) })
    fun playUri(uri: String) = send(Protocol.cmd(Protocol.CMD_PLAY_URI) { put("uri", uri) })

    // ---- the host's list ----
    fun setOfflineOnly(on: Boolean) {
        prefs.offlineOnly = on
        _offlineOnly.value = on
    }

    fun setHwVolumeKeys(on: Boolean) {
        prefs.hwVolumeKeys = on
        _ui.update { it.copy(hwVolumeKeys = on) }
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
