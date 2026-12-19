package com.example.tabletremote.host

import kotlinx.coroutines.flow.MutableStateFlow

data class HostUiState(
    val running: Boolean = false,
    val message: String = "Stopped",
    val clientName: String? = null,
    val volumePct: Int = 0,
)

/** Process-wide status the Host screen observes (service and UI share one process). */
object HostStatus {
    val state = MutableStateFlow(HostUiState())
}
