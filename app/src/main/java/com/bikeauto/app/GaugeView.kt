package com.bikeauto.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import kotlin.math.min

class GaugeView(context: Context) : View(context) {
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = 0x334A6074 }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val number = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD) }
    private val unit = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 15f }
    private val roadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = 0xFF52677A.toInt() }
    private val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = 0xFFB6C7D5.toInt() }
    private val bikePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = 0xFF2EDC9A.toInt() }
    private val wheelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f; color = 0xFF2EDC9A.toInt() }
    private var speed = 0f
    private var accent = 0xFF2EDC9A.toInt()
    private var textColor = android.graphics.Color.WHITE
    private var alert = false
    private var bikeProgress = 0f
    private var lastFrameAt = 0L

    fun setColors(color: Int, foreground: Int) { accent = color; textColor = foreground; bikePaint.color = color; wheelPaint.color = color; invalidate() }
    fun setSpeed(value: Float) { speed = value.coerceAtLeast(0f); invalidate() }
    fun setAlert(value: Boolean) { alert = value; invalidate() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val side = min(width.toFloat(), height.toFloat())
        val density = resources.displayMetrics.density
        val stroke = 14f * density
        val cx = width / 2f
        val cy = height * 0.43f
        val radius = side * 0.39f
        val rect = RectF(cx - radius, cy - radius, cx + radius, cy + radius)
        track.strokeWidth = stroke
        arc.strokeWidth = stroke
        arc.color = if (alert) android.graphics.Color.RED else accent
        canvas.drawArc(rect, 135f, 270f, false, track)
        canvas.drawArc(rect, 135f, 270f * (speed / 60f).coerceIn(0f, 1f), false, arc)

        number.color = if (alert) android.graphics.Color.RED else textColor
        number.textSize = side * 0.235f
        canvas.drawText(speed.toInt().toString(), cx, cy + number.textSize * 0.28f, number)
        unit.color = textColor
        unit.textSize = 13f * density
        canvas.drawText("كم/س", cx, cy + number.textSize * 0.82f, unit)

        // طريق صغير داخل العداد مع دراجة هوائية تتحرك بحسب السرعة الفعلية.
        val roadY = height * 0.82f
        val roadLeft = width * 0.19f
        val roadRight = width * 0.81f
        roadPaint.strokeWidth = 13f * density
        canvas.drawLine(roadLeft, roadY, roadRight, roadY, roadPaint)
        dashPaint.strokeWidth = 2f * density
        var dashX = roadLeft + 8f * density
        while (dashX < roadRight - 5f * density) {
            canvas.drawLine(dashX, roadY, dashX + 13f * density, roadY, dashPaint)
            dashX += 27f * density
        }

        val now = SystemClock.uptimeMillis()
        if (lastFrameAt == 0L) lastFrameAt = now
        val delta = (now - lastFrameAt).coerceAtMost(100L)
        lastFrameAt = now
        if (speed > 0.3f) {
            bikeProgress = (bikeProgress + speed * delta * 0.0000032f).let { if (it > 1f) it - 1f else it }
            postInvalidateDelayed(40L)
        }
        val bikeX = roadLeft + 18f * density + bikeProgress * (roadRight - roadLeft - 36f * density)
        drawBicycle(canvas, bikeX, roadY - 4f * density, density)
    }

    private fun drawBicycle(canvas: Canvas, x: Float, y: Float, d: Float) {
        val r = 8f * d
        val rear = x - 13f * d
        val front = x + 13f * d
        val hubY = y
        wheelPaint.strokeWidth = 2.2f * d
        canvas.drawCircle(rear, hubY, r, wheelPaint)
        canvas.drawCircle(front, hubY, r, wheelPaint)
        bikePaint.strokeWidth = 2.4f * d
        val crankX = x
        val crankY = y - 1f * d
        val seatX = x - 5f * d
        val seatY = y - 12f * d
        val handleX = x + 7f * d
        val handleY = y - 12f * d
        val frame = Path().apply {
            moveTo(rear, hubY)
            lineTo(seatX, seatY)
            lineTo(crankX, crankY)
            lineTo(rear, hubY)
            moveTo(seatX, seatY)
            lineTo(handleX, handleY)
            lineTo(crankX, crankY)
            moveTo(handleX, handleY)
            lineTo(front, hubY)
        }
        canvas.drawPath(frame, bikePaint)
        canvas.drawLine(seatX - 5f * d, seatY, seatX + 3f * d, seatY, bikePaint)
        canvas.drawLine(handleX - 2f * d, handleY - 2f * d, handleX + 3f * d, handleY - 2f * d, bikePaint)
        // راكب مبسط فوق إطار العجلة.
        canvas.drawCircle(x - 1f * d, y - 25f * d, 4f * d, bikePaint)
        canvas.drawLine(x - 1f * d, y - 21f * d, seatX + 2f * d, seatY + 1f * d, bikePaint)
        canvas.drawLine(x - 1f * d, y - 20f * d, handleX, handleY, bikePaint)
    }
}
