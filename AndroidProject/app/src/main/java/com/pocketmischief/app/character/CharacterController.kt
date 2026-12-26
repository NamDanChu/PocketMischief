package com.pocketmischief.app.character

import com.pocketmischief.app.physics.LandingSurface
import com.pocketmischief.app.settings.MischiefIntensity
import kotlin.random.Random

enum class PetState {
    IDLE, WALK, JUMP, LOAF, SLEEP, ANGRY, DRAGGED, PEEK, BELLY_BLOCK,
    APPROACH_WALL, CLIMB_WALL, TOP_BAR_WALK, TOP_BAR_LOAF, SHAKEN
}

enum class Layer2EffectType {
    BITE_OPEN, THROW_ICON, PEEK_BUBBLE, RETURN_ICON
}

class CharacterController(
    private val onStateChanged: (PetState, String, Boolean, Float?) -> Unit,
    private val onMoveDelta: (dxPx: Int, dyPx: Int) -> Boolean,
    private val getPetTopY: () -> Int,
    private val getTargetTopBarPetY: () -> Int,
    private val getLandingSurface: () -> LandingSurface,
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

    fun isGravitySuspended(): Boolean =
        state == PetState.DRAGGED || state == PetState.CLIMB_WALL || state == PetState.BELLY_BLOCK

    fun isBellyBlocking(): Boolean = state == PetState.BELLY_BLOCK

    fun beginBellyBlock() {
        transitionTo(PetState.BELLY_BLOCK, "show_belly", false, 0f, Long.MAX_VALUE)
    }

    fun endBellyBlock(walkAway: Boolean) {
        if (state != PetState.BELLY_BLOCK) return
        if (walkAway) {
            walkDir = if (Random.nextBoolean()) 1 else -1
            transitionTo(PetState.WALK, "walk", walkDir < 0, 0f, 2200L)
        } else {
            transitionTo(PetState.IDLE, "idle", false, 0f, 1600L)
        }
    }

    fun onTick(deltaMs: Long) {
        if (state == PetState.DRAGGED || state == PetState.BELLY_BLOCK) return

        stateRemainingMs -= deltaMs
        mischiefCooldownMs -= deltaMs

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
                    transitionTo(PetState.CLIMB_WALL, "walk", !climbWallLeft, tilt, 6500L)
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
            if (state == PetState.TOP_BAR_WALK && loafEnabled && Random.nextBoolean()) {
                transitionTo(PetState.TOP_BAR_LOAF, "loaf", false, null, Random.nextLong(3000L, 5500L))
            } else {
                pickNextBehavior()
            }
        }
    }

    fun triggerWallClimb() {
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
            transitionTo(PetState.IDLE, "idle", false, null, 1800L)
        }
    }

    fun onDragStart() {
        if (state == PetState.BELLY_BLOCK) return
        transitionTo(PetState.DRAGGED, "dragged", false, 0f, Long.MAX_VALUE)
    }

    fun onDragEnd() {
        transitionTo(PetState.IDLE, "idle", false, null, 1500L)
    }

    fun onTap() {
        if (state == PetState.DRAGGED || state == PetState.BELLY_BLOCK) return
        if (Random.nextBoolean()) {
            transitionTo(PetState.ANGRY, "angry", false, null, 1600L)
        } else {
            transitionTo(PetState.JUMP, "jump", false, null, 900L)
            if (gravityPhysicsEnabled) onJumpImpulse()
        }
    }

    private fun pickNextBehavior() {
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
        val rot = if (gravityPhysicsEnabled) explicitRotationDeg else (explicitRotationDeg ?: 0f)
        onStateChanged(newState, animName, flipX, rot)
    }
}
