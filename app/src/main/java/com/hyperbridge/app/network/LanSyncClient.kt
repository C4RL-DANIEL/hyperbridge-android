package com.hyperbridge.app.network

import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean

class LanSyncClient {

    private val running = AtomicBoolean(false)
    @Volatile
    private var serverSocket: ServerSocket? = null

    fun startListener(port: Int, onClipboardReceived: (String) -> Unit) {
        if (running.getAndSet(true)) return
        Thread({
            try {
                ServerSocket().use { server ->
                    server.reuseAddress = true
                    server.bind(InetSocketAddress(port))
                    serverSocket = server
                    while (running.get()) {
                        val client = try {
                            server.accept()
                        } catch (_: SocketException) {
                            break
                        }
                        Thread({
                            client.use { sock ->
                                val reader = BufferedReader(
                                    InputStreamReader(sock.getInputStream(), StandardCharsets.UTF_8)
                                )
                                val line = reader.readLine() ?: return@use
                                if (line.startsWith("CLIPBOARD ")) {
                                    onClipboardReceived(line.removePrefix("CLIPBOARD "))
                                }
                            }
                        }, "HyperBridgeClipClient").apply { isDaemon = true }.start()
                    }
                }
            } catch (_: Exception) {
            } finally {
                running.set(false)
                serverSocket = null
            }
        }, "HyperBridgeClipListener").apply { isDaemon = true }.start()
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
        Thread({
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(host, port), 1500)
                    OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8).use { writer ->
                        val sanitized = text.replace("\n", " ").replace("\r", " ")
                        writer.write("CLIPBOARD $sanitized\n")
                        writer.flush()
                    }
                }
                onComplete(true)
            } catch (_: Exception) {
                onComplete(false)
            }
        }, "HyperBridgeClipSend").apply { isDaemon = true }.start()
    }
}
