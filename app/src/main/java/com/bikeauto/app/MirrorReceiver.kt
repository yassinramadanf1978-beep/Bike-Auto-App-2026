package com.bikeauto.app

import java.io.DataInputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket

/** Receives screen frames only on USB/RNDIS; never binds to Wi-Fi or cellular. */
class MirrorReceiver(private val onFrame: (ByteArray) -> Unit) : Thread("BikeAutoUsbMirrorReceiver") {
    @Volatile private var running = true
    private var server: ServerSocket? = null
    override fun run() {
        try {
            var usbAddress: Inet4Address? = null
            for (attempt in 0 until 30) {
                if (!running) return
                usbAddress = findUsbIpv4()
                if (usbAddress != null) break
                try { sleep(1000) } catch (_: InterruptedException) { return }
            }
            val bindAddress = usbAddress ?: return
            server = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(bindAddress, 8765)) }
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
        } finally { try { server?.close() } catch (_: Exception) {} }
    }
    private fun findUsbIpv4(): Inet4Address? {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            var found: Inet4Address? = null
            while (interfaces.hasMoreElements() && found == null) {
                val network = interfaces.nextElement()
                val name = network.name.lowercase()
                if (!network.isUp || !(name.contains("usb") || name.contains("rndis"))) continue
                val addresses = network.inetAddresses
                while (addresses.hasMoreElements() && found == null) {
                    val address = addresses.nextElement()
                    if (address is Inet4Address && !address.isLoopbackAddress) found = address
                }
            }
            found
        } catch (_: Exception) { null }
    }
    fun stopReceiver() {
        running = false
        try { server?.close() } catch (_: Exception) {}
        interrupt()
    }
}
