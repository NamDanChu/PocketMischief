package com.pocketmischief.app.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowManager

/**
 * v0.1.0 Basic Layer-1 OverlayManager using dp-based sizing.
 */
class OverlayManager(private val context: Context) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var petView: PetOverlayView? = null
    private var petParams: WindowManager.LayoutParams? = null

    val petSizePx: Int
        get() = (96 * context.resources.displayMetrics.density).toInt()

    fun attachPet(view: PetOverlayView) {
        if (petView != null) detachPet()
        val size = petSizePx
        val params = WindowManager.LayoutParams(
            size,
            size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 120
            y = 320
        }
        petView = view
        petParams = params
        windowManager.addView(view, params)
    }

    fun detachPet() {
        petView?.let { v ->
            runCatching { windowManager.removeView(v) }
        }
        petView = null
        petParams = null
    }
}
