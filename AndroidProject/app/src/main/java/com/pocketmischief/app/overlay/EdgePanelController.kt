package com.pocketmischief.app.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.pocketmischief.app.character.CharacterRegistry
import com.pocketmischief.app.economy.ChuruWallet
import com.pocketmischief.app.settings.PetSettings
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * v1.6.0 Edge Handle + Quick Side Panel Overlay:
 * - Tiny semi-transparent handle on left or right screen edge (draggable vertically, saved).
 * - Tap or inward swipe opens a clean side drawer with Pause/Resume, owned cat switcher,
 *   Churu balance + timer, Gacha shortcut, and Stop Service.
 * - Stays active even when the pet is paused, and reattaches onto the Z Flip cover screen.
 */
class EdgePanelController(
    private val settings: PetSettings,
    private val wallet: ChuruWallet,
    private val overlayManager: OverlayManager,
    private val isPausedProvider: () -> Boolean,
    private val onTogglePause: () -> Unit,
    private val onSelectCharacter: (String) -> Unit,
    private val onOpenGacha: () -> Unit,
    private val onOpenApp: () -> Unit,
    private val onStopService: () -> Unit
) {
    private var attachedWm: WindowManager? = null
    private var handleView: View? = null
    private var handleParams: WindowManager.LayoutParams? = null
    private var panelScrimView: View? = null
    private var isVisible = true

    fun attachOrUpdate() {
        if (!settings.edgeHandleEnabled) {
            detachAll()
            return
        }
        val wm = overlayManager.getActiveWindowManager()
        val ctx = overlayManager.getActiveContext()
        if (handleView != null && attachedWm !== wm) {
            detachAll()
        }
        if (handleView == null) {
            attachHandle(wm, ctx)
        } else {
            updateHandlePosition(wm, ctx)
        }
        handleView?.visibility = if (isVisible) View.VISIBLE else View.GONE
    }

    fun setHandleVisible(visible: Boolean) {
        isVisible = visible
        if (!visible) {
            closePanel()
        }
        handleView?.visibility = if (visible && settings.edgeHandleEnabled) View.VISIBLE else View.GONE
    }

    fun onDisplayChanged() {
        closePanel()
        detachHandle()
        attachOrUpdate()
    }

    fun refreshPanelIfOpen() {
        if (panelScrimView != null) {
            closePanel()
            openPanel()
        }
    }

    fun detachAll() {
        closePanel()
        detachHandle()
    }

    private fun detachHandle() {
        val v = handleView
        val wm = attachedWm
        if (v != null && wm != null) {
            runCatching { wm.removeViewImmediate(v) }
        }
        handleView = null
        handleParams = null
        attachedWm = null
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachHandle(wm: WindowManager, ctx: Context) {
        val density = ctx.resources.displayMetrics.density.coerceAtLeast(1f)
        val rightSide = settings.edgeHandleRightSide
        val wPx = (14f * density).roundToInt()
        val hPx = (68f * density).roundToInt()
        val bounds = overlayManager.getSafeBounds()
        val yPx = (bounds.top + (bounds.height() * settings.edgeHandleYFraction).roundToInt() - hPx / 2)
            .coerceIn(bounds.top + (16 * density).roundToInt(), (bounds.bottom - hPx - (16 * density).roundToInt()).coerceAtLeast(bounds.top))

        val container = FrameLayout(ctx)
        val pill = View(ctx)
        val bg = GradientDrawable().apply {
            setColor(Color.argb(175, 234, 122, 46))
            val r = 10f * density
            cornerRadii = if (rightSide) {
                floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
            } else {
                floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f)
            }
            setStroke((1f * density).roundToInt(), Color.argb(190, 255, 255, 255))
        }
        pill.background = bg
        val bar = View(ctx).apply {
            background = GradientDrawable().apply {
                setColor(Color.argb(230, 255, 255, 255))
                cornerRadius = 2f * density
            }
        }
        val pillLp = FrameLayout.LayoutParams(
            (10f * density).roundToInt(),
            (60f * density).roundToInt(),
            if (rightSide) Gravity.END or Gravity.CENTER_VERTICAL else Gravity.START or Gravity.CENTER_VERTICAL
        )
        container.addView(pill, pillLp)
        val barLp = FrameLayout.LayoutParams(
            (2.5f * density).roundToInt(),
            (26f * density).roundToInt(),
            if (rightSide) Gravity.END or Gravity.CENTER_VERTICAL else Gravity.START or Gravity.CENTER_VERTICAL
        ).apply {
            if (rightSide) marginEnd = (3.5f * density).roundToInt() else marginStart = (3.5f * density).roundToInt()
        }
        container.addView(bar, barLp)

        val params = WindowManager.LayoutParams(
            wPx,
            hPx,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = (if (rightSide) Gravity.END else Gravity.START) or Gravity.TOP
            x = 0
            y = yPx
        }

        val touchSlop = ViewConfiguration.get(ctx).scaledTouchSlop
        val swipeOpenThreshold = (22f * density)
        var downRawX = 0f
        var downRawY = 0f
        var startY = 0
        var draggingVertically = false
        var openedBySwipe = false

        container.setOnTouchListener { _, event ->
            val currentRight = settings.edgeHandleRightSide
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startY = params.y
                    draggingVertically = false
                    openedBySwipe = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    val inwardDx = if (currentRight) -dx else dx
                    if (!draggingVertically && inwardDx >= swipeOpenThreshold && inwardDx > abs(dy) * 1.15f) {
                        openedBySwipe = true
                        openPanel()
                        return@setOnTouchListener true
                    }
                    if (!openedBySwipe && (draggingVertically || abs(dy) > touchSlop)) {
                        draggingVertically = true
                        val b = overlayManager.getSafeBounds()
                        val minY = b.top + (12 * density).roundToInt()
                        val maxY = (b.bottom - hPx - (12 * density).roundToInt()).coerceAtLeast(minY)
                        params.y = (startY + dy.roundToInt()).coerceIn(minY, maxY)
                        runCatching { wm.updateViewLayout(container, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (draggingVertically) {
                        val b = overlayManager.getSafeBounds()
                        val frac = if (b.height() > 0) {
                            (params.y + hPx / 2f - b.top) / b.height().toFloat()
                        } else 0.42f
                        settings.edgeHandleYFraction = frac
                    } else if (!openedBySwipe) {
                        openPanel()
                    }
                    true
                }
                else -> false
            }
        }

        val added = runCatching {
            wm.addView(container, params)
            true
        }.getOrDefault(false)
        if (added) {
            handleView = container
            handleParams = params
            attachedWm = wm
        }
    }

    private fun updateHandlePosition(wm: WindowManager, ctx: Context) {
        val v = handleView ?: return
        val params = handleParams ?: return
        val rightSide = settings.edgeHandleRightSide
        val desiredGravity = (if (rightSide) Gravity.END else Gravity.START) or Gravity.TOP
        if (params.gravity != desiredGravity) {
            detachHandle()
            attachHandle(wm, ctx)
            return
        }
        val density = ctx.resources.displayMetrics.density.coerceAtLeast(1f)
        val bounds = overlayManager.getSafeBounds()
        val hPx = params.height
        params.y = (bounds.top + (bounds.height() * settings.edgeHandleYFraction).roundToInt() - hPx / 2)
            .coerceIn(bounds.top + (12 * density).roundToInt(), (bounds.bottom - hPx - (12 * density).roundToInt()).coerceAtLeast(bounds.top))
        runCatching { wm.updateViewLayout(v, params) }
    }

    @SuppressLint("ClickableViewAccessibility")
    fun openPanel() {
        if (panelScrimView != null) return
        val wm = overlayManager.getActiveWindowManager()
        val ctx = overlayManager.getActiveContext()
        val density = ctx.resources.displayMetrics.density.coerceAtLeast(1f)
        val rightSide = settings.edgeHandleRightSide
        val bounds = overlayManager.getSafeBounds()
        val isCompact = minOf(bounds.width(), bounds.height()) / density < 340f

        val scrim = FrameLayout(ctx).apply {
            setBackgroundColor(Color.argb(95, 0, 0, 0))
            setOnClickListener { closePanel() }
        }

        val panelWidthPx = if (isCompact) {
            (bounds.width() * 0.82f).roundToInt().coerceAtLeast((200 * density).roundToInt())
        } else {
            (256f * density).roundToInt().coerceAtMost((bounds.width() * 0.84f).roundToInt())
        }

        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (if (isCompact) 12f else 16f) * density
            setPadding(pad.roundToInt(), pad.roundToInt(), pad.roundToInt(), pad.roundToInt())
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FFFDF9"))
                val r = 20f * density
                cornerRadii = if (rightSide) {
                    floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
                } else {
                    floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f)
                }
                setStroke((1f * density).roundToInt(), Color.parseColor("#E7DFD8"))
            }
            isClickable = true
        }

        // Swipe outward on card to close
        var panelDownX = 0f
        card.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { panelDownX = ev.rawX; false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - panelDownX
                    val outward = if (rightSide) dx else -dx
                    if (outward > 36f * density) {
                        closePanel()
                        true
                    } else false
                }
                else -> false
            }
        }

        // Header: Title + Close
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleTv = TextView(ctx).apply {
            text = "Pocket Mischief"
            textSize = if (isCompact) 14f else 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#1F1A17"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeTv = TextView(ctx).apply {
            text = "✕"
            textSize = 15f
            setTextColor(Color.parseColor("#6E625B"))
            setPadding((8 * density).roundToInt(), (4 * density).roundToInt(), (4 * density).roundToInt(), (4 * density).roundToInt())
            setOnClickListener { closePanel() }
        }
        header.addView(titleTv)
        header.addView(closeTv)
        card.addView(header)

        // Churu pill
        val churuBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val p = (10 * density).roundToInt()
            setPadding(p, (8 * density).roundToInt(), p, (8 * density).roundToInt())
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FFF1E5"))
                cornerRadius = 12f * density
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (10 * density).roundToInt() }
        }
        churuBox.addView(TextView(ctx).apply {
            text = "🐟 보유 츄르: ${wallet.balance}개"
            textSize = if (isCompact) 12.5f else 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#C55E19"))
        })
        churuBox.addView(TextView(ctx).apply {
            text = "다음 츄르(+30)까지 ${wallet.formatTimeUntilNextReward()}"
            textSize = if (isCompact) 10.5f else 11.5f
            setTextColor(Color.parseColor("#6E625B"))
        })
        card.addView(churuBox)

        // Big Pause / Resume toggle
        val paused = isPausedProvider()
        val toggleBtn = makePanelButton(
            ctx, density,
            label = if (paused) "▶ 고양이 다시 켜기" else "⏸ 고양이 잠깐 끄기",
            bgColor = if (paused) "#EA7A2E" else "#1F1A17",
            textColor = "#FFFFFF",
            topMarginDp = 10
        ) {
            onTogglePause()
            closePanel()
        }
        card.addView(toggleBtn)

        // Owned cat switcher
        card.addView(TextView(ctx).apply {
            text = "고양이 바꾸기"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#6E625B"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (12 * density).roundToInt() }
        })

        val scroll = HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (6 * density).roundToInt() }
        }
        val skinRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val ownedIds = wallet.getOwnedSkinIds()
        val currentId = settings.selectedCharacterId
        val ownedSpecs = CharacterRegistry.getAvailableSkins(ctx).filter { ownedIds.contains(it.id) }
        for (spec in ownedSpecs) {
            val selected = spec.id == currentId
            val item = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                val p = (6 * density).roundToInt()
                setPadding(p, p, p, p)
                background = GradientDrawable().apply {
                    setColor(if (selected) Color.parseColor("#FFF1E5") else Color.parseColor("#F7F5F2"))
                    cornerRadius = 12f * density
                    setStroke(
                        ((if (selected) 2f else 1f) * density).roundToInt(),
                        Color.parseColor(if (selected) "#EA7A2E" else "#E7DFD8")
                    )
                }
                layoutParams = LinearLayout.LayoutParams(
                    (66 * density).roundToInt(),
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = (6 * density).roundToInt() }
                setOnClickListener {
                    onSelectCharacter(spec.id)
                    closePanel()
                }
            }
            val iv = ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = LinearLayout.LayoutParams((42 * density).roundToInt(), (42 * density).roundToInt())
                CharacterRegistry.loadPreviewBitmap(ctx, spec.id)?.let { setImageBitmap(it) }
            }
            val nameTv = TextView(ctx).apply {
                text = spec.displayName
                textSize = 10.5f
                maxLines = 1
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#1F1A17"))
            }
            item.addView(iv)
            item.addView(nameTv)
            skinRow.addView(item)
        }
        scroll.addView(skinRow)
        card.addView(scroll)

        // Gacha shortcut
        card.addView(makePanelButton(
            ctx, density,
            label = "🎰 펫 뽑기 열기",
            bgColor = "#FFF1E5",
            textColor = "#C55E19",
            topMarginDp = 12
        ) {
            closePanel()
            onOpenGacha()
        })

        // Bottom row: Open App + Stop completely
        val bottomRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (8 * density).roundToInt() }
        }
        val openAppBtn = makePanelButton(
            ctx, density,
            label = "앱 열기",
            bgColor = "#F2ECE6",
            textColor = "#1F1A17",
            topMarginDp = 0
        ).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = (6 * density).roundToInt()
            }
            setOnClickListener {
                closePanel()
                onOpenApp()
            }
        }
        val stopBtn = makePanelButton(
            ctx, density,
            label = "완전히 종료",
            bgColor = "#FDECEC",
            textColor = "#C62828",
            topMarginDp = 0
        ).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                closePanel()
                onStopService()
            }
        }
        bottomRow.addView(openAppBtn)
        bottomRow.addView(stopBtn)
        card.addView(bottomRow)

        val cardLp = FrameLayout.LayoutParams(
            panelWidthPx,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            (if (rightSide) Gravity.END else Gravity.START) or Gravity.CENTER_VERTICAL
        )
        scrim.addView(card, cardLp)

        val panelParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )

        val added = runCatching {
            wm.addView(scrim, panelParams)
            true
        }.getOrDefault(false)
        if (added) {
            panelScrimView = scrim
        }
    }

    fun closePanel() {
        val v = panelScrimView ?: return
        val wm = attachedWm ?: overlayManager.getActiveWindowManager()
        runCatching { wm.removeViewImmediate(v) }
        panelScrimView = null
    }

    private fun makePanelButton(
        ctx: Context,
        density: Float,
        label: String,
        bgColor: String,
        textColor: String,
        topMarginDp: Int,
        onClick: (() -> Unit)? = null
    ): TextView {
        return TextView(ctx).apply {
            text = label
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor(textColor))
            val vPad = (10 * density).roundToInt()
            val hPad = (12 * density).roundToInt()
            setPadding(hPad, vPad, hPad, vPad)
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgColor))
                cornerRadius = 12f * density
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                if (topMarginDp > 0) topMargin = (topMarginDp * density).roundToInt()
            }
            if (onClick != null) setOnClickListener { onClick() }
        }
    }
}
