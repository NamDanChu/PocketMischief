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
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Point
import android.graphics.drawable.Drawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import androidx.core.app.NotificationCompat
import com.pocketmischief.app.MainActivity
import com.pocketmischief.app.R
import com.pocketmischief.app.accessibility.PetAccessibilityService
import com.pocketmischief.app.character.AnimationPlayer
import com.pocketmischief.app.character.CharacterController
import com.pocketmischief.app.character.Layer2EffectType
import com.pocketmischief.app.detection.AppUsageDetector
import com.pocketmischief.app.overlay.OverlayManager
import com.pocketmischief.app.overlay.PetOverlayView
import com.pocketmischief.app.settings.PetSettings
import kotlin.random.Random

/**
 * v1.1.0 Foreground Service:
 * 1) Decoupled alwaysShowMode (shows on Home + Pocket Mischief + all apps even when UsageStats is granted)
 * 2) Galaxy Z Flip secondary cover display (Flex Window) + Z Fold narrow cover display support
 * 3) Real app icon recognition, throw, 6s temporary click-block, and return animation via AccessibilityService
 * 4) YouTube Music-style clean shutdown when swiped away from Recent Apps (stopWithTask + START_NOT_STICKY + onTaskRemoved)
 * 5) Wall-climbing & riding on the detected active app top toolbar/edge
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
    private var visibleForCurrentApp = true
    private var loadedCharacterId: String = ""
    private var lastTriggeredAllowedPackage: String? = null

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenOn = false
                    overlayManager.removeLayer2Effect()
                    overlayManager.removeIconBlocker()
                    stopLoops()
                    // Z Flip closed -> main screen turns off while secondary cover display turns on
                    syncCoverDisplay()
                    startLoopsIfNeeded()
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
            overlayManager.invalidateCoverPet()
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
            onStateChanged = { _, animName, flipX, rotationDeg ->
                player.flipHorizontal = flipX
                player.rotationDegrees = rotationDeg
                player.setAnimation(animName)
                petView?.invalidate()
                overlayManager.invalidateCoverPet()
            },
            onMoveDelta = { dx, dy -> overlayManager.movePetBy(dx, dy) },
            getPetTopY = { overlayManager.getPetTopY() },
            getTargetTopBarPetY = { computeTopBarPetY() },
            onTriggerLayer2Effect = { effect ->
                if (!isPaused && isScreenOn && !hiddenByFoldCover) {
                    if (effect == Layer2EffectType.THROW_ICON) {
                        triggerRealIconThrow()
                    } else {
                        overlayManager.showLayer2Effect(effect, player.getAnimationFrames("bite"))
                    }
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
                if (isPaused) {
                    overlayManager.removeLayer2Effect()
                    overlayManager.removeIconBlocker()
                    overlayManager.detachCoverPet()
                } else {
                    syncCoverDisplay()
                }
                updateNotification()
                applyVisibilityAndLoops()
            }
            ACTION_STOP -> {
                shutdownCompletely()
            }
            ACTION_SETTINGS_UPDATED -> {
                reloadSettings()
            }
            ACTION_PREVIEW_EFFECT -> {
                val typeName = intent.getStringExtra(EXTRA_EFFECT_TYPE)
                val effectType = runCatching {
                    Layer2EffectType.valueOf(typeName ?: Layer2EffectType.BITE_OPEN.name)
                }.getOrDefault(Layer2EffectType.BITE_OPEN)
                if (effectType == Layer2EffectType.THROW_ICON) {
                    triggerRealIconThrow()
                } else {
                    overlayManager.showLayer2Effect(effectType, player.getAnimationFrames("bite"))
                }
            }
            ACTION_PREVIEW_WALL_CLIMB -> {
                if (isPaused) {
                    isPaused = false
                    updateNotification()
                }
                visibleForCurrentApp = true
                applyVisibilityAndLoops()
                controller.triggerWallClimb()
            }
        }
        // START_NOT_STICKY so Android does not resurrect the service after task removal
        return START_NOT_STICKY
    }

    /**
     * YouTube Music-style clean shutdown when user swipes the app away from Recent Apps.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        shutdownCompletely()
        super.onTaskRemoved(rootIntent)
    }

    private fun shutdownCompletely() {
        stopLoops()
        overlayManager.detachPet()
        settings.serviceEnabled = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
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
            overlayManager.invalidateCoverPet()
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
        controller.wallClimbEnabled = settings.wallClimbEnabled
    }

    /**
     * Fixed visibility evaluation:
     * - alwaysShowMode == true -> ALWAYS visible on every screen (Home, Pocket Mischief, all apps)
     * - alwaysShowMode == false -> visible ONLY when PACKAGE_USAGE_STATS is granted AND
     *   allowedAppPackages contains the current foreground package.
     */
    private fun evaluateAppVisibility() {
        val hasUsagePerm = usageDetector.hasUsageStatsPermission()
        val fg = if (hasUsagePerm) usageDetector.getCurrentForegroundPackage() else null

        if (settings.alwaysShowMode) {
            visibleForCurrentApp = true
            // Still trigger Bite-Open when entering a selected target app if UsageStats is granted
            if (hasUsagePerm && fg != null && fg != packageName && settings.allowedAppPackages.contains(fg)) {
                if (fg != lastTriggeredAllowedPackage) {
                    lastTriggeredAllowedPackage = fg
                    if (settings.biteOpenEffectEnabled && !isPaused && isScreenOn && !hiddenByFoldCover) {
                        overlayManager.showLayer2Effect(
                            Layer2EffectType.BITE_OPEN,
                            player.getAnimationFrames("bite")
                        )
                    }
                }
            } else {
                lastTriggeredAllowedPackage = null
            }
        } else {
            val allowed = settings.allowedAppPackages
            if (!hasUsagePerm || allowed.isEmpty()) {
                visibleForCurrentApp = false
                lastTriggeredAllowedPackage = null
            } else {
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
        }
        applyVisibilityAndLoops()
    }

    /**
     * Computes the Y coordinate for the pet's top-left corner so its paws ride right on top
     * of the active app's detected top toolbar/header bar (or status bar bottom as fallback).
     */
    private fun computeTopBarPetY(): Int {
        val bounds = overlayManager.getSafeBounds()
        val petH = overlayManager.petSizePx
        val detectedLedge = PetAccessibilityService.getDetectedAppTopLedgeY()
        val ledgeY = detectedLedge ?: bounds.top
        val feetOverlap = (12f * resources.displayMetrics.density).toInt()
        return (ledgeY - petH + feetOverlap).coerceIn(bounds.top, (bounds.bottom - petH).coerceAtLeast(bounds.top))
    }

    /**
     * Recognizes a real visible app icon on screen via PetAccessibilityService,
     * moves the cat near it, throws the real icon bitmap, blocks clicks on that exact spot
     * for 6 seconds, and animates the icon flying back when the timer expires.
     */
    private fun triggerRealIconThrow() {
        val icons = PetAccessibilityService.getDetectedIcons()
        if (icons.isNotEmpty()) {
            val target = icons[Random.nextInt(icons.size)]
            val iconBmp = loadAppIconBitmap(target.packageName)
            val origin = Point(target.bounds.centerX(), target.bounds.centerY())

            overlayManager.movePetNear(origin.x, origin.y)
            overlayManager.showIconBlocker(
                iconBounds = target.bounds,
                appLabel = target.label,
                durationMs = ICON_BLOCK_DURATION_MS,
                onExpired = {
                    if (!isPaused && isScreenOn) {
                        overlayManager.showLayer2Effect(
                            type = Layer2EffectType.RETURN_ICON,
                            biteFrames = emptyList(),
                            originOverride = origin,
                            iconBitmap = iconBmp,
                            iconLabel = target.label
                        )
                    }
                }
            )
            overlayManager.showLayer2Effect(
                type = Layer2EffectType.THROW_ICON,
                biteFrames = emptyList(),
                originOverride = origin,
                iconBitmap = iconBmp,
                iconLabel = target.label
            )
        } else {
            // Fallback when AccessibilityService is off or no home-screen icon is visible
            overlayManager.showLayer2Effect(
                type = Layer2EffectType.THROW_ICON,
                biteFrames = emptyList()
            )
        }
    }

    private fun loadAppIconBitmap(pkg: String): Bitmap? {
        return runCatching {
            val drawable: Drawable = packageManager.getApplicationIcon(pkg)
            val size = (64f * resources.displayMetrics.density).toInt().coerceAtLeast(96)
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            drawable.setBounds(0, 0, size, size)
            drawable.draw(canvas)
            bmp
        }.getOrNull()
    }

    private fun refreshFoldDisplayState() {
        overlayManager.onDisplayMetricsChanged()
        val isCover = overlayManager.isNarrowFoldCoverDisplay()
        hiddenByFoldCover = isCover && !settings.showOnFoldCoverScreen
        syncCoverDisplay()
        applyVisibilityAndLoops()
    }

    private fun syncCoverDisplay() {
        overlayManager.syncSecondaryCoverDisplay(
            enabled = settings.showOnFoldCoverScreen && !isPaused,
            player = player,
            onTap = { controller.onTap() }
        )
    }

    private fun shouldShowPet(): Boolean =
        !isPaused && !hiddenByFoldCover && visibleForCurrentApp

    private fun shouldRunAnimLoop(): Boolean =
        !isPaused && ((isScreenOn && shouldShowPet()) || overlayManager.hasActiveCoverOverlay())

    private fun applyVisibilityAndLoops() {
        overlayManager.setPetVisible(shouldShowPet())
        startLoopsIfNeeded()
    }

    private fun startLoopsIfNeeded() {
        handler.removeCallbacks(frameRunnable)
        handler.removeCallbacks(usagePollRunnable)
        if (isPaused) return
        if (shouldRunAnimLoop()) {
            handler.post(frameRunnable)
        }
        if (isScreenOn) {
            handler.postDelayed(usagePollRunnable, USAGE_POLL_INTERVAL_MS)
        }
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
        private const val ICON_BLOCK_DURATION_MS = 6000L
        const val ACTION_TOGGLE_PAUSE = "com.pocketmischief.app.ACTION_TOGGLE_PAUSE"
        const val ACTION_STOP = "com.pocketmischief.app.ACTION_STOP"
        const val ACTION_SETTINGS_UPDATED = "com.pocketmischief.app.ACTION_SETTINGS_UPDATED"
        const val ACTION_PREVIEW_EFFECT = "com.pocketmischief.app.ACTION_PREVIEW_EFFECT"
        const val ACTION_PREVIEW_WALL_CLIMB = "com.pocketmischief.app.ACTION_PREVIEW_WALL_CLIMB"
        const val EXTRA_EFFECT_TYPE = "extra_effect_type"
    }
}
