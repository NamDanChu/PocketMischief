package com.pocketmischief.app.character

import com.pocketmischief.app.settings.MischiefIntensity
import kotlin.random.Random

enum class PetState {
    IDLE, WALK, JUMP, LOAF, SLEEP, ANGRY, DRAGGED, PEEK
}

enum class Layer2EffectType {
    BITE_OPEN, THROW_ICON, PEEK_BUBBLE
}

class CharacterController(
    private val onStateChanged: (PetState, String, Boolean) -> Unit,
    private val onMoveDelta: (dxPx: Int, dyPx: Int) -> Boolean,
    private val onTriggerLayer2Effect: (Layer2EffectType) -> Unit
) {
    var state: PetState = PetState.IDLE
        private set

    var intensity: MischiefIntensity = MischiefIntensity.NORMAL
    var throwIconEnabled: Boolean = true
    var peekBubbleEnabled: Boolean = true
    var loafEnabled: Boolean = true

    private var stateRemainingMs: Long = 2500L
    private var walkDirX: Int = 1
    private var walkDirY: Int = 0
    private var mischiefCooldownMs: Long = 7000L

    fun onTick(deltaMs: Long) {
        if (state == PetState.DRAGGED) return

        stateRemainingMs -= deltaMs
        mischiefCooldownMs -= deltaMs

        if (state == PetState.WALK) {
            val speedPx = when (intensity) {
                MischiefIntensity.GENTLE -> 4
                MischiefIntensity.NORMAL -> 7
                MischiefIntensity.WILD -> 11
            }
            val hitEdge = onMoveDelta(walkDirX * speedPx, walkDirY * (speedPx / 3))
            if (hitEdge) {
                walkDirX = -walkDirX
                onStateChanged(PetState.WALK, "walk", walkDirX < 0)
            }
        }

        if (stateRemainingMs <= 0L) {
            pickNextBehavior()
        }
    }

    fun onAnimationFinished() {
        if (state == PetState.JUMP) {
            transitionTo(PetState.IDLE, "idle", false, 1800L)
        }
    }

    fun onDragStart() {
        transitionTo(PetState.DRAGGED, "dragged", false, Long.MAX_VALUE)
    }

    fun onDragEnd() {
        transitionTo(PetState.IDLE, "idle", false, 1500L)
    }

    fun onTap() {
        if (state == PetState.DRAGGED) return
        if (Random.nextBoolean()) {
            transitionTo(PetState.ANGRY, "angry", false, 1600L)
        } else {
            transitionTo(PetState.JUMP, "jump", false, 900L)
        }
    }

    private fun pickNextBehavior() {
        // Possibly trigger a Layer-2 mischief effect!
        if (mischiefCooldownMs <= 0L) {
            val effectChance = when (intensity) {
                MischiefIntensity.GENTLE -> 0.18f
                MischiefIntensity.NORMAL -> 0.35f
                MischiefIntensity.WILD -> 0.58f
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
                        transitionTo(PetState.PEEK, "peek", false, 2600L)
                    } else {
                        transitionTo(PetState.JUMP, "jump", false, 900L)
                    }
                    onTriggerLayer2Effect(chosen)
                    return
                }
            }
        }

        val r = Random.nextFloat()
        when {
            r < 0.38f -> {
                walkDirX = if (Random.nextBoolean()) 1 else -1
                walkDirY = Random.nextInt(-1, 2)
                val dur = Random.nextLong(2200L, 4800L)
                transitionTo(PetState.WALK, "walk", walkDirX < 0, dur)
            }
            r < 0.56f && loafEnabled -> {
                val dur = Random.nextLong(3500L, 6500L)
                transitionTo(PetState.LOAF, "loaf", false, dur)
            }
            r < 0.70f -> {
                val dur = Random.nextLong(4000L, 7000L)
                transitionTo(PetState.SLEEP, "sleep", false, dur)
            }
            r < 0.84f -> {
                transitionTo(PetState.JUMP, "jump", false, 900L)
            }
            else -> {
                val dur = Random.nextLong(1800L, 3800L)
                transitionTo(PetState.IDLE, "idle", false, dur)
            }
        }
    }

    private fun transitionTo(newState: PetState, animName: String, flipX: Boolean, durationMs: Long) {
        state = newState
        stateRemainingMs = durationMs
        onStateChanged(newState, animName, flipX)
    }
}
