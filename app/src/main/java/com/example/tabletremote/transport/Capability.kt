package com.example.tabletremote.transport

import android.content.Context
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Strategy
import kotlinx.coroutines.flow.MutableStateFlow

sealed interface NearbyCap {
    object Checking : NearbyCap
    object Ready : NearbyCap
    data class Unavailable(val reason: String) : NearbyCap
}

/** True when a Nearby call failed because the API can't run on this device at all. */
fun isNearbyUnavailable(e: Exception): Boolean {
    val code = (e as? ApiException)?.statusCode
    return code == CommonStatusCodes.API_NOT_CONNECTED ||
        e.message?.contains("not available on this device", ignoreCase = true) == true
}

fun nearbyUnavailableReason(e: Exception): String {
    val code = (e as? ApiException)?.statusCode
    return "Google Play services can't provide Nearby Connections here" +
        (if (code != null) " (error $code)" else "")
}

object TransportInfo {
    val nearby = MutableStateFlow<NearbyCap>(NearbyCap.Checking)

    private const val PROBE_ID = "com.example.tabletremote.PROBE"

    /** Cheap check: is Google Play services present and usable? */
    fun precheck(context: Context) {
        val api = GoogleApiAvailability.getInstance()
        val code = api.isGooglePlayServicesAvailable(context)
        nearby.value = if (code == ConnectionResult.SUCCESS) {
            NearbyCap.Ready
        } else {
            NearbyCap.Unavailable("Google Play services: ${api.getErrorString(code)}")
        }
    }

    fun markUnavailable(reason: String) {
        nearby.value = NearbyCap.Unavailable(reason)
    }

    /** Real test: briefly try Nearby discovery and see whether the API is available at all. */
    fun probe(context: Context) {
        precheck(context)
        if (nearby.value is NearbyCap.Unavailable) return
        val client = Nearby.getConnectionsClient(context.applicationContext)
        val options = DiscoveryOptions.Builder().setStrategy(Strategy.P2P_POINT_TO_POINT).build()
        client.startDiscovery(PROBE_ID, object : EndpointDiscoveryCallback() {
            override fun onEndpointFound(id: String, info: DiscoveredEndpointInfo) {}
            override fun onEndpointLost(id: String) {}
        }, options)
            .addOnSuccessListener { client.stopDiscovery() }
            .addOnFailureListener { e ->
                if (isNearbyUnavailable(e)) markUnavailable(nearbyUnavailableReason(e))
            }
    }
}
