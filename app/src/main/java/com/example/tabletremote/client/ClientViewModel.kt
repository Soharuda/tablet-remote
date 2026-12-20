package com.example.tabletremote.client

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.example.tabletremote.LibItem
import kotlinx.coroutines.flow.StateFlow

/** Thin wrapper: all the real work lives in [RemoteClient], which outlives the screen. */
class ClientViewModel(app: Application) : AndroidViewModel(app) {
    init {
        RemoteClient.init(app)
    }

    val ui: StateFlow<ClientUiState> = RemoteClient.ui
    val library: StateFlow<List<LibItem>> = RemoteClient.library
    val offlineOnly: StateFlow<Boolean> = RemoteClient.offlineOnly
    val tabletName: StateFlow<String?> = RemoteClient.tabletName

    fun connect() = RemoteClient.connect()
    fun disconnect() = RemoteClient.disconnect()
    fun pairedDevices() = RemoteClient.pairedDevices()
    fun chooseTablet(name: String, address: String) = RemoteClient.chooseTablet(name, address)

    fun setVolume(percent: Int, final: Boolean) = RemoteClient.setVolume(percent, final)
    fun volumeUp() = RemoteClient.volumeUp()
    fun volumeDown() = RemoteClient.volumeDown()
    fun togglePlayPause() = RemoteClient.togglePlayPause()
    fun next() = RemoteClient.next()
    fun previous() = RemoteClient.previous()
    fun seekTo(ms: Long) = RemoteClient.seekTo(ms)
    fun setShuffle(on: Boolean) = RemoteClient.setShuffle(on)
    fun playUri(uri: String) = RemoteClient.playUri(uri)

    fun setOfflineOnly(on: Boolean) = RemoteClient.setOfflineOnly(on)
    fun setHwVolumeKeys(on: Boolean) = RemoteClient.setHwVolumeKeys(on)
    fun toggleDownloaded(item: LibItem) = RemoteClient.toggleDownloaded(item)
    fun removeItem(item: LibItem) = RemoteClient.removeItem(item)
    fun addOrEdit(name: String, uri: String, downloaded: Boolean) = RemoteClient.addOrEdit(name, uri, downloaded)
}
