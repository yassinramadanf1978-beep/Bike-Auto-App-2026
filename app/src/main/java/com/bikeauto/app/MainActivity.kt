package com.bikeauto.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.*
import android.content.pm.PackageManager
import android.graphics.Color
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.Geocoder
import android.location.LocationListener
import android.location.LocationManager
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.MapStyleOptions
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.MapView
import com.google.android.gms.maps.OnMapReadyCallback
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.Marker
import com.google.android.gms.maps.model.MarkerOptions
import com.google.android.gms.maps.model.Polyline
import com.google.android.gms.maps.model.PolylineOptions
import android.media.MediaPlayer
import android.media.projection.MediaProjectionManager
import android.media.ToneGenerator
import android.media.AudioManager
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.RecognitionListener
import android.speech.tts.TextToSpeech
import android.net.Uri
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.NetworkInterface
import java.net.Inet4Address
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : Activity(), LocationListener, SensorEventListener {
    private val usbMirrorRequestCode = 71
    private val prefs by lazy { getSharedPreferences("bike_auto_data", MODE_PRIVATE) }
    private lateinit var locationManager: LocationManager
    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private val fusedLocationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.lastLocation?.let { onLocationChanged(it) }
        }
    }
    private lateinit var speedGauge: GaugeView
    private var mapView: MapView? = null
    private var googleMap: GoogleMap? = null
    private var mapMarker: Marker? = null
    private var routePolyline: Polyline? = null
    private var mapHasCenteredOnUser = false
    private var destinationPoint: LatLng? = null
    private var navStatusText: TextView? = null
    private lateinit var distanceText: TextView
    private lateinit var durationText: TextView
    private lateinit var averageText: TextView
    private lateinit var maxText: TextView
    private lateinit var caloriesText: TextView
    private lateinit var clockText: TextView
    private lateinit var gpsText: TextView
    private lateinit var batteryText: TextView
    private lateinit var compassText: TextView
    private lateinit var shortcutsRow: LinearLayout
    private var appsPageOpen = false
    private lateinit var mediaStatus: TextView
    private var mirrorPreview: ImageView? = null
    private var mirrorReceiver: MirrorReceiver? = null
    private var lastLocation: Location? = null
    private var distanceMeters = 0f
    private var maxSpeedKmh = 0f
    private var elapsedBeforeStart = 0L
    private var startedAt = 0L
    private var running = false
    private var autoPaused = false
    private var tripSaved = false
    private var slowSince = 0L
    private var speedLimit = 0f
    private var alertTone: ToneGenerator? = null
    private var lastAlertAt = 0L
    private var darkTheme = true
    private var accent = Color.rgb(168, 199, 250)
    private val routePoints = mutableListOf<Pair<Double, Double>>()
    private val musicUris = mutableListOf<Uri>()
    private var musicIndex = 0
    private var player: MediaPlayer? = null
    private val handler = Handler(Looper.getMainLooper())
    private val sensorManager by lazy { getSystemService(SENSOR_SERVICE) as SensorManager }
    private var heading = 0f
    private var packageReceiver: BroadcastReceiver? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var pendingVoiceSearch = false
    private val ticker = object : Runnable {
        override fun run() {
            updateClockAndTrip()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        restoreData()
        loadMusic()
        textToSpeech = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val result = textToSpeech?.setLanguage(Locale("ar", "SA"))
                if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                    textToSpeech?.setLanguage(Locale("ar"))
                }
            }
        }
        buildDashboard()
        registerAppChanges()
        handler.post(ticker)
        mirrorReceiver = MirrorReceiver { bytes ->
            val bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            if (bitmap != null) runOnUiThread {
                mirrorPreview?.setImageBitmap(bitmap)
                mirrorPreview?.visibility = View.VISIBLE
                mediaStatus.text = "الهاتف متصل عبر USB"
            }
        }.also { it.start() }
        requestGps()
        sensorManager.getDefaultSensor(Sensor.TYPE_ORIENTATION)?.also {
            @Suppress("DEPRECATION")
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
    }

    private fun restoreData() {
        distanceMeters = prefs.getFloat("distance", 0f)
        maxSpeedKmh = prefs.getFloat("max_speed", 0f)
        elapsedBeforeStart = prefs.getLong("elapsed", 0L)
        startedAt = prefs.getLong("started_at", 0L)
        running = prefs.getBoolean("running", false)
        autoPaused = prefs.getBoolean("auto_paused", false)
        tripSaved = prefs.getBoolean("trip_saved", false)
        speedLimit = prefs.getFloat("speed_limit", 0f)
        darkTheme = prefs.getBoolean("dark_theme", true)
        accent = prefs.getInt("accent", Color.rgb(168, 199, 250))
        val points = try { JSONArray(prefs.getString("route", "[]")) } catch (_: Exception) { JSONArray() }
        for (i in 0 until points.length()) {
            val p = points.optJSONObject(i) ?: continue
            routePoints.add(Pair(p.optDouble("lat"), p.optDouble("lon")))
        }
        val shortcuts = try { JSONArray(prefs.getString("shortcuts", "[]")) } catch (_: Exception) { JSONArray() }
        savedShortcuts.clear()
        for (i in 0 until shortcuts.length()) savedShortcuts.add(shortcuts.optString(i))
    }

    private val savedShortcuts = mutableListOf<String>()

    private fun saveData() {
        val route = JSONArray()
        routePoints.forEach { (lat, lon) -> route.put(JSONObject().put("lat", lat).put("lon", lon)) }
        val shortcuts = JSONArray()
        savedShortcuts.forEach { shortcuts.put(it) }
        prefs.edit()
            .putFloat("distance", distanceMeters)
            .putFloat("max_speed", maxSpeedKmh)
            .putLong("elapsed", elapsedBeforeStart)
            .putLong("started_at", startedAt)
            .putBoolean("running", running)
            .putBoolean("auto_paused", autoPaused)
            .putBoolean("trip_saved", tripSaved)
            .putFloat("speed_limit", speedLimit)
            .putBoolean("dark_theme", darkTheme)
            .putInt("accent", accent)
            .putString("route", route.toString())
            .putString("shortcuts", shortcuts.toString())
            .apply()
    }

    private fun buildDashboard() {
        val bg = if (darkTheme) Color.rgb(18, 19, 24) else Color.rgb(235, 242, 246)
        val panel = if (darkTheme) Color.rgb(30, 32, 38) else Color.WHITE
        val fg = if (darkTheme) Color.WHITE else Color.rgb(25, 27, 32)
        val muted = if (darkTheme) Color.rgb(174, 178, 189) else Color.rgb(95, 99, 108)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setBackgroundColor(bg)
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }

        // Android Auto-inspired top status bar.
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(8), 0)
        }
        val titleBlock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleBlock.addView(text("دراجة أوتو", 19f, fg))
        titleBlock.addView(text("لوحة القيادة", 10f, muted))
        header.addView(titleBlock, LinearLayout.LayoutParams(0, dp(46), 1f))
        gpsText = text("● جارٍ تحديد الموقع", 12f, Color.rgb(255, 190, 80))
        header.addView(gpsText)
        batteryText = text("🔋 --%", 12f, muted).apply { setPadding(dp(14), 0, dp(14), 0) }
        header.addView(batteryText)
        clockText = text("--:--", 16f, fg)
        header.addView(clockText)
        root.addView(header, LinearLayout.LayoutParams(-1, dp(48)))

        // تقسيم أفقي مستوحى من Android Auto: خريطة واسعة ولوحة قيادة جانبية.
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val mapPanel = panelColumn(panel)
        mapPanel.layoutParams = LinearLayout.LayoutParams(0, -1, 1.65f).apply {
            setMargins(dp(4), dp(4), dp(4), dp(4))
        }
        mapPanel.addView(text("الملاحة والخريطة", 17f, fg))
        val mapSearchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val mapSearchInput = EditText(this).apply {
            hint = "ابحث عن مكان أو عنوان"
            textSize = 13f
            setSingleLine(true)
            setTextColor(fg)
            setHintTextColor(muted)
            setPadding(dp(10), 0, dp(10), 0)
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(if (darkTheme) Color.rgb(41, 43, 50) else Color.rgb(238, 240, 247))
                cornerRadius = dp(12).toFloat()
            }
        }
        mapSearchRow.addView(mapSearchInput, LinearLayout.LayoutParams(0, dp(44), 1f))
        mapSearchRow.addView(action("بحث", Color.rgb(58, 102, 170)) {
            searchMapPlace(mapSearchInput.text.toString().trim())
        }, LinearLayout.LayoutParams(dp(62), dp(42)).apply { setMargins(dp(5), 0, 0, 0) })
        mapSearchRow.addView(action("🎙 صوت", Color.rgb(58, 102, 170)) {
            startArabicVoiceSearch()
        }, LinearLayout.LayoutParams(dp(76), dp(42)).apply { setMargins(dp(5), 0, 0, 0) })
        mapSearchInput.setOnEditorActionListener { _, _, _ ->
            searchMapPlace(mapSearchInput.text.toString().trim()); true
        }
        mapPanel.addView(mapSearchRow)
        val mapModesScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            fillViewport = true
        }
        val mapModesRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        listOf(
            "عادي" to "normal",
            "قمر صناعي" to "satellite",
            "تضاريس" to "terrain",
            "ليلي" to "night",
            "3D" to "3d"
        ).forEach { (label, mode) ->
            mapModesRow.addView(action(label, Color.rgb(58, 102, 170)) {
                applyMapMode(mode)
            }, LinearLayout.LayoutParams(dp(92), dp(38)).apply {
                setMargins(dp(3), dp(4), dp(3), dp(4))
            })
        }
        mapModesScroll.addView(mapModesRow)
        mapPanel.addView(mapModesScroll, LinearLayout.LayoutParams(-1, dp(46)))
        val embeddedMap = mapView ?: MapView(this).also { view ->
            mapView = view
            view.onCreate(null)
            view.getMapAsync { map -> configureEmbeddedMap(map) }
        }
        (embeddedMap.parent as? android.view.ViewGroup)?.removeView(embeddedMap)
        mapPanel.addView(embeddedMap, LinearLayout.LayoutParams(-1, 0, 1f))
        navStatusText = text("الملاحة جاهزة — ابحث عن وجهة لعرض الاتجاه والمسافة", 12f, fg).apply {
            setPadding(dp(8), dp(5), dp(8), dp(5))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(if (darkTheme) Color.rgb(41, 43, 50) else Color.rgb(232, 235, 243))
                cornerRadius = dp(12).toFloat()
            }
        }
        mapPanel.addView(navStatusText, LinearLayout.LayoutParams(-1, dp(54)).apply { topMargin = dp(5) })
        val side = panelColumn(panel)
        side.setPadding(dp(10), dp(8), dp(10), dp(8))
        side.layoutParams = android.widget.FrameLayout.LayoutParams(-1, -2)
        side.addView(text("عداد الدراجة", 17f, fg))
        speedGauge = GaugeView(this).apply { setColors(accent, fg); setSpeed(0f) }
        side.addView(speedGauge, LinearLayout.LayoutParams(-1, dp(180)))
        side.addView(text("كم/س — السرعة الفعلية عبر GPS", 11f, muted))
        val statsGrid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val statsTop = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val statsBottom = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        distanceText = text("0.00 كم", 16f, fg).apply { setTypeface(null, android.graphics.Typeface.BOLD) }
        maxText = text("0 كم/س", 16f, fg).apply { setTypeface(null, android.graphics.Typeface.BOLD) }
        averageText = text("0 كم/س", 16f, fg).apply { setTypeface(null, android.graphics.Typeface.BOLD) }
        caloriesText = text("0 سعرة", 14f, fg).apply { setTypeface(null, android.graphics.Typeface.BOLD) }
        statsTop.addView(statCell("المسافة", distanceText), LinearLayout.LayoutParams(0, dp(48), 1f))
        statsTop.addView(statCell("أعلى سرعة", maxText), LinearLayout.LayoutParams(0, dp(48), 1f))
        statsBottom.addView(statCell("متوسط السرعة", averageText), LinearLayout.LayoutParams(0, dp(48), 1f))
        statsBottom.addView(statCell("السعرات التقريبية", caloriesText), LinearLayout.LayoutParams(0, dp(48), 1f))
        statsGrid.addView(statsTop)
        statsGrid.addView(statsBottom)
        side.addView(statsGrid)
        durationText = text("مدة الرحلة 00:00:00", 13f, muted)
        side.addView(durationText)
        val tripButtons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        tripButtons.addView(action("بدء", Color.rgb(22, 145, 99)) { startTrip() }, weightParams())
        tripButtons.addView(action("إيقاف", Color.rgb(170, 91, 48)) { stopTrip() }, weightParams())
        tripButtons.addView(action("تصفير", Color.rgb(65, 83, 104)) { resetTrip() }, weightParams())
        side.addView(tripButtons)
        side.addView(action("مركز التحكم", Color.rgb(58, 102, 170)) { showControlCenter() })
        content.addView(mapPanel, LinearLayout.LayoutParams(0, -1, 1.65f))
        val divider = View(this).apply { setBackgroundColor(if (darkTheme) Color.rgb(62, 65, 74) else Color.LTGRAY) }
        side.addView(divider, LinearLayout.LayoutParams(-1, dp(1)))
        side.addView(text("الموسيقى", 14f, fg))
        mediaStatus = text("اختر ملفاتك الموسيقية", 11f, muted)
        side.addView(mediaStatus)
        val musicControls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        musicControls.addView(action("⏮", accent) { playTrack(musicIndex - 1) }, weightParams())
        musicControls.addView(action("⏯", accent) { toggleMusic() }, weightParams())
        musicControls.addView(action("⏭", accent) { playTrack(musicIndex + 1) }, weightParams())
        side.addView(musicControls)
        val mediaActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        mediaActions.addView(action("اختيار الموسيقى", Color.rgb(48, 53, 65)) { chooseMusic() }, weightParams())
        mediaActions.addView(action("عكس الهاتف", Color.rgb(48, 53, 65)) { requestUsbScreenShare() }, weightParams())
        side.addView(mediaActions)
        mirrorPreview = ImageView(this).apply {
            setBackgroundColor(Color.rgb(3, 8, 14))
            scaleType = ImageView.ScaleType.FIT_CENTER
            visibility = View.GONE
        }
        side.addView(mirrorPreview, LinearLayout.LayoutParams(-1, dp(64)))
        side.addView(action("الإعدادات", Color.rgb(48, 53, 65)) { showSettings() })
        side.addView(action("سجل الرحلات", Color.rgb(48, 53, 65)) { showHistory() })
        compassText = text("الاتجاه: --°", 12f, muted)
        side.addView(compassText)
        side.addView(action("رسالة طوارئ", Color.rgb(155, 65, 65)) { prepareEmergencyMessage() })

        val sideScroll = ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled = false; addView(side) }
        content.addView(sideScroll, LinearLayout.LayoutParams(0, -1, 1f))
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))

        // شريط سفلي ثابت بثلاثة اختصارات أساسية وزر درج التطبيقات.
        val dock = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(4), dp(12), dp(4))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(if (darkTheme) Color.rgb(25, 27, 32) else Color.rgb(232, 235, 243))
                cornerRadius = dp(18).toFloat()
            }
        }
        fun addDockApp(label: String, packageName: String? = null, intentFactory: (() -> Intent)? = null) {
            val launchIntent = try {
                if (intentFactory != null) intentFactory()
                else if (label == "إضافة اختصار") null else packageName?.let { packageManager.getLaunchIntentForPackage(it) }
            } catch (_: Exception) { null }
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                setPadding(dp(12), dp(2), dp(12), dp(2))
                setOnClickListener {
                    if (label == "إضافة اختصار") {
                        chooseShortcut()
                    } else if (label == "الإعدادات") {
                        showSettings()
                    } else if (launchIntent != null) {
                        try { startActivity(launchIntent) }
                        catch (_: Exception) { Toast.makeText(this@MainActivity, "تعذر فتح $label", Toast.LENGTH_SHORT).show() }
                    } else {
                        Toast.makeText(this@MainActivity, "تطبيق $label غير موجود على الجهاز", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            val icon = ImageView(this).apply {
                val drawable = try {
                    when (label) {
                        "خرائط Google" -> packageManager.getApplicationIcon("com.google.android.apps.maps")
                        "واتساب" -> packageManager.getApplicationIcon("com.whatsapp")
                        else -> launchIntent?.let { packageManager.resolveActivity(it, 0)?.loadIcon(packageManager) }
                    }
                } catch (_: Exception) { null }
                if (drawable != null) setImageDrawable(drawable)
                else setImageResource(android.R.drawable.ic_menu_help)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            tile.addView(icon, LinearLayout.LayoutParams(dp(34), dp(34)))
            tile.addView(text(label, 10f, fg))
            dock.addView(tile, LinearLayout.LayoutParams(0, dp(58), 1f))
        }
        addDockApp("الخرائط", "com.google.android.apps.maps")
        addDockApp("الإعدادات", intentFactory = { Intent(android.provider.Settings.ACTION_SETTINGS) })
        addDockApp("إضافة اختصار", intentFactory = null)
        val appsTile = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            setPadding(dp(10), dp(2), dp(10), dp(2))
            setOnClickListener { showAllAppsPage() }
        }
        val dots = android.widget.GridLayout(this).apply {
            columnCount = 3
            rowCount = 3
            for (i in 0 until 9) addView(View(this@MainActivity).apply {
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(fg)
                }
            }, android.widget.GridLayout.LayoutParams().apply {
                width = dp(5); height = dp(5)
                setMargins(dp(2), dp(2), dp(2), dp(2))
            })
        }
        appsTile.addView(dots, LinearLayout.LayoutParams(dp(38), dp(36)))
        appsTile.addView(text("التطبيقات", 10f, fg))
        dock.addView(appsTile, LinearLayout.LayoutParams(0, dp(58), 1f))
        root.addView(dock, LinearLayout.LayoutParams(-1, dp(64)))

        setContentView(root)
        root.alpha = 0f
        root.translationY = dp(8).toFloat()
        root.animate().alpha(1f).translationY(0f).setDuration(220L).start()
        updateTripLabels()
    }


    private fun showAllAppsPage() {
        appsPageOpen = true
        val bg = if (darkTheme) Color.rgb(18, 19, 24) else Color.rgb(235, 242, 246)
        val panel = if (darkTheme) Color.rgb(30, 32, 38) else Color.WHITE
        val fg = if (darkTheme) Color.WHITE else Color.rgb(25, 27, 32)
        val muted = if (darkTheme) Color.rgb(174, 178, 189) else Color.rgb(95, 99, 108)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setBackgroundColor(bg)
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(action("‹", Color.rgb(48, 53, 65)) { showDashboard() }, LinearLayout.LayoutParams(dp(58), dp(48)))
        val heading = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            addView(text("كل التطبيقات", 20f, fg))
            addView(text("اختر التطبيق الذي تريد فتحه", 11f, muted))
        }
        header.addView(heading, LinearLayout.LayoutParams(0, dp(54), 1f))
        page.addView(header, LinearLayout.LayoutParams(-1, dp(58)))
        val searchApps = EditText(this).apply {
            hint = "ابحث عن تطبيق"
            setSingleLine(true)
            textSize = 14f
            setTextColor(fg)
            setHintTextColor(muted)
            setPadding(dp(12), 0, dp(12), 0)
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(panel); cornerRadius = dp(14).toFloat()
            }
        }
        page.addView(searchApps, LinearLayout.LayoutParams(-1, dp(46)).apply { bottomMargin = dp(6) })
        val apps = launcherApps()
        val favoriteApps = apps.filter { savedShortcuts.contains(it.packageName) }
        if (favoriteApps.isNotEmpty()) {
            page.addView(text("اختصاراتي", 13f, muted))
            val favoritesRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            favoriteApps.forEach { info ->
                val label = packageManager.getApplicationLabel(info).toString()
                val favorite = action(label, Color.rgb(48, 53, 65)) {
                    packageManager.getLaunchIntentForPackage(info.packageName)?.let { startActivity(it) }
                }
                favoritesRow.addView(favorite, LinearLayout.LayoutParams(0, dp(44), 1f).apply { setMargins(dp(3), dp(2), dp(3), dp(2)) })
            }
            page.addView(favoritesRow, LinearLayout.LayoutParams(-1, dp(50)))
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val appList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        val appTiles = mutableListOf<Pair<String, View>>()
        val appRows = mutableListOf<LinearLayout>()
        val columns = 3
        var row: LinearLayout? = null
        apps.forEachIndexed { index, info ->
            if (index % columns == 0) {
                row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.TOP
                }
                appList.addView(row, LinearLayout.LayoutParams(-1, dp(112)))
                row?.let { appRows.add(it) }
            }
            val label = packageManager.getApplicationLabel(info).toString()
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(5), dp(7), dp(5), dp(7))
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(panel)
                    cornerRadius = dp(16).toFloat()
                }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    val launch = packageManager.getLaunchIntentForPackage(info.packageName)
                    if (launch != null) {
                        try { startActivity(launch) }
                        catch (_: Exception) { Toast.makeText(this@MainActivity, "تعذر فتح التطبيق", Toast.LENGTH_SHORT).show() }
                    }
                }
            }
            val iconView = ImageView(this).apply {
                try { setImageDrawable(packageManager.getApplicationIcon(info)) } catch (_: Exception) {}
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            tile.addView(iconView, LinearLayout.LayoutParams(dp(44), dp(44)))
            tile.addView(text(label, 11f, fg).apply {
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(-1, dp(38)))
            row?.addView(tile, LinearLayout.LayoutParams(0, dp(100), 1f).apply {
                setMargins(dp(4), dp(4), dp(4), dp(4))
            })
            appTiles.add(label to tile)
        }
        if (apps.isEmpty()) {
            appList.addView(text("لم يتم العثور على تطبيقات قابلة للفتح", 14f, muted))
        } else {
            val remainder = apps.size % columns
            if (remainder != 0) repeat(columns - remainder) {
                row?.addView(View(this).apply { visibility = View.INVISIBLE }, LinearLayout.LayoutParams(0, dp(100), 1f))
            }
        }
        searchApps.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(value: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(value: CharSequence?, start: Int, before: Int, count: Int) {
                val query = value?.toString()?.trim()?.lowercase(Locale("ar")).orEmpty()
                appTiles.forEach { (label, tile) -> tile.visibility = if (label.lowercase(Locale("ar")).contains(query)) View.VISIBLE else View.INVISIBLE }
                appRows.forEach { line -> line.visibility = if ((0 until line.childCount).any { line.getChildAt(it).visibility == View.VISIBLE }) View.VISIBLE else View.GONE }
            }
            override fun afterTextChanged(value: android.text.Editable?) {}
        })
        scroll.addView(appList)
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(page)
        page.alpha = 0f
        page.translationY = dp(12).toFloat()
        page.animate().alpha(1f).translationY(0f).setDuration(200L).start()
    }

    private fun showDashboard() {
        appsPageOpen = false
        buildDashboard()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (appsPageOpen) showDashboard() else super.onBackPressed()
    }

    private fun panelColumn(color: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(10), dp(8), dp(10), dp(8))
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(color); cornerRadius = dp(18).toFloat()
        }
        val lp = LinearLayout.LayoutParams(0, -1)
        lp.setMargins(dp(4), dp(4), dp(4), dp(4))
        layoutParams = lp
    }

    private fun text(value: String, size: Float, color: Int) = TextView(this).apply {
        text = value; textSize = size; setTextColor(color)
        gravity = Gravity.CENTER
        setPadding(dp(3), dp(3), dp(3), dp(3))
    }

    private fun action(label: String, color: Int, callback: () -> Unit) = Button(this).apply {
        text = label
        textSize = 12f
        setTextColor(Color.WHITE)
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(color); cornerRadius = dp(15).toFloat()
        }
        setPadding(dp(4), dp(2), dp(4), dp(2))
        setOnClickListener { callback() }
    }

    private fun weightParams() = LinearLayout.LayoutParams(0, dp(42), 1f).apply {
        setMargins(dp(2), dp(2), dp(2), dp(2))
    }

    private fun statCell(title: String, value: TextView) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        addView(text(title, 10f, Color.LTGRAY))
        addView(value)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun rebuildShortcuts(fg: Int = Color.WHITE) {
        if (!::shortcutsRow.isInitialized) return
        shortcutsRow.removeAllViews()
        launcherApps().forEach { info ->
            val pkg = info.packageName
            val label = packageManager.getApplicationLabel(info).toString()
            val icon = try { packageManager.getApplicationIcon(info) } catch (_: Exception) { null }
            val item = action(label, Color.rgb(48, 53, 65)) {
                packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) }
            }
            if (icon != null) item.setCompoundDrawablesWithIntrinsicBounds(null, icon, null, null)
            item.contentDescription = "فتح $label"
            shortcutsRow.addView(item, LinearLayout.LayoutParams(dp(104), dp(72)).apply {
                setMargins(dp(3), dp(2), dp(3), dp(2))
            })
        }
    }

    private fun launcherApps(): List<android.content.pm.ApplicationInfo> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = if (android.os.Build.VERSION.SDK_INT >= 33) {
            packageManager.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            packageManager.queryIntentActivities(intent, 0)
        }
        return resolved.mapNotNull { it.activityInfo?.applicationInfo }
            .filter { it.packageName != packageName }
            .distinctBy { it.packageName }
            .sortedBy { packageManager.getApplicationLabel(it).toString().lowercase(Locale("ar")) }
    }

    private fun chooseShortcut() {
        val apps = launcherApps()
        val labels = apps.map { packageManager.getApplicationLabel(it).toString() }.toTypedArray()
        AlertDialog.Builder(this).setTitle("اختر تطبيقاً لإضافته للمفضلة")
            .setItems(labels) { _, which ->
                val pkg = apps[which].packageName
                if (!savedShortcuts.contains(pkg)) savedShortcuts.add(pkg)
                saveData()
                Toast.makeText(this, "تمت إضافة الاختصار إلى قائمة اختصاراتي", Toast.LENGTH_SHORT).show()
                if (appsPageOpen) showAllAppsPage()
            }.setNegativeButton("إلغاء", null).show()
    }

    private fun registerAppChanges() {
        packageReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) { rebuildShortcuts(); if (appsPageOpen) showAllAppsPage() }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(packageReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else {
            @Suppress("DEPRECATION")
            registerReceiver(packageReceiver, filter)
        }
    }

    private fun updateClockAndTrip() {
        if (!::clockText.isInitialized) return
        clockText.text = SimpleDateFormat("h:mm a", Locale("ar")).format(Date())
        val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        if (level >= 0 && scale > 0) batteryText.text = "🔋 ${(level * 100f / scale).roundToInt()}%"
        val elapsed = currentElapsed()
        val secs = elapsed / 1000
        durationText.text = String.format(Locale.getDefault(), "%02d:%02d:%02d", secs / 3600, (secs / 60) % 60, secs % 60)
        updateTripLabels()
    }

    private fun currentElapsed() = elapsedBeforeStart + if (running) (System.currentTimeMillis() - startedAt).coerceAtLeast(0L) else 0L

    private fun updateTripLabels() {
        if (!::distanceText.isInitialized) return
        distanceText.text = String.format(Locale.getDefault(), "%.2f كم", distanceMeters / 1000f)
        maxText.text = String.format(Locale.getDefault(), "%.0f كم/س", maxSpeedKmh)
        val hours = currentElapsed() / 3_600_000f
        val avg = if (hours > 0f) (distanceMeters / 1000f) / hours else 0f
        averageText.text = String.format(Locale.getDefault(), "%.1f كم/س", avg)
        caloriesText.text = "تقديري: ${(currentElapsed() / 60_000f * 5f).roundToInt()} سعرة"
    }

    // Voice search is intentionally blocked while the bicycle is moving.
    private fun startArabicVoiceSearch() {
        if (running && (lastLocation?.speed ?: 0f) > 1.5f) {
            Toast.makeText(this, "قف في مكان آمن أولاً قبل استخدام البحث الصوتي", Toast.LENGTH_LONG).show()
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, "البحث الصوتي غير مدعوم على هذا الجهاز", Toast.LENGTH_LONG).show()
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            pendingVoiceSearch = true
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 11)
            return
        }
        beginArabicVoiceRecognition()
    }

    private fun beginArabicVoiceRecognition() {
        try {
            speechRecognizer?.destroy()
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).also { recognizer ->
                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        Toast.makeText(this@MainActivity, "قل اسم المكان بعد سماع الإشارة", Toast.LENGTH_SHORT).show()
                    }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onError(error: Int) {
                        Toast.makeText(this@MainActivity, "لم أتمكن من فهم الطلب الصوتي. حاول مرة أخرى.", Toast.LENGTH_LONG).show()
                    }
                    override fun onResults(results: Bundle?) {
                        val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                        if (spoken.isBlank()) {
                            Toast.makeText(this@MainActivity, "لم يتم التقاط اسم مكان", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(this@MainActivity, "البحث عن: $spoken", Toast.LENGTH_SHORT).show()
                            searchMapPlace(spoken)
                        }
                    }
                    override fun onPartialResults(partialResults: Bundle?) {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-SA")
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ar-SA")
                    putExtra(RecognizerIntent.EXTRA_PROMPT, "قل اسم المكان الذي تريد البحث عنه")
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                }
                recognizer.startListening(intent)
            }
        } catch (_: Exception) {
            Toast.makeText(this, "تعذر تشغيل البحث الصوتي", Toast.LENGTH_LONG).show()
        }
    }

    private fun searchMapPlace(query: String) {
        if (query.isBlank()) {
            Toast.makeText(this, "اكتب اسم المكان أو العنوان أولاً", Toast.LENGTH_SHORT).show()
            return
        }
        if (!Geocoder.isPresent()) {
            Toast.makeText(this, "خدمة البحث عن العناوين غير متاحة على هذا الجهاز", Toast.LENGTH_LONG).show()
            return
        }
        Toast.makeText(this, "جارٍ البحث عن $query", Toast.LENGTH_SHORT).show()
        Thread {
            try {
                @Suppress("DEPRECATION")
                val matches = Geocoder(this, Locale("ar")).getFromLocationName(query, 5)
                runOnUiThread {
                    val place = matches?.firstOrNull()
                    if (place == null) {
                        Toast.makeText(this, "لم يتم العثور على المكان. جرّب اسماً آخر", Toast.LENGTH_LONG).show()
                    } else {
                        val point = LatLng(place.latitude, place.longitude)
                        destinationPoint = point
                        googleMap?.clear()
                        mapMarker = googleMap?.addMarker(MarkerOptions().position(point).title(place.featureName ?: query))
                        routePolyline = null
                        googleMap?.animateCamera(CameraUpdateFactory.newLatLngZoom(point, 15f))
                        lastLocation?.let { updateNavigationStatus(it) }
                        speakArabic("تم تحديد الوجهة: ${place.featureName ?: query}. المسافة المعروضة مباشرة وليست مساراً على الطرق.")
                        Toast.makeText(this, "تم العثور على المكان", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (_: Exception) {
                runOnUiThread { Toast.makeText(this, "تعذر البحث الآن. تحقق من اتصال الإنترنت", Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    private fun configureEmbeddedMap(map: GoogleMap) {
        googleMap = map
        map.mapType = GoogleMap.MAP_TYPE_NORMAL
        applyMapMode(prefs.getString("map_display_mode", "normal") ?: "normal")
        map.uiSettings.isZoomControlsEnabled = true
        map.uiSettings.isCompassEnabled = true
        map.uiSettings.isMapToolbarEnabled = true
        map.uiSettings.isMyLocationButtonEnabled = true
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            try { map.isMyLocationEnabled = true } catch (_: SecurityException) {}
        }
        map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(24.0, 45.0), 5.2f))
        lastLocation?.let { updateEmbeddedMap(it) }
    }


    private fun applyMapMode(mode: String) {
        val map = googleMap ?: return
        val selectedMode = if (mode in setOf("normal", "satellite", "terrain", "night", "3d")) mode else "normal"
        prefs.edit().putString("map_display_mode", selectedMode).apply()
        map.isBuildingsEnabled = selectedMode == "3d"
        when (selectedMode) {
            "satellite" -> {
                map.mapType = GoogleMap.MAP_TYPE_SATELLITE
                map.setMapStyle(null)
            }
            "terrain" -> {
                map.mapType = GoogleMap.MAP_TYPE_TERRAIN
                map.setMapStyle(null)
            }
            "night" -> {
                map.mapType = GoogleMap.MAP_TYPE_NORMAL
                map.setMapStyle(MapStyleOptions("""[
                  {"elementType":"geometry","stylers":[{"color":"#242f3e"}]},
                  {"elementType":"labels.text.fill","stylers":[{"color":"#746855"}]},
                  {"elementType":"labels.text.stroke","stylers":[{"color":"#242f3e"}]},
                  {"featureType":"road","elementType":"geometry","stylers":[{"color":"#38414e"}]},
                  {"featureType":"road","elementType":"geometry.stroke","stylers":[{"color":"#212a37"}]},
                  {"featureType":"water","elementType":"geometry","stylers":[{"color":"#17263c"}]},
                  {"featureType":"poi","elementType":"labels.text.fill","stylers":[{"color":"#d59563"}]}
                ]"""))
            }
            "3d" -> {
                map.mapType = GoogleMap.MAP_TYPE_NORMAL
                map.setMapStyle(null)
                val current = map.cameraPosition
                map.animateCamera(CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder()
                        .target(current.target)
                        .zoom(maxOf(current.zoom, 17f))
                        .bearing(current.bearing)
                        .tilt(55f)
                        .build()
                ))
            }
            else -> {
                map.mapType = GoogleMap.MAP_TYPE_NORMAL
                map.setMapStyle(null)
            }
        }
        if (selectedMode != "3d") {
            val current = map.cameraPosition
            if (current.tilt > 0f) {
                map.animateCamera(CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder()
                        .target(current.target)
                        .zoom(current.zoom)
                        .bearing(current.bearing)
                        .tilt(0f)
                        .build()
                ))
            }
        }
        Toast.makeText(this, "تم تغيير عرض الخريطة", Toast.LENGTH_SHORT).show()
    }

    private fun updateEmbeddedMap(location: Location) {
        val map = googleMap ?: return
        val point = LatLng(location.latitude, location.longitude)
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            try { map.isMyLocationEnabled = true } catch (_: SecurityException) {}
        }
        if (mapMarker == null) {
            mapMarker = map.addMarker(MarkerOptions().position(point).title("موقعك الحالي"))
        } else {
            mapMarker?.position = point
        }
        if (!mapHasCenteredOnUser && destinationPoint == null) {
            map.animateCamera(CameraUpdateFactory.newLatLngZoom(point, 15f))
            mapHasCenteredOnUser = true
        }
        updateNavigationStatus(location)
        if (routePoints.isNotEmpty()) {
            val points = routePoints.map { LatLng(it.first, it.second) }
            if (points.size >= 2) {
                if (routePolyline == null) {
                    routePolyline = map.addPolyline(PolylineOptions().addAll(points).width(7f).color(Color.rgb(46, 160, 255)))
                } else routePolyline?.points = points
            }
        }
    }

    private fun updateNavigationStatus(current: Location) {
        val destination = destinationPoint ?: run {
            navStatusText?.text = "GPS نشط — ابحث عن وجهة لعرض المسافة والاتجاه"
            return
        }
        val target = Location("bike-auto-destination").apply {
            latitude = destination.latitude
            longitude = destination.longitude
        }
        val distance = current.distanceTo(target)
        val bearing = (current.bearingTo(target) + 360f) % 360f
        val direction = when (((bearing + 22.5f) / 45f).toInt() % 8) {
            0 -> "الشمال"; 1 -> "الشمال الشرقي"; 2 -> "الشرق"; 3 -> "الجنوب الشرقي"
            4 -> "الجنوب"; 5 -> "الجنوب الغربي"; 6 -> "الغرب"; else -> "الشمال الغربي"
        }
        val distanceTextValue = if (distance >= 1000f) String.format(Locale("ar"), "%.1f كم", distance / 1000f)
                                else "${distance.roundToInt()} متر"
        navStatusText?.text = "الاتجاه العام: $direction  •  المسافة المباشرة: $distanceTextValue"
    }

    private fun speakArabic(message: String) {
        val engine = textToSpeech ?: return
        if (android.os.Build.VERSION.SDK_INT >= 21) {
            engine.speak(message, TextToSpeech.QUEUE_FLUSH, null, "bike_auto_voice_status")
        } else {
            @Suppress("DEPRECATION")
            engine.speak(message, TextToSpeech.QUEUE_FLUSH, null)
        }
    }

    private fun requestGps() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 10)
        } else startGpsUpdates()
    }

    private fun startGpsUpdates() {
        try {
            fusedLocationClient.removeLocationUpdates(fusedLocationCallback)
            val hasFine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            val hasCoarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            if (!hasFine && !hasCoarse) {
                gpsText.text = "اسمح بالوصول للموقع"
                return
            }
            gpsText.text = "جارٍ تحديد الموقع بدقة عالية…"
            gpsText.setTextColor(Color.rgb(255, 190, 80))
            val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L)
                .setMinUpdateIntervalMillis(500L)
                .setMaxUpdateDelayMillis(2000L)
                .setWaitForAccurateLocation(false)
                .build()
            fusedLocationClient.lastLocation
                .addOnSuccessListener { cached -> if (cached != null) onLocationChanged(cached) }
            fusedLocationClient.requestLocationUpdates(request, fusedLocationCallback, Looper.getMainLooper())
                .addOnFailureListener {
                    gpsText.text = "تعذر تشغيل خدمات الموقع"
                    gpsText.setTextColor(Color.rgb(255, 170, 70))
                }
        } catch (_: SecurityException) {
            gpsText.text = "اسمح بالوصول للموقع"
        } catch (_: Exception) {
            gpsText.text = "تعذر تشغيل خدمات الموقع"
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 10 && grantResults.any { it == PackageManager.PERMISSION_GRANTED }) {
            startGpsUpdates()
        } else if (requestCode == 11) {
            pendingVoiceSearch = false
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) beginArabicVoiceRecognition()
            else Toast.makeText(this, "يلزم السماح بالميكروفون لاستخدام البحث الصوتي", Toast.LENGTH_LONG).show()
        } else if (requestCode == 10) {
            gpsText.text = "اسمح بالوصول للموقع"
        }
    }

    override fun onLocationChanged(location: Location) {
        val previous = lastLocationForDistance
        lastLocation = location
        gpsText.text = "● تم تحديد الموقع"
        gpsText.setTextColor(Color.rgb(60, 210, 145))
        val accurate = !location.hasAccuracy() || location.accuracy <= 60f
        val derivedSpeed = if (previous != null && accurate) {
            val seconds = ((location.time - previous.time).coerceAtLeast(1L)) / 1000f
            (previous.distanceTo(location) / seconds) * 3.6f
        } else 0f
        val speed = if (location.hasSpeed() && accurate) (location.speed * 3.6f).coerceAtLeast(0f)
                    else if (derivedSpeed.isFinite() && derivedSpeed <= 100f) derivedSpeed else 0f
        speedGauge.setSpeed(speed)
        updateEmbeddedMap(location)
        if (running) {
            if (speed > maxSpeedKmh) maxSpeedKmh = speed
            if (speedLimit > 0 && speed > speedLimit && System.currentTimeMillis() - lastAlertAt > 5000) {
                lastAlertAt = System.currentTimeMillis()
                speedGauge.setAlert(true)
                try { alertTone?.release() } catch (_: Exception) {}
                alertTone = ToneGenerator(AudioManager.STREAM_ALARM, 80).also { it.startTone(ToneGenerator.TONE_PROP_BEEP, 450) }
            } else speedGauge.setAlert(false)
            if (previous != null && (!location.hasAccuracy() || location.accuracy < 60f)) {
                val delta = previous.distanceTo(location)
                if (delta in 1f..100f) {
                    distanceMeters += delta
                    routePoints.add(Pair(location.latitude, location.longitude))
                }
            }
            if (speed < 1.5f) {
                if (slowSince == 0L) slowSince = System.currentTimeMillis()
                if (System.currentTimeMillis() - slowSince >= 8000L) {
                    elapsedBeforeStart += System.currentTimeMillis() - startedAt
                    running = false
                    autoPaused = true
                    saveData()
                    Toast.makeText(this, "تم إيقاف الرحلة مؤقتاً تلقائياً", Toast.LENGTH_SHORT).show()
                }
            } else {
                slowSince = 0L
            }
            saveData()
            updateTripLabels()
        } else if (autoPaused && speed >= 2.5f) {
            startedAt = System.currentTimeMillis()
            running = true
            autoPaused = false
            slowSince = 0L
            saveData()
            Toast.makeText(this, "تم استكمال الرحلة", Toast.LENGTH_SHORT).show()
        }
        lastLocationForDistance = location
    }

    private var lastLocationForDistance: Location? = null

    override fun onProviderDisabled(provider: String) { if (provider == LocationManager.GPS_PROVIDER) gpsText.text = "GPS متوقف" }
    override fun onProviderEnabled(provider: String) { if (provider == LocationManager.GPS_PROVIDER) gpsText.text = "● GPS جاهز" }

    private fun startTrip() {
        if (!running) {
            startedAt = System.currentTimeMillis()
            running = true
            autoPaused = false
            tripSaved = false
            slowSince = 0L
            lastLocationForDistance = lastLocation
            saveData()
        }
    }

    private fun stopTrip() {
        if (running) elapsedBeforeStart += System.currentTimeMillis() - startedAt
        running = false
        autoPaused = false
        if (!tripSaved && (distanceMeters > 0f || currentElapsed() > 0L)) {
            saveTripToHistory()
            tripSaved = true
        }
        saveData()
        updateTripLabels()
    }

    private fun resetTrip() {
        if (running) elapsedBeforeStart += System.currentTimeMillis() - startedAt
        running = false
        if (!tripSaved && (distanceMeters > 0 || currentElapsed() > 0)) saveTripToHistory()
        autoPaused = false
        elapsedBeforeStart = 0L
        startedAt = 0L
        distanceMeters = 0f
        maxSpeedKmh = 0f
        tripSaved = false
        routePoints.clear()
        lastLocationForDistance = lastLocation
        speedGauge.setSpeed(0f)
        saveData()
        updateTripLabels()
    }

    private fun saveTripToHistory() {
        val history = try { JSONArray(prefs.getString("history", "[]")) } catch (_: Exception) { JSONArray() }
        val trip = JSONObject()
            .put("date", System.currentTimeMillis())
            .put("distance", distanceMeters)
            .put("duration", currentElapsed())
            .put("maxSpeed", maxSpeedKmh)
        history.put(trip)
        prefs.edit().putString("history", history.toString()).apply()
    }

    private fun showHistory() {
        val history = try { JSONArray(prefs.getString("history", "[]")) } catch (_: Exception) { JSONArray() }
        if (history.length() == 0) {
            AlertDialog.Builder(this).setTitle("سجل الرحلات").setMessage("لا توجد رحلات محفوظة بعد.")
                .setPositiveButton("حسناً", null).show()
            return
        }
        val lines = (history.length() - 1 downTo 0).map { i ->
            val t = history.getJSONObject(i)
            val date = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()).format(Date(t.optLong("date")))
            val km = t.optDouble("distance") / 1000.0
            val secs = t.optLong("duration") / 1000
            "$date\nالمسافة: ${String.format(Locale.getDefault(), "%.2f", km)} كم | المدة: ${secs / 60} د | أعلى سرعة: ${t.optDouble("maxSpeed").roundToInt()} كم/س"
        }.toTypedArray()
        AlertDialog.Builder(this).setTitle("سجل الرحلات").setItems(lines, null)
            .setPositiveButton("حسناً", null).setNeutralButton("مسح السجل") { _, _ ->
                prefs.edit().putString("history", "[]").apply()
            }.show()
    }

    private fun showControlCenter() {
        val fg = if (darkTheme) Color.WHITE else Color.rgb(25, 27, 32)
        val muted = if (darkTheme) Color.rgb(174, 178, 189) else Color.rgb(95, 99, 108)
        val surface = if (darkTheme) Color.rgb(30, 32, 38) else Color.WHITE
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = android.graphics.drawable.GradientDrawable().apply { setColor(surface); cornerRadius = dp(20).toFloat() }
        }
        val status = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val percent = if (level >= 0 && scale > 0) (level * 100f / scale).roundToInt() else -1
        status.addView(text("البطارية " + (if (percent >= 0) "$percent%" else "--"), 13f, fg), LinearLayout.LayoutParams(0, dp(40), 1f))
        status.addView(text(SimpleDateFormat("h:mm a", Locale("ar")).format(Date()), 13f, fg), LinearLayout.LayoutParams(0, dp(40), 1f))
        panel.addView(status)
        panel.addView(text("التحكم السريع", 13f, muted))
        fun tileRow(vararg entries: Pair<String, () -> Unit>) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            entries.forEach { (label, callback) ->
                row.addView(action(label, Color.rgb(48, 53, 65), callback), LinearLayout.LayoutParams(0, dp(52), 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
            }
            panel.addView(row)
        }
        tileRow(
            "الخرائط" to { googleMap?.let { map -> lastLocation?.let { map.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(it.latitude, it.longitude), 16f)) } } },
            "كل التطبيقات" to { showAllAppsPage() },
            "الإعدادات" to { showSettings() }
        )
        tileRow("السابق" to { playTrack(musicIndex - 1) }, "تشغيل / إيقاف" to { toggleMusic() }, "التالي" to { playTrack(musicIndex + 1) })
        tileRow(
            (if (darkTheme) "الوضع النهاري" else "الوضع الليلي") to { darkTheme = !darkTheme; saveData(); buildDashboard() },
            "اختيار الموسيقى" to { chooseMusic() },
            "عكس الهاتف" to { requestUsbScreenShare() }
        )
        panel.addView(text("سطوع شاشة التطبيق", 12f, muted))
        val brightness = SeekBar(this).apply {
            max = 255
            progress = if (window.attributes.screenBrightness < 0f) 180 else (window.attributes.screenBrightness * 255f).roundToInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                    if (fromUser) window.attributes = window.attributes.apply { screenBrightness = (value / 255f).coerceIn(0.05f, 1f) }
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        panel.addView(brightness)
        panel.addView(text("البوصلة: " + heading.roundToInt() + "°  •  GPS: " + (if (lastLocation == null) "غير متصل" else "نشط"), 12f, muted))
        AlertDialog.Builder(this).setTitle("مركز التحكم").setView(panel).setNegativeButton("إغلاق", null).show()
    }

    private fun launchApp(packageName: String, label: String) {
        val launch = packageManager.getLaunchIntentForPackage(packageName)
        if (launch == null) {
            Toast.makeText(this, "تطبيق $label غير موجود على الجهاز", Toast.LENGTH_SHORT).show()
            return
        }
        try { startActivity(launch) }
        catch (_: Exception) { Toast.makeText(this, "تعذر فتح $label", Toast.LENGTH_SHORT).show() }
    }

    private fun showSettings() {
        val options = arrayOf("تحديد حد تنبيه السرعة", "تغيير لون العداد", "الوضع النهاري / الليلي")
        AlertDialog.Builder(this).setTitle("إعدادات دراجة أوتو").setItems(options) { _, which ->
            when (which) {
                0 -> {
                    val input = EditText(this).apply {
                        inputType = android.text.InputType.TYPE_CLASS_NUMBER
                        hint = "مثلاً 25 كم/س"
                        setText(if (speedLimit > 0) speedLimit.roundToInt().toString() else "")
                    }
                    AlertDialog.Builder(this).setTitle("حد تنبيه السرعة").setView(input)
                        .setPositiveButton("حفظ") { _, _ ->
                            speedLimit = input.text.toString().toFloatOrNull() ?: 0f
                            saveData()
                        }.setNegativeButton("إلغاء", null).show()
                }
                1 -> {
                    val names = arrayOf("أخضر", "أزرق", "أحمر")
                    val colors = intArrayOf(Color.rgb(168, 199, 250), Color.rgb(138, 180, 248), Color.rgb(242, 184, 181))
                    AlertDialog.Builder(this).setTitle("لون العداد").setItems(names) { _, c ->
                        accent = colors[c]; speedGauge.setColors(accent, if (darkTheme) Color.WHITE else Color.DKGRAY); saveData()
                    }.show()
                }
                2 -> {
                    darkTheme = !darkTheme
                    saveData()
                    Toast.makeText(this, "سيظهر الوضع الجديد عند إعادة فتح التطبيق", Toast.LENGTH_LONG).show()
                }
            }
        }.show()
    }

    private fun prepareEmergencyMessage() {
        val loc = lastLocation
        if (loc == null) {
            Toast.makeText(this, "انتظر حتى يحدد GPS موقعك أولاً", Toast.LENGTH_LONG).show()
            return
        }
        val body = "أحتاج إلى المساعدة. موقعي: https://maps.google.com/?q=${loc.latitude},${loc.longitude}"
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")).putExtra("sms_body", body)
        try { startActivity(intent) } catch (_: Exception) {
            val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, body)
            startActivity(Intent.createChooser(share, "مشاركة رسالة الطوارئ"))
        }
    }

    private fun chooseMusic() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "audio/*"
            addCategory(Intent.CATEGORY_OPENABLE)
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        startActivityForResult(intent, 20)
    }

    private fun loadMusic() {
        val saved = try { JSONArray(prefs.getString("music_uris", "[]")) } catch (_: Exception) { JSONArray() }
        for (i in 0 until saved.length()) try { musicUris.add(Uri.parse(saved.getString(i))) } catch (_: Exception) {}
        musicIndex = prefs.getInt("music_index", 0).coerceAtLeast(0)
    }

    private fun saveMusic() {
        val arr = JSONArray()
        musicUris.forEach { arr.put(it.toString()) }
        prefs.edit().putString("music_uris", arr.toString()).putInt("music_index", musicIndex).apply()
    }

    private fun playTrack(index: Int) {
        if (musicUris.isEmpty()) { chooseMusic(); return }
        musicIndex = ((index % musicUris.size) + musicUris.size) % musicUris.size
        try {
            player?.release()
            player = MediaPlayer().apply {
                setDataSource(this@MainActivity, musicUris[musicIndex])
                setOnPreparedListener { it.start(); mediaStatus.text = "تشغيل الملف ${musicIndex + 1} من ${musicUris.size}" }
                setOnCompletionListener { playTrack(musicIndex + 1) }
                setOnErrorListener { _, _, _ -> mediaStatus.text = "تعذر تشغيل الملف"; true }
                prepareAsync()
            }
            saveMusic()
        } catch (_: Exception) { mediaStatus.text = "تعذر فتح الملف؛ اختره من جديد" }
    }

    private fun toggleMusic() {
        val p = player
        if (p == null) { playTrack(musicIndex); return }
        try { if (p.isPlaying) p.pause() else p.start() } catch (_: Exception) {}
    }

    private fun restartUsbReceiver() {
        mirrorReceiver?.stopReceiver()
        mirrorReceiver = MirrorReceiver { bytes ->
            val bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            if (bitmap != null) runOnUiThread {
                mirrorPreview?.setImageBitmap(bitmap)
                mirrorPreview?.visibility = View.VISIBLE
                mediaStatus.text = "الهاتف متصل عبر USB"
            }
        }.also { it.start() }
        Toast.makeText(this, "تمت إعادة تشغيل استقبال USB", Toast.LENGTH_SHORT).show()
    }

    private fun requestUsbScreenShare() {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            var hasUsb = false
            while (interfaces.hasMoreElements()) {
                val network = interfaces.nextElement()
                val name = network.name.lowercase()
                if (network.isUp && (name.contains("usb") || name.contains("rndis"))) {
                    hasUsb = network.inetAddresses.toList().any { it is Inet4Address && !it.isLoopbackAddress }
                    if (hasUsb) break
                }
            }
            if (!hasUsb) {
                Toast.makeText(this, "وصّل كابل USB-C وفعّل ربط USB من إعدادات الهاتف، ثم أعد المحاولة.", Toast.LENGTH_LONG).show()
                try { startActivity(Intent("android.settings.TETHER_SETTINGS")) } catch (_: Exception) {}
                return
            }
            val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            startActivityForResult(manager.createScreenCaptureIntent(), usbMirrorRequestCode)
        } catch (_: Exception) {
            Toast.makeText(this, "تعذر بدء مشاركة الشاشة عبر USB.", Toast.LENGTH_LONG).show()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == usbMirrorRequestCode && resultCode == RESULT_OK && data != null) {
            val service = Intent(this, UsbMirrorProjectionService::class.java).apply {
                putExtra("resultCode", resultCode)
                putExtra("resultData", data)
            }
            if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(service) else startService(service)
            Toast.makeText(this, "بدأت مشاركة الشاشة؛ يلزم أن يكون التابلت مستعداً للاستقبال على USB.", Toast.LENGTH_LONG).show()
            return
        }
        if (requestCode == 20 && resultCode == RESULT_OK && data != null) {
            try {
                val selected = mutableListOf<Uri>()
                data.clipData?.let { clip ->
                    for (i in 0 until clip.itemCount) selected.add(clip.getItemAt(i).uri)
                } ?: data.data?.let { selected.add(it) }
                musicUris.clear()
                selected.forEach { uri ->
                    try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
                    musicUris.add(uri)
                }
                musicIndex = 0
                saveMusic()
                if (musicUris.isNotEmpty()) playTrack(0)
            } catch (_: Exception) { mediaStatus.text = "تعذر حفظ ملفات الموسيقى" }
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type == Sensor.TYPE_ORIENTATION) {
            heading = (event.values[0] + 360f) % 360f
            if (::compassText.isInitialized) compassText.text = "الاتجاه: ${heading.roundToInt()}°"
        }
    }
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onStart() {
        super.onStart()
        mapView?.onStart()
    }

    override fun onResume() {
        super.onResume()
        mapView?.onResume()
        if (::locationManager.isInitialized && (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED)) {
            try { startGpsUpdates() } catch (_: Exception) {}
        }
    }

    override fun onPause() {
        mapView?.onPause()
        saveData()
        super.onPause()
    }

    override fun onStop() {
        mapView?.onStop()
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        mapView?.onSaveInstanceState(outState)
        super.onSaveInstanceState(outState)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        mapView?.onLowMemory()
    }

    override fun onDestroy() {
        mapView?.onDestroy()
        saveData()
        handler.removeCallbacks(ticker)
        try { player?.release() } catch (_: Exception) {}
        player = null
        try { speechRecognizer?.destroy() } catch (_: Exception) {}
        speechRecognizer = null
        try { textToSpeech?.stop(); textToSpeech?.shutdown() } catch (_: Exception) {}
        textToSpeech = null
        try { alertTone?.release() } catch (_: Exception) {}
        mirrorReceiver?.stopReceiver()
        try { packageReceiver?.let { unregisterReceiver(it) } } catch (_: Exception) {}
        try { fusedLocationClient.removeLocationUpdates(fusedLocationCallback) } catch (_: Exception) {}
        try { locationManager.removeUpdates(this) } catch (_: Exception) {}
        sensorManager.unregisterListener(this)
        super.onDestroy()
    }
}
