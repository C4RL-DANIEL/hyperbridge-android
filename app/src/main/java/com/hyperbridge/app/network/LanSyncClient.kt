package com.hyperbridge.app.network

import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class LanSyncClient {

    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null

    fun startListener(port: Int, onClipboardReceived: (String) -> Unit) {
        if (running.getAndSet(true)) return
        thread(start = true, isDaemon = true, name = "HyperBridgeClipListener") {
            try {
                ServerSocket(port).use { server ->
                    serverSocket = server
                    while (running.get()) {
                        val client = server.accept()
                        thread(start = true, isDaemon = true) {
                            client.use { sock ->
                                val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))
                                val line = reader.readLine() ?: return@use
                                if (line.startsWith("CLIPBOARD ")) {
                                    onClipboardReceived(line.removePrefix("CLIPBOARD "))
                                }
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                running.set(false)
            }
        }
    }

    fun stopListener() {
        running.set(false)
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
    }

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
