package com.pocketmischief.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import androidx.core.app.NotificationCompat
import com.pocketmischief.app.MainActivity
import com.pocketmischief.app.R
import com.pocketmischief.app.character.AnimationPlayer
import com.pocketmischief.app.character.CharacterController
import com.pocketmischief.app.character.Layer2EffectType
import com.pocketmischief.app.detection.AppUsageDetector
import com.pocketmischief.app.overlay.OverlayManager
import com.pocketmischief.app.overlay.PetOverlayView
import com.pocketmischief.app.settings.PetSettings

/**
 * v0.4.0 Complete 2-Layer Overlay Foreground Service:
 * - Android 14/15+ specialUse Foreground Service + Pause/Resume & Stop notification actions
 * - Layer-1 PetOverlayView + Layer-2 temporary fullscreen EffectOverlayView
 * - Bottom-up Bite-Open effect triggered when entering a selected target app (and via preview)
 * - ACTION_SCREEN_OFF/ON battery optimization & Galaxy Z Fold cover display adaptation
 */
class PetOverlayService : Service() {

    private lateinit var settings: PetSettings
    private lateinit var player: AnimationPlayer
    private lateinit var overlayManager: OverlayManager
    private lateinit var controller: CharacterController
    private lateinit var usageDetector: AppUsageDetector
    private var displayManager: DisplayManager? = null
    private var petView: PetOverlayView? = null

