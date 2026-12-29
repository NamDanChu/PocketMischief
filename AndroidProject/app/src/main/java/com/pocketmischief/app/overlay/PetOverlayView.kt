package com.pocketmischief.app.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.pocketmischief.app.character.AnimationPlayer
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Layer-1 Overlay View.
 * Renders every animation at a single consistent physical pixel scale (using basePetSizePx
 * and per-animation renderScale) so tall poses like hang_climb, hang_fall, and drag_squirm
 * never shrink relative to walk or idle.
 */
class PetOverlayView(
    context: Context,
    private val player: AnimationPlayer,
    private val onDragStart: () -> Unit,
    private val onDragMove: (rawDx: Int, rawDy: Int) -> Unit,
    private val onDragEnd: () -> Unit,
    private val onTap: () -> Unit
) : View(context) {

    private val paint = Paint()
    private val dstRect = Rect()
    private val faceDstRect = Rect()
    private val bubbleRect = android.graphics.RectF()
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var isDragging = false

    /** Base physical pet size in px (e.g. 96dp on inner screen, smaller on Z Flip cover screen). */
    var basePetSizePx: Int = (96f * context.resources.displayMetrics.density).roundToInt()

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

    fun hasBubbleOrHeart(): Boolean = !speechBubble.isNullOrEmpty() || showHeart

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = player.currentFrameBitmap() ?: return
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val bubbleSpace = if (hasBubbleOrHeart()) (44f * density).roundToInt() else 0
        val availH = (height - bubbleSpace).coerceAtLeast(1)

        // Uniform physical pixel scale across all 13 animations (clamped only if window is smaller)
        val basePx = if (basePetSizePx > 0) basePetSizePx else (96f * density).roundToInt()
        val desiredScale = (basePx.toFloat() / AnimationPlayer.REFERENCE_FRAME_PX) * player.currentRenderScale()
        val fitScale = minOf(
            width.toFloat() / bmp.width.toFloat().coerceAtLeast(1f),
            availH.toFloat() / bmp.height.toFloat().coerceAtLeast(1f)
        )
        val scale = minOf(desiredScale, fitScale)
        val dw = (bmp.width * scale).roundToInt().coerceAtLeast(1)
        val dh = (bmp.height * scale).roundToInt().coerceAtLeast(1)

        val isRotated = abs(player.rotationDegrees) > 1f
        val left = (width - dw) / 2
        val top = if (isRotated) {
            bubbleSpace + (availH - dh) / 2
        } else {
            bubbleSpace + (availH - dh)
        }
        dstRect.set(left, top, left + dw, top + dh)

        val pivotX = width / 2f
        val pivotY = bubbleSpace + availH / 2f

        canvas.save()
        if (isRotated) {
            canvas.rotate(player.rotationDegrees, pivotX, pivotY)
        }
        if (player.flipHorizontal) {
            canvas.scale(-1f, 1f, pivotX, pivotY)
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
            val sx = dw.toFloat() / fw.toFloat()
            val sy = dh.toFloat() / fh.toFloat()
            // v1.5.1: preallocated rect (no per-draw allocation)
            faceDstRect.set(
                left + (ax * sx).toInt(),
                top + (ay * sy).toInt(),
                left + ((ax + face.width) * sx).toInt(),
                top + ((ay + face.height) * sy).toInt()
            )
            canvas.drawBitmap(face, null, faceDstRect, paint)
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
        val rect = bubbleRect
        rect.set(cx - bw / 2f, top, cx + bw / 2f, top + bh)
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
