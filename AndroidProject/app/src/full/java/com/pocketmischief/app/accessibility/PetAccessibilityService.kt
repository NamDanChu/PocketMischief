package com.pocketmischief.app.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.pocketmischief.app.detection.AppUsageDetector
import com.pocketmischief.app.detection.TypingPulse
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

/**
 * Lightweight, heavily debounced AccessibilityService (v1.2.1):
 * - Ignores own package events completely
 * - Debounces/throttles tree scanning to at most once every 600ms
 * - Caps traversal at depth <= 10 and nodes <= 120 to prevent UI lag
 */
class PetAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var lastScanMs = 0L
    private var scanScheduled = false
    private var launcherLabelToPkg: Map<String, String> = emptyMap()
    private var lastLauncherRefreshMs = 0L

    private val debouncedScanRunnable = Runnable {
        scanScheduled = false
        val now = SystemClock.uptimeMillis()
        lastScanMs = now
        if (now - lastLauncherRefreshMs > 120_000L || launcherLabelToPkg.isEmpty()) {
            refreshLauncherMap()
        }
        scanCurrentWindow()
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        isConnected = true
        refreshLauncherMap()
        scheduleScan(0L)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString()
        // Ignore our own overlay/settings events to avoid feedback loops & lag
        if (pkg == packageName) return

        // Typing pulse only: never read or store event text.
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) {
            TypingPulse.pulse(pkg)
        }

        val now = SystemClock.uptimeMillis()
        val elapsed = now - lastScanMs
        if (elapsed >= SCAN_DEBOUNCE_MS) {
            scheduleScan(0L)
        } else if (!scanScheduled) {
            scheduleScan(SCAN_DEBOUNCE_MS - elapsed)
        }
    }

    private fun scheduleScan(delayMs: Long) {
        handler.removeCallbacks(debouncedScanRunnable)
        scanScheduled = true
        if (delayMs <= 0L) {
            handler.post(debouncedScanRunnable)
        } else {
            handler.postDelayed(debouncedScanRunnable, delayMs)
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        scanScheduled = false
        isConnected = false
        detectedIconsRef.set(emptyList())
        detectedPlatformsRef.set(emptyList())
        detectedTopLedgeYRef.set(null)
        activeWindowPackageRef.set(null)
        super.onDestroy()
    }

    private fun refreshLauncherMap() {
        lastLauncherRefreshMs = SystemClock.uptimeMillis()
        runCatching {
            val apps = AppUsageDetector.getInstalledLauncherApps(this)
            val map = LinkedHashMap<String, String>(apps.size)
            for (app in apps) {
                val key = app.label.trim().lowercase()
                if (key.isNotEmpty() && !map.containsKey(key)) {
                    map[key] = app.packageName
                }
            }
            launcherLabelToPkg = map
        }
    }

    private fun scanCurrentWindow() {
        val root = rootInActiveWindow ?: return
        val pkg = root.packageName?.toString()
        if (pkg == packageName) {
            @Suppress("DEPRECATION")
            root.recycle()
            return
        }
        activeWindowPackageRef.set(pkg)

        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels
        val minIconPx = (36f * density).toInt()
        val maxIconPx = (156f * density).toInt()
        val statusBarApproxPx = (24f * density).toInt()
        val minPlatformTopPx = statusBarApproxPx + (20f * density).toInt()
        val maxPlatformTopPx = screenH - (40f * density).toInt()
        val minPlatformWidthPx = (36f * density).toInt()
        val minPlatformHeightPx = (28f * density).toInt()
        val maxHeaderTopPx = (160f * density).toInt()
        val minHeaderHeightPx = (32f * density).toInt()
        val maxHeaderHeightPx = (128f * density).toInt()

        val foundIcons = mutableListOf<DetectedAppIcon>()
        val rawPlatforms = mutableListOf<PlatformLedge>()
        val seenIconKeys = HashSet<String>()
        var bestTopLedgeY: Int? = null
        var visited = 0
        val tempRect = Rect()

        val isLauncher = pkg?.lowercase()?.let {
            it.contains("launcher") || it.contains("home") || it.contains("trebuchet")
        } ?: false

        fun traverse(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > MAX_DEPTH || visited >= MAX_NODES) return
            visited++

            node.getBoundsInScreen(tempRect)
            val l = tempRect.left
            val t = tempRect.top
            val r = tempRect.right
            val b = tempRect.bottom
            val w = r - l
            val h = b - t
            val onScreen = l >= -8 && t >= 0 && r <= screenW + 8 && b <= screenH + 8

            if (onScreen && w > 0 && h > 0) {
                var matchedIcon = false
                if (w in minIconPx..maxIconPx && h in minIconPx..maxIconPx && (node.isClickable || node.parent?.isClickable == true)) {
                    val textStr = node.text?.toString()?.trim()
                    val descStr = node.contentDescription?.toString()?.trim()
                    val candidates = if (textStr != null && descStr != null) {
                        arrayOf(textStr, descStr)
                    } else if (textStr != null) {
                        arrayOf(textStr)
                    } else if (descStr != null) {
                        arrayOf(descStr)
                    } else {
                        emptyArray()
                    }

                    for (rawLabel in candidates) {
                        val lower = rawLabel.lowercase()
                        val matchedPkg = launcherLabelToPkg[lower]
                            ?: launcherLabelToPkg.entries.firstOrNull { (k, _) ->
                                k.length >= 2 && (lower == k || lower.startsWith("$k,") || lower.startsWith("$k "))
                            }?.value
                        if (matchedPkg != null) {
                            val dedupKey = "$matchedPkg:${l / 20}:${t / 20}"
                            if (seenIconKeys.add(dedupKey)) {
                                foundIcons.add(DetectedAppIcon(rawLabel, matchedPkg, Rect(l, t, r, b)))
                                if (t in minPlatformTopPx..maxPlatformTopPx) {
                                    rawPlatforms.add(PlatformLedge(l, r, t, rawLabel))
                                }
                            }
                            matchedIcon = true
                            break
                        }
                    }
                }

                val cls = node.className?.toString()?.lowercase().orEmpty()
                val viewId = node.viewIdResourceName?.lowercase().orEmpty()
                val isHeaderHint = cls.contains("toolbar") ||
                    cls.contains("actionbar") ||
                    viewId.contains("toolbar") ||
                    viewId.contains("action_bar") ||
                    viewId.contains("app_bar") ||
                    viewId.contains("header") ||
                    viewId.contains("top_bar")

                if (w >= (screenW * 0.65f).toInt() &&
                    t in statusBarApproxPx..maxHeaderTopPx &&
                    h in minHeaderHeightPx..maxHeaderHeightPx
                ) {
                    if (isHeaderHint) {
                        if (bestTopLedgeY == null || b < bestTopLedgeY!!) {
                            bestTopLedgeY = b
                        }
                        if (b in minPlatformTopPx..maxPlatformTopPx) {
                            rawPlatforms.add(PlatformLedge(l, r, b, "toolbar"))
                        }
                    } else if (bestTopLedgeY == null && depth <= 5) {
                        bestTopLedgeY = b
                    }
                }

                if (!matchedIcon &&
                    t in minPlatformTopPx..maxPlatformTopPx &&
                    w >= minPlatformWidthPx &&
                    h >= minPlatformHeightPx &&
                    h <= (screenH * 0.65f).toInt()
                ) {
                    val isFolderOrWidget = isLauncher && (
                        cls.contains("folder") ||
                            cls.contains("widget") ||
                            cls.contains("appwidget") ||
                            viewId.contains("folder") ||
                            viewId.contains("widget") ||
                            (node.isClickable && w in minIconPx..(screenW * 0.95f).toInt())
                        )
                    val isAppCardOrShelf = !isLauncher && (
                        cls.contains("cardview") ||
                            viewId.contains("card") ||
                            viewId.contains("banner") ||
                            viewId.contains("item") ||
                            (node.isClickable && w >= (screenW * 0.35f).toInt() && h in minPlatformHeightPx..(220f * density).toInt())
                        )
                    if (isFolderOrWidget || isAppCardOrShelf) {
                        rawPlatforms.add(
                            PlatformLedge(
                                left = l.coerceAtLeast(0),
                                right = r.coerceAtMost(screenW),
                                topY = t
                            )
                        )
                    }
                }
            }

            val childCount = node.childCount
            for (i in 0 until childCount) {
                if (visited >= MAX_NODES) break
                val child = node.getChild(i)
                traverse(child, depth + 1)
                @Suppress("DEPRECATION")
                child?.recycle()
            }
        }

        runCatching {
            traverse(root, 0)
            if (bestTopLedgeY == null) {
                val appWin = windows?.firstOrNull {
                    it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isActive
                }
                if (appWin != null) {
                    appWin.getBoundsInScreen(tempRect)
                    if (tempRect.top >= statusBarApproxPx) {
                        bestTopLedgeY = tempRect.top + (52f * density).toInt()
                    }
                }
            }
        }

        @Suppress("DEPRECATION")
        root.recycle()

        val mergedPlatforms = mergeRowPlatforms(
            rawPlatforms,
            yTolerancePx = (12f * density).toInt(),
            xGapPx = (24f * density).toInt()
        )

        detectedIconsRef.set(foundIcons)
        detectedPlatformsRef.set(mergedPlatforms)
        detectedTopLedgeYRef.set(bestTopLedgeY)
    }

    private fun mergeRowPlatforms(
        raw: List<PlatformLedge>,
        yTolerancePx: Int,
        xGapPx: Int
    ): List<PlatformLedge> {
        if (raw.isEmpty()) return emptyList()
        val sorted = raw.sortedWith(compareBy<PlatformLedge> { it.topY }.thenBy { it.left })
        val merged = mutableListOf<PlatformLedge>()

        for (p in sorted) {
            val matchIdx = merged.indexOfFirst { existing ->
                abs(existing.topY - p.topY) <= yTolerancePx &&
                    p.left <= existing.right + xGapPx &&
                    p.right >= existing.left - xGapPx
            }
            if (matchIdx >= 0) {
                val ex = merged[matchIdx]
                merged[matchIdx] = PlatformLedge(
                    left = minOf(ex.left, p.left),
                    right = maxOf(ex.right, p.right),
                    topY = (ex.topY + p.topY) / 2,
                    label = ex.label.ifEmpty { p.label }
                )
            } else {
                merged.add(p)
            }
        }

        return merged
            .sortedBy { it.topY }
            .take(MAX_PLATFORMS)
    }

    companion object {
        private const val SCAN_DEBOUNCE_MS = 600L
        private const val MAX_DEPTH = 10
        private const val MAX_NODES = 120
        private const val MAX_PLATFORMS = 20

        @Volatile
        var isConnected: Boolean = false
            private set

        private val detectedIconsRef = AtomicReference<List<DetectedAppIcon>>(emptyList())
        private val detectedPlatformsRef = AtomicReference<List<PlatformLedge>>(emptyList())
        private val detectedTopLedgeYRef = AtomicReference<Int?>(null)
        private val activeWindowPackageRef = AtomicReference<String?>(null)

        fun getDetectedIcons(): List<DetectedAppIcon> = detectedIconsRef.get() ?: emptyList()

        fun getDetectedPlatforms(): List<PlatformLedge> = detectedPlatformsRef.get() ?: emptyList()

        fun getDetectedAppTopLedgeY(): Int? = detectedTopLedgeYRef.get()

        fun getActiveWindowPackage(): String? = activeWindowPackageRef.get()

        fun isAccessibilityEnabled(context: Context): Boolean {
            if (isConnected) return true
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            return enabled.contains(context.packageName) &&
                enabled.contains(PetAccessibilityService::class.java.simpleName)
        }
    }
}
