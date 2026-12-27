package com.pocketmischief.app.physics

import android.graphics.Rect
import android.os.SystemClock
import android.view.Surface
import com.pocketmischief.app.accessibility.PlatformLedge
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random

enum class LandingSurface(val targetRotationDeg: Float) {
    BOTTOM(0f),
    LEFT(90f),
    RIGHT(-90f),
    TOP(180f)
}

data class PhysicsStepResult(
    val newX: Int,
    val newY: Int,
    val moved: Boolean,
    val rotationDeg: Float,
    val surface: LandingSurface,
    val isGrounded: Boolean,
    val justLanded: Boolean,
    val hitEdge: Boolean
)

/**
 * v1.5.0 4-Wall Cat Righting Reflex + Flat-on-Table Mode Physics Engine:
 * - Detects when the phone lies flat on a table/floor using hysteresis on (|gz|, hypot(gx, gy))
 *   so tiny tilt sensor noise NEVER spins or tumbles the cat when lying flat.
 * - While flat on a table, smoothly levels rotation to 0 deg and lets CharacterController
 *   drive playful app-to-app walking & parabolic hopping.
 * - When picked up and tilted, seamlessly resumes 2D tilt gravity + 4-Wall Cat Righting Reflex.
 */
class PetPhysicsEngine(private val density: Float) {

    var vx: Float = 0f
        private set
    var vy: Float = 0f
        private set
    var isGrounded: Boolean = false
        private set
    var currentSurface: LandingSurface = LandingSurface.BOTTOM
        private set
    var currentRotationDeg: Float = 0f
        private set
    var currentLedge: PlatformLedge? = null
        private set
    var isShakenAirborne: Boolean = false
        private set

    @Volatile
    var isFlatOnTable: Boolean = false
        private set

    @Volatile
    private var gx: Float = 0f
    @Volatile
    private var gy: Float = 9.81f
    @Volatile
    private var gz: Float = 0f

    private var flatCandidateSinceMs: Long = 0L

    fun updateSensorGravity(sensorX: Float, sensorY: Float, sensorZ: Float = 0f, displayRotation: Int) {
        val mappedGx: Float
        val mappedGy: Float
        when (displayRotation) {
            Surface.ROTATION_0 -> {
                mappedGx = -sensorX
                mappedGy = sensorY
            }
            Surface.ROTATION_90 -> {
                mappedGx = sensorY
                mappedGy = sensorX
            }
            Surface.ROTATION_180 -> {
                mappedGx = sensorX
                mappedGy = -sensorY
            }
            Surface.ROTATION_270 -> {
                mappedGx = -sensorY
                mappedGy = -sensorX
            }
            else -> {
                mappedGx = -sensorX
                mappedGy = sensorY
            }
        }
        gx = mappedGx
        gy = mappedGy
        gz = sensorZ

        // Hysteresis flat-table detector
        val absZ = abs(sensorZ)
        val horizMag = hypot(mappedGx, mappedGy)
        val now = SystemClock.uptimeMillis()
        if (!isFlatOnTable) {
            if (absZ >= FLAT_ENTER_MIN_Z && horizMag <= FLAT_ENTER_MAX_HORIZ) {
                if (flatCandidateSinceMs == 0L) {
                    flatCandidateSinceMs = now
                } else if (now - flatCandidateSinceMs >= FLAT_ENTER_HOLD_MS) {
                    isFlatOnTable = true
                }
            } else {
                flatCandidateSinceMs = 0L
            }
        } else {
            if (horizMag >= FLAT_EXIT_MIN_HORIZ || absZ < FLAT_EXIT_MIN_Z) {
                isFlatOnTable = false
                flatCandidateSinceMs = 0L
            }
        }
    }

    fun applyShakeImpulse(linearAx: Float, linearAy: Float) {
        val randSign = if (Random.nextBoolean()) 1f else -1f
        val impulse = 520f * density
        when (currentSurface) {
            LandingSurface.BOTTOM -> {
                vy = -impulse
                vx += (if (abs(linearAx) > 2f) -linearAx * 35f else randSign * 320f) * density
            }
            LandingSurface.TOP -> {
                vy = impulse
                vx += randSign * 320f * density
            }
            LandingSurface.LEFT -> {
                vx = impulse
                vy += randSign * 320f * density
            }
            LandingSurface.RIGHT -> {
                vx = -impulse
                vy += randSign * 320f * density
            }
        }
        isGrounded = false
        currentLedge = null
        isShakenAirborne = true
    }

