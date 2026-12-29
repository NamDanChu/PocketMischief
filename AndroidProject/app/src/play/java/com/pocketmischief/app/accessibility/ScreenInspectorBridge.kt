package com.pocketmischief.app.accessibility

import android.content.Context

/**
 * Google Play compliant no-op ScreenInspectorBridge (zero AccessibilityService code).
 */
object ScreenInspectorBridge {
    fun getDetectedIcons(): List<DetectedAppIcon> = emptyList()
    fun getDetectedPlatforms(): List<PlatformLedge> = emptyList()
    fun getDetectedAppTopLedgeY(): Int? = null
    fun getActiveWindowPackage(): String? = null
    fun setOverlayActive(active: Boolean) = Unit
    fun isAccessibilityEnabled(context: Context): Boolean = false
}
