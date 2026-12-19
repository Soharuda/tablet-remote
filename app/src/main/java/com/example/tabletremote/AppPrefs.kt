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
}
