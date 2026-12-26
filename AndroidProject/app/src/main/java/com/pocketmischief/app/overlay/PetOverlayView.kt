package com.pocketmischief.app.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.pocketmischief.app.character.AnimationPlayer
import android.graphics.Color
import kotlin.math.hypot

/**
 * Layer-1 Overlay View. Supports horizontal flip and 90-degree rotation for wall climbing.
 */
class PetOverlayView(
    context: Context,
    private val player: AnimationPlayer,
    private val onDragStart: () -> Unit,
    private val onDragMove: (rawDx: Int, rawDy: Int) -> Unit,
    private val onDragEnd: () -> Unit,
    private val onTap: () -> Unit
) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dstRect = Rect()
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var isDragging = false

    /** Optional speech bubble drawn above the sprite (chat belly mischief). */
    var speechBubble: String? = null
    var showHeart: Boolean = false

    private val bubbleFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val bubbleStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(61, 35, 20)
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val bubbleText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(40, 28, 22)
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val heartPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(232, 72, 96)
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = player.currentFrameBitmap() ?: return
        // Fit the current frame inside the square overlay without stretching.
        // Tall poses (drag_squirm, hang_climb) stay proportional and sit on the bottom.
        val bubbleSpace = if (speechBubble.isNullOrEmpty() && !showHeart) 0 else (height * 0.28f).toInt()
        val availH = (height - bubbleSpace).coerceAtLeast(1)
        val scale = minOf(width.toFloat() / bmp.width.toFloat(), availH.toFloat() / bmp.height.toFloat())
        val dw = (bmp.width * scale).toInt().coerceAtLeast(1)
        val dh = (bmp.height * scale).toInt().coerceAtLeast(1)
        val left = (width - dw) / 2
        val top = bubbleSpace + (availH - dh)
        dstRect.set(left, top, left + dw, top + dh)
        canvas.save()
        if (player.rotationDegrees != 0f) {
            canvas.rotate(player.rotationDegrees, width / 2f, height / 2f)
        }
        if (player.flipHorizontal) {
            canvas.scale(-1f, 1f, width / 2f, height / 2f)
        }
        val nearest = player.pixelArt
        paint.isFilterBitmap = !nearest
        paint.isAntiAlias = !nearest
        canvas.drawBitmap(bmp, null, dstRect, paint)
        val face = player.currentFaceBitmap()
        if (face != null && !face.isRecycled) {
            val (ax, ay) = player.currentFaceAnchor()
            val fw = (player.metadata?.frameWidth ?: bmp.width).coerceAtLeast(1)
            val fh = (player.metadata?.frameHeight ?: bmp.height).coerceAtLeast(1)
            val sx = width.toFloat() / fw.toFloat()
            val sy = height.toFloat() / fh.toFloat()
            val faceDst = Rect(
                (ax * sx).toInt(),
                (ay * sy).toInt(),
                ((ax + face.width) * sx).toInt(),
                ((ay + face.height) * sy).toInt()
            )
            canvas.drawBitmap(face, null, faceDst, paint)
        }
        canvas.restore()
        drawSpeech(canvas)
    }

    private fun drawSpeech(canvas: Canvas) {
        val text = if (showHeart) "♥" else speechBubble
        if (text.isNullOrEmpty()) return
        val density = resources.displayMetrics.density
        bubbleText.textSize = 13f * density
        heartPaint.textSize = 28f * density
        val padX = 10f * density
        val padY = 6f * density
        val tw = if (showHeart) heartPaint.measureText(text) else bubbleText.measureText(text)
        val th = if (showHeart) 28f * density else 16f * density
        val bw = tw + padX * 2
        val bh = th + padY * 2
        val cx = width / 2f
        val top = 4f * density
        val rect = android.graphics.RectF(cx - bw / 2f, top, cx + bw / 2f, top + bh)
        if (!showHeart) {
            canvas.drawRoundRect(rect, 12f * density, 12f * density, bubbleFill)
            canvas.drawRoundRect(rect, 12f * density, 12f * density, bubbleStroke)
            val ty = rect.centerY() - (bubbleText.descent() + bubbleText.ascent()) / 2f
            canvas.drawText(text, cx, ty, bubbleText)
        } else {
            val ty = rect.centerY() - (heartPaint.descent() + heartPaint.ascent()) / 2f
            canvas.drawText(text, cx, ty, heartPaint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                lastRawX = event.rawX
                lastRawY = event.rawY
                isDragging = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val totalDist = hypot(
                    (event.rawX - downRawX).toDouble(),
                    (event.rawY - downRawY).toDouble()
                )
                if (!isDragging && totalDist > touchSlop) {
                    isDragging = true
                    onDragStart()
                }
                if (isDragging) {
                    val dx = (event.rawX - lastRawX).toInt()
                    val dy = (event.rawY - lastRawY).toInt()
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                    if (dx != 0 || dy != 0) {
                        onDragMove(dx, dy)
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (isDragging) {
                    isDragging = false
                    onDragEnd()
                } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                    player.notifyTapped()
                    onTap()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
