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

data class DetectedAppIcon(
    val label: String,
    val packageName: String,
    val bounds: Rect
)

/**
 * Optional AccessibilityService used ONLY for:
 * 1) Detecting real visible app icon bounds on screen so the cat can grab, throw,
 *    and temporarily block clicks on that icon spot.
 * 2) Detecting the active app's top toolbar/header ledge Y coordinate so the cat
 *    can climb the wall and walk/loaf along the top of the running app.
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
        val maxHeaderTopPx = (160f * density).toInt()
        val minHeaderHeightPx = (32f * density).toInt()
        val maxHeaderHeightPx = (128f * density).toInt()

        val foundIcons = mutableListOf<DetectedAppIcon>()
        val seenIconKeys = HashSet<String>()
        var bestTopLedgeY: Int? = null
        var visited = 0

        fun traverse(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 14 || visited > 260) return
            visited++

            val rect = Rect()
            node.getBoundsInScreen(rect)
            val w = rect.width()
            val h = rect.height()
            val onScreen = rect.left >= -8 && rect.top >= 0 && rect.right <= screenW + 8 && rect.bottom <= screenH + 8

            if (onScreen && w > 0 && h > 0) {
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
                            }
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
                    } else if (bestTopLedgeY == null && depth <= 5) {
                        bestTopLedgeY = rect.bottom
                    }
                }
            }

            val childCount = node.childCount
            for (i in 0 until childCount) {
                if (visited > 260) break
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

        detectedIconsRef.set(foundIcons)
        detectedTopLedgeYRef.set(bestTopLedgeY)
    }

    companion object {
        private const val SCAN_THROTTLE_MS = 350L

        @Volatile
        var isConnected: Boolean = false
            private set

        private val detectedIconsRef = AtomicReference<List<DetectedAppIcon>>(emptyList())
        private val detectedTopLedgeYRef = AtomicReference<Int?>(null)
        private val activeWindowPackageRef = AtomicReference<String?>(null)

        fun getDetectedIcons(): List<DetectedAppIcon> = detectedIconsRef.get() ?: emptyList()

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
