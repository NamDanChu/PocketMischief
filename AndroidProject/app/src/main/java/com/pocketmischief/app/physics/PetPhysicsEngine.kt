package com.pocketmischief.app.physics

import android.graphics.Rect
import android.os.SystemClock
import android.view.Surface
import com.pocketmischief.app.accessibility.PlatformLedge
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.random.Random

enum class LandingSurface(val targetRotationDeg: Float, val gravityAngleDeg: Float) {
    BOTTOM(0f, 90f),
    LEFT(90f, 180f),
    RIGHT(-90f, 0f),
    TOP(180f, -90f)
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
 * v1.6.0 4-Wall Cat Righting Reflex + Tilt-Tolerant Flat-on-Table Physics Engine:
 * - Applies a low-pass filter (alpha = 0.15) to gravity to remove sensor jitter.
 * - Flat-table mode uses angular hysteresis: enters when tilt from horizontal < 25 deg
 *   held for 400 ms, exits only when tilt exceeds > 35 deg.
 * - Wall/gravity direction switching requires a +/-20 deg angular margin past the 45 deg
 *   diagonal (i.e. >= 65 deg from current wall / <= 25 deg from candidate wall) AND 500 ms
 *   persistence before switching, with smooth eased rotation.
 * - Uses active display rotation (including Z Flip cover screen) for axis remapping.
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
    private var filterInitialized: Boolean = false
    private var lastDisplayRotation: Int = -1

    private var flatCandidateSinceMs: Long = 0L
    private var pendingSurface: LandingSurface? = null
    private var pendingSurfaceSinceMs: Long = 0L

    fun resetFilter() {
        filterInitialized = false
        flatCandidateSinceMs = 0L
        pendingSurface = null
        pendingSurfaceSinceMs = 0L
    }

