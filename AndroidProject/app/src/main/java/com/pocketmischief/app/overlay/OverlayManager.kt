package com.pocketmischief.app.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Rect
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager

/**
 * Manages Layer-1 pet overlay bounds via WindowMetrics, handles rotation & Galaxy Z Fold
 * inner/cover display transitions, and clamps pet coordinates safely inside visible bounds.
 */
class OverlayManager(private val context: Context) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var petView: PetOverlayView? = null
    private var petParams: WindowManager.LayoutParams? = null

    private var maxObservedWidthDp: Int = 0
    private var isFoldableDeviceDetected: Boolean = false

    val petSizePx: Int
        get() = (96 * context.resources.displayMetrics.density).toInt()

    fun getSafeBounds(): Rect {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = windowManager.currentWindowMetrics
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
            )
            val b = metrics.bounds
            Rect(
                b.left + insets.left,
                b.top + insets.top,
                (b.right - insets.right).coerceAtLeast(b.left + petSizePx),
                (b.bottom - insets.bottom).coerceAtLeast(b.top + petSizePx)
            )
        } else {
            val size = Point()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getSize(size)
            val topInset = (28 * context.resources.displayMetrics.density).toInt()
            Rect(0, topInset, size.x.coerceAtLeast(petSizePx), size.y.coerceAtLeast(petSizePx + topInset))
        }
    }

    /**
     * Detects whether the active display is a narrow Fold cover display.
     * Tracks widest observed width so unfolding -> folding on Galaxy Z Fold is detected accurately.
     */
    fun isNarrowFoldCoverDisplay(): Boolean {
        val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
        val bounds = getSafeBounds()
        val widthDp = (bounds.width() / density).toInt()
        val heightDp = (bounds.height() / density).toInt()
        if (widthDp > maxObservedWidthDp) {
            maxObservedWidthDp = widthDp
        }
        if (maxObservedWidthDp >= 580) {
            isFoldableDeviceDetected = true
        }
        val aspectNarrow = heightDp > 0 && (widthDp.toFloat() / heightDp.toFloat()) < 0.48f
        val shrunkFromWide = isFoldableDeviceDetected && widthDp < 450
        return aspectNarrow || shrunkFromWide
    }

    fun attachPet(view: PetOverlayView) {
        if (petView != null) detachPet()
        val bounds = getSafeBounds()
        val size = petSizePx
        val params = WindowManager.LayoutParams(
            size,
            size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (bounds.left + (bounds.width() - size) / 2).coerceAtLeast(bounds.left)
            y = (bounds.bottom - size - (48 * context.resources.displayMetrics.density).toInt())
                .coerceIn(bounds.top, (bounds.bottom - size).coerceAtLeast(bounds.top))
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

    fun setPetVisible(visible: Boolean) {
        petView?.visibility = if (visible) View.VISIBLE else View.GONE
    }

    fun movePetBy(dx: Int, dy: Int): Boolean {
        val v = petView ?: return false
        val p = petParams ?: return false
        val bounds = getSafeBounds()
        val maxX = (bounds.right - p.width).coerceAtLeast(bounds.left)
        val maxY = (bounds.bottom - p.height).coerceAtLeast(bounds.top)

        val targetX = p.x + dx
        val targetY = p.y + dy
        val clampedX = targetX.coerceIn(bounds.left, maxX)
        val clampedY = targetY.coerceIn(bounds.top, maxY)
        val hitHorizontalEdge = (clampedX != targetX)

        if (clampedX != p.x || clampedY != p.y) {
            p.x = clampedX
            p.y = clampedY
            runCatching { windowManager.updateViewLayout(v, p) }
        }
        return hitHorizontalEdge
    }

    fun onDisplayMetricsChanged() {
        val v = petView ?: return
        val p = petParams ?: return
        val newSize = petSizePx
        p.width = newSize
        p.height = newSize
        val bounds = getSafeBounds()
        val maxX = (bounds.right - p.width).coerceAtLeast(bounds.left)
        val maxY = (bounds.bottom - p.height).coerceAtLeast(bounds.top)
        p.x = p.x.coerceIn(bounds.left, maxX)
        p.y = p.y.coerceIn(bounds.top, maxY)
        runCatching { windowManager.updateViewLayout(v, p) }
    }

    fun getPetCenter(): Point {
        val p = petParams ?: return Point(200, 400)
        return Point(p.x + p.width / 2, p.y + p.height / 2)
    }
}
