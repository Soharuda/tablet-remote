package com.example.tabletremote.nearby

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.example.tabletremote.LineBuffer
import com.example.tabletremote.Protocol
import com.example.tabletremote.transport.isNearbyUnavailable
import com.example.tabletremote.transport.nearbyUnavailableReason
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import org.json.JSONObject

/** Tablet side: advertises, accepts one client, and forwards parsed JSON commands. */
class NearbyHost(
    context: Context,
    private val pin: () -> String,
    private val hostName: () -> String,
    private val listener: Listener,
    private val onUnavailable: (String) -> Unit = {},
) {
    interface Listener {
        fun onStatus(message: String)
        fun onClientConnected(name: String)
        fun onClientDisconnected()
        fun onCommand(json: JSONObject)
    }

    private val conn = Nearby.getConnectionsClient(context.applicationContext)
    private val handler = Handler(Looper.getMainLooper())
    private val buffer = LineBuffer()
    private val pendingNames = HashMap<String, String>()

    private var running = false
    private var endpointId: String? = null

    val isConnected: Boolean get() = endpointId != null

    fun start() {
        running = true
        startAdvertising()
    }

    fun stop() {
        running = false
        handler.removeCallbacksAndMessages(null)
        conn.stopAdvertising()
        conn.stopAllEndpoints()
        endpointId = null
        pendingNames.clear()
    }

    fun send(bytes: ByteArray) {
        endpointId?.let { conn.sendPayload(it, Payload.fromBytes(bytes)) }
    }

    private fun startAdvertising() {
        if (!running || endpointId != null) return
        val options = AdvertisingOptions.Builder().setStrategy(Strategy.P2P_POINT_TO_POINT).build()
        conn.startAdvertising(hostName(), Protocol.SERVICE_ID, lifecycle, options)
            .addOnSuccessListener { listener.onStatus("Advertising – waiting for a client") }
            .addOnFailureListener { e ->
                val code = (e as? ApiException)?.statusCode
                when {
                    isNearbyUnavailable(e) -> {
                        running = false
                        onUnavailable(nearbyUnavailableReason(e))
                    }
                    code == ConnectionsStatusCodes.STATUS_ALREADY_ADVERTISING ->
                        listener.onStatus("Advertising – waiting for a client")
                    else -> {
                        listener.onStatus("Advertising failed (${e.message}); retrying…")
                        handler.postDelayed({ startAdvertising() }, 3000)
                    }
                }
            }
    }

    private val lifecycle = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(id: String, info: ConnectionInfo) {
            val (peerPin, peerName) = Protocol.parseEndpointName(info.endpointName)
            if (peerPin != pin() || endpointId != null) {
                conn.rejectConnection(id)
                listener.onStatus("Rejected connection from $peerName (PIN mismatch or busy)")
                return
            }
            pendingNames[id] = peerName
            conn.acceptConnection(id, payloads)
        }

        override fun onConnectionResult(id: String, result: ConnectionResolution) {
            if (result.status.isSuccess) {
                endpointId = id
                buffer.reset()
                conn.stopAdvertising() // P2P_POINT_TO_POINT: one peer only
                listener.onClientConnected(pendingNames.remove(id) ?: "Client")
            } else {
                pendingNames.remove(id)
                listener.onStatus("Connection failed (${result.status.statusMessage ?: result.status.statusCode})")
                handler.postDelayed({ startAdvertising() }, 1000)
            }
        }

        override fun onDisconnected(id: String) {
            pendingNames.remove(id)
            if (id == endpointId) {
                endpointId = null
                listener.onClientDisconnected()
            }
            handler.postDelayed({
                conn.stopAdvertising()
                startAdvertising()
            }, 500)
        }
    }

    private val payloads = object : PayloadCallback() {
        override fun onPayloadReceived(id: String, payload: Payload) {
            val bytes = payload.asBytes() ?: return
            buffer.feed(bytes).forEach { line ->
                try {
                    listener.onCommand(JSONObject(line))
                } catch (_: Exception) { /* ignore malformed line */ }
            }
        }

        override fun onPayloadTransferUpdate(id: String, update: PayloadTransferUpdate) {}
    }
}
