package com.bikeauto.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import kotlin.math.min

class GaugeView(context: Context) : View(context) {
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 18f; strokeCap = Paint.Cap.ROUND; color = 0x334A6074 }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 18f; strokeCap = Paint.Cap.ROUND }
    private val number = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD) }
    private val unit = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 15f }
    private var speed = 0f
    private var accent = 0xFF2EDC9A.toInt()
    private var textColor = android.graphics.Color.WHITE
    private var alert = false

    fun setColors(color: Int, foreground: Int) { accent = color; textColor = foreground; invalidate() }
    fun setSpeed(value: Float) { speed = value.coerceAtLeast(0f); invalidate() }
    fun setAlert(value: Boolean) { alert = value; invalidate() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val side = min(width.toFloat(), height.toFloat())
        val stroke = 18f * resources.displayMetrics.density
        val cx = width / 2f
        val cy = height / 2f
        val radius = side * 0.39f
        val rect = RectF(cx - radius, cy - radius, cx + radius, cy + radius)
        track.strokeWidth = stroke
        arc.strokeWidth = stroke
        arc.color = if (alert) android.graphics.Color.RED else accent
        canvas.drawArc(rect, 135f, 270f, false, track)
        canvas.drawArc(rect, 135f, 270f * (speed / 60f).coerceIn(0f, 1f), false, arc)
        number.color = if (alert) android.graphics.Color.RED else textColor
        number.textSize = side * 0.27f
        canvas.drawText(speed.toInt().toString(), cx, cy + number.textSize * 0.34f, number)
        unit.color = textColor
        canvas.drawText("كم/س", cx, cy + number.textSize * 0.9f, unit)
    }
}
