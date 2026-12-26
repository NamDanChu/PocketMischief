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

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = player.currentFrameBitmap() ?: return
        dstRect.set(0, 0, width, height)
        canvas.save()
        if (player.rotationDegrees != 0f) {
            canvas.rotate(player.rotationDegrees, width / 2f, height / 2f)
        }
        if (player.flipHorizontal) {
            canvas.scale(-1f, 1f, width / 2f, height / 2f)
        }
        canvas.drawBitmap(bmp, null, dstRect, paint)
        canvas.restore()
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
                    onTap()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
