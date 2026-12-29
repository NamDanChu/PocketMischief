package com.pocketmischief.app.service

import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import com.pocketmischief.app.MainActivity
import com.pocketmischief.app.settings.PetSettings

class PetQuickSettingsTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTileState()
    }

    override fun onClick() {
        super.onClick()
        val settings = PetSettings(this)
        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pi = android.app.PendingIntent.getActivity(
                    this, 201, intent,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
            return
        }

        if (settings.serviceEnabled) {
            val toggleIntent = Intent(this, PetOverlayService::class.java).apply {
                action = PetOverlayService.ACTION_TOGGLE_PAUSE
            }
            ContextCompat.startForegroundService(this, toggleIntent)
        } else {
            val startIntent = Intent(this, PetOverlayService::class.java)
            ContextCompat.startForegroundService(this, startIntent)
        }
        refreshTileState()
    }

    private fun refreshTileState() {
        val tile = qsTile ?: return
        val settings = PetSettings(this)
        val running = settings.serviceEnabled
        val paused = settings.servicePaused
        tile.label = "Pocket Mischief"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                !running -> "꺼짐"
                paused -> "일시정지"
                else -> "실행 중"
            }
        }
        tile.state = when {
            !running -> Tile.STATE_INACTIVE
            paused -> Tile.STATE_INACTIVE
            else -> Tile.STATE_ACTIVE
        }
        tile.updateTile()
    }
}
