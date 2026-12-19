package com.example.tabletremote.transport

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.example.tabletremote.bt.BtClient
import com.example.tabletremote.nearby.LinkState
import com.example.tabletremote.nearby.NearbyClient
import org.json.JSONObject

interface ClientEvents {
    fun onLinkState(state: LinkState, detail: String)
    fun onMessage(json: JSONObject)
}

/**
 * Phone side: tries Nearby first. If Nearby can't run on this phone, or doesn't find the tablet within a
 * few seconds, the Bluetooth fallback starts alongside it. Whichever connects first wins.
 */
class ClientLink(
    private val context: Context,
    address: () -> String?,
    pin: () -> String,
    deviceName: () -> String,
    private val listener: ClientEvents,
) {
    private enum class Src { NEARBY, BT }

    private val main = Handler(Looper.getMainLooper())
    private var wanted = false
    private var active: Src? = null
    private var nearbyUsable = true
    private var btStarted = false
    private var nState = LinkState.IDLE
    private var nDetail = "starting…"
    private var bState = LinkState.IDLE
    private var bDetail = "waiting"

    private val startBtRunnable = Runnable {
        if (wanted && active == null && !btStarted) startBt()
    }

    private val nearby = NearbyClient(
        context, pin, deviceName,
        object : NearbyClient.Listener {
            override fun onLinkState(state: LinkState, detail: String) = handle(Src.NEARBY, state, detail)
            override fun onMessage(json: JSONObject) {
                if (active == Src.NEARBY) listener.onMessage(json)
            }
        },
        onUnavailable = { reason -> nearbyUnavailable(reason) },
    )

    private val bt = BtClient(
        context, address, pin, deviceName,
        object : BtClient.Listener {
            override fun onLinkState(state: LinkState, detail: String) = handle(Src.BT, state, detail)
            override fun onMessage(json: JSONObject) {
                if (active == Src.BT) listener.onMessage(json)
            }
        },
    )

    fun start() {
        if (wanted) return
        wanted = true
        active = null
        btStarted = false
        TransportInfo.precheck(context)
        nearbyUsable = TransportInfo.nearby.value !is NearbyCap.Unavailable
        if (nearbyUsable) {
            nearby.start()
            main.postDelayed(startBtRunnable, GRACE_MS)
        } else {
            startBt()
        }
    }

    fun stop() {
        wanted = false
        main.removeCallbacks(startBtRunnable)
        nearby.stop()
        bt.stop()
        active = null
        btStarted = false
        listener.onLinkState(LinkState.IDLE, "Disconnected")
    }

    fun send(bytes: ByteArray): Boolean = when (active) {
        Src.NEARBY -> nearby.send(bytes)
        Src.BT -> bt.send(bytes)
        null -> false
    }

    /** Called after the user picks (or changes) the paired tablet. */
    fun onTabletChosen() {
        if (!wanted) {
            start()
            return
        }
        if (active == null) {
            main.removeCallbacks(startBtRunnable)
            bt.stop()
            startBt()
        }
    }

    private fun startBt() {
        btStarted = true
        bt.start()
    }

    private fun nearbyUnavailable(reason: String) {
        TransportInfo.markUnavailable(reason)
        nearbyUsable = false
        nearby.stop()
        main.removeCallbacks(startBtRunnable)
        if (wanted && active == null) {
            if (!btStarted) startBt() else emitSearching()
        }
    }

    private fun handle(src: Src, state: LinkState, detail: String) {
        if (!wanted) return
        if (src == Src.NEARBY && !nearbyUsable) return
        if (src == Src.NEARBY) {
            nState = state
            nDetail = detail
        } else {
            bState = state
            bDetail = detail
        }
        val cur = active
        if (cur == null) {
            if (state == LinkState.CONNECTED) {
                active = src
                main.removeCallbacks(startBtRunnable)
                if (src == Src.NEARBY) {
                    bt.stop()
                    btStarted = false
                } else {
                    nearby.stop()
                }
                listener.onLinkState(
                    LinkState.CONNECTED,
                    "Connected via " + if (src == Src.NEARBY) "Nearby" else "Bluetooth",
                )
            } else {
                emitSearching()
            }
            return
        }
        if (src == cur && state != LinkState.CONNECTED) {
            active = null
            listener.onLinkState(LinkState.SEARCHING, "Connection lost – reconnecting…")
            // The dropped transport keeps retrying by itself; bring the other one back too.
            if (cur == Src.NEARBY) {
                if (!btStarted) startBt()
            } else if (nearbyUsable) {
                nearby.start()
            }
        }
    }

    private fun emitSearching() {
        val parts = ArrayList<String>()
        parts += if (nearbyUsable) "Nearby: $nDetail" else "Nearby: not available on this device"
        if (btStarted) {
            parts += "Bluetooth: $bDetail"
        } else if (nearbyUsable) {
            parts += "Bluetooth fallback starts in a few seconds"
        }
        val idleOnly = !nearbyUsable && bState == LinkState.IDLE
        val st = when {
            nState == LinkState.CONNECTING || bState == LinkState.CONNECTING -> LinkState.CONNECTING
            idleOnly -> LinkState.IDLE
            else -> LinkState.SEARCHING
        }
        listener.onLinkState(st, parts.joinToString("\n"))
    }

    companion object {
        private const val GRACE_MS = 10_000L
    }
}
