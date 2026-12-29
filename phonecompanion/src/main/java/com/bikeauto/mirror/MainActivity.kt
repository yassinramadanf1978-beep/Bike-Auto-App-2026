package com.bikeauto.mirror

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var ipInput: EditText
    private val captureRequest = 41
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 32, 28, 32)
            layoutDirection = ViewDirection.RTL
            setBackgroundColor(android.graphics.Color.rgb(15, 20, 28))
        }
        val title = TextView(this).apply {
            text = "Bike Mirror"
            textSize = 26f
            setTextColor(android.graphics.Color.WHITE)
            gravity = Gravity.CENTER
        }
        root.addView(title)
        val info = TextView(this).apply {
            text = "اكتب عنوان IP الظاهر في تطبيق Bike Auto على التابلت. لازم الهاتف والتابلت يكونوا على نفس شبكة Wi-Fi أو نقطة الاتصال."
            textSize = 15f
            setTextColor(android.graphics.Color.LTGRAY)
            gravity = Gravity.CENTER
            setPadding(0, 18, 0, 18)
        }
        root.addView(info)
        ipInput = EditText(this).apply {
            hint = "مثال: 192.168.1.20"
            setSingleLine(true)
            setTextColor(android.graphics.Color.WHITE)
            setHintTextColor(android.graphics.Color.GRAY)
        }
        root.addView(ipInput)
        val start = Button(this).apply {
            text = "بدء مشاركة الشاشة"
            setOnClickListener {
                val ip = ipInput.text.toString().trim()
                if (ip.isBlank()) {
                    Toast.makeText(this@MainActivity, "اكتب عنوان IP للتابلت أولاً", Toast.LENGTH_LONG).show()
                } else {
                    val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    startActivityForResult(manager.createScreenCaptureIntent(), captureRequest)
                }
            }
        }
        root.addView(start)
        root.addView(Button(this).apply {
            text = "إيقاف المشاركة"
            setOnClickListener { stopService(Intent(this@MainActivity, ProjectionService::class.java)) }
        })
        setContentView(root)
    }
    @Deprecated("Deprecated by Android; retained for compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == captureRequest && resultCode == RESULT_OK && data != null) {
            val ip = ipInput.text.toString().trim()
            val service = Intent(this, ProjectionService::class.java).apply {
                putExtra("resultCode", resultCode)
                putExtra("resultData", data)
                putExtra("tabletIp", ip)
            }
            startForegroundService(service)
            Toast.makeText(this, "بدأت مشاركة الشاشة. اترك التطبيق يعمل.", Toast.LENGTH_LONG).show()
        }
    }
    private companion object { const val ViewDirection = android.view.View.LAYOUT_DIRECTION_RTL }
}
