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
    private lateinit var mapView: WebView
    private var lastLatitude: Double? = null
    private var lastLongitude: Double? = null
    private var lastLocation: Location? = null
    private var distanceMeters = 0f
    private var startedAt = 0L
    private var elapsedBeforeStart = 0L
    private var running = false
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
                mirrorStatusText.text = "الهاتف متصل — يتم عرض الشاشة الآن"
            }
        }.also { it.start() }
        requestGps()
    }

    private fun buildDashboard() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(24, 28, 24, 24)
            setBackgroundColor(Color.rgb(12, 16, 22))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        fun label(value: String, size: Float, color: Int = Color.WHITE): TextView =
            TextView(this).apply { text = value; textSize = size; setTextColor(color); gravity = Gravity.CENTER; setPadding(4, 8, 4, 8) }
        root.addView(label("دراجة أوتو", 28f))
        root.addView(label("لوحة قيادة الدراجة", 15f, Color.LTGRAY))
        speedText = label("0.0", 64f)
        root.addView(speedText)
        root.addView(label("كم/س", 18f, Color.LTGRAY))
        val stats = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val distCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(8, 20, 8, 20) }
        distCol.addView(label("المسافة", 16f, Color.LTGRAY))
        distanceText = label("0.00 كم", 24f)
        distCol.addView(distanceText)
        val timeCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(8, 20, 8, 20) }
        timeCol.addView(label("مدة الرحلة", 16f, Color.LTGRAY))
        durationText = label("00:00:00", 24f)
        timeCol.addView(durationText)
        stats.addView(distCol, LinearLayout.LayoutParams(0, -2, 1f))
        stats.addView(timeCol, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(stats)
        clockText = label("--:--:--", 20f, Color.LTGRAY)
        root.addView(clockText)
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        controls.addView(actionButton("بدء", Color.rgb(27, 145, 95)) { startTrip() })
        controls.addView(actionButton("إيقاف", Color.rgb(180, 105, 35)) { stopTrip() })
        controls.addView(actionButton("تصفير", Color.rgb(65, 82, 105)) { resetTrip() })
        root.addView(controls)
        root.addView(actionButton("اختيار ملف موسيقى", Color.rgb(45, 58, 75)) { chooseMusic() })
        root.addView(label("عكس شاشة الهاتف", 19f))
        mirrorStatusText = label("عنوان التابلت: " + localIpAddress() + ":8765", 12f, Color.LTGRAY)
        root.addView(mirrorStatusText)
        mirrorPreview = ImageView(this).apply {
            setBackgroundColor(Color.rgb(4, 7, 10))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        root.addView(mirrorPreview, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(190)))
        gpsStatusText = label("جارٍ انتظار إشارة GPS…", 13f, Color.rgb(255, 190, 80))
        root.addView(gpsStatusText)

        mapView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            webViewClient = WebViewClient()
            webChromeClient = WebChromeClient()
            setBackgroundColor(Color.rgb(18, 24, 32))
            loadUrl("file:///android_asset/map.html")
        }
        root.addView(mapView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(290)))
        root.addView(label("خريطة ثلاثية الأبعاد: مبانٍ بارزة + تضاريس ارتفاعية · تحتاج إنترنت", 11f, Color.LTGRAY))
        val mapModes = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        mapModes.addView(actionButton("خريطة عادية", Color.rgb(45, 95, 125)) {
            mapView.evaluateJavascript("window.setMapMode('normal')", null)
        })
        mapModes.addView(actionButton("قمر صناعي", Color.rgb(75, 85, 105)) {
            mapView.evaluateJavascript("window.setMapMode('satellite')", null)
        })
        mapModes.addView(actionButton("3D", Color.rgb(95, 75, 145)) {
            mapView.evaluateJavascript("window.setMapMode('3d')", null)
        })
        mapModes.addView(actionButton("السعودية", Color.rgb(65, 85, 110)) {
            mapView.evaluateJavascript("window.goToCountry('ksa')", null)
        })
        mapModes.addView(actionButton("مصر", Color.rgb(65, 85, 110)) {
            mapView.evaluateJavascript("window.goToCountry('egypt')", null)
        })
        mapModes.addView(actionButton("موقعي", Color.rgb(27, 145, 95)) {
            val lat = lastLatitude
            val lon = lastLongitude
            if (lat != null && lon != null) mapView.evaluateJavascript("window.goToLocation($lat,$lon)", null)
            else Toast.makeText(this, "انتظر حتى يحدد GPS موقعك", Toast.LENGTH_SHORT).show()
        })
        root.addView(mapModes)
        root.addView(label("بيانات الخريطة: OpenFreeMap / OpenStreetMap · صور الأقمار الصناعية: Esri", 10f, Color.LTGRAY))
        setContentView(root)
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
            gpsStatusText.text = "تم تشغيل GPS — جارٍ تحديد الموقع…"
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
        gpsStatusText.text = "GPS متصل — جارٍ تحديث السرعة"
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
            gpsStatusText.text = "فعّل GPS من إعدادات الجهاز"
            gpsStatusText.setTextColor(Color.rgb(255, 110, 90))
        }
    }

    override fun onProviderEnabled(provider: String) {
        if (provider == LocationManager.GPS_PROVIDER) {
            gpsStatusText.text = "GPS مفعّل — جارٍ تحديد الموقع…"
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
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { type = "audio/*"; addCategory(Intent.CATEGORY_OPENABLE) }
        try { startActivityForResult(intent, 20) } catch (_: Exception) {
            Toast.makeText(this, "لا يوجد تطبيق لاختيار ملفات الصوت.", Toast.LENGTH_SHORT).show()
        }
    }
    @Deprecated("Deprecated by Android; retained for compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 20 && resultCode == RESULT_OK && data?.data != null) {
            val play = Intent(Intent.ACTION_VIEW).apply { setDataAndType(data.data, "audio/*"); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            try { startActivity(play) } catch (_: Exception) { Toast.makeText(this, "تعذر فتح ملف الصوت.", Toast.LENGTH_SHORT).show() }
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
        mirrorReceiver?.stopReceiver()
        try { locationManager.removeUpdates(this) } catch (_: Exception) {}
        super.onDestroy()
    }
}
