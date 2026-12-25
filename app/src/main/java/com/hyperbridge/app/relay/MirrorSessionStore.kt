package com.hyperbridge.app.relay

import android.graphics.Bitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class MirrorSessionState(
    val peerName: String = "",
    val peerIp: String = "",
    val transport: String = "LAN",
    val isConnected: Boolean = false,
    val isReconnecting: Boolean = false,
    val latencyMs: Int? = null,
    val frameWidth: Int = 0,
    val frameHeight: Int = 0,
    val latestFrame: Bitmap? = null,
    val lastError: String? = null
)

object MirrorSessionStore {
    private val _state = MutableStateFlow(MirrorSessionState())
    val state: StateFlow<MirrorSessionState> = _state.asStateFlow()

    fun onConnecting(peerName: String, peerIp: String, transport: String) {
        _state.value = _state.value.copy(
            peerName = peerName,
            peerIp = peerIp,
            transport = transport,
            isReconnecting = true,
            lastError = null
        )
    }

    fun onConnected(peerName: String, peerIp: String, transport: String, latencyMs: Int? = null) {
        _state.value = _state.value.copy(
            peerName = peerName,
            peerIp = peerIp,
            transport = transport,
            isConnected = true,
            isReconnecting = false,
            latencyMs = latencyMs,
            lastError = null
        )
    }

    fun updateFrame(bitmap: Bitmap, latencyMs: Int? = null) {
        val current = _state.value
        _state.value = current.copy(
            isConnected = true,
            isReconnecting = false,
            latencyMs = latencyMs ?: current.latencyMs,
            frameWidth = bitmap.width,
            frameHeight = bitmap.height,
            latestFrame = bitmap,
            lastError = null
        )
    }

    fun onError(message: String, keepConnectedState: Boolean = true) {
        val current = _state.value
        _state.value = current.copy(
            isConnected = if (keepConnectedState) current.isConnected else false,
            isReconnecting = false,
            lastError = message
        )
    }

    fun disconnect() {
        _state.value = MirrorSessionState()
    }
}
