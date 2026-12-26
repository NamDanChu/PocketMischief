package com.pocketmischief.app.overlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import com.pocketmischief.app.character.AnimationPlayer
import com.pocketmischief.app.character.Layer2EffectType

/**
 * Manages:
 * - Main Layer-1 PetOverlayView (96dp x 96dp)
 * - Secondary Display (Galaxy Z Flip outer Flex Window) PetOverlayView (64dp x 64dp)
 * - Layer-2 temporary fullscreen EffectOverlayView (Bite-Open, Real Icon Throw/Return, Peek Bubble)
 * - Temporary IconBlockerOverlayView (touch-absorbing blocker at exact thrown icon bounds)
 */
class OverlayManager(private val context: Context) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager

    private var petView: PetOverlayView? = null
    private var petParams: WindowManager.LayoutParams? = null
    private var effectView: EffectOverlayView? = null
    private var iconBlockerView: IconBlockerOverlayView? = null

    // Secondary display (Galaxy Z Flip outer cover / Flex Window)
    private var coverDisplayId: Int? = null
    private var coverWindowManager: WindowManager? = null
    private var coverPetView: PetOverlayView? = null
    private var coverPetParams: WindowManager.LayoutParams? = null

    private var cachedSafeBounds: Rect? = null
    private var maxObservedWidthDp: Int = 0
    private var isFoldableDeviceDetected: Boolean = false

    val petSizePx: Int
        get() = (96 * context.resources.displayMetrics.density).toInt()

    fun getSafeBounds(): Rect {
        cachedSafeBounds?.let { return it }
        val computed = computeSafeBounds()
        cachedSafeBounds = computed
        return computed
    }

    private fun computeSafeBounds(): Rect {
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

    fun getStatusBarBottomY(): Int = getSafeBounds().top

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
        cachedSafeBounds = computeSafeBounds()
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


    fun setPetWindowSize(widthPx: Int, heightPx: Int) {
        val v = petView ?: return
        val p = petParams ?: return
        if (p.width == widthPx && p.height == heightPx) return
        val cx = p.x + p.width / 2
        val bottom = p.y + p.height
        p.width = widthPx
        p.height = heightPx
        val bounds = getSafeBounds()
        p.x = (cx - widthPx / 2).coerceIn(bounds.left, (bounds.right - widthPx).coerceAtLeast(bounds.left))
        p.y = (bottom - heightPx).coerceIn(bounds.top, (bounds.bottom - heightPx).coerceAtLeast(bounds.top))
        runCatching { windowManager.updateViewLayout(v, p) }
    }

    fun getPetWindowHeight(): Int = petParams?.height ?: petSizePx
    fun getPetWindowWidth(): Int = petParams?.width ?: petSizePx

    fun detachPet() {
        removeLayer2Effect()
        removeIconBlocker()
        detachCoverPet()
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

    fun movePetNear(targetCenterX: Int, targetCenterY: Int) {
        val v = petView ?: return
        val p = petParams ?: return
        val bounds = getSafeBounds()
        val maxX = (bounds.right - p.width).coerceAtLeast(bounds.left)
        val maxY = (bounds.bottom - p.height).coerceAtLeast(bounds.top)
        p.x = (targetCenterX - p.width / 2).coerceIn(bounds.left, maxX)
        p.y = (targetCenterY - p.height / 2).coerceIn(bounds.top, maxY)
        runCatching { windowManager.updateViewLayout(v, p) }
    }

    fun getPetLeftX(): Int = petParams?.x ?: getSafeBounds().left

    fun getPetTopY(): Int = petParams?.y ?: getSafeBounds().top

    fun setPetPosition(x: Int, y: Int) {
        val v = petView ?: return
        val p = petParams ?: return
        if (p.x != x || p.y != y) {
            p.x = x
            p.y = y
            runCatching { windowManager.updateViewLayout(v, p) }
        }
    }

    fun getPetCenter(): Point {
        val p = petParams ?: return Point(240, 480)
        return Point(p.x + p.width / 2, p.y + p.height / 2)
    }

    fun onDisplayMetricsChanged() {
        cachedSafeBounds = computeSafeBounds()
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

    // --- Galaxy Z Flip Secondary Cover Display (Flex Window) ---

    fun syncSecondaryCoverDisplay(
        enabled: Boolean,
        player: AnimationPlayer,
        onTap: () -> Unit
    ) {
        if (!enabled) {
            detachCoverPet()
            return
        }
        val dm = displayManager ?: return
        val secondary = dm.displays.firstOrNull { d ->
            d.displayId != Display.DEFAULT_DISPLAY && d.state != Display.STATE_OFF
        }
        if (secondary == null) {
            detachCoverPet()
            return
        }
        if (coverDisplayId == secondary.displayId && coverPetView != null) {
            return
        }
        detachCoverPet()
        runCatching {
            val coverCtx: Context = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                context.createWindowContext(
                    secondary,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    null
                )
            } else {
                context.createDisplayContext(secondary)
            }
            val coverWm = coverCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val coverDensity = coverCtx.resources.displayMetrics.density.coerceAtLeast(1f)
            val sizePx = (64f * coverDensity).toInt()
            val coverW = coverCtx.resources.displayMetrics.widthPixels.coerceAtLeast(sizePx)
            val coverH = coverCtx.resources.displayMetrics.heightPixels.coerceAtLeast(sizePx)

            val params = WindowManager.LayoutParams(
                sizePx,
                sizePx,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = ((coverW - sizePx) / 2).coerceAtLeast(0)
                y = (coverH - sizePx - (16f * coverDensity).toInt()).coerceAtLeast(0)
            }

            val view = PetOverlayView(
                context = coverCtx,
                player = player,
                onDragStart = {},
                onDragMove = { dx, dy ->
                    val maxX = (coverW - params.width).coerceAtLeast(0)
                    val maxY = (coverH - params.height).coerceAtLeast(0)
                    params.x = (params.x + dx).coerceIn(0, maxX)
                    params.y = (params.y + dy).coerceIn(0, maxY)
                    runCatching { coverWm.updateViewLayout(coverPetView, params) }
                },
                onDragEnd = {},
                onTap = onTap
            )

            coverWm.addView(view, params)
            coverDisplayId = secondary.displayId
            coverWindowManager = coverWm
            coverPetView = view
            coverPetParams = params
            Log.i(TAG, "Attached cover overlay on secondary displayId=${secondary.displayId} (${coverW}x${coverH})")
        }.onFailure { err ->
            Log.w(TAG, "Secondary cover display overlay unavailable on this device/One UI build: ${err.message}")
            detachCoverPet()
        }
    }

    fun hasActiveCoverOverlay(): Boolean = coverPetView != null

    fun invalidateCoverPet() {
        coverPetView?.invalidate()
    }

    fun detachCoverPet() {
        val wm = coverWindowManager
        val v = coverPetView
        if (wm != null && v != null) {
            runCatching { wm.removeView(v) }
        }
        coverDisplayId = null
        coverWindowManager = null
        coverPetView = null
        coverPetParams = null
    }

    // --- Layer 2 Fullscreen Effect Overlay ---

    fun showLayer2Effect(
        type: Layer2EffectType,
        biteFrames: List<Bitmap>,
        originOverride: Point? = null,
        iconBitmap: Bitmap? = null,
        iconLabel: String? = null,
        onComplete: (() -> Unit)? = null
    ) {
        removeLayer2Effect()
        val origin = originOverride ?: getPetCenter()
        val view = EffectOverlayView(
            context = context,
            effectType = type,
            originPoint = origin,
            biteFrames = biteFrames,
            iconBitmap = iconBitmap,
            iconLabel = iconLabel,
            onFinished = {
                removeLayer2Effect()
                onComplete?.invoke()
            }
        )
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        effectView = view
        runCatching { windowManager.addView(view, params) }
    }

    fun removeLayer2Effect() {
        effectView?.let { ev ->
            runCatching { windowManager.removeView(ev) }
        }
        effectView = null
    }

    // --- Temporary Thrown-Icon Click Blocker Overlay ---

    fun showIconBlocker(
        iconBounds: Rect,
        appLabel: String,
        durationMs: Long = 6000L,
        onExpired: () -> Unit
    ) {
        removeIconBlocker()
        val view = IconBlockerOverlayView(
            context = context,
            appLabel = appLabel,
            durationMs = durationMs,
            onExpired = {
                removeIconBlocker()
                onExpired()
            }
        )
        val params = WindowManager.LayoutParams(
            iconBounds.width().coerceAtLeast(64),
            iconBounds.height().coerceAtLeast(64),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // Intentionally NO FLAG_NOT_TOUCHABLE so taps on this thrown icon are blocked!
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = iconBounds.left
            y = iconBounds.top
        }
        iconBlockerView = view
        runCatching { windowManager.addView(view, params) }
    }

    fun removeIconBlocker() {
        iconBlockerView?.let { bv ->
            runCatching { windowManager.removeView(bv) }
        }
        iconBlockerView = null
    }

    companion object {
        private const val TAG = "PocketMischiefOverlay"
    }
}
