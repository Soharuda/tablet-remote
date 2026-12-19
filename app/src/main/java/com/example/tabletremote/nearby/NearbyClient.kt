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
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import org.json.JSONObject
import kotlin.math.min

enum class LinkState { IDLE, SEARCHING, CONNECTING, CONNECTED }

/**
 * Phone side: discovers the tablet, connects, and keeps reconnecting (with backoff)
 * until [stop] is called.
 */
class NearbyClient(
    context: Context,
    private val pin: () -> String,
    private val deviceName: () -> String,
    private val listener: Listener,
    private val onUnavailable: (String) -> Unit = {},
) {
    interface Listener {
        fun onLinkState(state: LinkState, detail: String)
        fun onMessage(json: JSONObject)
    }

    private val conn = Nearby.getConnectionsClient(context.applicationContext)
    private val handler = Handler(Looper.getMainLooper())
    private val buffer = LineBuffer()

    private var wanted = false
    private var state = LinkState.IDLE
    private var endpointId: String? = null
    private var retryDelayMs = 1000L

    private val retryRunnable = Runnable {
        conn.stopAllEndpoints()
        beginDiscovery()
    }

    fun start() {
        if (wanted) return
        wanted = true
        retryDelayMs = 1000L
        beginDiscovery()
    }

    fun stop() {
        wanted = false
        handler.removeCallbacksAndMessages(null)
        conn.stopDiscovery()
        conn.stopAllEndpoints()
        endpointId = null
        setState(LinkState.IDLE, "Disconnected")
    }

    fun send(bytes: ByteArray): Boolean {
        val id = endpointId ?: return false
        conn.sendPayload(id, Payload.fromBytes(bytes))
        return true
    }

    private fun setState(s: LinkState, detail: String) {
        state = s
        listener.onLinkState(s, detail)
    }

    private fun giveUp(e: Exception) {
        wanted = false
        handler.removeCallbacksAndMessages(null)
        onUnavailable(nearbyUnavailableReason(e))
    }

    private fun beginDiscovery() {
        if (!wanted) return
        handler.removeCallbacks(retryRunnable)
        conn.stopDiscovery()
        setState(LinkState.SEARCHING, "Looking for the tablet…")
        val options = DiscoveryOptions.Builder().setStrategy(Strategy.P2P_POINT_TO_POINT).build()
        conn.startDiscovery(Protocol.SERVICE_ID, discovery, options)
            .addOnFailureListener { e ->
                val code = (e as? ApiException)?.statusCode
                when {
                    isNearbyUnavailable(e) -> giveUp(e)
                    code == ConnectionsStatusCodes.STATUS_ALREADY_DISCOVERING -> {}
                    else -> scheduleRetry("Discovery failed: ${e.message}")
                }
            }
    }

    private fun scheduleRetry(reason: String) {
        if (!wanted) return
        setState(LinkState.SEARCHING, "$reason – retrying…")
        handler.removeCallbacks(retryRunnable)
        handler.postDelayed(retryRunnable, retryDelayMs)
        retryDelayMs = min(retryDelayMs * 2, 10_000L)
    }

    private val discovery = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(id: String, info: DiscoveredEndpointInfo) {
            if (!wanted || state != LinkState.SEARCHING || info.serviceId != Protocol.SERVICE_ID) return
            setState(LinkState.CONNECTING, "Connecting to ${info.endpointName}…")
            conn.stopDiscovery()
            conn.requestConnection(Protocol.endpointName(pin(), deviceName()), id, lifecycle)
                .addOnFailureListener { e ->
                    if (isNearbyUnavailable(e)) giveUp(e)
                    else scheduleRetry("Connect request failed: ${e.message}")
                }
        }

        override fun onEndpointLost(id: String) {}
    }

    private val lifecycle = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(id: String, info: ConnectionInfo) {
            conn.acceptConnection(id, payloads)
        }

        override fun onConnectionResult(id: String, result: ConnectionResolution) {
            if (result.status.isSuccess) {
                endpointId = id
                buffer.reset()
                retryDelayMs = 1000L
                setState(LinkState.CONNECTED, "Connected")
            } else {
                scheduleRetry("Tablet refused (check pairing PIN)")
            }
        }

        override fun onDisconnected(id: String) {
            if (id == endpointId) endpointId = null
            if (wanted) scheduleRetry("Connection lost")
        }
    }

    private val payloads = object : PayloadCallback() {
        override fun onPayloadReceived(id: String, payload: Payload) {
            val bytes = payload.asBytes() ?: return
            buffer.feed(bytes).forEach { line ->
                try {
                    listener.onMessage(JSONObject(line))
                } catch (_: Exception) { /* ignore malformed line */ }
            }
        }

        override fun onPayloadTransferUpdate(id: String, update: PayloadTransferUpdate) {}
    }
}
