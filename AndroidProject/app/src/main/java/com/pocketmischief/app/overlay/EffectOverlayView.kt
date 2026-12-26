package com.pocketmischief.app.overlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import com.pocketmischief.app.character.Layer2EffectType
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Layer-2 Temporary Fullscreen Transparent Effect Overlay.
 * Supports BITE_OPEN, THROW_ICON (with real recognized app icon bitmap!),
 * RETURN_ICON (real icon flying back to its home spot!), and PEEK_BUBBLE.
 */
class EffectOverlayView(
    context: Context,
    private val effectType: Layer2EffectType,
    private val originPoint: Point,
    private val biteFrames: List<Bitmap>,
    private val iconBitmap: Bitmap? = null,
    private val iconLabel: String? = null,
    private val onFinished: () -> Unit
) : View(context) {

    private val handler = Handler(Looper.getMainLooper())
    private val startTimeMs = SystemClock.uptimeMillis()
    private val density = context.resources.displayMetrics.density

    private val durationMs: Long = when (effectType) {
        Layer2EffectType.BITE_OPEN -> 1300L
        Layer2EffectType.THROW_ICON -> 1100L
        Layer2EffectType.RETURN_ICON -> 650L
        Layer2EffectType.PEEK_BUBBLE -> 2300L
    }

    private val coverPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(232, 34, 28, 25)
        style = Paint.Style.FILL
    }
    private val tearBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(255, 241, 224)
        style = Paint.Style.STROKE
        strokeWidth = 5f * density
    }
    private val clearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        style = Paint.Style.FILL
    }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val popTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(255, 214, 72)
        textSize = 26f * density
        isFakeBoldText = true
        textAlign = Paint.Align.CENTER
        setShadowLayer(4f * density, 0f, 2f * density, Color.argb(200, 40, 20, 10))
    }
    private val crumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(255, 236, 209)
        style = Paint.Style.FILL
    }
    private val bubbleFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
        setShadowLayer(6f * density, 0f, 3f * density, Color.argb(70, 0, 0, 0))
    }
    private val bubbleStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(61, 35, 20)
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
    }
    private val bubbleTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(31, 26, 23)
        textSize = 15f * density
        isFakeBoldText = true
    }

    private val iconBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(234, 122, 46)
        style = Paint.Style.FILL
    }
    private val iconGlyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 18f * density
        isFakeBoldText = true
        textAlign = Paint.Align.CENTER
    }

    private val bubblePhrase = BUBBLE_PHRASES[Random.nextInt(BUBBLE_PHRASES.size)]
    private val throwDirX = if (originPoint.x > 400) -1f else 1f
    private val crumbs = List(18) {
        Crumb(
            offsetX = (Random.nextFloat() - 0.5f) * 260f * density,
            velY = -(80f + Random.nextFloat() * 140f) * density,
            size = (4f + Random.nextFloat() * 5f) * density,
            stepIndex = it % 6
        )
    }

    private var finishedCalled = false
    private val ticker = object : Runnable {
        override fun run() {
            val elapsed = SystemClock.uptimeMillis() - startTimeMs
            if (elapsed >= durationMs) {
                finishOnce()
                return
            }
            invalidate()
            handler.postDelayed(this, 16L)
        }
    }

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
        handler.post(ticker)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(ticker)
        super.onDetachedFromWindow()
    }

    private fun finishOnce() {
        if (finishedCalled) return
        finishedCalled = true
        handler.removeCallbacks(ticker)
        onFinished()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val progress = ((SystemClock.uptimeMillis() - startTimeMs).toFloat() / durationMs).coerceIn(0f, 1f)
        when (effectType) {
            Layer2EffectType.BITE_OPEN -> drawBiteOpen(canvas, progress)
            Layer2EffectType.THROW_ICON -> drawThrowIcon(canvas, progress)
            Layer2EffectType.RETURN_ICON -> drawReturnIcon(canvas, progress)
            Layer2EffectType.PEEK_BUBBLE -> drawPeekBubble(canvas, progress)
        }
    }

    private fun drawBiteOpen(canvas: Canvas, progress: Float) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val steps = 6
        val activeStep = (progress * steps).toInt().coerceIn(0, steps)
        val stepFrac = (progress * steps) - activeStep

        val fadeOutAlpha = if (progress > 0.85f) {
            ((1f - (progress - 0.85f) / 0.15f) * 255f).toInt().coerceIn(0, 255)
        } else {
            255
        }
        coverPaint.alpha = (232 * fadeOutAlpha) / 255
        tearBorderPaint.alpha = fadeOutAlpha

        val saveCount = canvas.saveLayer(0f, 0f, w, h, null)
        canvas.drawRect(0f, 0f, w, h, coverPaint)

        val biteTopY = h * (1f - progress * 1.12f)
        val bitePath = Path().apply {
            moveTo(0f, h + 10f)
            lineTo(0f, biteTopY)
            val teeth = 7
            val toothW = w / teeth
            for (i in 0 until teeth) {
                val x0 = i * toothW
                val midX = x0 + toothW * 0.5f
                val x1 = (i + 1) * toothW
                val jagDepth = (22f + (i % 2) * 14f) * density
                quadTo(midX, biteTopY - jagDepth, x1, biteTopY + (if (i % 2 == 0) 8f else -4f) * density)
            }
            lineTo(w, h + 10f)
            close()
        }
        canvas.drawPath(bitePath, clearPaint)
        canvas.drawPath(bitePath, tearBorderPaint)
        canvas.restoreToCount(saveCount)

        val cx = w * 0.5f + sin(progress * 18f) * w * 0.18f
        crumbPaint.alpha = fadeOutAlpha
        for (c in crumbs) {
            if (c.stepIndex <= activeStep) {
                val localT = ((progress * steps) - c.stepIndex).coerceIn(0f, 1.5f)
                val px = cx + c.offsetX * (0.4f + localT * 0.5f)
                val py = biteTopY + c.velY * localT * 0.25f + 120f * density * localT * localT
                canvas.drawCircle(px, py, c.size, crumbPaint)
            }
        }

        if (biteFrames.isNotEmpty()) {
            val frameIdx = ((SystemClock.uptimeMillis() - startTimeMs) / 70L).toInt() % biteFrames.size
            val bmp = biteFrames[frameIdx]
            val catSize = 136f * density
            val catLeft = cx - catSize / 2f
            val catTop = (biteTopY - catSize * 0.28f).coerceIn(0f, h - catSize * 0.5f)
            bitmapPaint.alpha = fadeOutAlpha
            canvas.drawBitmap(bmp, null, RectF(catLeft, catTop, catLeft + catSize, catTop + catSize), bitmapPaint)
        }

        val popLabel = CHOMP_WORDS[activeStep % CHOMP_WORDS.size]
        val popScale = 1f + sin(stepFrac * Math.PI).toFloat() * 0.22f
        popTextPaint.alpha = fadeOutAlpha
        canvas.save()
        canvas.translate(cx, (biteTopY - 26f * density).coerceAtLeast(56f * density))
        canvas.scale(popScale, popScale)
        canvas.drawText(popLabel, 0f, 0f, popTextPaint)
        canvas.restore()
    }

    private fun drawIconAt(canvas: Canvas, x: Float, y: Float, rotDeg: Float, alpha: Int, scale: Float = 1f) {
        val size = 56f * density * scale
        val half = size / 2f
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(rotDeg)
        val rect = RectF(-half, -half, half, half)
        val bmp = iconBitmap
        if (bmp != null && !bmp.isRecycled) {
            bitmapPaint.alpha = alpha
            canvas.drawBitmap(bmp, null, rect, bitmapPaint)
        } else {
            iconBgPaint.alpha = alpha
            iconGlyphPaint.alpha = alpha
            canvas.drawRoundRect(rect, 14f * density, 14f * density, iconBgPaint)
            canvas.drawText((iconLabel?.take(3) ?: "APP"), 0f, 6f * density, iconGlyphPaint)
        }
        canvas.restore()
    }

    private fun drawThrowIcon(canvas: Canvas, progress: Float) {
        val startX = originPoint.x.toFloat()
        val startY = originPoint.y.toFloat()
        val distX = throwDirX * (280f * density)
        val x = startX + distX * progress
        val arcHeight = 230f * density
        val y = startY - (4f * arcHeight * progress * (1f - progress)) + (160f * density * progress * progress)
        val rotDeg = progress * 720f * throwDirX
        val alpha = ((1f - (progress - 0.72f).coerceAtLeast(0f) / 0.28f) * 255f).toInt().coerceIn(0, 255)

        drawIconAt(canvas, x, y, rotDeg, alpha)

        if (progress < 0.3f) {
            val puffAlpha = ((1f - progress / 0.3f) * 180f).toInt().coerceIn(0, 180)
            crumbPaint.alpha = puffAlpha
            val r = (12f + progress * 45f) * density
            for (angle in listOf(0, 60, 120, 180, 240, 300)) {
                val rad = Math.toRadians(angle.toDouble())
                canvas.drawCircle(
                    startX + (cos(rad) * r).toFloat(),
                    startY + (sin(rad) * r).toFloat(),
                    4f * density,
                    crumbPaint
                )
            }
        }
    }

    /**
     * Animates the thrown real app icon flying back into its original bounds!
     */
    private fun drawReturnIcon(canvas: Canvas, progress: Float) {
        val targetX = originPoint.x.toFloat()
        val targetY = originPoint.y.toFloat()
        val startX = targetX + throwDirX * (220f * density)
        val startY = (targetY - 180f * density).coerceAtLeast(40f * density)

        val ease = 1f - (1f - progress) * (1f - progress)
        val x = startX + (targetX - startX) * ease
        val y = startY + (targetY - startY) * ease - sin(progress * Math.PI).toFloat() * 70f * density
        val rotDeg = (1f - ease) * 360f
        val scale = if (progress > 0.85f) 1f + sin(((progress - 0.85f) / 0.15f) * Math.PI).toFloat() * 0.18f else 1f
        val alpha = (progress * 255f).toInt().coerceIn(140, 255)

        drawIconAt(canvas, x, y, rotDeg, alpha, scale)
    }

    private fun drawPeekBubble(canvas: Canvas, progress: Float) {
        val alpha = when {
            progress < 0.12f -> ((progress / 0.12f) * 255f).toInt()
            progress > 0.80f -> (((1f - progress) / 0.20f) * 255f).toInt()
            else -> 255
        }.coerceIn(0, 255)

        bubbleFillPaint.alpha = alpha
        bubbleStrokePaint.alpha = alpha
        bubbleTextPaint.alpha = alpha

        val padH = 16f * density
        val padV = 12f * density
        val textW = bubbleTextPaint.measureText(bubblePhrase)
        val bubbleW = textW + padH * 2f
        val bubbleH = 40f * density

        val margin = 16f * density
        val bx = (originPoint.x - bubbleW / 2f).coerceIn(margin, (width - bubbleW - margin).coerceAtLeast(margin))
        val by = (originPoint.y - 86f * density - bubbleH).coerceAtLeast(48f * density)

        val rect = RectF(bx, by, bx + bubbleW, by + bubbleH)
        canvas.drawRoundRect(rect, 18f * density, 18f * density, bubbleFillPaint)
        canvas.drawRoundRect(rect, 18f * density, 18f * density, bubbleStrokePaint)

        val tailX = originPoint.x.toFloat().coerceIn(bx + 18f * density, bx + bubbleW - 18f * density)
        val tailPath = Path().apply {
            moveTo(tailX - 7f * density, by + bubbleH - 1f)
            lineTo(tailX, by + bubbleH + 10f * density)
            lineTo(tailX + 7f * density, by + bubbleH - 1f)
            close()
        }
        canvas.drawPath(tailPath, bubbleFillPaint)
        canvas.drawPath(tailPath, bubbleStrokePaint)

        canvas.drawText(bubblePhrase, bx + padH, by + padV + 14f * density, bubbleTextPaint)
    }

    private data class Crumb(
        val offsetX: Float,
        val velY: Float,
        val size: Float,
        val stepIndex: Int
    )

    companion object {
        private val CHOMP_WORDS = listOf("앙!", "와그작!", "냠냠!", "으적!", "꿀꺽!", "짠!")
        private val BUBBLE_PHRASES = listOf(
            "뭐 하는 거야~?",
            "나도 볼래!",
            "비밀 얘기 중?",
            "간식 줄 시간 아니야?",
            "히히 들켰다!"
        )
    }
}
