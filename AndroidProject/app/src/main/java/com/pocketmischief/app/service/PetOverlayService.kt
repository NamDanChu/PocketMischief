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
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Display
import android.view.Surface
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.pocketmischief.app.MainActivity
import com.pocketmischief.app.R
import com.pocketmischief.app.accessibility.ScreenInspectorBridge
import com.pocketmischief.app.character.AnimationPlayer
import com.pocketmischief.app.character.CharacterController
import com.pocketmischief.app.character.Layer2EffectType
import com.pocketmischief.app.character.PetState
import com.pocketmischief.app.detection.AppUsageDetector
import com.pocketmischief.app.detection.KeyboardVisibilityDetector
import com.pocketmischief.app.detection.TypingPulse
import android.content.ComponentName
import android.service.quicksettings.TileService
import com.pocketmischief.app.character.CharacterRegistry
import com.pocketmischief.app.economy.ChuruWallet
import com.pocketmischief.app.overlay.EdgePanelController
import com.pocketmischief.app.overlay.OverlayManager
import com.pocketmischief.app.widget.PetHomeWidgetProvider
import com.pocketmischief.app.overlay.PetOverlayView
import com.pocketmischief.app.physics.PetPhysicsEngine
import com.pocketmischief.app.settings.MischiefIntensity
import com.pocketmischief.app.settings.PetSettings
import kotlin.math.abs
import kotlin.random.Random

/**
 * v1.5.0 Foreground Service:
 * - Flat-on-Table Mode: stops erratic spinning when lying flat and hops/walks across app icons
 * - Galaxy Z Flip Cover Screen Support: dynamically rebinds to active cover display or resized DEFAULT_DISPLAY
 * - Uniform Sprite Sizing: dynamically sizes overlay window per animation at consistent physical scale
 */
class PetOverlayService : Service(), SensorEventListener {

    private lateinit var settings: PetSettings
    private lateinit var wallet: ChuruWallet
    private lateinit var edgePanelController: EdgePanelController
    private var pendingActiveMs: Long = 0L
    private var lastActiveTickMs: Long = 0L
    private var lastAttachedDisplayId: Int = Display.DEFAULT_DISPLAY
    private lateinit var player: AnimationPlayer
    private lateinit var overlayManager: OverlayManager
    private lateinit var controller: CharacterController
    private lateinit var usageDetector: AppUsageDetector
    private lateinit var physicsEngine: PetPhysicsEngine
    private lateinit var keyboardDetector: KeyboardVisibilityDetector

    private var displayManager: DisplayManager? = null
    private var sensorManager: SensorManager? = null
    private var gravitySensor: Sensor? = null
    private var linearAccelSensor: Sensor? = null
    private var fallbackAccelSensor: Sensor? = null
    private var sensorsRegistered = false
    private var animLoopPosted = false
    private var physicsLoopPosted = false
    private var usageLoopPosted = false

    @Volatile
    private var cachedDisplayRotation: Int = Surface.ROTATION_0
    private val filteredGravity = floatArrayOf(0f, 9.81f, 0f)
    private var lastShakeTimeMs = 0L
    private var lastPhysicsTimeMs = 0L
    private var lastDrawnRotation = 0f

    private var petView: PetOverlayView? = null
    private val handler = Handler(Looper.getMainLooper())
    private var isPaused = false
    private var isScreenOn = true
    private var hiddenByFoldCover = false
    private var visibleForCurrentApp = true
    private var loadedCharacterId: String = ""
    private var lastTriggeredAllowedPackage: String? = null
    private var bellyBlocking = false
    private var bellyDismissing = false
    private var lastBellyTriggerMs = 0L
    private var lastImeVisible = false
    private var bellySavedRotation = 0f

