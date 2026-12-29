package com.pocketmischief.app.overlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import com.pocketmischief.app.character.AnimationPlayer
import com.pocketmischief.app.character.Layer2EffectType
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Manages:
 * - Main Layer-1 PetOverlayView dynamically bound to whichever built-in display is active
 *   (supports BOTH Samsung Galaxy Z Flip secondary cover Display AND resized DEFAULT_DISPLAY!)
 * - Animation-matched overlay window sizing so tall poses (hang_climb, hang_fall, drag_squirm)
 *   render at the EXACT same physical cat scale as walk/idle without shrinking or clipping.
 * - Layer-2 temporary fullscreen EffectOverlayView (Bite-Open, Real Icon Throw/Return, Peek Bubble)
 * - Temporary IconBlockerOverlayView (touch-absorbing blocker at exact thrown icon bounds)
 */
class OverlayManager(private val context: Context) {
    private val defaultWindowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager

    private var activeDisplayId: Int = Display.DEFAULT_DISPLAY
    private var activeContext: Context = context
    private var activeWindowManager: WindowManager = defaultWindowManager

    private var petView: PetOverlayView? = null
    private var petParams: WindowManager.LayoutParams? = null
    private var effectView: EffectOverlayView? = null
    private var iconBlockerView: IconBlockerOverlayView? = null

    private var cachedSafeBounds: Rect? = null
    private var maxObservedWidthDp: Int = 0
    private var isFoldableDeviceDetected: Boolean = false

    /** Debug/diagnostic counter of WindowManager.updateViewLayout calls. */
    var layoutUpdates: Long = 0L
        private set

    fun getActiveWindowManager(): WindowManager = activeWindowManager
    fun getActiveContext(): Context = activeContext

    val currentDisplayId: Int
        get() = activeDisplayId

    private val activeDensity: Float
        get() = activeContext.resources.displayMetrics.density.coerceAtLeast(1f)

    /**
     * Base pet reference size in px: 96dp on standard inner screens, proportionally scaled down
     * on compact Z Flip outer cover screens so the cat fits comfortably.
     */
    val petSizePx: Int
        get() {
            val density = activeDensity
            val bounds = getSafeBounds()
            val minPx = minOf(bounds.width(), bounds.height())
            val minDp = minPx / density
            val baseDp = when {
                activeDisplayId != Display.DEFAULT_DISPLAY || minPx < 900 || minDp < 340f -> {
                    (minDp * 0.23f).coerceIn(58f, 76f)
                }
                else -> 96f
            }
            return (baseDp * density).roundToInt()
        }

    fun getSafeBounds(): Rect {
        cachedSafeBounds?.let { return it }
        val computed = computeSafeBounds(activeWindowManager, activeContext, activeDisplayId)
        cachedSafeBounds = computed
        return computed
    }

