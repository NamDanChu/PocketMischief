package com.pocketmischief.app.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.Toast
import kotlin.math.ceil
import kotlin.math.sin

/**
 * Temporary touch-absorbing overlay placed directly over a thrown app icon's exact bounds.
 * Does NOT use FLAG_NOT_TOUCHABLE so taps on that icon are intercepted for [durationMs]
 * until the icon flies back.
 */
class IconBlockerOverlayView(
    context: Context,
    private val appLabel: String,
    private val durationMs: Long = 6000L,
    private val onExpired: () -> Unit
) : View(context) {

    private val handler = Handler(Looper.getMainLooper())
    private val startMs = SystemClock.uptimeMillis()
    private val density = context.resources.displayMetrics.density
    private var shakeUntilMs = 0L
    private var lastToastMs = 0L
    private var expiredCalled = false

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(115, 30, 22, 18)
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(225, 255, 214, 102)
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        pathEffect = DashPathEffect(floatArrayOf(6f * density, 4f * density), 0f)
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(234, 122, 46)
        style = Paint.Style.STROKE
        strokeWidth = 3.5f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 11f * density
        isFakeBoldText = true
        textAlign = Paint.Align.CENTER
        setShadowLayer(3f * density, 0f, 1f * density, Color.argb(200, 0, 0, 0))
    }

    private val ticker = object : Runnable {
        override fun run() {
            val elapsed = SystemClock.uptimeMillis() - startMs
            if (elapsed >= durationMs) {
                finishOnce()
                return
            }
            invalidate()
            handler.postDelayed(this, 50L)
        }
    }

    init {
        handler.post(ticker)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(ticker)
        super.onDetachedFromWindow()
    }

    private fun finishOnce() {
        if (expiredCalled) return
        expiredCalled = true
        handler.removeCallbacks(ticker)
        onExpired()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            val now = SystemClock.uptimeMillis()
            shakeUntilMs = now + 360L
            invalidate()
            if (now - lastToastMs > 1200L) {
                lastToastMs = now
                Toast.makeText(
                    context,
                    "고양이가 ${appLabel} 아이콘을 던져버렸어요! 잠시 후 돌아옵니다",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val now = SystemClock.uptimeMillis()
        val elapsed = (now - startMs).coerceAtLeast(0L)
        val remainMs = (durationMs - elapsed).coerceAtLeast(0L)
        val remainSec = ceil(remainMs / 1000.0).toInt().coerceAtLeast(1)
        val sweep = (remainMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) * 360f

        val shakeX = if (now < shakeUntilMs) {
            sin((shakeUntilMs - now) * 0.08).toFloat() * 5f * density
        } else {
            0f
        }

        val pad = 4f * density
        val rect = RectF(pad + shakeX, pad, width - pad + shakeX, height - pad)
        val radius = 14f * density

        canvas.drawRoundRect(rect, radius, radius, bgPaint)
        canvas.drawRoundRect(rect, radius, radius, borderPaint)

        val arcPad = 8f * density
        val arcRect = RectF(arcPad + shakeX, arcPad, width - arcPad + shakeX, height - arcPad)
        canvas.drawArc(arcRect, -90f, sweep, false, ringPaint)

        val cx = width / 2f + shakeX
        val cy = height / 2f
        canvas.drawText("도망감!", cx, cy - 2f * density, textPaint)
        canvas.drawText("${remainSec}s", cx, cy + 12f * density, textPaint)
    }
}