    private val coverRecheckRunnable = Runnable {
        refreshFoldDisplayState()
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    overlayManager.removeLayer2Effect()
                    overlayManager.removeIconBlocker()
                    // Before pausing, check if a Z Flip outer cover display is already STATE_ON!
                    val activeCover = overlayManager.findActiveBuiltInDisplay(settings.showOnFoldCoverScreen)
                    if (activeCover != null) {
                        isScreenOn = true
                        refreshFoldDisplayState()
                    } else {
                        isScreenOn = false
                        unregisterSensors()
                        stopLoops()
                        // Samsung One UI often turns the cover screen ON right after inner screen OFF
                        if (settings.showOnFoldCoverScreen) {
                            handler.removeCallbacks(coverRecheckRunnable)
                            handler.postDelayed(coverRecheckRunnable, 350L)
                            handler.postDelayed(coverRecheckRunnable, 850L)
                        }
                    }
                }
                Intent.ACTION_SCREEN_ON -> {
                    handler.removeCallbacks(coverRecheckRunnable)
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
            if (!shouldRunAnimLoop()) {
                animLoopPosted = false
                return
            }
            val delay = player.frameDelayMs()
            controller.onTick(delay)
            val finishedNonLoop = player.advanceFrame()
            if (finishedNonLoop) {
                controller.onAnimationFinished()
            }
            lastDrawnRotation = player.rotationDegrees
            petView?.invalidate()
            handler.postDelayed(this, player.frameDelayMs())
        }
    }

    private val physicsRunnable = object : Runnable {
        override fun run() {
            if (!shouldRunPhysicsLoop()) {
                physicsLoopPosted = false
                return
            }
            val now = SystemClock.uptimeMillis()
            val dtMs = if (lastPhysicsTimeMs == 0L) PHYSICS_STEP_MS else (now - lastPhysicsTimeMs).coerceIn(10L, 60L)
            val dtSec = dtMs / 1000f
            lastPhysicsTimeMs = now

            // Drive smooth 30fps flat-table strolling & parabolic hopping
            controller.onPhysicsTick(dtMs)

            if (!controller.isGravitySuspended()) {
                val bounds = overlayManager.getSafeBounds()
                val petW = overlayManager.getPetWindowWidth()
                val petH = overlayManager.getPetWindowHeight()
                val platforms = if (settings.appPlatformLandingEnabled) {
                    ScreenInspectorBridge.getDetectedPlatforms()
                } else {
                    emptyList()
                }
                val result = physicsEngine.step(
                    dtSec = dtSec,
                    curX = overlayManager.getPetLeftX(),
                    curY = overlayManager.getPetTopY(),
                    petW = petW,
                    petH = petH,
                    safeBounds = bounds,
                    platforms = platforms,
                    usePlatforms = settings.appPlatformLandingEnabled
                )
                if (result.moved) {
                    overlayManager.setPetPosition(result.newX, result.newY)
                }
                // v1.5.1: stable window size -> rotation changes never resize the overlay window.
                player.rotationDegrees = result.rotationDeg
                if (abs(result.rotationDeg - lastDrawnRotation) >= 1f) {
                    lastDrawnRotation = result.rotationDeg
                    petView?.invalidate()
                }
                if (result.justLanded) {
                    controller.onLandedFromShake()
                }
            } else {
                physicsEngine.resetVelocity()
            }
            handler.postDelayed(this, nextPhysicsDelayMs())
        }
    }

    /**
     * v1.5.1: 30fps while the cat is moving / airborne / rotating / flat-strolling,
     * ~15fps while it is resting still (idle, loaf, sleep...) to cut main-thread wakeups.
     */
    private fun nextPhysicsDelayMs(): Long {
        val st = controller.state
        if (st == PetState.FLAT_STROLL || st == PetState.FLAT_HOP || st == PetState.DRAGGED) return PHYSICS_STEP_MS
        if (!physicsEngine.isGrounded || physicsEngine.isShakenAirborne) return PHYSICS_STEP_MS
        if (abs(physicsEngine.vx) > 2f || abs(physicsEngine.vy) > 2f) return PHYSICS_STEP_MS
        if (abs(player.rotationDegrees - physicsEngine.currentRotationDeg) >= 0.5f) return PHYSICS_STEP_MS
        if (st == PetState.WALK || st == PetState.APPROACH_WALL || st == PetState.CLIMB_WALL ||
            st == PetState.TOP_BAR_WALK || st == PetState.JUMP || st == PetState.SHAKEN
        ) return PHYSICS_STEP_MS
        return PHYSICS_IDLE_STEP_MS
    }

    private val usagePollRunnable = object : Runnable {
        override fun run() {
            if (!isScreenOn || isPaused) {
                usageLoopPosted = false
                return
            }
            evaluateAppVisibility()
            maybeTriggerChatBelly()
            recordActiveOverlayTick()
            handler.postDelayed(this, USAGE_POLL_INTERVAL_MS)
        }
    }

    private fun createPetOverlayView(viewContext: Context): PetOverlayView {
        return PetOverlayView(
            context = viewContext,
            player = player,
            onDragStart = {
                if (bellyBlocking) cancelBellyBlock(restore = true)
                physicsEngine.resetVelocity()
                controller.onDragStart()
            },
            onDragMove = { dx, dy -> overlayManager.movePetBy(dx, dy) },
            onDragEnd = {
                physicsEngine.onDragReleased()
                controller.onDragEnd()
            },
            onTap = {
                wallet.recordInteractionReward()
                if (bellyBlocking) {
                    dismissBellyBlock(fromTap = true)
                } else {
                    controller.onTap()
                }
            }
        )
    }

    override fun onCreate() {
        super.onCreate()
        settings = PetSettings(this)
        wallet = ChuruWallet(this)
        player = AnimationPlayer(this)
        overlayManager = OverlayManager(this)
        usageDetector = AppUsageDetector(this)
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        physicsEngine = PetPhysicsEngine(density)
        keyboardDetector = KeyboardVisibilityDetector(this)
        keyboardDetector.start()

        displayManager = getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        updateCachedDisplayRotation()

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        gravitySensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
        linearAccelSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
        if (gravitySensor == null || linearAccelSensor == null) {
            fallbackAccelSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        }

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

        loadedCharacterId = CharacterRegistry.resolveUsableCharacterId(this, settings.selectedCharacterId)
        if (loadedCharacterId != settings.selectedCharacterId) {
            settings.selectedCharacterId = loadedCharacterId
        }
        player.loadCharacter(loadedCharacterId)

        controller = CharacterController(
            density = density,
            onStateChanged = { _, animName, flipX, explicitRotationDeg ->
                player.flipHorizontal = flipX
                if (explicitRotationDeg != null) {
                    player.rotationDegrees = explicitRotationDeg
                    lastDrawnRotation = explicitRotationDeg
                }
                player.setAnimation(animName)
                overlayManager.syncPetWindowSizeForAnimation(player)
                petView?.invalidate()
            },
            onMoveDelta = { dx, dy -> overlayManager.movePetBy(dx, dy) },
            onSetPetFootCenter = { cx, bottomY -> overlayManager.setPetFootCenter(cx, bottomY) },
            getPetFootCenter = { overlayManager.getPetFootCenter() },
            getPetTopY = { overlayManager.getPetTopY() },
            getTargetTopBarPetY = { computeTopBarPetY() },
            getSafeBounds = { overlayManager.getSafeBounds() },
            getLandingSurface = { physicsEngine.currentSurface },
            isFlatOnTable = { settings.gravityPhysicsEnabled && physicsEngine.isFlatOnTable },
            getFlatHopTargets = { buildFlatHopTargets() },
            onJumpImpulse = { physicsEngine.applyJumpImpulse() },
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

        val view = createPetOverlayView(this)
        petView = view
        overlayManager.attachPet(view, player)

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        registerReceiver(screenReceiver, filter)
        displayManager?.registerDisplayListener(displayListener, handler)

        edgePanelController = EdgePanelController(
            settings = settings,
            wallet = wallet,
            overlayManager = overlayManager,
            isPausedProvider = { isPaused },
            onTogglePause = { togglePauseState() },
            onSelectCharacter = { newId ->
                settings.selectedCharacterId = newId
                reloadSettings()
                PetHomeWidgetProvider.updateAllWidgets(this)
            },
            onOpenGacha = {
                val i = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_GACHA)
                }
                startActivity(i)
            },
            onOpenApp = {
                val i = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                startActivity(i)
            },
            onStopService = { shutdownCompletely() }
        )
        lastAttachedDisplayId = overlayManager.currentDisplayId
        edgePanelController.attachOrUpdate()

        settings.serviceEnabled = true
        settings.servicePaused = false
        requestQsTileUpdate()
        updateNotification()
        refreshFoldDisplayState()
        evaluateAppVisibility()
        startLoopsIfNeeded()
    }

    private fun buildFlatHopTargets(): List<Rect> {
        val result = mutableListOf<Rect>()
        for (icon in ScreenInspectorBridge.getDetectedIcons()) {
            result.add(icon.bounds)
        }
        for (ledge in ScreenInspectorBridge.getDetectedPlatforms()) {
            result.add(Rect(ledge.left, ledge.topY, ledge.right, ledge.topY + 24))
        }
        return result
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        refreshFoldDisplayState()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE_PAUSE -> {
                togglePauseState()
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
            ACTION_PREVIEW_BELLY -> {
                if (isPaused) {
                    isPaused = false
                    updateNotification()
                }
                visibleForCurrentApp = true
                applyVisibilityAndLoops()
                startBellyBlock(preview = true)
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
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        shutdownCompletely()
        super.onTaskRemoved(rootIntent)
    }

    private fun togglePauseState() {
        flushPendingActiveTime()
        isPaused = !isPaused
        settings.servicePaused = isPaused
        if (isPaused) cancelBellyBlock(restore = true)
        if (isPaused) {
            overlayManager.removeLayer2Effect()
            overlayManager.removeIconBlocker()
            unregisterSensors()
        }
        updateNotification()
        applyVisibilityAndLoops()
        requestQsTileUpdate()
        if (::edgePanelController.isInitialized) {
            edgePanelController.setHandleVisible(isScreenOn)
        }
    }

    private fun recordActiveOverlayTick() {
        val now = SystemClock.uptimeMillis()
        if (!isPaused && isScreenOn && shouldShowPet()) {
            if (lastActiveTickMs != 0L) {
                val delta = (now - lastActiveTickMs).coerceIn(0L, 5_000L)
                pendingActiveMs += delta
                if (pendingActiveMs >= 15_000L) {
                    flushPendingActiveTime()
                }
            }
            lastActiveTickMs = now
        } else {
            flushPendingActiveTime()
        }
    }

    private fun flushPendingActiveTime() {
        lastActiveTickMs = 0L
        if (pendingActiveMs > 0L) {
            val toFlush = pendingActiveMs
            pendingActiveMs = 0L
            wallet.recordActiveDeltaMs(toFlush)
        }
    }

    private fun requestQsTileUpdate() {
        runCatching {
            TileService.requestListeningState(
                this,
                ComponentName(this, PetQuickSettingsTileService::class.java)
            )
        }
    }

    private fun shutdownCompletely() {
        flushPendingActiveTime()
        handler.removeCallbacks(coverRecheckRunnable)
        unregisterSensors()
        stopLoops()
        if (::edgePanelController.isInitialized) edgePanelController.detachAll()
        overlayManager.detachPet()
        settings.serviceEnabled = false
        settings.servicePaused = false
        requestQsTileUpdate()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        flushPendingActiveTime()
        handler.removeCallbacks(coverRecheckRunnable)
        unregisterSensors()
        stopLoops()
        runCatching { unregisterReceiver(screenReceiver) }
        displayManager?.unregisterDisplayListener(displayListener)
        cancelBellyBlock(restore = false)
        keyboardDetector.stop()
        if (::edgePanelController.isInitialized) edgePanelController.detachAll()
        overlayManager.detachPet()
        player.releaseBitmaps()
        settings.serviceEnabled = false
        settings.servicePaused = false
        requestQsTileUpdate()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // --- Ultra-light SensorEventListener (zero allocations, zero Binder IPC) ---

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || !settings.gravityPhysicsEnabled) return
        val rot = cachedDisplayRotation
        val vals = event.values
        when (event.sensor.type) {
            Sensor.TYPE_GRAVITY -> {
                physicsEngine.updateSensorGravity(vals[0], vals[1], vals[2], rot)
            }
            Sensor.TYPE_LINEAR_ACCELERATION -> {
                checkShake(vals[0], vals[1], vals[2])
            }
            Sensor.TYPE_ACCELEROMETER -> {
                val alpha = 0.8f
                filteredGravity[0] = alpha * filteredGravity[0] + (1f - alpha) * vals[0]
                filteredGravity[1] = alpha * filteredGravity[1] + (1f - alpha) * vals[1]
                filteredGravity[2] = alpha * filteredGravity[2] + (1f - alpha) * vals[2]
                if (gravitySensor == null) {
                    physicsEngine.updateSensorGravity(
                        filteredGravity[0],
                        filteredGravity[1],
                        filteredGravity[2],
                        rot
                    )
                }
                if (linearAccelSensor == null) {
                    checkShake(
                        vals[0] - filteredGravity[0],
                        vals[1] - filteredGravity[1],
                        vals[2] - filteredGravity[2]
                    )
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun checkShake(ax: Float, ay: Float, az: Float) {
        val magSq = ax * ax + ay * ay + az * az
        if (magSq > SHAKE_THRESHOLD_SQ) {
            val now = SystemClock.uptimeMillis()
            if (now - lastShakeTimeMs > SHAKE_COOLDOWN_MS) {
                lastShakeTimeMs = now
                physicsEngine.applyShakeImpulse(ax, ay)
                controller.onShakenAirborne()
            }
        }
    }

    private fun updateCachedDisplayRotation() {
        cachedDisplayRotation = runCatching {
            val activeDisplay = displayManager?.getDisplay(overlayManager.currentDisplayId)
                ?: displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
            if (activeDisplay != null) {
                activeDisplay.rotation
            } else {
                val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
                @Suppress("DEPRECATION")
                wm.defaultDisplay.rotation
            }
        }.getOrDefault(Surface.ROTATION_0)
    }

    private fun syncSensors() {
        val needSensors = shouldRunPhysicsLoop()
        if (needSensors && !sensorsRegistered) {
            val sm = sensorManager ?: return
            gravitySensor?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
            linearAccelSensor?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
            fallbackAccelSensor?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
            sensorsRegistered = true
        } else if (!needSensors && sensorsRegistered) {
            unregisterSensors()
        }
    }

    private fun unregisterSensors() {
        if (sensorsRegistered) {
            sensorManager?.unregisterListener(this)
            sensorsRegistered = false
        }
    }

    private fun maybeTriggerChatBelly() {
        if (!settings.chatBellyBlockEnabled || bellyBlocking || isPaused || !isScreenOn || hiddenByFoldCover) return
        if (!shouldShowPet()) return
        keyboardDetector.refreshFromWindowMetrics()
        val imeNow = keyboardDetector.imeVisible
        val imeOpened = imeNow && !lastImeVisible
        lastImeVisible = imeNow
        val typing = TypingPulse.isRecent(2800L)
        if (!imeNow && !typing) return
        if (!imeOpened && !typing) return

        val fg = usageDetector.getCurrentForegroundPackage()
        val chatApp = usageDetector.isChatApp(fg) || usageDetector.isChatApp(TypingPulse.lastPackage)
        if (!imeNow && !chatApp && !typing) return

        val now = SystemClock.uptimeMillis()
        val cooldown = when (settings.mischiefIntensity) {
            MischiefIntensity.GENTLE -> 90_000L
            MischiefIntensity.NORMAL -> 65_000L
            MischiefIntensity.WILD -> 45_000L
        }
        if (lastBellyTriggerMs != 0L && now - lastBellyTriggerMs < cooldown) return
        val chance = when (settings.mischiefIntensity) {
            MischiefIntensity.GENTLE -> 0.32f
            MischiefIntensity.NORMAL -> 0.48f
            MischiefIntensity.WILD -> 0.68f
        }
        if (Random.nextFloat() > chance) {
            lastBellyTriggerMs = now - cooldown + 12_000L
            return
        }
        startBellyBlock(preview = false)
    }

    private val bellyEndRunnable = Runnable { dismissBellyBlock(fromTap = false) }
    private val bellyFinishRunnable = Runnable { finishBellyBlock() }

    private fun startBellyBlock(preview: Boolean) {
        if (bellyBlocking) return
        if (!preview && !settings.chatBellyBlockEnabled) return
        bellyBlocking = true
        bellyDismissing = false
        lastBellyTriggerMs = SystemClock.uptimeMillis()
        bellySavedRotation = player.rotationDegrees
        controller.beginBellyBlock()
        player.rotationDegrees = 0f
        player.setAnimation("show_belly", forceRestart = true)

        val phrases = arrayOf("채팅 멈춰! 내 배 만져!", "나부터 쓰다듬어줘!")
        petView?.speechBubble = phrases[Random.nextInt(phrases.size)]
        petView?.showHeart = false
        overlayManager.syncPetWindowSizeForAnimation(player, hasBubble = true)

        val density = resources.displayMetrics.density
        val bounds = overlayManager.getSafeBounds()
        val h = overlayManager.getPetWindowHeight()
        val imeH = keyboardDetector.imeHeightPx
        val keyboardTop = if (imeH > 80) {
            (bounds.bottom - imeH).coerceAtLeast(bounds.top + h)
        } else {
            bounds.top + ((bounds.height()) * 0.62f).toInt()
        }
        val targetCenterX = bounds.left + bounds.width() / 2
        val targetCenterY = (keyboardTop - h / 2 - (8f * density).toInt())
            .coerceIn(bounds.top + h / 2, bounds.bottom - h / 2)
        overlayManager.movePetNear(targetCenterX, targetCenterY)
        petView?.invalidate()

        handler.removeCallbacks(bellyEndRunnable)
        handler.removeCallbacks(bellyFinishRunnable)
        handler.postDelayed(bellyEndRunnable, BELLY_DURATION_MS)
    }

    private fun dismissBellyBlock(fromTap: Boolean) {
        if (!bellyBlocking || bellyDismissing) return
        handler.removeCallbacks(bellyEndRunnable)
        if (fromTap) {
            bellyDismissing = true
            petView?.speechBubble = null
            petView?.showHeart = true
            petView?.invalidate()
            handler.postDelayed(bellyFinishRunnable, 650L)
        } else {
            finishBellyBlock()
        }
    }

    private fun finishBellyBlock() {
        if (!bellyBlocking) return
        bellyBlocking = false
        bellyDismissing = false
        handler.removeCallbacks(bellyEndRunnable)
        handler.removeCallbacks(bellyFinishRunnable)
        petView?.speechBubble = null
        petView?.showHeart = false
        player.rotationDegrees = bellySavedRotation
        controller.endBellyBlock(walkAway = true)
        overlayManager.syncPetWindowSizeForAnimation(player, hasBubble = false)
        petView?.invalidate()
    }

    private fun cancelBellyBlock(restore: Boolean) {
        handler.removeCallbacks(bellyEndRunnable)
        handler.removeCallbacks(bellyFinishRunnable)
        if (!bellyBlocking) return
        bellyBlocking = false
        bellyDismissing = false
        petView?.speechBubble = null
        petView?.showHeart = false
        if (restore) {
            controller.endBellyBlock(walkAway = false)
            overlayManager.syncPetWindowSizeForAnimation(player, hasBubble = false)
        }
    }

    private fun reloadSettings() {
        val newChar = CharacterRegistry.resolveUsableCharacterId(this, settings.selectedCharacterId)
        if (newChar != loadedCharacterId) {
            loadedCharacterId = newChar
            player.loadCharacter(loadedCharacterId)
            overlayManager.syncPetWindowSizeForAnimation(player)
            petView?.invalidate()
            updateNotification()
        }
        applyControllerSettings()
        if (!settings.gravityPhysicsEnabled) {
            player.rotationDegrees = 0f
            lastDrawnRotation = 0f
            overlayManager.syncPetWindowSizeForAnimation(player)
            petView?.invalidate()
        }
        if (::edgePanelController.isInitialized) {
            edgePanelController.attachOrUpdate()
        }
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
        controller.gravityPhysicsEnabled = settings.gravityPhysicsEnabled
    }

    private fun evaluateAppVisibility() {
        val fg = usageDetector.getCurrentForegroundPackage()
        val hasUsagePerm = !fg.isNullOrEmpty()

        if (settings.alwaysShowMode) {
            visibleForCurrentApp = true
            if (fg != null && fg != packageName && settings.allowedAppPackages.contains(fg)) {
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
                val isAllowed = fg != packageName && allowed.contains(fg)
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

    private fun computeTopBarPetY(): Int {
        val bounds = overlayManager.getSafeBounds()
        val petH = overlayManager.getPetWindowHeight()
        val detectedLedge = ScreenInspectorBridge.getDetectedAppTopLedgeY()
        val ledgeY = detectedLedge ?: bounds.top
        val feetOverlap = (12f * resources.displayMetrics.density).toInt()
        return (ledgeY - petH + feetOverlap).coerceIn(bounds.top, (bounds.bottom - petH).coerceAtLeast(bounds.top))
    }

    private fun triggerRealIconThrow() {
        val icons = ScreenInspectorBridge.getDetectedIcons()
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
        val activeDisplay = overlayManager.findActiveBuiltInDisplay(settings.showOnFoldCoverScreen)
        if (activeDisplay != null) {
            isScreenOn = true
            petView = overlayManager.syncToActiveDisplay(
                targetDisplay = activeDisplay,
                player = player,
                createView = { ctx -> createPetOverlayView(ctx) }
            )
        } else {
            isScreenOn = false
        }
        updateCachedDisplayRotation()
        if (overlayManager.currentDisplayId != lastAttachedDisplayId) {
            lastAttachedDisplayId = overlayManager.currentDisplayId
            physicsEngine.resetFilter()
            if (::edgePanelController.isInitialized) {
                edgePanelController.onDisplayChanged()
            }
        }
        if (::edgePanelController.isInitialized) {
            edgePanelController.setHandleVisible(isScreenOn && (!overlayManager.isCoverScreenDisplay() || settings.showOnFoldCoverScreen))
        }
        if (!isScreenOn) {
            flushPendingActiveTime()
        }
        val isCover = overlayManager.isCoverScreenDisplay()
        hiddenByFoldCover = isCover && !settings.showOnFoldCoverScreen
        applyVisibilityAndLoops()
    }

    private fun shouldShowPet(): Boolean =
        !isPaused && !hiddenByFoldCover && (visibleForCurrentApp || overlayManager.isActiveSecondaryCoverDisplay())

    private fun shouldRunAnimLoop(): Boolean =
        !isPaused && isScreenOn && shouldShowPet()

    private fun shouldRunPhysicsLoop(): Boolean =
        !isPaused && isScreenOn && shouldShowPet() && settings.gravityPhysicsEnabled

    private fun applyVisibilityAndLoops() {
        overlayManager.setPetVisible(shouldShowPet() && isScreenOn)
        startLoopsIfNeeded()
    }

    private fun startLoopsIfNeeded() {
        syncSensors()
        val active = !isPaused && isScreenOn
        ScreenInspectorBridge.setOverlayActive(active && shouldShowPet())
        if (!active) {
            stopLoops()
            return
        }
        // v1.5.1: this is called from the 1s usage poll (via evaluateAppVisibility). v1.5.0 removed
        // and re-posted the animation/physics loops every second, which advanced an extra animation
        // frame and ran an extra physics step each time. Now running loops are left alone.
        if (shouldRunAnimLoop()) {
            if (!animLoopPosted) {
                animLoopPosted = true
                handler.post(frameRunnable)
            }
        } else if (animLoopPosted) {
            handler.removeCallbacks(frameRunnable)
            animLoopPosted = false
        }
        if (shouldRunPhysicsLoop()) {
            if (!physicsLoopPosted) {
                physicsLoopPosted = true
                lastPhysicsTimeMs = SystemClock.uptimeMillis()
                handler.post(physicsRunnable)
            }
        } else if (physicsLoopPosted) {
            handler.removeCallbacks(physicsRunnable)
            physicsLoopPosted = false
        }
        if (!usageLoopPosted) {
            usageLoopPosted = true
            handler.postDelayed(usagePollRunnable, USAGE_POLL_INTERVAL_MS)
        }
    }

    private fun stopLoops() {
        handler.removeCallbacks(frameRunnable)
        handler.removeCallbacks(physicsRunnable)
        handler.removeCallbacks(usagePollRunnable)
        animLoopPosted = false
        physicsLoopPosted = false
        usageLoopPosted = false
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
        private const val PHYSICS_STEP_MS = 33L
        private const val PHYSICS_IDLE_STEP_MS = 66L
        private const val ICON_BLOCK_DURATION_MS = 6000L
        private const val SHAKE_THRESHOLD_SQ = 13.5f * 13.5f
        private const val SHAKE_COOLDOWN_MS = 600L
        const val ACTION_TOGGLE_PAUSE = "com.pocketmischief.app.ACTION_TOGGLE_PAUSE"
        const val ACTION_STOP = "com.pocketmischief.app.ACTION_STOP"
        const val ACTION_SETTINGS_UPDATED = "com.pocketmischief.app.ACTION_SETTINGS_UPDATED"
        const val ACTION_PREVIEW_EFFECT = "com.pocketmischief.app.ACTION_PREVIEW_EFFECT"
        const val ACTION_PREVIEW_WALL_CLIMB = "com.pocketmischief.app.ACTION_PREVIEW_WALL_CLIMB"
        const val ACTION_PREVIEW_BELLY = "com.pocketmischief.app.ACTION_PREVIEW_BELLY"
        private const val BELLY_DURATION_MS = 4500L
        const val EXTRA_EFFECT_TYPE = "extra_effect_type"
    }
}
