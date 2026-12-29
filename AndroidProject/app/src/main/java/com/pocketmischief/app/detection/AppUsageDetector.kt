package com.pocketmischief.app.detection

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Process
import com.pocketmischief.app.accessibility.ScreenInspectorBridge

data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val icon: Drawable
)

class AppUsageDetector(private val context: Context) {
    private val usageStatsManager: UsageStatsManager? =
        context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager

    private var cachedForegroundPackage: String? = null
    private var lastQueryTimeMs: Long = 0L

    /**
     * Usage access check.
     * - MODE_ALLOWED: granted.
     * - MODE_DEFAULT: fall back to the manifest permission check (some OEM builds keep DEFAULT).
     * - Otherwise: probe queryUsageStats over the last day; a non-empty result proves access.
     */
    private var cachedPermResult = false
    private var cachedPermAtMs = 0L

    /** v1.5.1: permission state cached for 5s (it was re-checked through AppOps on every poll). */
    fun hasUsageStatsPermission(): Boolean {
        val t = android.os.SystemClock.uptimeMillis()
        if (cachedPermAtMs != 0L && t - cachedPermAtMs < 5_000L) return cachedPermResult
        val r = checkUsageStatsPermissionUncached()
        cachedPermResult = r
        cachedPermAtMs = t
        return r
    }

    private fun checkUsageStatsPermissionUncached(): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName
                )
            } else {
                @Suppress("DEPRECATION")
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName
                )
            }
        } catch (_: Exception) {
            AppOpsManager.MODE_ERRORED
        }
        if (mode == AppOpsManager.MODE_ALLOWED) return true
        if (mode == AppOpsManager.MODE_DEFAULT) {
            val granted = context.checkPermission(
                android.Manifest.permission.PACKAGE_USAGE_STATS,
                Process.myPid(),
                Process.myUid()
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) return true
        }
        return probeUsageStatsReadable()
    }

    private fun probeUsageStatsReadable(): Boolean {
        val usm = usageStatsManager ?: return false
        return try {
            val now = System.currentTimeMillis()
            val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - DAY_MS, now)
            !stats.isNullOrEmpty()
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Current foreground package.
     * 1. Usage events (ACTIVITY_RESUMED / MOVE_TO_FOREGROUND), tracking pauses so a package that
     *    left the foreground is not reported as current.
     * 2. If usage access is missing or nothing is known yet, the accessibility active window
     *    (full flavor; always null in play flavor).
     * 3. Long-range queryUsageStats fallback (last 24h, most recently used).
     */
    fun getCurrentForegroundPackage(): String? {
        val usageAllowed = hasUsageStatsPermission()
        if (usageAllowed) {
            queryUsageForeground()
        }

        val a11yPkg = ScreenInspectorBridge.getActiveWindowPackage()
            ?.takeIf { it.isNotBlank() && !isTransientSystemPackage(it) }

        val result = when {
            !usageAllowed -> a11yPkg ?: cachedForegroundPackage
            cachedForegroundPackage != null -> cachedForegroundPackage
            else -> a11yPkg ?: queryMostRecentlyUsed()
        }
        if (!result.isNullOrEmpty() && result != context.packageName) {
            lastExternalForegroundPackage = result
        }
        lastDetectedForegroundPackage = result
        return result
    }

    private fun queryUsageForeground() {
        val usm = usageStatsManager ?: return
        val now = System.currentTimeMillis()
        // v1.5.1: incremental after the first query even if no foreground package was found yet
        // (previously a null cache re-read the full 6h event history on every 1s poll).
        val isColdStart = lastQueryTimeMs == 0L
        val start = if (isColdStart) {
            now - COLD_LOOKBACK_MS
        } else {
            (lastQueryTimeMs - 1_500L).coerceAtLeast(now - COLD_LOOKBACK_MS)
        }
        lastQueryTimeMs = now

        try {
            val events = usm.queryEvents(start, now + 1_000L)
            val event = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val pkg = event.packageName
                if (pkg.isNullOrEmpty()) continue
                val type = event.eventType
                val isResumed = type == UsageEvents.Event.ACTIVITY_RESUMED ||
                    @Suppress("DEPRECATION") (type == UsageEvents.Event.MOVE_TO_FOREGROUND)
                if (isResumed) {
                    cachedForegroundPackage = pkg
                }
            }
        } catch (_: Exception) {
            // Ignore transient security/system errors
        }
    }

    private fun queryMostRecentlyUsed(): String? {
        val usm = usageStatsManager ?: return null
        return try {
            val now = System.currentTimeMillis()
            val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, now - DAY_MS, now)
            val recent = stats
                ?.filter { !it.packageName.isNullOrEmpty() && it.lastTimeUsed > 0L }
                ?.maxByOrNull { it.lastTimeUsed }
            recent?.packageName?.also { cachedForegroundPackage = it }
        } catch (_: Exception) {
            null
        }
    }

    private fun isTransientSystemPackage(pkg: String): Boolean {
        if (pkg == "com.android.systemui") return true
        if (pkg.contains("inputmethod", ignoreCase = true)) return true
        return false
    }

    fun resetCache() {
        cachedForegroundPackage = null
        lastQueryTimeMs = 0L
    }

    fun isChatApp(packageName: String?): Boolean {
        if (packageName.isNullOrEmpty()) return false
        return CHAT_PACKAGES.contains(packageName)
    }

    companion object {
        private const val COLD_LOOKBACK_MS = 6 * 60 * 60_000L
        private const val DAY_MS = 24 * 60 * 60_000L

        /** Last package returned by any detector instance in this process (for the settings screen). */
        @Volatile
        var lastDetectedForegroundPackage: String? = null

        /** Last detected package other than Pocket Mischief itself. */
        @Volatile
        var lastExternalForegroundPackage: String? = null

        val CHAT_PACKAGES = setOf(
            "com.kakao.talk",
            "com.instagram.android",
            "com.discord",
            "org.telegram.messenger",
            "com.whatsapp",
            "com.samsung.android.messaging",
            "com.google.android.apps.messaging",
            "com.Slack",
            "jp.naver.line.android"
        )
        /** v1.5.1: package -> label without decoding app icons (cheap, for accessibility label matching). */
        fun getInstalledLauncherLabels(context: Context): List<InstalledAppInfo> {
            val pm = context.packageManager
            val intent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val resolved = pm.queryIntentActivities(intent, 0)
            val seen = HashSet<String>()
            val list = mutableListOf<InstalledAppInfo>()
            val placeholder = android.graphics.drawable.ColorDrawable(0)
            for (info in resolved) {
                val pkg = info.activityInfo?.packageName ?: continue
                if (pkg == context.packageName) continue
                if (!seen.add(pkg)) continue
                val label = info.loadLabel(pm)?.toString() ?: pkg
                list.add(InstalledAppInfo(pkg, label, placeholder))
            }
            return list
        }

        fun getInstalledLauncherApps(context: Context): List<InstalledAppInfo> {
            val pm = context.packageManager
            val intent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val resolved = pm.queryIntentActivities(intent, 0)
            val seen = HashSet<String>()
            val list = mutableListOf<InstalledAppInfo>()
            for (info in resolved) {
                val pkg = info.activityInfo?.packageName ?: continue
                if (pkg == context.packageName) continue
                if (!seen.add(pkg)) continue
                val label = info.loadLabel(pm)?.toString() ?: pkg
                val icon = info.loadIcon(pm)
                list.add(InstalledAppInfo(pkg, label, icon))
            }
            return list.sortedBy { it.label.lowercase() }
        }
    }
}
