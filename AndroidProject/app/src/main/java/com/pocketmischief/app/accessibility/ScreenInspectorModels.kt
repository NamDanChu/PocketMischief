package com.pocketmischief.app.accessibility

import android.graphics.Rect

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
