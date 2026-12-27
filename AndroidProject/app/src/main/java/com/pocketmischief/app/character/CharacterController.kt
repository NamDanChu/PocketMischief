package com.pocketmischief.app.character

import android.graphics.Rect
import com.pocketmischief.app.physics.LandingSurface
import com.pocketmischief.app.settings.MischiefIntensity
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.random.Random

enum class PetState {
    IDLE, WALK, JUMP, LOAF, SLEEP, ANGRY, DRAGGED, PEEK, BELLY_BLOCK,
    APPROACH_WALL, CLIMB_WALL, TOP_BAR_WALK, TOP_BAR_LOAF, SHAKEN,
    FLAT_STROLL, FLAT_HOP
}

enum class Layer2EffectType {
    BITE_OPEN, THROW_ICON, PEEK_BUBBLE, RETURN_ICON
}

class CharacterController(
    private val density: Float,
    private val onStateChanged: (PetState, String, Boolean, Float?) -> Unit,
    private val onMoveDelta: (dxPx: Int, dyPx: Int) -> Boolean,
    private val onSetPetFootCenter: (cx: Int, bottomY: Int) -> Unit,
    private val getPetFootCenter: () -> Pair<Int, Int>,
    private val getPetTopY: () -> Int,
    private val getTargetTopBarPetY: () -> Int,
    private val getSafeBounds: () -> Rect,
    private val getLandingSurface: () -> LandingSurface,
    private val isFlatOnTable: () -> Boolean,
    private val getFlatHopTargets: () -> List<Rect>,
    private val onJumpImpulse: () -> Unit,
    private val onTriggerLayer2Effect: (Layer2EffectType) -> Unit
) {
    var state: PetState = PetState.IDLE
        private set

    var intensity: MischiefIntensity = MischiefIntensity.NORMAL
    var throwIconEnabled: Boolean = true
    var peekBubbleEnabled: Boolean = true
    var loafEnabled: Boolean = true
    var wallClimbEnabled: Boolean = true
    var gravityPhysicsEnabled: Boolean = true

    private var stateRemainingMs: Long = 2500L
    private var walkDir: Int = 1
    private var walkDirY: Int = 0
    private var climbWallLeft: Boolean = false
    private var mischiefCooldownMs: Long = 7000L

    // Flat-on-table app-hopping & strolling state
    private var flatTargetX: Int = 0
    private var flatTargetY: Int = 0
    private var flatTargetIsIcon: Boolean = false
    private var flatHopStartX: Float = 0f
    private var flatHopStartY: Float = 0f
    private var flatHopEndX: Float = 0f
    private var flatHopEndY: Float = 0f
    private var flatHopArcPx: Float = 0f
    private var flatHopElapsedMs: Long = 0L
    private var flatHopDurationMs: Long = 480L
    private var flatStrollPosX: Float = 0f
    private var flatStrollPosY: Float = 0f

    fun isGravitySuspended(): Boolean =
        state == PetState.DRAGGED ||
            state == PetState.CLIMB_WALL ||
            state == PetState.BELLY_BLOCK ||
            state == PetState.FLAT_STROLL ||
            state == PetState.FLAT_HOP

    fun isBellyBlocking(): Boolean = state == PetState.BELLY_BLOCK

    fun beginBellyBlock() {
        transitionTo(PetState.BELLY_BLOCK, "show_belly", false, 0f, Long.MAX_VALUE)
    }

    fun endBellyBlock(walkAway: Boolean) {
        if (state != PetState.BELLY_BLOCK) return
        if (walkAway) {
            if (isFlatOnTable()) {
                startNextFlatAction()
            } else {
                walkDir = if (Random.nextBoolean()) 1 else -1
                transitionTo(PetState.WALK, "walk", walkDir < 0, 0f, 2200L)
            }
        } else {
            transitionTo(PetState.IDLE, "idle", false, 0f, 1600L)
        }
    }

    /**
     * Smooth 30fps tick called from the physics loop for flat-table strolling & parabolic hops.
     */
    fun onPhysicsTick(dtMs: Long) {
        if (state == PetState.DRAGGED || state == PetState.BELLY_BLOCK) return

        val flat = isFlatOnTable()
        if (!flat && (state == PetState.FLAT_STROLL || state == PetState.FLAT_HOP)) {
            // User picked the phone back up -> seamlessly resume normal tilt physics!
            transitionTo(PetState.IDLE, "idle", false, null, 1200L)
            return
        }
        if (flat && (state == PetState.APPROACH_WALL || state == PetState.CLIMB_WALL ||
                state == PetState.TOP_BAR_WALK || state == PetState.TOP_BAR_LOAF || state == PetState.WALK)
        ) {
            // Phone was just placed flat on a table -> switch cleanly into flat app-hopping mode!
            startNextFlatAction()
            return
        }

        if (state == PetState.FLAT_STROLL) {
            val dtSec = (dtMs.coerceIn(10L, 60L)) / 1000f
            val speedPxPerSec = when (intensity) {
                MischiefIntensity.GENTLE -> 95f * density
                MischiefIntensity.NORMAL -> 135f * density
                MischiefIntensity.WILD -> 185f * density
            }
            val dx = flatTargetX - flatStrollPosX
            val dy = flatTargetY - flatStrollPosY
            val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()

            // When approaching an app icon, launch a cute parabolic hop onto it!
            val hopTriggerDist = 85f * density
            if (flatTargetIsIcon && dist <= hopTriggerDist && dist > 16f * density) {
                launchFlatHop(
                    startX = flatStrollPosX,
                    startY = flatStrollPosY,
                    endX = flatTargetX.toFloat(),
                    endY = flatTargetY.toFloat()
                )
                return
            }

            if (dist <= 12f * density) {
                onSetPetFootCenter(flatTargetX, flatTargetY)
                startFlatPause()
                return
            }

            val step = (speedPxPerSec * dtSec).coerceAtMost(dist)
            flatStrollPosX += (dx / dist) * step
            flatStrollPosY += (dy / dist) * step
            onSetPetFootCenter(flatStrollPosX.roundToInt(), flatStrollPosY.roundToInt())
        } else if (state == PetState.FLAT_HOP) {
            flatHopElapsedMs += dtMs.coerceIn(10L, 60L)
            val t = (flatHopElapsedMs.toFloat() / flatHopDurationMs.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
            val curX = flatHopStartX + (flatHopEndX - flatHopStartX) * t
            val linearY = flatHopStartY + (flatHopEndY - flatHopStartY) * t
            // Parabolic jump arc: peaks at t = 0.5 with height flatHopArcPx
            val arcOffset = 4f * flatHopArcPx * t * (1f - t)
            val curY = linearY - arcOffset
            onSetPetFootCenter(curX.roundToInt(), curY.roundToInt())
            if (t >= 1f) {
                startFlatPause()
            }
        }
    }

    fun onTick(deltaMs: Long) {
        if (state == PetState.DRAGGED || state == PetState.BELLY_BLOCK) return

        stateRemainingMs -= deltaMs
        mischiefCooldownMs -= deltaMs

        // Flat-table stroll & hop are driven smoothly by onPhysicsTick(dtMs)
        if (state == PetState.FLAT_STROLL || state == PetState.FLAT_HOP) {
            if (stateRemainingMs <= 0L) {
                startFlatPause()
            }
            return
        }

        val baseSpeed = when (intensity) {
            MischiefIntensity.GENTLE -> 5
            MischiefIntensity.NORMAL -> 8
            MischiefIntensity.WILD -> 12
        }

        when (state) {
            PetState.WALK -> {
                if (gravityPhysicsEnabled) {
                    val surface = getLandingSurface()
                    val hitEdge = when (surface) {
                        LandingSurface.BOTTOM, LandingSurface.TOP -> onMoveDelta(walkDir * baseSpeed, 0)
                        LandingSurface.LEFT, LandingSurface.RIGHT -> onMoveDelta(0, walkDir * baseSpeed)
                    }
                    if (hitEdge) {
                        walkDir = -walkDir
                        onStateChanged(PetState.WALK, "walk", walkDir < 0, null)
                    }
                } else {
                    val hitEdge = onMoveDelta(walkDir * baseSpeed, walkDirY * (baseSpeed / 3))
                    if (hitEdge) {
                        walkDir = -walkDir
                        onStateChanged(PetState.WALK, "walk", walkDir < 0, 0f)
                    }
                }
            }
            PetState.APPROACH_WALL -> {
                val dir = if (climbWallLeft) -1 else 1
                val hitEdge = onMoveDelta(dir * (baseSpeed + 4), 0)
                if (hitEdge) {
                    val tilt = if (climbWallLeft) 90f else -90f
                    transitionTo(PetState.CLIMB_WALL, "hang_climb", !climbWallLeft, tilt, 6500L)
                    return
                }
            }
            PetState.CLIMB_WALL -> {
                val targetY = getTargetTopBarPetY()
                val curY = getPetTopY()
                if (curY <= targetY + 4) {
                    walkDir = if (climbWallLeft) 1 else -1
                    transitionTo(PetState.TOP_BAR_WALK, "walk", walkDir < 0, 0f, Random.nextLong(3200L, 5500L))
                    return
                } else {
                    val stepUp = (baseSpeed + 4).coerceAtMost((curY - targetY).coerceAtLeast(1))
                    onMoveDelta(0, -stepUp)
                }
            }
            PetState.TOP_BAR_WALK -> {
                val dy = if (gravityPhysicsEnabled) {
                    0
                } else {
                    (getTargetTopBarPetY() - getPetTopY()).coerceIn(-6, 6)
                }
                val hitEdge = onMoveDelta(walkDir * baseSpeed, dy)
                if (hitEdge) {
                    walkDir = -walkDir
                    onStateChanged(PetState.TOP_BAR_WALK, "walk", walkDir < 0, if (gravityPhysicsEnabled) null else 0f)
                }
            }
            else -> Unit
        }

        if (stateRemainingMs <= 0L) {
            if (isFlatOnTable()) {
                startNextFlatAction()
            } else if (state == PetState.TOP_BAR_WALK && loafEnabled && Random.nextBoolean()) {
                transitionTo(PetState.TOP_BAR_LOAF, "loaf", false, null, Random.nextLong(3000L, 5500L))
            } else {
                pickNextBehavior()
            }
        }
    }

    fun triggerWallClimb() {
        if (isFlatOnTable()) {
            startNextFlatAction()
            return
        }
        climbWallLeft = Random.nextBoolean()
        transitionTo(PetState.APPROACH_WALL, "walk", climbWallLeft, 0f, 5000L)
    }

    fun onShakenAirborne() {
        if (state == PetState.DRAGGED) return
        val anim = if (Random.nextBoolean()) "dragged" else "angry"
        transitionTo(PetState.SHAKEN, anim, false, null, 1600L)
    }

    fun onLandedFromShake() {
        if (state == PetState.SHAKEN) {
            transitionTo(PetState.ANGRY, "angry", false, null, 1000L)
        }
    }

    fun onAnimationFinished() {
        if (state == PetState.JUMP) {
            transitionTo(PetState.IDLE, "idle", false, if (isFlatOnTable()) 0f else null, 1600L)
        }
    }

    fun onDragStart() {
        if (state == PetState.BELLY_BLOCK) return
        transitionTo(PetState.DRAGGED, "dragged", false, 0f, Long.MAX_VALUE)
    }

    fun onDragEnd() {
        transitionTo(PetState.IDLE, "idle", false, if (isFlatOnTable()) 0f else null, 1400L)
    }

    fun onTap() {
        if (state == PetState.DRAGGED || state == PetState.BELLY_BLOCK) return
        if (isFlatOnTable()) {
            val (cx, by) = getPetFootCenter()
            val hopDx = (if (Random.nextBoolean()) 1 else -1) * (48f * density)
            val bounds = getSafeBounds()
            val endX = (cx + hopDx).coerceIn(bounds.left + 48f * density, (bounds.right - 48f * density).coerceAtLeast(bounds.left + 48f * density))
            launchFlatHop(cx.toFloat(), by.toFloat(), endX, by.toFloat())
            return
        }
        if (Random.nextBoolean()) {
            transitionTo(PetState.ANGRY, "angry", false, null, 1600L)
        } else {
            transitionTo(PetState.JUMP, "jump", false, null, 900L)
            if (gravityPhysicsEnabled) onJumpImpulse()
        }
    }

    private fun startFlatPause() {
        val r = Random.nextFloat()
        val (anim, dur) = when {
            r < 0.34f -> "idle" to Random.nextLong(1400L, 2800L)
            r < 0.62f && loafEnabled -> "loaf" to Random.nextLong(2200L, 4000L)
            r < 0.82f -> "yawn" to 1600L
            else -> "paw_slap" to 1200L
        }
        transitionTo(PetState.IDLE, anim, walkDir < 0, 0f, dur)
    }

    private fun launchFlatHop(startX: Float, startY: Float, endX: Float, endY: Float) {
        flatHopStartX = startX
        flatHopStartY = startY
        flatHopEndX = endX
        flatHopEndY = endY
        val dist = hypot((endX - startX).toDouble(), (endY - startY).toDouble()).toFloat()
        flatHopArcPx = (36f * density + dist * 0.22f).coerceIn(36f * density, 78f * density)
        flatHopDurationMs = (380L + (dist / (1.1f * density)).toLong()).coerceIn(380L, 620L)
        flatHopElapsedMs = 0L
        walkDir = if (endX < startX) -1 else 1
        transitionTo(PetState.FLAT_HOP, "run", walkDir < 0, 0f, flatHopDurationMs + 250L)
    }

    private fun startNextFlatAction() {
        val bounds = getSafeBounds()
        val (curX, curY) = getPetFootCenter()
        val targets = getFlatHopTargets()

        val marginX = (44f * density).toInt()
        val marginTop = (72f * density).toInt()
        val minX = bounds.left + marginX
        val maxX = (bounds.right - marginX).coerceAtLeast(minX + 1)
        val minY = bounds.top + marginTop
        val maxY = bounds.bottom.coerceAtLeast(minY + 1)

        // Pick a nearby app icon / platform target if available
        if (targets.isNotEmpty()) {
            val candidates = targets.map { rect ->
                val tx = rect.centerX().coerceIn(minX, maxX)
                // Stand right on top of the app icon
                val ty = (rect.top + (10f * density).toInt()).coerceIn(minY, maxY)
                val d = hypot((tx - curX).toDouble(), (ty - curY).toDouble()).toFloat()
                Triple(tx, ty, d)
            }.filter { it.third >= 48f * density }

            if (candidates.isNotEmpty()) {
                // Prefer nearby icons so the cat hops naturally from app to app
                val sorted = candidates.sortedBy { it.third }
                val poolSize = sorted.size.coerceAtMost(5)
                val chosen = sorted[Random.nextInt(poolSize)]
                val (tx, ty, dist) = chosen

                val directHop = dist <= 170f * density && Random.nextFloat() < 0.48f
                if (directHop) {
                    launchFlatHop(curX.toFloat(), curY.toFloat(), tx.toFloat(), ty.toFloat())
                } else {
                    flatTargetX = tx
                    flatTargetY = ty
                    flatTargetIsIcon = true
                    flatStrollPosX = curX.toFloat()
                    flatStrollPosY = curY.toFloat()
                    walkDir = if (tx < curX) -1 else 1
                    transitionTo(PetState.FLAT_STROLL, "walk", walkDir < 0, 0f, 5500L)
                }
                return
            }
        }

        // Fallback when no app icons are visible: stroll & hop playfully across the screen
        val targetX = Random.nextInt(minX, maxX)
        val strollMinY = (bounds.top + (bounds.height() * 0.48f).toInt()).coerceIn(minY, maxY - 1)
        val targetY = Random.nextInt(strollMinY, maxY)
        val dist = hypot((targetX - curX).toDouble(), (targetY - curY).toDouble()).toFloat()

        if (dist <= 160f * density && Random.nextFloat() < 0.40f) {
            launchFlatHop(curX.toFloat(), curY.toFloat(), targetX.toFloat(), targetY.toFloat())
        } else {
            flatTargetX = targetX
            flatTargetY = targetY
            flatTargetIsIcon = false
            flatStrollPosX = curX.toFloat()
            flatStrollPosY = curY.toFloat()
            walkDir = if (targetX < curX) -1 else 1
            transitionTo(PetState.FLAT_STROLL, "walk", walkDir < 0, 0f, 4800L)
        }
    }

    private fun pickNextBehavior() {
        if (isFlatOnTable()) {
            startNextFlatAction()
            return
        }

        if (mischiefCooldownMs <= 0L) {
            val effectChance = when (intensity) {
                MischiefIntensity.GENTLE -> 0.20f
                MischiefIntensity.NORMAL -> 0.38f
                MischiefIntensity.WILD -> 0.60f
            }
            if (Random.nextFloat() < effectChance) {
                val options = mutableListOf<Layer2EffectType>()
                if (throwIconEnabled) options.add(Layer2EffectType.THROW_ICON)
                if (peekBubbleEnabled) options.add(Layer2EffectType.PEEK_BUBBLE)
                if (options.isNotEmpty()) {
                    val chosen = options[Random.nextInt(options.size)]
                    mischiefCooldownMs = when (intensity) {
                        MischiefIntensity.GENTLE -> 22000L
                        MischiefIntensity.NORMAL -> 13000L
                        MischiefIntensity.WILD -> 7500L
                    }
                    if (chosen == Layer2EffectType.PEEK_BUBBLE) {
                        transitionTo(PetState.PEEK, "peek", false, null, 2600L)
                    } else {
                        transitionTo(PetState.JUMP, "jump", false, null, 900L)
                    }
                    onTriggerLayer2Effect(chosen)
                    return
                }
            }
        }

        val r = Random.nextFloat()
        when {
            r < 0.20f && wallClimbEnabled && getLandingSurface() == LandingSurface.BOTTOM -> {
                triggerWallClimb()
            }
            r < 0.50f -> {
                walkDir = if (Random.nextBoolean()) 1 else -1
                walkDirY = Random.nextInt(-1, 2)
                val dur = Random.nextLong(2200L, 4600L)
                transitionTo(PetState.WALK, "walk", walkDir < 0, null, dur)
            }
            r < 0.66f && loafEnabled -> {
                val dur = Random.nextLong(3500L, 6200L)
                transitionTo(PetState.LOAF, "loaf", false, null, dur)
            }
            r < 0.77f -> {
                val dur = Random.nextLong(3800L, 6500L)
                transitionTo(PetState.SLEEP, "sleep", false, null, dur)
            }
            r < 0.90f -> {
                transitionTo(PetState.JUMP, "jump", false, null, 900L)
                if (gravityPhysicsEnabled) onJumpImpulse()
            }
            else -> {
                val dur = Random.nextLong(1800L, 3500L)
                transitionTo(PetState.IDLE, "idle", false, null, dur)
            }
        }
    }

    private fun transitionTo(
        newState: PetState,
        animName: String,
        flipX: Boolean,
        explicitRotationDeg: Float?,
        durationMs: Long
    ) {
        state = newState
        stateRemainingMs = durationMs
        val rot = if (gravityPhysicsEnabled && !isFlatOnTable()) {
            explicitRotationDeg
        } else {
            explicitRotationDeg ?: 0f
        }
        onStateChanged(newState, animName, flipX, rot)
    }
}
