package com.pocketmischief.app.detection

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager

/**
 * Observes soft-keyboard (IME) visibility through a 1px, non-touchable overlay.
 * Works on both Play and Full flavors and never inspects typed text.
 */
class KeyboardVisibilityDetector(private val context: Context) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var probe: View? = null

    @Volatile
    var imeVisible: Boolean = false
        private set

    @Volatile
    var imeHeightPx: Int = 0
        private set

    fun start() {
        if (probe != null) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val view = View(context)
        view.setOnApplyWindowInsetsListener { _, insets ->
            val ime = insets.getInsets(WindowInsets.Type.ime())
            imeHeightPx = ime.bottom
            imeVisible = ime.bottom > 0 || insets.isVisible(WindowInsets.Type.ime())
            insets
        }
        val params = WindowManager.LayoutParams(
            1,
            1,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.START
        }
        runCatching {
            windowManager.addView(view, params)
            probe = view
            view.requestApplyInsets()
        }
    }

    fun stop() {
        probe?.let { runCatching { windowManager.removeView(it) } }
        probe = null
        imeVisible = false
        imeHeightPx = 0
    }

    /** Fallback read from display metrics when the probe has not reported yet. */
    fun refreshFromWindowMetrics() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        runCatching {
            val insets = windowManager.currentWindowMetrics.windowInsets
            val bottom = insets.getInsets(WindowInsets.Type.ime()).bottom
            if (bottom > 0) {
                imeVisible = true
                imeHeightPx = bottom
            } else if (!imeVisible) {
                imeHeightPx = 0
            }
        }
    }
}
