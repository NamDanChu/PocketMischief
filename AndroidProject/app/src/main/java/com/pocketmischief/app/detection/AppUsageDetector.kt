package com.pocketmischief.app.detection

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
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

    fun hasUsageStatsPermission(): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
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
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /**
     * Queries UsageEvents with a 5-minute cold-start lookback and falls back to
     * queryUsageStats(INTERVAL_DAILY) sorted by lastTimeUsed so the current foreground
     * package is detected immediately instead of returning null.
     */
    fun getCurrentForegroundPackage(): String? {
        if (!hasUsageStatsPermission()) {
            return ScreenInspectorBridge.getActiveWindowPackage()
        }
        val usm = usageStatsManager ?: return cachedForegroundPackage

        val now = System.currentTimeMillis()
        val isColdStart = (cachedForegroundPackage == null || lastQueryTimeMs == 0L)
        val start = if (isColdStart) {
            now - 300_000L
        } else {
            (lastQueryTimeMs - 1_500L).coerceAtLeast(now - 300_000L)
        }
        lastQueryTimeMs = now

        try {
            val events = usm.queryEvents(start, now)
            val event = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val isResumed = event.eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                    @Suppress("DEPRECATION") (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND)
                if (isResumed && !event.packageName.isNullOrEmpty()) {
                    cachedForegroundPackage = event.packageName
                }
            }

            // Cold-start fallback: if no ACTIVITY_RESUMED in the last 5 minutes, use queryUsageStats
            if (cachedForegroundPackage == null) {
                val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 300_000L, now)
                val recent = stats?.maxByOrNull { it.lastTimeUsed }
                if (recent != null && !recent.packageName.isNullOrEmpty() && recent.lastTimeUsed > 0L) {
                    cachedForegroundPackage = recent.packageName
                }
            }
        } catch (_: Exception) {
            // Ignore transient security/system errors
        }

        return cachedForegroundPackage ?: ScreenInspectorBridge.getActiveWindowPackage()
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
