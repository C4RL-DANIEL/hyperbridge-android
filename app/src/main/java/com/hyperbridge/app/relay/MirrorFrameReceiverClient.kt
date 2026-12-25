package com.hyperbridge.app.relay

import android.graphics.BitmapFactory
import android.os.SystemClock
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Lightweight MJPEG/JPEG LAN relay client that decodes incoming frames into
 * [MirrorSessionStore] so [FloatingMirrorWindowService] renders immediately.
 */
class MirrorFrameReceiverClient {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var streamJob: Job? = null

    fun start(
        peerName: String,
        peerIp: String,
        port: Int = 47992,
        transport: String = "LAN"
    ) {
        stop()
        MirrorSessionStore.onConnecting(peerName, peerIp, transport)
        streamJob = scope.launch {
            var backoffMs = 1_000L
            while (isActive) {
                val startedAt = SystemClock.elapsedRealtime()
                try {
                    val url = URL("http://$peerIp:$port/frame.jpg")
                    val conn = (url.openConnection() as HttpURLConnection).apply {
                        connectTimeout = 2_500
                        readTimeout = 4_000
                        requestMethod = "GET"
                    }
                    conn.inputStream.use { raw ->
                        val bytes = readAll(raw)
                        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        if (bitmap != null) {
                            val rtt = (SystemClock.elapsedRealtime() - startedAt).toInt().coerceAtLeast(1)
                            MirrorSessionStore.onConnected(peerName, peerIp, transport, rtt)
                            MirrorSessionStore.updateFrame(bitmap, rtt)
                            backoffMs = 1_000L
                        } else {
                            MirrorSessionStore.onError("Invalid frame payload from $peerIp")
                        }
                    }
                    conn.disconnect()
                    delay(66L) // ~15 FPS floor for low-power LAN polling
                } catch (ex: Exception) {
                    MirrorSessionStore.onError("Relay retry ($peerIp): ${ex.message ?: "unreachable"}")
                    delay(backoffMs)
                    backoffMs = (backoffMs * 2L).coerceAtMost(6_000L)
                }
            }
        }
    }

    fun stop() {
        streamJob?.cancel()
        streamJob = null
    }

    fun release() {
        stop()
        scope.cancel()
    }

    private fun readAll(input: java.io.InputStream): ByteArray {
        val buffered = BufferedInputStream(input)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val read = buffered.read(buf)
            if (read <= 0) break
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }
}
