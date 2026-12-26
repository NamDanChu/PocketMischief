package com.pocketmischief.app.physics

import android.graphics.Rect
import android.view.Surface
import com.pocketmischief.app.accessibility.PlatformLedge
import kotlin.math.abs
import kotlin.random.Random

data class PhysicsStepResult(
    val newX: Int,
    val newY: Int,
    val isGrounded: Boolean,
    val justLanded: Boolean,
    val hitHorizontalEdge: Boolean,
    val isSlidingFromTilt: Boolean,
    val isAirborneFromShake: Boolean
)

/**
 * Lightweight 2D Platformer Physics Engine for Pocket Mischief:
 * - Real gravity & left/right phone tilt mapped from Sensor.TYPE_GRAVITY (rotation-aware)
 * - Shake impulse detection that knocks the cat off ledges
 * - One-way platform collision against organized app icon rows / widgets / UI cards
 */
class PetPhysicsEngine(private val density: Float) {

    var vx: Float = 0f
        private set
    var vy: Float = 0f
        private set
    var isGrounded: Boolean = false
        private set
    var currentLedge: PlatformLedge? = null
        private set
    var isShakenAirborne: Boolean = false
        private set

    // Screen-space gravity in m/s^2 (default upright phone: gx=0, gy=+9.81 downward)
    private var gx: Float = 0f
    private var gy: Float = 9.81f

    fun updateSensorGravity(sensorX: Float, sensorY: Float, displayRotation: Int) {
        when (displayRotation) {
            Surface.ROTATION_0 -> {
                gx = -sensorX
                gy = sensorY
            }
            Surface.ROTATION_90 -> {
                gx = sensorY
                gy = sensorX
            }
            Surface.ROTATION_180 -> {
                gx = sensorX
                gy = -sensorY
            }
            Surface.ROTATION_270 -> {
                gx = -sensorY
                gy = -sensorX
            }
            else -> {
                gx = -sensorX
                gy = sensorY
            }
        }
    }

    fun applyShakeImpulse(linearAx: Float, linearAy: Float) {
        val dirX = when {
            abs(linearAx) > 2.0f -> if (linearAx > 0f) -1f else 1f
            else -> if (Random.nextBoolean()) 1f else -1f
        }
        vy = -(560f * density) - (abs(linearAy).coerceAtMost(10f) * 18f * density)
        vx += dirX * (380f * density)
        isGrounded = false
        currentLedge = null
        isShakenAirborne = true
    }

    fun applyJumpImpulse() {
        vy = -(500f * density)
        isGrounded = false
        currentLedge = null
    }

    fun onDragReleased() {
        vx = 0f
        vy = 0f
        isGrounded = false
        currentLedge = null
        isShakenAirborne = false
    }

    fun resetVelocity() {
        vx = 0f
        vy = 0f
        isShakenAirborne = false
    }

    fun step(
        dtSec: Float,
        curX: Int,
        curY: Int,
        petW: Int,
        petH: Int,
        safeBounds: Rect,
        platforms: List<PlatformLedge>,
        usePlatforms: Boolean,
        walkDxPx: Int = 0
    ): PhysicsStepResult {
        val dt = dtSec.coerceIn(0.008f, 0.06f)
        val wasGrounded = isGrounded

        // Apply deadzone to horizontal tilt so holding phone normally doesn't cause jittery sliding
        val effectiveGx = if (abs(gx) > TILT_DEADZONE) {
            (gx - (if (gx > 0f) TILT_DEADZONE else -TILT_DEADZONE))
        } else {
            0f
        }
        // Keep downward pull positive when phone is mostly flat/upright, or follow upside-down tilt
        val effectiveGy = if (abs(gy) < 1.2f) 4.5f else gy

        val accelScale = 210f * density
        vx += effectiveGx * accelScale * dt
        vy += effectiveGy * accelScale * dt

        // Friction when grounded, mild air drag when airborne
        val damping = if (isGrounded) 0.84f else 0.96f
        vx *= damping

        val maxVx = 780f * density
        val maxVy = 1150f * density
        vx = vx.coerceIn(-maxVx, maxVx)
        vy = vy.coerceIn(-maxVy, maxVy)

        val prevBottom = curY + petH
        var nextX = curX + (vx * dt).toInt() + walkDxPx
        var nextY = curY + (vy * dt).toInt()

        // Horizontal screen wall clamping
        val minX = safeBounds.left
        val maxX = (safeBounds.right - petW).coerceAtLeast(minX)
        var hitHorizontalEdge = false
        if (nextX < minX) {
            nextX = minX
            vx = -vx * 0.25f
            hitHorizontalEdge = true
        } else if (nextX > maxX) {
            nextX = maxX
            vx = -vx * 0.25f
            hitHorizontalEdge = true
        }

        // Ceiling clamping
        if (nextY < safeBounds.top) {
            nextY = safeBounds.top
            if (vy < 0f) vy = 0f
        }

        // Check if still supported by current ledge (if walked/slid off edge, start falling!)
        val footInset = (petW * 0.24f).toInt()
        val footLeft = nextX + footInset
        val footRight = nextX + petW - footInset
        val nextBottom = nextY + petH
        val snapTol = (14f * density).toInt()

        var landedNow = false
        var groundedNow = false
        var landedLedge: PlatformLedge? = null

        // One-way platform landing check (only when falling or standing: vy >= 0)
        if (usePlatforms && vy >= 0f && platforms.isNotEmpty()) {
            var bestLedge: PlatformLedge? = null
            for (ledge in platforms) {
                val overlapsX = footRight >= ledge.left && footLeft <= ledge.right
                if (!overlapsX) continue
                val crossedTop = prevBottom <= ledge.topY + snapTol && nextBottom >= ledge.topY
                if (crossedTop) {
                    if (bestLedge == null || ledge.topY < bestLedge.topY) {
                        bestLedge = ledge
                    }
                }
            }
            if (bestLedge != null) {
                nextY = (bestLedge.topY - petH).coerceAtLeast(safeBounds.top)
                if (vy > 480f * density) {
                    // Subtle cute bounce on hard landing
                    vy = -vy * 0.20f
                    groundedNow = false
                } else {
                    vy = 0f
                    groundedNow = true
                    landedLedge = bestLedge
                    landedNow = !wasGrounded
                }
            }
        }

        // Floor collision (safeBounds.bottom)
        val maxY = (safeBounds.bottom - petH).coerceAtLeast(safeBounds.top)
        if (nextY >= maxY) {
            nextY = maxY
            if (vy > 520f * density) {
                vy = -vy * 0.22f
                groundedNow = false
            } else {
                vy = 0f
                groundedNow = true
                landedLedge = null
                landedNow = !wasGrounded
            }
        }

        isGrounded = groundedNow
        currentLedge = landedLedge
        if (groundedNow) {
            isShakenAirborne = false
        }

        return PhysicsStepResult(
            newX = nextX,
            newY = nextY,
            isGrounded = groundedNow,
            justLanded = landedNow,
            hitHorizontalEdge = hitHorizontalEdge,
            isSlidingFromTilt = abs(effectiveGx) > 1.6f,
            isAirborneFromShake = isShakenAirborne
        )
    }

    companion object {
        private const val TILT_DEADZONE = 1.45f
    }
}
