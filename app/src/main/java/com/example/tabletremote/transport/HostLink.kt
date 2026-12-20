package com.example.tabletremote.transport

import android.content.Context
import com.example.tabletremote.bt.BtHost
import com.example.tabletremote.nearby.NearbyHost
import org.json.JSONObject

interface HostEvents {
    fun onStatus(message: String)
    fun onClientConnected(name: String)
    fun onClientDisconnected()
    fun onCommand(json: JSONObject)
}

/**
 * Host side: advertises over Nearby when the device supports it AND always listens on Bluetooth,
 * because the other device may only be able to use Bluetooth (BLUETOOTH ALWAYS ON for the host).
 */
class HostLink(
    private val context: Context,
    pin: () -> String,
    hostName: () -> String,
    private val listener: HostEvents,
) {
    private var connected = 0
    private var nearbyOn = false
    private var btStarted = false
    private var nearbyStatus = "starting…"
    private var btStatus = "starting…"

    private val nearby = NearbyHost(
        context, pin, hostName,
        object : NearbyHost.Listener {
            override fun onStatus(message: String) {
                nearbyStatus = message
                publish()
            }
            override fun onClientConnected(name: String) = clientUp("$name (Nearby)")
            override fun onClientDisconnected() = clientDown()
            override fun onCommand(json: JSONObject) = listener.onCommand(json)
        },
        onUnavailable = { reason -> fallBack(reason) },
    )

    private val bt = BtHost(
        context, pin, hostName,
        object : BtHost.Listener {
            override fun onStatus(message: String) {
                btStatus = message
                publish()
            }
            override fun onClientConnected(name: String) = clientUp("$name (Bluetooth)")
            override fun onClientDisconnected() = clientDown()
            override fun onCommand(json: JSONObject) = listener.onCommand(json)
        },
    )

    val isConnected: Boolean get() = nearby.isConnected || bt.isConnected

    fun start() {
        TransportInfo.precheck(context)
        startBluetooth()
        val cap = TransportInfo.nearby.value
        if (cap is NearbyCap.Unavailable) {
            fallBack(cap.reason)
        } else {
            nearbyOn = true
            nearby.start()
        }
    }

    fun stop() {
        nearby.stop()
        bt.stop()
    }

    fun send(bytes: ByteArray) {
        nearby.send(bytes)
        bt.send(bytes)
    }

    private fun startBluetooth() {
        if (!btStarted) {
            btStarted = true
            bt.start()
        }
    }

    private fun fallBack(reason: String) {
        TransportInfo.markUnavailable(reason)
        nearbyOn = false
        nearby.stop()
        startBluetooth()
        publish()
    }

    private fun publish() {
        listener.onStatus(
            if (nearbyOn) "Nearby: $nearbyStatus · Bluetooth: $btStatus" else "Bluetooth only – $btStatus"
        )
    }

    private fun clientUp(name: String) {
        connected++
        listener.onClientConnected(name)
    }

    private fun clientDown() {
        connected = maxOf(0, connected - 1)
        if (connected == 0) listener.onClientDisconnected()
    }
}
