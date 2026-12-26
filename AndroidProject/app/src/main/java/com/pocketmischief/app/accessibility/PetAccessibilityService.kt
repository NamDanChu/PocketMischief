package com.pocketmischief.app.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Rect
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.pocketmischief.app.detection.AppUsageDetector
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

data class DetectedAppIcon(
    val label: String,
    val packageName: String,
    val bounds: Rect
)

data class PlatformLedge(
    val left: Int,
    val right: Int,
    val topY: Int,
    val label: String = ""
)

/**
 * Optional AccessibilityService used ONLY for:
 * 1) Detecting real visible app icon bounds on screen (real icon throw + temporary click-block).
 * 2) Detecting the active app's top toolbar/header ledge Y coordinate (wall-climb target).
 * 3) Detecting standable horizontal UI platforms (organized app icon rows, widgets, folders,
 *    in-app cards & headers) so the cat can stand, walk, and land on them under 2D gravity!
 */
class PetAccessibilityService : AccessibilityService() {

    private var lastScanMs = 0L
    private var launcherLabelToPkg: Map<String, String> = emptyMap()
    private var lastLauncherRefreshMs = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        isConnected = true
        refreshLauncherMap()
        scanCurrentWindow()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val now = SystemClock.uptimeMillis()
        if (now - lastScanMs < SCAN_THROTTLE_MS) return
        lastScanMs = now

        if (now - lastLauncherRefreshMs > 60_000L || launcherLabelToPkg.isEmpty()) {
            refreshLauncherMap()
        }
        scanCurrentWindow()
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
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

        val isLauncher = pkg?.lowercase()?.let {
            it.contains("launcher") || it.contains("home") || it.contains("trebuchet")
        } ?: false

        fun traverse(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 14 || visited > 280) return
            visited++

            val rect = Rect()
            node.getBoundsInScreen(rect)
            val w = rect.width()
            val h = rect.height()
            val onScreen = rect.left >= -8 && rect.top >= 0 && rect.right <= screenW + 8 && rect.bottom <= screenH + 8

            if (onScreen && w > 0 && h > 0) {
                var matchedIcon = false
                // 1) Detect clickable launcher app icons
                if (w in minIconPx..maxIconPx && h in minIconPx..maxIconPx && (node.isClickable || node.parent?.isClickable == true)) {
                    val candidates = listOfNotNull(
                        node.text?.toString()?.trim(),
                        node.contentDescription?.toString()?.trim()
                    )
                    for (rawLabel in candidates) {
                        val lower = rawLabel.lowercase()
                        val matchedPkg = launcherLabelToPkg[lower]
                            ?: launcherLabelToPkg.entries.firstOrNull { (k, _) ->
                                k.length >= 2 && (lower == k || lower.startsWith("$k,") || lower.startsWith("$k "))
                            }?.value
                        if (matchedPkg != null) {
                            val dedupKey = "$matchedPkg:${rect.left / 20}:${rect.top / 20}"
                            if (seenIconKeys.add(dedupKey)) {
                                foundIcons.add(DetectedAppIcon(rawLabel, matchedPkg, Rect(rect)))
                                if (rect.top in minPlatformTopPx..maxPlatformTopPx) {
                                    rawPlatforms.add(PlatformLedge(rect.left, rect.right, rect.top, rawLabel))
                                }
                            }
                            matchedIcon = true
                            break
                        }
                    }
                }

                // 2) Detect active app's top toolbar / app bar / header ledge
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
                    rect.top in statusBarApproxPx..maxHeaderTopPx &&
                    h in minHeaderHeightPx..maxHeaderHeightPx
                ) {
                    if (isHeaderHint) {
                        val candidateY = rect.bottom
                        if (bestTopLedgeY == null || candidateY < bestTopLedgeY!!) {
                            bestTopLedgeY = candidateY
                        }
                        if (rect.bottom in minPlatformTopPx..maxPlatformTopPx) {
                            rawPlatforms.add(PlatformLedge(rect.left, rect.right, rect.bottom, "toolbar"))
                        }
                    } else if (bestTopLedgeY == null && depth <= 5) {
                        bestTopLedgeY = rect.bottom
                    }
                }

                // 3) Collect standable UI platforms (folders, widgets on home; cards/containers inside apps)
                if (!matchedIcon &&
                    rect.top in minPlatformTopPx..maxPlatformTopPx &&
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
                                left = rect.left.coerceAtLeast(0),
                                right = rect.right.coerceAtMost(screenW),
                                topY = rect.top,
                                label = node.text?.toString()?.take(16).orEmpty()
                            )
                        )
                    }
                }
            }

            val childCount = node.childCount
            for (i in 0 until childCount) {
                if (visited > 280) break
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
                    val winBounds = Rect()
                    appWin.getBoundsInScreen(winBounds)
                    if (winBounds.top >= statusBarApproxPx) {
                        bestTopLedgeY = winBounds.top + (52f * density).toInt()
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

    /**
     * Merges adjacent/overlapping ledges on the same visual row so an organized row of
     * home-screen app icons behaves like a smooth continuous shelf the cat can walk across.
     */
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
        private const val SCAN_THROTTLE_MS = 350L
        private const val MAX_PLATFORMS = 24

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
