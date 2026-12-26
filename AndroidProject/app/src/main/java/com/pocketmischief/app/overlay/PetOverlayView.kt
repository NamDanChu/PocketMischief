package com.pocketmischief.app.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.View
import com.pocketmischief.app.character.AnimationPlayer

/**
 * v0.1.0 Core PetOverlayView: renders the current cat sprite frame onto an Android Canvas.
 */
class PetOverlayView(
    context: Context,
    private val player: AnimationPlayer
) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dstRect = Rect()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = player.currentFrameBitmap() ?: return
        dstRect.set(0, 0, width, height)
        canvas.save()
        if (player.flipHorizontal) {
            canvas.scale(-1f, 1f, width / 2f, height / 2f)
        }
        canvas.drawBitmap(bmp, null, dstRect, paint)
        canvas.restore()
    }
}
