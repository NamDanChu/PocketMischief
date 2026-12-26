package com.pocketmischief.app.detection

import android.os.SystemClock

/**
 * Lightweight typing signal shared between the full-flavor accessibility service
 * and the overlay service. Never stores typed text — only a timestamp.
 */
object TypingPulse {
    @Volatile
    var lastPulseUptimeMs: Long = 0L
        private set

    @Volatile
    var lastPackage: String? = null
        private set

    private var lastAcceptedMs: Long = 0L

    fun pulse(packageName: String?) {
        val now = SystemClock.uptimeMillis()
        if (now - lastAcceptedMs < 350L) return
        lastAcceptedMs = now
        lastPulseUptimeMs = now
        lastPackage = packageName
    }

    fun isRecent(windowMs: Long = 2500L): Boolean {
        val last = lastPulseUptimeMs
        if (last == 0L) return false
        return SystemClock.uptimeMillis() - last <= windowMs
    }
}
