package com.bikeauto.mirror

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
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors

class ProjectionService : Service() {
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private val sender = Executors.newSingleThreadExecutor()
    @Volatile private var output: DataOutputStream? = null
    @Volatile private var lastFrameAt = 0L

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val resultCode = intent?.getIntExtra("resultCode", 0) ?: 0
        val resultData = readProjectionIntent(intent)
        val ip = intent?.getStringExtra("tabletIp") ?: return START_NOT_STICKY
        startForeground(8, notification())
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = manager.getMediaProjection(resultCode, resultData ?: return START_NOT_STICKY)
        val metrics = resources.displayMetrics
        val width = (metrics.widthPixels.coerceAtMost(720))
        val height = (metrics.heightPixels * width.toFloat() / metrics.widthPixels).toInt()
        val density = metrics.densityDpi
        thread = HandlerThread("BikeMirrorCapture").also { it.start() }
        val handler = Handler(thread!!.looper)
        reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, handler)
        display = projection?.createVirtualDisplay("BikeMirror", width, height, density, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader!!.surface, null, handler)
        connect(ip)
        reader?.setOnImageAvailableListener({ source ->
            val now = System.currentTimeMillis()
            if (now - lastFrameAt < 160) { source.acquireLatestImage()?.close(); return@setOnImageAvailableListener }
            lastFrameAt = now
            val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val plane = image.planes[0]
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val paddedWidth = rowStride / pixelStride
                val full = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
                full.copyPixelsFromBuffer(plane.buffer)
                val cropped = Bitmap.createBitmap(full, 0, 0, image.width, image.height)
                val scaled = Bitmap.createScaledBitmap(cropped, width, height, true)
                val bytes = java.io.ByteArrayOutputStream().use { out ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, 48, out)
                    out.toByteArray()
                }
                sender.execute {
                    try {
                        val stream = output ?: return@execute
                        synchronized(stream) { stream.writeInt(bytes.size); stream.write(bytes); stream.flush() }
                    } catch (_: Exception) { output = null }
                }
                if (scaled !== cropped) scaled.recycle()
                if (cropped !== full) cropped.recycle()
                full.recycle()
            } catch (_: Exception) {
            } finally { image.close() }
        }, handler)
        return START_STICKY
    }

    @Suppress("DEPRECATION")
    private fun readProjectionIntent(intent: Intent?): Intent? {
        return if (Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra("resultData", Intent::class.java)
        else intent?.getParcelableExtra("resultData")
    }

    private fun connect(ip: String) {
        sender.execute {
            try {
                val socket = Socket()
                socket.connect(InetSocketAddress(ip, 8765), 6000)
                socket.tcpNoDelay = true
                output = DataOutputStream(socket.getOutputStream())
            } catch (_: Exception) { output = null }
        }
    }

    private fun notification(): Notification {
        val channelId = "bike_mirror_channel"
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(channelId, "عكس شاشة الهاتف", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId) else Notification.Builder(this)
        return builder.setContentTitle("عكس شاشة الهاتف")
            .setContentText("مشاركة الشاشة مفعّلة")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .build()
    }

    override fun onDestroy() {
        try { output?.close() } catch (_: Exception) {}
        output = null
        display?.release()
        reader?.close()
        projection?.stop()
        thread?.quitSafely()
        sender.shutdownNow()
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}