    fun updateSensorGravity(sensorX: Float, sensorY: Float, sensorZ: Float = 0f, displayRotation: Int) {
        if (lastDisplayRotation != displayRotation) {
            lastDisplayRotation = displayRotation
            filterInitialized = false
            pendingSurface = null
            pendingSurfaceSinceMs = 0L
        }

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

        // Low-pass filter gravity (alpha = 0.15)
        if (!filterInitialized) {
            gx = mappedGx
            gy = mappedGy
            gz = sensorZ
            filterInitialized = true
        } else {
            gx += GRAVITY_LPF_ALPHA * (mappedGx - gx)
            gy += GRAVITY_LPF_ALPHA * (mappedGy - gy)
            gz += GRAVITY_LPF_ALPHA * (sensorZ - gz)
        }

        val horizMag = hypot(gx, gy)
        val absZ = abs(gz)
        val tiltFromHorizontalDeg = Math.toDegrees(
            atan2(horizMag.toDouble(), absZ.toDouble().coerceAtLeast(1e-4))
        ).toFloat()

        val now = SystemClock.uptimeMillis()
        if (!isFlatOnTable) {
            if (tiltFromHorizontalDeg < FLAT_ENTER_TILT_DEG) {
                if (flatCandidateSinceMs == 0L) {
                    flatCandidateSinceMs = now
                } else if (now - flatCandidateSinceMs >= FLAT_ENTER_HOLD_MS) {
                    isFlatOnTable = true
                    pendingSurface = null
                    pendingSurfaceSinceMs = 0L
                }
            } else {
                flatCandidateSinceMs = 0L
            }
        } else {
            if (tiltFromHorizontalDeg > FLAT_EXIT_TILT_DEG) {
                isFlatOnTable = false
                flatCandidateSinceMs = 0L
                pendingSurface = null
                pendingSurfaceSinceMs = 0L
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

    private fun angularDistanceDeg(a: Float, b: Float): Float {
        var diff = ((a - b + 540f) % 360f) - 180f
        if (diff < -180f) diff += 360f
        return abs(diff)
    }

    private fun resolveTargetSurfaceWithHysteresis(curGx: Float, curGy: Float, nowMs: Long): LandingSurface {
        val horizMag = hypot(curGx, curGy)
        if (horizMag < WALL_SWITCH_MIN_HORIZ) {
            pendingSurface = null
            pendingSurfaceSinceMs = 0L
            return currentSurface
        }

        val gravAngleDeg = Math.toDegrees(atan2(curGy.toDouble(), curGx.toDouble())).toFloat()
        var bestSurface = currentSurface
        var bestDist = Float.MAX_VALUE
        for (surface in LandingSurface.entries) {
            val d = angularDistanceDeg(gravAngleDeg, surface.gravityAngleDeg)
            if (d < bestDist) {
                bestDist = d
                bestSurface = surface
            }
        }

        if (bestSurface == currentSurface) {
            pendingSurface = null
            pendingSurfaceSinceMs = 0L
            return currentSurface
        }

        val distFromCurrent = angularDistanceDeg(gravAngleDeg, currentSurface.gravityAngleDeg)
        // Require crossing the 45 deg boundary by at least WALL_SWITCH_MARGIN_DEG (20 deg -> >= 65 deg from current)
        val exceedsMargin = (distFromCurrent - bestDist) >= (WALL_SWITCH_MARGIN_DEG * 2f) ||
            distFromCurrent >= (45f + WALL_SWITCH_MARGIN_DEG)

        if (!exceedsMargin) {
            pendingSurface = null
            pendingSurfaceSinceMs = 0L
            return currentSurface
        }

        if (pendingSurface != bestSurface) {
            pendingSurface = bestSurface
            pendingSurfaceSinceMs = nowMs
            return currentSurface
        }

        if (nowMs - pendingSurfaceSinceMs >= WALL_SWITCH_HOLD_MS) {
            pendingSurface = null
            pendingSurfaceSinceMs = 0L
            return bestSurface
        }

        return currentSurface
    }

    private fun easeAngleShortest(current: Float, target: Float): Float {
        var diff = ((target - current + 540f) % 360f) - 180f
        if (diff < -180f) diff += 360f
        val absDiff = abs(diff)
        if (absDiff <= 0.6f) return target
        val step = (absDiff * ROTATION_EASE_FACTOR).coerceIn(ROTATION_MIN_STEP_DEG, ROTATION_MAX_STEP_DEG)
        var next = current + (if (diff > 0f) step else -step)
        if (next > 180f) next -= 360f
        if (next < -180f) next += 360f
        return next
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
        if (isFlatOnTable) {
            currentSurface = LandingSurface.BOTTOM
            currentRotationDeg = easeAngleShortest(currentRotationDeg, 0f)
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
        val nowMs = SystemClock.uptimeMillis()

        // 1. Determine dominant gravity wall with angular margin + 500 ms persistence
        val targetSurface = resolveTargetSurfaceWithHysteresis(curGx, curGy, nowMs)
        if (targetSurface != currentSurface) {
            isGrounded = false
            currentLedge = null
            currentSurface = targetSurface
        }
        currentRotationDeg = easeAngleShortest(currentRotationDeg, currentSurface.targetRotationDeg)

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

        // Fast-path when grounded & stationary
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
            }
        }

        // 4. 4-Wall Boundary Clamping
        if (nextX <= minX) {
            nextX = minX
            vx = 0f
            hitEdge = true
            if (currentSurface == LandingSurface.LEFT) {
                groundedNow = true
                landedNow = !wasGrounded
            }
        } else if (nextX >= maxX) {
            nextX = maxX
            vx = 0f
            hitEdge = true
            if (currentSurface == LandingSurface.RIGHT) {
                groundedNow = true
                landedNow = !wasGrounded
            }
        }

        if (nextY <= minY) {
            nextY = minY
            vy = 0f
            hitEdge = true
            if (currentSurface == LandingSurface.TOP) {
                groundedNow = true
                landedNow = !wasGrounded
            }
        } else if (nextY >= maxY) {
            nextY = maxY
            vy = 0f
            hitEdge = true
            if (currentSurface == LandingSurface.BOTTOM) {
                groundedNow = true
                landedNow = !wasGrounded
                landedLedge = null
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
        private const val GRAVITY_LPF_ALPHA = 0.15f
        private const val TANGENTIAL_DEADZONE = 1.6f
        private const val FLAT_ENTER_TILT_DEG = 25f
        private const val FLAT_ENTER_HOLD_MS = 400L
        private const val FLAT_EXIT_TILT_DEG = 35f
        private const val WALL_SWITCH_MARGIN_DEG = 20f
        private const val WALL_SWITCH_HOLD_MS = 500L
        private const val WALL_SWITCH_MIN_HORIZ = 2.0f
        private const val ROTATION_EASE_FACTOR = 0.22f
        private const val ROTATION_MIN_STEP_DEG = 2.0f
        private const val ROTATION_MAX_STEP_DEG = 16f
    }
}
