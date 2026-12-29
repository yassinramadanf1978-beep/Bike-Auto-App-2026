package com.bikeauto.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import java.io.DataOutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.Executors

/** Captures the phone display and sends frames over the USB/RNDIS link only. */
class UsbMirrorProjectionService : Service() {
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private val sender = Executors.newSingleThreadExecutor()
    @Volatile private var output: DataOutputStream? = null
    @Volatile private var lastFrameAt = 0L
    @Volatile private var isActive = true

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val resultCode = intent?.getIntExtra("resultCode", 0) ?: 0
        val resultData = readProjectionIntent(intent)
        if (resultData == null) { stopSelf(); return START_NOT_STICKY }
        startForeground(8, notification())
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = manager.getMediaProjection(resultCode, resultData)
        val metrics = resources.displayMetrics
        val width = metrics.widthPixels.coerceAtMost(720)
        val height = (metrics.heightPixels * width.toFloat() / metrics.widthPixels).toInt()
        val density = metrics.densityDpi
        thread = HandlerThread("BikeAutoUsbCapture").also { it.start() }
        val handler = Handler(thread!!.looper)
        reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        projection?.registerCallback(object : MediaProjection.Callback() { override fun onStop() { stopSelf() } }, handler)
        display = projection?.createVirtualDisplay("BikeAutoUSBMirror", width, height, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader!!.surface, null, handler)
        connectToTabletOnUsb()
        reader?.setOnImageAvailableListener({ source ->
            val now = System.currentTimeMillis()
            if (now - lastFrameAt < 160) { source.acquireLatestImage()?.close(); return@setOnImageAvailableListener }
            lastFrameAt = now
            val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val plane = image.planes[0]
                val paddedWidth = plane.rowStride / plane.pixelStride
                val full = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
                full.copyPixelsFromBuffer(plane.buffer)
                val cropped = Bitmap.createBitmap(full, 0, 0, image.width, image.height)
                val bytes = java.io.ByteArrayOutputStream().use { out ->
                    cropped.compress(Bitmap.CompressFormat.JPEG, 48, out); out.toByteArray()
                }
                sender.execute {
                    try {
                        val stream = output ?: return@execute
                        synchronized(stream) { stream.writeInt(bytes.size); stream.write(bytes); stream.flush() }
                    } catch (_: Exception) { output = null }
                }
                cropped.recycle(); full.recycle()
            } catch (_: Exception) {
            } finally { image.close() }
        }, handler)
        return START_NOT_STICKY
    }

    private fun connectToTabletOnUsb() {
        sender.execute {
            // Search only the local USB/RNDIS subnet. No Wi-Fi/cellular discovery or Internet server.
            val usbAddresses = try {
                val all = NetworkInterface.getNetworkInterfaces()
                buildList {
                    while (all.hasMoreElements()) {
                        val net = all.nextElement()
                        val name = net.name.lowercase()
                        if (net.isUp && (name.contains("usb") || name.contains("rndis"))) {
                            for (entry in net.interfaceAddresses) {
                                val addr = entry.address
                                if (addr is Inet4Address && !addr.isLoopbackAddress) add(addr to entry.networkPrefixLength)
                            }
                        }
                    }
                }
            } catch (_: Exception) { emptyList() }
            for ((local, prefix) in usbAddresses) {
                if (!isActive) return@execute
                val hostBits = 32 - prefix.toInt()
                if (hostBits !in 1..8) continue
                val count = 1 shl hostBits
                val mask = (0xffffffffL shl hostBits) and 0xffffffffL
                val b = local.address
                val network = ((b[0].toLong() and 255) shl 24) or ((b[1].toLong() and 255) shl 16) or
                    ((b[2].toLong() and 255) shl 8) or (b[3].toLong() and 255)
                val base = network and mask
                for (host in 1 until count - 1) {
                    if (!isActive) return@execute
                    val candidate = (base or host.toLong()).toInt()
                    val target = try { InetAddress.getByAddress(byteArrayOf((candidate ushr 24).toByte(), (candidate ushr 16).toByte(), (candidate ushr 8).toByte(), candidate.toByte())) } catch (_: Exception) { continue }
                    if (target == local) continue
                    try {
                        val socket = Socket()
                        socket.connect(InetSocketAddress(target, 8765), 250)
                        socket.tcpNoDelay = true
                        output = DataOutputStream(socket.getOutputStream())
                        return@execute
                    } catch (_: Exception) {}
                }
            }
            stopSelf()
        }
    }

    @Suppress("DEPRECATION")
    private fun readProjectionIntent(intent: Intent?): Intent? =
        if (Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra("resultData", Intent::class.java)
        else intent?.getParcelableExtra("resultData")

    private fun notification(): Notification {
        val channelId = "bike_auto_usb_mirror"
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(channelId, "عكس الشاشة عبر USB", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId) else Notification.Builder(this)
        return builder.setContentTitle("Bike Auto — عكس USB").setContentText("مشاركة الشاشة عبر وصلة USB فقط")
            .setSmallIcon(android.R.drawable.ic_menu_view).build()
    }
    override fun onDestroy() {
        isActive = false
        try { output?.close() } catch (_: Exception) {}
        output = null; display?.release(); reader?.close(); projection?.stop(); thread?.quitSafely()
        sender.shutdownNow()
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}
