package com.bikeauto.app

import java.io.DataInputStream
import java.net.ServerSocket
import java.net.Socket

class MirrorReceiver(private val onFrame: (ByteArray) -> Unit) : Thread("BikeAutoMirrorReceiver") {
    @Volatile private var running = true
    private var server: ServerSocket? = null

    override fun run() {
        try {
            server = ServerSocket(8765)
            while (running) {
                val client = server?.accept() ?: break
                client.use { socket ->
                    val input = DataInputStream(socket.getInputStream())
                    while (running && !socket.isClosed) {
                        val size = try { input.readInt() } catch (_: Exception) { break }
                        if (size !in 1..2500000) break
                        val frame = ByteArray(size)
                        try { input.readFully(frame) } catch (_: Exception) { break }
                        onFrame(frame)
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            try { server?.close() } catch (_: Exception) {}
        }
    }

    fun stopReceiver() {
        running = false
        try { server?.close() } catch (_: Exception) {}
        interrupt()
    }
}
