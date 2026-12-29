package com.pocketmischief.app.accessibility

import android.content.Context

/**
 * Full-flavor ScreenInspectorBridge delegating to PetAccessibilityService.
 */
object ScreenInspectorBridge {
    fun getDetectedIcons(): List<DetectedAppIcon> = PetAccessibilityService.getDetectedIcons()
    fun getDetectedPlatforms(): List<PlatformLedge> = PetAccessibilityService.getDetectedPlatforms()
    fun getDetectedAppTopLedgeY(): Int? = PetAccessibilityService.getDetectedAppTopLedgeY()
    fun getActiveWindowPackage(): String? = PetAccessibilityService.getActiveWindowPackage()
    fun setOverlayActive(active: Boolean) { PetAccessibilityService.overlayActive = active }
    fun isAccessibilityEnabled(context: Context): Boolean = PetAccessibilityService.isAccessibilityEnabled(context)
}