    private fun computeSafeBounds(wm: WindowManager, ctx: Context, displayId: Int): Rect {
        val density = ctx.resources.displayMetrics.density.coerceAtLeast(1f)
        val minBox = (64f * density).roundToInt()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val metrics = wm.currentWindowMetrics
                val b = metrics.bounds
                if (b.width() > 0 && b.height() > 0) {
                    val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                        WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                    )
                    return Rect(
                        b.left + insets.left,
                        b.top + insets.top,
                        (b.right - insets.right).coerceAtLeast(b.left + minBox),
                        (b.bottom - insets.bottom).coerceAtLeast(b.top + minBox)
                    )
                }
            }
        }
        val disp = displayManager?.getDisplay(displayId)
        if (disp != null) {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            disp.getRealMetrics(dm)
            if (dm.widthPixels > 0 && dm.heightPixels > 0) {
                val topInset = if (displayId == Display.DEFAULT_DISPLAY) (28f * density).roundToInt() else 0
                return Rect(
                    0,
                    topInset,
                    dm.widthPixels.coerceAtLeast(minBox),
                    dm.heightPixels.coerceAtLeast(minBox + topInset)
                )
            }
        }
        val size = Point()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getSize(size)
        val topInset = (28f * density).roundToInt()
        return Rect(0, topInset, size.x.coerceAtLeast(minBox), size.y.coerceAtLeast(minBox + topInset))
    }

    fun getStatusBarBottomY(): Int = getSafeBounds().top

    private fun isBuiltInDisplay(display: Display): Boolean {
        if (display.displayId == Display.DEFAULT_DISPLAY) return true
        val name = display.name ?: ""
        if (name.contains("Virtual", ignoreCase = true) ||
            name.contains("ScreenRecorder", ignoreCase = true) ||
            name.contains("Wifi", ignoreCase = true) ||
            name.contains("Cast", ignoreCase = true)
        ) {
            return false
        }
        return true
    }

    /**
     * Scans DisplayManager for the currently active (STATE_ON) built-in display.
     * Prefers an active secondary cover display when DEFAULT_DISPLAY is OFF and outerScreenEnabled is true.
     */
    fun findActiveBuiltInDisplay(outerScreenEnabled: Boolean): Display? {
        val dm = displayManager ?: return null
        val displays = dm.displays ?: return null
        val defaultDisp = displays.firstOrNull { it.displayId == Display.DEFAULT_DISPLAY }
        val secondaryOn = displays.firstOrNull { d ->
            d.displayId != Display.DEFAULT_DISPLAY &&
                isBuiltInDisplay(d) &&
                d.state == Display.STATE_ON
        }

        val defaultOn = defaultDisp != null && defaultDisp.state == Display.STATE_ON
        if (!defaultOn && outerScreenEnabled && secondaryOn != null) {
            return secondaryOn
        }
        if (defaultOn) {
            return defaultDisp
        }
        if (outerScreenEnabled && secondaryOn != null) {
            return secondaryOn
        }
        return null
    }

    fun isCoverScreenDisplay(): Boolean {
        if (activeDisplayId != Display.DEFAULT_DISPLAY) return true
        val density = activeDensity
        val bounds = getSafeBounds()
        val widthDp = (bounds.width() / density).toInt()
        val heightDp = (bounds.height() / density).toInt()
        if (widthDp > maxObservedWidthDp) {
            maxObservedWidthDp = widthDp
        }
        if (maxObservedWidthDp >= 580) {
            isFoldableDeviceDetected = true
        }
        val compactSquareCover = minOf(bounds.width(), bounds.height()) < 900 || minOf(widthDp, heightDp) < 340
        val aspectNarrow = heightDp > 0 && (widthDp.toFloat() / heightDp.toFloat()) < 0.48f
        val shrunkFromWide = isFoldableDeviceDetected && widthDp < 450
        return compactSquareCover || aspectNarrow || shrunkFromWide
    }

    fun isActiveSecondaryCoverDisplay(): Boolean = activeDisplayId != Display.DEFAULT_DISPLAY

    fun attachPet(view: PetOverlayView, player: AnimationPlayer) {
        if (petView != null) detachPetViewOnly()
        cachedSafeBounds = computeSafeBounds(activeWindowManager, activeContext, activeDisplayId)
        val bounds = getSafeBounds()
        val baseSize = petSizePx
        view.basePetSizePx = baseSize
        val (winW, winH) = computeWindowSizeForPlayer(player, view.hasBubbleOrHeart(), bounds, baseSize)
        val params = WindowManager.LayoutParams(
            winW,
            winH,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (bounds.left + (bounds.width() - winW) / 2).coerceAtLeast(bounds.left)
            y = (bounds.bottom - winH - (36f * activeDensity).roundToInt())
                .coerceIn(bounds.top, (bounds.bottom - winH).coerceAtLeast(bounds.top))
        }
        petView = view
        petParams = params
        activeWindowManager.addView(view, params)
    }

    /**
     * Rebinds the pet overlay to the currently active built-in display (e.g. Z Flip inner <-> outer cover).
     * Returns the current (possibly newly created) PetOverlayView.
     */
    fun syncToActiveDisplay(
        targetDisplay: Display?,
        player: AnimationPlayer,
        createView: (Context) -> PetOverlayView
    ): PetOverlayView? {
        if (targetDisplay == null) return petView

        if (targetDisplay.displayId == activeDisplayId && petView != null) {
            onDisplayMetricsChanged(player)
            return petView
        }

        // Display ID changed (inner screen <-> Galaxy Z Flip outer cover screen)
        val wasVisible = petView?.visibility ?: View.VISIBLE
        detachPetViewOnly()

        var boundDisplayId = targetDisplay.displayId
        var boundCtx: Context = context
        var boundWm: WindowManager = defaultWindowManager

        if (targetDisplay.displayId != Display.DEFAULT_DISPLAY) {
            val coverResult = runCatching {
                val ctx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    context.createWindowContext(
                        targetDisplay,
                        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                        null
                    )
                } else {
                    context.createDisplayContext(targetDisplay)
                }
                val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                ctx to wm
            }
            if (coverResult.isSuccess) {
                val (ctx, wm) = coverResult.getOrThrow()
                boundCtx = ctx
                boundWm = wm
            } else {
                Log.w(TAG, "Display context unavailable for displayId=${targetDisplay.displayId}, falling back to default WM")
                boundDisplayId = Display.DEFAULT_DISPLAY
            }
        }

        activeDisplayId = boundDisplayId
        activeContext = boundCtx
        activeWindowManager = boundWm
        cachedSafeBounds = computeSafeBounds(activeWindowManager, activeContext, activeDisplayId)

        val newView = createView(activeContext)
        newView.visibility = wasVisible
        val attached = runCatching {
            attachPet(newView, player)
            Log.i(TAG, "Bound pet overlay to displayId=$activeDisplayId bounds=${getSafeBounds()} baseSizePx=$petSizePx")
        }
        if (attached.isFailure && activeDisplayId != Display.DEFAULT_DISPLAY) {
            Log.w(TAG, "Failed adding overlay on secondary displayId=$activeDisplayId: ${attached.exceptionOrNull()?.message}; falling back to default display")
            activeDisplayId = Display.DEFAULT_DISPLAY
            activeContext = context
            activeWindowManager = defaultWindowManager
            cachedSafeBounds = computeSafeBounds(activeWindowManager, activeContext, activeDisplayId)
            val fallbackView = createView(activeContext)
            fallbackView.visibility = wasVisible
            runCatching { attachPet(fallbackView, player) }
            return petView
        }
        return petView
    }

    /**
     * v1.5.1: ONE stable window size per character/display.
     * v1.5.0 resized the overlay window for every animation (and whenever rotation crossed 1 deg),
     * and each resize re-anchors the window (bottom-center), which moved the window while the
     * controller kept issuing relative moves -> window resize + extra relayouts, and physics
     * collision bounds that changed with the animation.
     * The stable size is the max over ALL animations of the upright box and the rotated
     * (square) box, plus bubble headroom, so the window never has to be resized while running.
     * The sprite is still drawn bottom-center at the same uniform scale, so visuals are unchanged.
     */
    private fun computeWindowSizeForPlayer(
        player: AnimationPlayer,
        @Suppress("UNUSED_PARAMETER") hasBubble: Boolean,
        bounds: Rect,
        baseSize: Int
    ): Pair<Int, Int> {
        val density = activeDensity
        val pad = (6f * density).roundToInt()
        val bubblePx = (44f * density).roundToInt() // always reserved (transparent when unused)
        var maxW = 0
        var maxH = 0
        player.forEachAnimationFrameSize { fw, fh, renderScale ->
            val pixelScale = (baseSize.toFloat() / AnimationPlayer.REFERENCE_FRAME_PX) * renderScale
            val dw = (fw * pixelScale).roundToInt().coerceAtLeast(1)
            val dh = (fh * pixelScale).roundToInt().coerceAtLeast(1)
            maxW = maxOf(maxW, dw + pad)
            maxH = maxOf(maxH, dh + pad)
            val side = maxOf(dw, dh) + pad
            maxW = maxOf(maxW, side)
            maxH = maxOf(maxH, side)
        }
        if (maxW <= 0 || maxH <= 0) {
            val (drawW, drawH) = player.computeTargetDrawSize(baseSize)
            maxW = drawW + pad
            maxH = drawH + pad
        }
        maxH += bubblePx
        val limW = (bounds.width() * 0.88f).roundToInt().coerceAtLeast(baseSize)
        val limH = (bounds.height() * 0.88f).roundToInt().coerceAtLeast(baseSize)
        return maxW.coerceIn(baseSize / 2, limW) to maxH.coerceIn(baseSize / 2, limH)
    }

    /**
     * Kept for source compatibility with existing callers. With the stable window this only
     * re-applies the layout if the stable size actually changed (character/display change).
     */
    fun syncPetWindowSizeForAnimation(player: AnimationPlayer, hasBubble: Boolean = petView?.hasBubbleOrHeart() == true) {
        val v = petView ?: return
        val bounds = getSafeBounds()
        val baseSize = petSizePx
        v.basePetSizePx = baseSize
        val (winW, winH) = computeWindowSizeForPlayer(player, hasBubble, bounds, baseSize)
        setPetWindowSize(winW, winH)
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
        runCatching { activeWindowManager.updateViewLayout(v, p) }; layoutUpdates++
    }

    fun getPetWindowHeight(): Int = petParams?.height ?: petSizePx
    fun getPetWindowWidth(): Int = petParams?.width ?: petSizePx

    private fun detachPetViewOnly() {
        petView?.let { v ->
            runCatching { activeWindowManager.removeView(v) }
        }
        petView = null
        petParams = null
    }

    fun detachPet() {
        removeLayer2Effect()
        removeIconBlocker()
        detachPetViewOnly()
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
            runCatching { activeWindowManager.updateViewLayout(v, p) }; layoutUpdates++
        }
        return hitHorizontalEdge
    }

    fun movePetNear(targetCenterX: Int, targetCenterY: Int) {
        val v = petView ?: return
        val p = petParams ?: return
        val bounds = getSafeBounds()
        val maxX = (bounds.right - p.width).coerceAtLeast(bounds.left)
        val maxY = (bounds.bottom - p.height).coerceAtLeast(bounds.top)
        val nx = (targetCenterX - p.width / 2).coerceIn(bounds.left, maxX)
        val ny = (targetCenterY - p.height / 2).coerceIn(bounds.top, maxY)
        if (nx == p.x && ny == p.y) return
        p.x = nx
        p.y = ny
        runCatching { activeWindowManager.updateViewLayout(v, p) }; layoutUpdates++
    }

    fun setPetFootCenter(cx: Int, bottomY: Int) {
        val v = petView ?: return
        val p = petParams ?: return
        val bounds = getSafeBounds()
        val maxX = (bounds.right - p.width).coerceAtLeast(bounds.left)
        val maxY = (bounds.bottom - p.height).coerceAtLeast(bounds.top)
        val nx = (cx - p.width / 2).coerceIn(bounds.left, maxX)
        val ny = (bottomY - p.height).coerceIn(bounds.top, maxY)
        if (nx != p.x || ny != p.y) {
            p.x = nx
            p.y = ny
            runCatching { activeWindowManager.updateViewLayout(v, p) }; layoutUpdates++
        }
    }

    fun getPetFootCenter(): Pair<Int, Int> {
        val p = petParams ?: run {
            val b = getSafeBounds()
            return b.centerX() to b.bottom
        }
        return (p.x + p.width / 2) to (p.y + p.height)
    }

    fun getPetLeftX(): Int = petParams?.x ?: getSafeBounds().left

    fun getPetTopY(): Int = petParams?.y ?: getSafeBounds().top

    fun setPetPosition(x: Int, y: Int) {
        val v = petView ?: return
        val p = petParams ?: return
        if (p.x != x || p.y != y) {
            p.x = x
            p.y = y
            runCatching { activeWindowManager.updateViewLayout(v, p) }; layoutUpdates++
        }
    }

    fun getPetCenter(): Point {
        val p = petParams ?: return Point(240, 480)
        return Point(p.x + p.width / 2, p.y + p.height / 2)
    }

    fun onDisplayMetricsChanged(player: AnimationPlayer) {
        val previousBounds = cachedSafeBounds
        val fresh = computeSafeBounds(activeWindowManager, activeContext, activeDisplayId)
        cachedSafeBounds = fresh
        val v = petView ?: return
        val p = petParams ?: return
        val bounds = getSafeBounds()
        val baseSize = petSizePx
        v.basePetSizePx = baseSize
        val (winW, winH) = computeWindowSizeForPlayer(player, v.hasBubbleOrHeart(), bounds, baseSize)
        val maxX = (bounds.right - winW).coerceAtLeast(bounds.left)
        val maxY = (bounds.bottom - winH).coerceAtLeast(bounds.top)
        val nx = p.x.coerceIn(bounds.left, maxX)
        val ny = p.y.coerceIn(bounds.top, maxY)
        // v1.5.1: display callbacks (refresh-rate switches, fold sensors, etc.) can arrive often.
        // Skip the relayout entirely when nothing about the window actually changed.
        if (previousBounds != null && previousBounds == fresh &&
            p.width == winW && p.height == winH && p.x == nx && p.y == ny
        ) {
            return
        }
        p.width = winW
        p.height = winH
        p.x = nx
        p.y = ny
        runCatching { activeWindowManager.updateViewLayout(v, p) }; layoutUpdates++
        v.invalidate()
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
            context = activeContext,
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
        runCatching { activeWindowManager.addView(view, params) }
    }

    fun removeLayer2Effect() {
        effectView?.let { ev ->
            runCatching { activeWindowManager.removeView(ev) }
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
            context = activeContext,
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
        runCatching { activeWindowManager.addView(view, params) }
    }

    fun removeIconBlocker() {
        iconBlockerView?.let { bv ->
            runCatching { activeWindowManager.removeView(bv) }
        }
        iconBlockerView = null
    }

    companion object {
        private const val TAG = "PocketMischiefOverlay"
    }
}
