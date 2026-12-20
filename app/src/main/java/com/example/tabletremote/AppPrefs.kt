package com.example.tabletremote

import android.content.Context
import android.os.Build

class AppPrefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("remote_prefs", Context.MODE_PRIVATE)

    /** Shared pairing PIN: Host rejects clients that present a different one. */
    var pin: String
        get() = sp.getString("pin", "0000") ?: "0000"
        set(v) = sp.edit().putString("pin", v).apply()

    var deviceName: String
        get() = sp.getString("device_name", null) ?: Build.MODEL ?: "Android"
        set(v) = sp.edit().putString("device_name", v).apply()

    var lastMode: String?
        get() = sp.getString("last_mode", null)
        set(v) = sp.edit().putString("last_mode", v).apply()

    /** MAC address / name of the paired tablet chosen on the phone (Bluetooth fallback). */
    var btAddress: String?
        get() = sp.getString("bt_address", null)
        set(v) = sp.edit().putString("bt_address", v).apply()

    var btName: String?
        get() = sp.getString("bt_name", null)
        set(v) = sp.edit().putString("bt_name", v).apply()

    /** Phone: hide playlists not marked as downloaded. */
    var offlineOnly: Boolean
        get() = sp.getBoolean("offline_only", false)
        set(v) = sp.edit().putBoolean("offline_only", v).apply()

    /** Phone: playlists saved by older versions were handed over to the tablet. */
    var libMigrated: Boolean
        get() = sp.getBoolean("lib_migrated", false)
        set(v) = sp.edit().putBoolean("lib_migrated", v).apply()

    /** Client: let this device's hardware volume keys / system volume slider control the host. */
    var hwVolumeKeys: Boolean
        get() = sp.getBoolean("hw_volume_keys", false)
        set(v) = sp.edit().putBoolean("hw_volume_keys", v).apply()
}
