package com.hyperbridge.app.network

import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.concurrent.thread

class LanSyncClient {
    fun sendClipboard(host: String, port: Int, text: String, onComplete: (Boolean) -> Unit) {
        thread(start = true) {
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(host, port), 1500)
                    OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8).use { writer ->
                        writer.write("CLIPBOARD " + text.replace("\n", " ") + "\n")
                        writer.flush()
                    }
                }
                onComplete(true)
            } catch (_: Exception) {
                onComplete(false)
            }
        }
    }
}