    private val handler = Handler(Looper.getMainLooper())
    private var isPaused = false
    private var isScreenOn = true
    private var hiddenByFoldCover = false
    private var visibleForCurrentApp = false
    private var loadedCharacterId: String = ""
    private var lastTriggeredAllowedPackage: String? = null

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenOn = false
                    overlayManager.removeLayer2Effect()
                    stopLoops()
                }
                Intent.ACTION_SCREEN_ON -> {
                    isScreenOn = true
                    refreshFoldDisplayState()
                    evaluateAppVisibility()
                    startLoopsIfNeeded()
                }
            }
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = refreshFoldDisplayState()
        override fun onDisplayRemoved(displayId: Int) = refreshFoldDisplayState()
        override fun onDisplayChanged(displayId: Int) = refreshFoldDisplayState()
    }

    private val frameRunnable = object : Runnable {
        override fun run() {
            if (!shouldRunAnimLoop()) return
            val delay = player.frameDelayMs()
            controller.onTick(delay)
            val finishedNonLoop = player.advanceFrame()
            if (finishedNonLoop) {
                controller.onAnimationFinished()
            }
            petView?.invalidate()
            handler.postDelayed(this, player.frameDelayMs())
        }
    }

    private val usagePollRunnable = object : Runnable {
        override fun run() {
            if (!isScreenOn || isPaused) return
            evaluateAppVisibility()
            handler.postDelayed(this, USAGE_POLL_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        settings = PetSettings(this)
        player = AnimationPlayer(this)
        overlayManager = OverlayManager(this)
        usageDetector = AppUsageDetector(this)

        createNotificationChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notification)
        }

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        loadedCharacterId = settings.selectedCharacterId
        player.loadCharacter(loadedCharacterId)

        controller = CharacterController(
            onStateChanged = { _, animName, flipX ->
                player.flipHorizontal = flipX
                player.setAnimation(animName)
                petView?.invalidate()
            },
            onMoveDelta = { dx, dy -> overlayManager.movePetBy(dx, dy) },
            onTriggerLayer2Effect = { effect ->
                if (!isPaused && isScreenOn && !hiddenByFoldCover) {
                    overlayManager.showLayer2Effect(effect, player.getAnimationFrames("bite"))
                }
            }
        )
        applyControllerSettings()

        val view = PetOverlayView(
            context = this,
            player = player,
            onDragStart = { controller.onDragStart() },
            onDragMove = { dx, dy -> overlayManager.movePetBy(dx, dy) },
            onDragEnd = { controller.onDragEnd() },
            onTap = { controller.onTap() }
        )
        petView = view
        overlayManager.attachPet(view)

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        registerReceiver(screenReceiver, filter)

        displayManager = getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        displayManager?.registerDisplayListener(displayListener, handler)

        settings.serviceEnabled = true
        updateNotification()
        refreshFoldDisplayState()
        evaluateAppVisibility()
        startLoopsIfNeeded()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        refreshFoldDisplayState()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE_PAUSE -> {
                isPaused = !isPaused
                if (isPaused) overlayManager.removeLayer2Effect()
                updateNotification()
                applyVisibilityAndLoops()
            }
            ACTION_STOP -> {
                settings.serviceEnabled = false
                stopSelf()
            }
            ACTION_SETTINGS_UPDATED -> {
                reloadSettings()
            }
            ACTION_PREVIEW_EFFECT -> {
                val typeName = intent.getStringExtra(EXTRA_EFFECT_TYPE)
                val effectType = runCatching {
                    Layer2EffectType.valueOf(typeName ?: Layer2EffectType.BITE_OPEN.name)
                }.getOrDefault(Layer2EffectType.BITE_OPEN)
                overlayManager.showLayer2Effect(effectType, player.getAnimationFrames("bite"))
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        stopLoops()
        runCatching { unregisterReceiver(screenReceiver) }
        displayManager?.unregisterDisplayListener(displayListener)
        overlayManager.detachPet()
        player.releaseBitmaps()
        settings.serviceEnabled = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun reloadSettings() {
        val newChar = settings.selectedCharacterId
        if (newChar != loadedCharacterId) {
            loadedCharacterId = newChar
            player.loadCharacter(loadedCharacterId)
            petView?.invalidate()
            updateNotification()
        }
        applyControllerSettings()
        refreshFoldDisplayState()
        evaluateAppVisibility()
        applyVisibilityAndLoops()
    }

    private fun applyControllerSettings() {
        controller.intensity = settings.mischiefIntensity
        controller.throwIconEnabled = settings.throwIconEnabled
        controller.peekBubbleEnabled = settings.peekBubbleEnabled
        controller.loafEnabled = settings.loafEnabled
    }

    private fun evaluateAppVisibility() {
        val hasUsagePerm = usageDetector.hasUsageStatsPermission()
        if (hasUsagePerm) {
            val allowed = settings.allowedAppPackages
            if (allowed.isEmpty()) {
                visibleForCurrentApp = false
                lastTriggeredAllowedPackage = null
            } else {
                val fg = usageDetector.getCurrentForegroundPackage()
                val isAllowed = fg != null && fg != packageName && allowed.contains(fg)
                visibleForCurrentApp = isAllowed
                if (isAllowed && fg != lastTriggeredAllowedPackage) {
                    lastTriggeredAllowedPackage = fg
                    if (settings.biteOpenEffectEnabled && !isPaused && isScreenOn && !hiddenByFoldCover) {
                        overlayManager.showLayer2Effect(
                            Layer2EffectType.BITE_OPEN,
                            player.getAnimationFrames("bite")
                        )
                    }
                } else if (!isAllowed) {
                    lastTriggeredAllowedPackage = null
                }
            }
        } else {
            visibleForCurrentApp = settings.allowWithoutUsagePermission
            lastTriggeredAllowedPackage = null
        }
        applyVisibilityAndLoops()
    }

    private fun refreshFoldDisplayState() {
        overlayManager.onDisplayMetricsChanged()
        val isCover = overlayManager.isNarrowFoldCoverDisplay()
        hiddenByFoldCover = isCover && !settings.showOnFoldCoverScreen
        applyVisibilityAndLoops()
    }

    private fun shouldShowPet(): Boolean =
        !isPaused && !hiddenByFoldCover && visibleForCurrentApp

    private fun shouldRunAnimLoop(): Boolean =
        isScreenOn && shouldShowPet()

    private fun applyVisibilityAndLoops() {
        overlayManager.setPetVisible(shouldShowPet())
        startLoopsIfNeeded()
    }

    private fun startLoopsIfNeeded() {
        handler.removeCallbacks(frameRunnable)
        handler.removeCallbacks(usagePollRunnable)
        if (!isScreenOn || isPaused) return
        if (shouldRunAnimLoop()) {
            handler.post(frameRunnable)
        }
        handler.postDelayed(usagePollRunnable, USAGE_POLL_INTERVAL_MS)
    }

    private fun stopLoops() {
        handler.removeCallbacks(frameRunnable)
        handler.removeCallbacks(usagePollRunnable)
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notif_channel_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val pauseIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, PetOverlayService::class.java).apply { action = ACTION_TOGGLE_PAUSE },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, PetOverlayService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val title = if (isPaused) getString(R.string.notif_title_paused) else getString(R.string.notif_title_running)
        val toggleLabel = if (isPaused) getString(R.string.notif_action_resume) else getString(R.string.notif_action_pause)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_pet_notif)
            .setContentTitle(title)
            .setContentText(player.metadata?.displayName ?: "치즈냥 모모")
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, toggleLabel, pauseIntent)
            .addAction(0, getString(R.string.notif_action_stop), stopIntent)
            .build()
    }

    private fun updateNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIF_ID, buildNotification())
    }

    companion object {
        private const val CHANNEL_ID = "pocket_mischief_overlay"
        private const val NOTIF_ID = 1001
        private const val USAGE_POLL_INTERVAL_MS = 1000L
        const val ACTION_TOGGLE_PAUSE = "com.pocketmischief.app.ACTION_TOGGLE_PAUSE"
        const val ACTION_STOP = "com.pocketmischief.app.ACTION_STOP"
        const val ACTION_SETTINGS_UPDATED = "com.pocketmischief.app.ACTION_SETTINGS_UPDATED"
        const val ACTION_PREVIEW_EFFECT = "com.pocketmischief.app.ACTION_PREVIEW_EFFECT"
        const val EXTRA_EFFECT_TYPE = "extra_effect_type"
    }
}
