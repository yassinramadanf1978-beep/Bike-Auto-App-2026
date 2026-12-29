package com.bikeauto.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.BitmapFactory
import android.widget.ImageView
import java.net.NetworkInterface
import java.net.Inet4Address
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.media.projection.MediaProjectionManager
import android.media.MediaPlayer
import android.net.Uri
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebChromeClient
import java.util.Locale

class MainActivity : Activity(), LocationListener {
    private lateinit var locationManager: LocationManager
    private lateinit var speedText: TextView
    private lateinit var distanceText: TextView
    private lateinit var durationText: TextView
    private lateinit var clockText: TextView
    private lateinit var gpsStatusText: TextView
    private lateinit var mirrorPreview: ImageView
    private lateinit var mirrorStatusText: TextView
    private var mirrorReceiver: MirrorReceiver? = null
    private val usbMirrorRequestCode = 71
    private lateinit var mapView: WebView
    private lateinit var shortcutsLayout: LinearLayout
    private var lastLatitude: Double? = null
    private var lastLongitude: Double? = null
    private var lastLocation: Location? = null
    private var distanceMeters = 0f
    private var startedAt = 0L
    private var elapsedBeforeStart = 0L
    private var running = false
    private var musicPlayer: MediaPlayer? = null
    private val musicUris = mutableListOf<Uri>()
    private var musicIndex = 0
    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            clockText.text = java.text.SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(now)
            val elapsed = elapsedBeforeStart + if (running) now - startedAt else 0L
            val seconds = elapsed / 1000
            durationText.text = String.format(Locale.getDefault(), "%02d:%02d:%02d", seconds / 3600, (seconds / 60) % 60, seconds % 60)
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager
        buildDashboard()
        handler.post(ticker)
        mirrorReceiver = MirrorReceiver { bytes ->
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            if (bitmap != null) runOnUiThread {
                mirrorPreview.setImageBitmap(bitmap)
                mirrorPreview.visibility = View.VISIBLE
                mirrorStatusText.visibility = View.VISIBLE
                mirrorStatusText.text = "الهاتف متصل عبر USB"
            }
        }.also { it.start() }
        requestGps()
    }

    private fun buildDashboard() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(18, 14, 18, 14)
            setBackgroundColor(Color.rgb(8, 12, 18))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        fun label(value: String, size: Float, color: Int = Color.WHITE): TextView =
            TextView(this).apply { text=value; textSize=size; setTextColor(color); gravity=Gravity.CENTER; setPadding(4,5,4,5) }
        val header = LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
        header.addView(label("دراجة أوتو",22f), LinearLayout.LayoutParams(0,-2,1f))
        gpsStatusText = label("● GPS",13f,Color.rgb(255,145,65)).apply {
            setPadding(dp(12),dp(7),dp(12),dp(7))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.rgb(35,28,23)); cornerRadius=dp(18).toFloat()
                setStroke(dp(1),Color.rgb(180,105,45))
            }
            setOnClickListener { try { startActivity(Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)) } catch (_:Exception) {} }
        }
        header.addView(gpsStatusText)
        root.addView(header)

        speedText = label("0.0",54f)
        speedText.background = android.graphics.drawable.GradientDrawable().apply {
            shape=android.graphics.drawable.GradientDrawable.OVAL
            setColor(Color.rgb(17,25,35))
            setStroke(dp(4),Color.rgb(32,190,139))
        }
        speedText.gravity=Gravity.CENTER
        speedText.layoutParams=LinearLayout.LayoutParams(dp(190),dp(190)).apply { topMargin=dp(8); bottomMargin=dp(6) }
        root.addView(speedText)
        root.addView(label("كم/س",16f,Color.rgb(130,155,175)))

        val stats = LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER }
        fun stat(title:String, value:TextView): LinearLayout = LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL; gravity=Gravity.CENTER
            setPadding(dp(7),dp(7),dp(7),dp(7))
            addView(label(title,13f,Color.rgb(130,155,175))); addView(value)
        }
        distanceText=label("0.00 كم",19f)
        durationText=label("00:00:00",19f)
        clockText=label("--:--",19f)
        stats.addView(stat("المسافة",distanceText),LinearLayout.LayoutParams(0,-2,1f))
        stats.addView(stat("مدة الرحلة",durationText),LinearLayout.LayoutParams(0,-2,1f))
        stats.addView(stat("الوقت",clockText),LinearLayout.LayoutParams(0,-2,1f))
        root.addView(stats)
        root.addView(label(java.text.SimpleDateFormat("EEEE، d MMMM", Locale("ar")).format(System.currentTimeMillis()),12f,Color.LTGRAY))

        val controls=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER }
        controls.addView(actionButton("بدء",Color.rgb(20,135,93)){startTrip()})
        controls.addView(actionButton("إيقاف",Color.rgb(170,91,42)){stopTrip()})
        controls.addView(actionButton("تصفير",Color.rgb(55,70,88)){resetTrip()})
        root.addView(controls)

        root.addView(label("عكس شاشة الهاتف عبر USB",16f))
        mirrorStatusText=label("وصّل الهاتف والتابلت بكابل USB-C وفعّل ربط USB عند الحاجة",11f,Color.LTGRAY)
        root.addView(mirrorStatusText)
        val mirrorActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        mirrorActions.addView(actionButton("إرسال شاشة الهاتف", Color.rgb(0,125,170)) { requestUsbScreenShare() })
        mirrorActions.addView(actionButton("إعادة استقبال USB", Color.rgb(45,70,90)) { restartUsbReceiver() })
        root.addView(mirrorActions)
        mirrorPreview=ImageView(this).apply {
            setBackgroundColor(Color.rgb(4,7,10)); scaleType=ImageView.ScaleType.FIT_CENTER
            visibility=View.GONE
        }
        root.addView(mirrorPreview,LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,dp(150)))

        root.addView(label("الصوت",14f,Color.rgb(145,165,185)))
        val audio=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER }
        audio.addView(actionButton("السابق",Color.rgb(42,56,72)){playPrevious()})
        audio.addView(actionButton("تشغيل / إيقاف",Color.rgb(28,125,100)){toggleMusic()})
        audio.addView(actionButton("التالي",Color.rgb(42,56,72)){playNext()})
        root.addView(audio)
        root.addView(actionButton("اختيار ملف موسيقي",Color.rgb(35,48,64)){chooseMusic()})

        shortcutsLayout=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER }
        shortcutsLayout.addView(actionButton("الخرائط",Color.rgb(38,75,95)){mapView.requestFocus(); mapView.evaluateJavascript("window.goToCountry('ksa')",null)})
        shortcutsLayout.addView(actionButton("الإعدادات",Color.rgb(48,58,75)){try{startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))}catch(_:Exception){}})
        shortcutsLayout.addView(actionButton("＋ إضافة",Color.rgb(65,75,95)){chooseShortcut()})
        root.addView(shortcutsLayout)

        mapView=WebView(this).apply {
            settings.javaScriptEnabled=true; settings.domStorageEnabled=true; settings.allowFileAccess=true
            webViewClient=WebViewClient(); webChromeClient=WebChromeClient()
            setBackgroundColor(Color.rgb(8,12,18)); loadUrl("file:///android_asset/map.html")
        }
        root.addView(label("الخريطة",15f))
        root.addView(mapView,LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,dp(240)))
        val mapModes=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER }
        mapModes.addView(actionButton("ليلي",Color.rgb(42,55,75)){mapView.evaluateJavascript("window.setMapMode('normal')",null)})
        mapModes.addView(actionButton("قمر صناعي",Color.rgb(55,65,82)){mapView.evaluateJavascript("window.setMapMode('satellite')",null)})
        mapModes.addView(actionButton("3D",Color.rgb(65,55,105)){mapView.evaluateJavascript("window.setMapMode('3d')",null)})
        mapModes.addView(actionButton("السعودية",Color.rgb(45,65,82)){mapView.evaluateJavascript("window.goToCountry('ksa')",null)})
        mapModes.addView(actionButton("مصر",Color.rgb(45,65,82)){mapView.evaluateJavascript("window.goToCountry('egypt')",null)})
        root.addView(mapModes)
        setContentView(root)
    }

    private fun chooseShortcut() {
        try {
            val apps = packageManager.getInstalledApplications(PackageManager.GET_META_DATA)
                .filter { it.packageName != packageName && packageManager.getLaunchIntentForPackage(it.packageName) != null }
                .sortedBy { packageManager.getApplicationLabel(it).toString() }
            if (apps.isEmpty()) return
            val names = apps.map { packageManager.getApplicationLabel(it).toString() }.toTypedArray()
            android.app.AlertDialog.Builder(this)
                .setTitle("اختر تطبيقاً لإضافته")
                .setItems(names) { _, which ->
                    val app = apps[which]
                    val launch = packageManager.getLaunchIntentForPackage(app.packageName)
                    if (launch != null) {
                        val title = names[which]
                        shortcutsLayout.addView(actionButton(title, Color.rgb(47,78,91)) {
                            try { startActivity(launch) } catch (_: Exception) {}
                        }, shortcutsLayout.childCount - 1)
                    }
                }
                .setNegativeButton("إلغاء", null)
                .show()
        } catch (_: Exception) {
            Toast.makeText(this, "تعذر عرض التطبيقات المتاحة.", Toast.LENGTH_SHORT).show()
        }
    }


    private fun restartUsbReceiver() {
        mirrorReceiver?.stopReceiver()
        mirrorReceiver = MirrorReceiver { bytes ->
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            if (bitmap != null) runOnUiThread {
                mirrorPreview.setImageBitmap(bitmap)
                mirrorPreview.visibility = View.VISIBLE
                mirrorStatusText.text = "الهاتف متصل عبر USB"
            }
        }.also { it.start() }
        Toast.makeText(this, "تم تشغيل استقبال USB فقط", Toast.LENGTH_SHORT).show()
    }

    private fun requestUsbScreenShare() {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            var hasUsb = false
            while (interfaces.hasMoreElements()) {
                val name = interfaces.nextElement().name.lowercase()
                if (name.contains("usb") || name.contains("rndis")) { hasUsb = true; break }
            }
            if (!hasUsb) {
                Toast.makeText(this, "وصّل كابل USB-C وفعّل «ربط USB» من إعدادات الهاتف، ثم أعد المحاولة.", Toast.LENGTH_LONG).show()
                try { startActivity(Intent("android.settings.TETHER_SETTINGS")) } catch (_: Exception) {}
                return
            }
            val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            startActivityForResult(manager.createScreenCaptureIntent(), usbMirrorRequestCode)
        } catch (_: Exception) {
            Toast.makeText(this, "تعذر بدء مشاركة الشاشة عبر USB.", Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Deprecated by Android; retained for compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == usbMirrorRequestCode && resultCode == RESULT_OK && data != null) {
            val service = Intent(this, UsbMirrorProjectionService::class.java).apply {
                putExtra("resultCode", resultCode)
                putExtra("resultData", data)
            }
            if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(service) else startService(service)
            Toast.makeText(this, "بدأ البحث عن التابلت عبر USB فقط.", Toast.LENGTH_LONG).show()
        }
    }

    private fun localIpAddress(): String {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val addresses = interfaces.nextElement().inetAddresses
                while (addresses.hasMoreElements()) {
                    val address = addresses.nextElement()
                    if (!address.isLoopbackAddress && address is Inet4Address && address.isSiteLocalAddress) {
                        return address.hostAddress ?: "غير معروف"
                    }
                }
            }
        } catch (_: Exception) {}
        return "اتصل بشبكة Wi-Fi"
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun actionButton(text: String, color: Int, action: () -> Unit) = Button(this).apply {
        this.text = text
        setTextColor(Color.WHITE)
        setBackgroundTintList(android.content.res.ColorStateList.valueOf(color))
        setOnClickListener { action() }
    }

    private fun requestGps() {
        if (!locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            gpsStatusText.text = "فعّل الموقع وGPS من إعدادات الجهاز"
            gpsStatusText.setTextColor(Color.rgb(255, 110, 90))
        }
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 10)
        } else startGpsUpdates()
    }

    private fun startGpsUpdates() {
        try {
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
                checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this, Looper.getMainLooper())
            gpsStatusText.text = "● GPS"
            gpsStatusText.setTextColor(Color.rgb(255, 190, 80))
        } catch (_: Exception) {
            Toast.makeText(this, "تعذر تشغيل GPS. تأكد من تفعيل الموقع.", Toast.LENGTH_LONG).show()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 10 && grantResults.any { it == PackageManager.PERMISSION_GRANTED }) startGpsUpdates()
        else Toast.makeText(this, "يلزم السماح بالموقع لعرض السرعة.", Toast.LENGTH_LONG).show()
    }

    override fun onLocationChanged(location: Location) {
        lastLatitude = location.latitude
        lastLongitude = location.longitude
        if (::mapView.isInitialized) mapView.evaluateJavascript("window.updateBikeLocation(${location.latitude},${location.longitude})", null)
        gpsStatusText.text = "● GPS"
        gpsStatusText.setTextColor(Color.rgb(70, 210, 145))

        val previous = lastLocation
        val accuracyOk = !location.hasAccuracy() || location.accuracy <= 75f
        var speedKmh = 0f

        if (accuracyOk && location.hasSpeed() && location.speed > 0.2f) {
            speedKmh = (location.speed * 3.6f).coerceAtLeast(0f)
        } else if (accuracyOk && previous != null) {
            // Some devices report hasSpeed=true while returning a zero speed.
            // Estimate speed from consecutive GPS fixes in that case.
            val elapsedSeconds = (location.elapsedRealtimeNanos - previous.elapsedRealtimeNanos) / 1_000_000_000.0
            val movedMeters = previous.distanceTo(location)
            if (elapsedSeconds in 0.5..10.0 && movedMeters in 1f..100f) {
                speedKmh = ((movedMeters / elapsedSeconds) * 3.6).toFloat()
            }
        }

        speedText.text = String.format(Locale.getDefault(), "%.1f", speedKmh)

        if (running && previous != null && accuracyOk) {
            val delta = previous.distanceTo(location)
            if (delta in 0f..100f) distanceMeters += delta
            distanceText.text = String.format(Locale.getDefault(), "%.2f كم", distanceMeters / 1000f)
        }
        lastLocation = location
    }

    override fun onProviderDisabled(provider: String) {
        if (provider == LocationManager.GPS_PROVIDER) {
            gpsStatusText.text = "● GPS"
            gpsStatusText.setTextColor(Color.rgb(255, 110, 90))
        }
    }

    override fun onProviderEnabled(provider: String) {
        if (provider == LocationManager.GPS_PROVIDER) {
            gpsStatusText.text = "● GPS"
            gpsStatusText.setTextColor(Color.rgb(255, 190, 80))
        }
    }

    private fun startTrip() {
        if (!running) { startedAt = System.currentTimeMillis(); running = true }
    }
    private fun stopTrip() {
        if (running) { elapsedBeforeStart += System.currentTimeMillis() - startedAt; running = false }
    }
    private fun resetTrip() {
        running = false; elapsedBeforeStart = 0L; distanceMeters = 0f; lastLocation = null
        distanceText.text = "0.00 كم"; durationText.text = "00:00:00"; speedText.text = "0.0"
    }
    private fun chooseMusic() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "audio/*"; addCategory(Intent.CATEGORY_OPENABLE); putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        try { startActivityForResult(intent, 20) } catch (_: Exception) {
            Toast.makeText(this, "لا يوجد تطبيق لاختيار ملفات الصوت.", Toast.LENGTH_SHORT).show()
        }
    }
    private fun playTrack(index: Int) {
        if (musicUris.isEmpty()) { chooseMusic(); return }
        musicIndex = ((index % musicUris.size) + musicUris.size) % musicUris.size
        try {
            musicPlayer?.release()
            musicPlayer = MediaPlayer().apply {
                setDataSource(this@MainActivity, musicUris[musicIndex])
                setOnPreparedListener { it.start() }
                setOnCompletionListener { playNext() }
                setOnErrorListener { _, _, _ -> Toast.makeText(this@MainActivity,"تعذر تشغيل الملف الصوتي",Toast.LENGTH_SHORT).show(); true }
                prepareAsync()
            }
        } catch (_: Exception) { Toast.makeText(this, "تعذر فتح الملف الصوتي.", Toast.LENGTH_SHORT).show() }
    }
    private fun toggleMusic() {
        val player = musicPlayer
        if (player == null) { playTrack(musicIndex); return }
        try { if (player.isPlaying) player.pause() else player.start() } catch (_: Exception) {}
    }
    private fun playPrevious() { if (musicUris.isNotEmpty()) playTrack(musicIndex - 1) else chooseMusic() }
    private fun playNext() { if (musicUris.isNotEmpty()) playTrack(musicIndex + 1) else chooseMusic() }
    @Deprecated("Deprecated by Android; retained for compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 20 && resultCode == RESULT_OK && data != null) {
            musicUris.clear()
            try {
                data.clipData?.let { clip ->
                    for (i in 0 until clip.itemCount) musicUris.add(clip.getItemAt(i).uri)
                } ?: data.data?.let { musicUris.add(it) }
                musicIndex = 0
                if (musicUris.isNotEmpty()) playTrack(0)
            } catch (_: Exception) { Toast.makeText(this, "تعذر قراءة ملفات الصوت المحددة.", Toast.LENGTH_SHORT).show() }
        }
    }
    override fun onResume() {
        super.onResume()

    }
    override fun onPause() {

        super.onPause()
    }
    override fun onDestroy() {
        if (::mapView.isInitialized) { mapView.stopLoading(); mapView.destroy() }
        handler.removeCallbacks(ticker)
        try { musicPlayer?.release() } catch (_: Exception) {}
        musicPlayer = null
        mirrorReceiver?.stopReceiver()
        try { locationManager.removeUpdates(this) } catch (_: Exception) {}
        super.onDestroy()
    }
}