    fun applyJumpImpulse() {
        val jumpSpeed = 480f * density
        when (currentSurface) {
            LandingSurface.BOTTOM -> vy = -jumpSpeed
            LandingSurface.TOP -> vy = jumpSpeed
            LandingSurface.LEFT -> vx = jumpSpeed
            LandingSurface.RIGHT -> vx = -jumpSpeed
        }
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

    private fun computeTargetSurface(curGx: Float, curGy: Float): LandingSurface {
        return if (abs(curGy) >= abs(curGx)) {
            if (curGy >= 0f) LandingSurface.BOTTOM else LandingSurface.TOP
        } else {
            if (curGx < 0f) LandingSurface.LEFT else LandingSurface.RIGHT
        }
    }

    private fun stepAngleShortest(current: Float, target: Float, maxStepDeg: Float): Float {
        var diff = ((target - current + 540f) % 360f) - 180f
        if (diff < -180f) diff += 360f
        return if (abs(diff) <= maxStepDeg) {
            target
        } else {
            var next = current + (if (diff > 0f) maxStepDeg else -maxStepDeg)
            if (next > 180f) next -= 360f
            if (next < -180f) next += 360f
            next
        }
    }

    fun step(
        dtSec: Float,
        curX: Int,
        curY: Int,
        petW: Int,
        petH: Int,
        safeBounds: Rect,
        platforms: List<PlatformLedge>,
        usePlatforms: Boolean
    ): PhysicsStepResult {
        // Flat-on-Table Mode: smoothly level to 0 deg, zero wall tumbling or drift!
        if (isFlatOnTable) {
            currentSurface = LandingSurface.BOTTOM
            currentRotationDeg = stepAngleShortest(currentRotationDeg, 0f, RIGHTING_DEG_PER_TICK)
            vx = 0f
            vy = 0f
            isGrounded = true
            currentLedge = null
            isShakenAirborne = false
            return PhysicsStepResult(
                newX = curX,
                newY = curY,
                moved = false,
                rotationDeg = currentRotationDeg,
                surface = LandingSurface.BOTTOM,
                isGrounded = true,
                justLanded = false,
                hitEdge = false
            )
        }

        val dt = dtSec.coerceIn(0.01f, 0.05f)
        val curGx = gx
        val curGy = gy
        val wasGrounded = isGrounded

        // 1. Determine dominant gravity wall & perform pre-impact Cat Righting Reflex!
        val targetSurface = computeTargetSurface(curGx, curGy)
        if (targetSurface != currentSurface) {
            isGrounded = false
            currentLedge = null
            currentSurface = targetSurface
        }
        currentRotationDeg = stepAngleShortest(
            currentRotationDeg,
            currentSurface.targetRotationDeg,
            RIGHTING_DEG_PER_TICK
        )

        // 2. Compute effective 2D gravity with deadzone on the tangential axis
        val effGx: Float
        val effGy: Float
        when (currentSurface) {
            LandingSurface.BOTTOM, LandingSurface.TOP -> {
                effGx = applyDeadzone(curGx, TANGENTIAL_DEADZONE)
                effGy = if (abs(curGy) < 1.2f) (if (currentSurface == LandingSurface.BOTTOM) 4.5f else -4.5f) else curGy
            }
            LandingSurface.LEFT, LandingSurface.RIGHT -> {
                effGx = if (abs(curGx) < 1.2f) (if (currentSurface == LandingSurface.RIGHT) 4.5f else -4.5f) else curGx
                effGy = applyDeadzone(curGy, TANGENTIAL_DEADZONE)
            }
        }

        // Fast-path: if already grounded, stationary, no tangential tilt, and upright on target wall -> skip!
        if (isGrounded &&
            abs(vx) < 2f && abs(vy) < 2f &&
            effGx == 0f && (currentSurface == LandingSurface.BOTTOM || currentSurface == LandingSurface.TOP) &&
            abs(currentRotationDeg - currentSurface.targetRotationDeg) < 0.5f &&
            currentLedge == null
        ) {
            return PhysicsStepResult(
                newX = curX,
                newY = curY,
                moved = false,
                rotationDeg = currentRotationDeg,
                surface = currentSurface,
                isGrounded = true,
                justLanded = false,
                hitEdge = false
            )
        }

        val accelScale = 205f * density
        vx += effGx * accelScale * dt
        vy += effGy * accelScale * dt

        val damping = if (isGrounded) 0.80f else 0.96f
        when (currentSurface) {
            LandingSurface.BOTTOM, LandingSurface.TOP -> vx *= damping
            LandingSurface.LEFT, LandingSurface.RIGHT -> vy *= damping
        }

        val maxSpeed = 980f * density
        vx = vx.coerceIn(-maxSpeed, maxSpeed)
        vy = vy.coerceIn(-maxSpeed, maxSpeed)

        val prevBottom = curY + petH
        var nextX = curX + (vx * dt).toInt()
        var nextY = curY + (vy * dt).toInt()

        val minX = safeBounds.left
        val maxX = (safeBounds.right - petW).coerceAtLeast(minX)
        val minY = safeBounds.top
        val maxY = (safeBounds.bottom - petH).coerceAtLeast(minY)

        var groundedNow = false
        var landedNow = false
        var landedLedge: PlatformLedge? = null
        var hitEdge = false

        // 3. One-way Platform Ledges (when gravity pulls downward toward BOTTOM)
        if (usePlatforms && currentSurface == LandingSurface.BOTTOM && vy >= 0f && platforms.isNotEmpty()) {
            val footInset = (petW * 0.24f).toInt()
            val footLeft = nextX + footInset
            val footRight = nextX + petW - footInset
            val nextBottom = nextY + petH
            val snapTol = (14f * density).toInt()

            var bestLedge: PlatformLedge? = null
            for (ledge in platforms) {
                if (footRight >= ledge.left && footLeft <= ledge.right &&
                    prevBottom <= ledge.topY + snapTol && nextBottom >= ledge.topY
                ) {
                    if (bestLedge == null || ledge.topY < bestLedge.topY) {
                        bestLedge = ledge
                    }
                }
            }
            if (bestLedge != null) {
                nextY = (bestLedge.topY - petH).coerceIn(minY, maxY)
                vy = 0f
                groundedNow = true
                landedLedge = bestLedge
                landedNow = !wasGrounded
                currentRotationDeg = currentSurface.targetRotationDeg
            }
        }

        // 4. 4-Wall Boundary Clamping + Feet-First Landing on ALL 4 Surfaces!
        if (nextX <= minX) {
            nextX = minX
            vx = 0f
            hitEdge = true
            if (currentSurface == LandingSurface.LEFT) {
                groundedNow = true
                landedNow = !wasGrounded
                currentRotationDeg = currentSurface.targetRotationDeg
            }
        } else if (nextX >= maxX) {
            nextX = maxX
            vx = 0f
            hitEdge = true
            if (currentSurface == LandingSurface.RIGHT) {
                groundedNow = true
                landedNow = !wasGrounded
                currentRotationDeg = currentSurface.targetRotationDeg
            }
        }

        if (nextY <= minY) {
            nextY = minY
            vy = 0f
            hitEdge = true
            if (currentSurface == LandingSurface.TOP) {
                groundedNow = true
                landedNow = !wasGrounded
                currentRotationDeg = currentSurface.targetRotationDeg
            }
        } else if (nextY >= maxY) {
            nextY = maxY
            vy = 0f
            hitEdge = true
            if (currentSurface == LandingSurface.BOTTOM) {
                groundedNow = true
                landedNow = !wasGrounded
                landedLedge = null
                currentRotationDeg = currentSurface.targetRotationDeg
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
            moved = (nextX != curX || nextY != curY),
            rotationDeg = currentRotationDeg,
            surface = currentSurface,
            isGrounded = groundedNow,
            justLanded = landedNow,
            hitEdge = hitEdge
        )
    }

    private fun applyDeadzone(value: Float, deadzone: Float): Float {
        return if (abs(value) > deadzone) {
            value - (if (value > 0f) deadzone else -deadzone)
        } else {
            0f
        }
    }

    companion object {
        private const val TANGENTIAL_DEADZONE = 1.45f
        private const val RIGHTING_DEG_PER_TICK = 28f
        private const val FLAT_ENTER_MIN_Z = 7.8f
        private const val FLAT_ENTER_MAX_HORIZ = 3.2f
        private const val FLAT_ENTER_HOLD_MS = 300L
        private const val FLAT_EXIT_MIN_HORIZ = 4.4f
        private const val FLAT_EXIT_MIN_Z = 6.8f
    }
}
