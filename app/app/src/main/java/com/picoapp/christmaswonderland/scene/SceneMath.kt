package com.picoapp.christmaswonderland.scene

import com.picoapp.christmaswonderland.contract.EnvironmentMode
import com.picoapp.christmaswonderland.contract.PlacementSurface
import com.picoapp.christmaswonderland.contract.SpaceMode
import com.picoapp.christmaswonderland.contract.SpatialConstants
import com.picoapp.christmaswonderland.contract.Vec3
import com.picoapp.christmaswonderland.contract.WonderlandState
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Result of a magnetic ornament snap query against the 6 tree ornament slots.
 */
data class SlotSnapResult(
    val slotIndex: Int,
    val slotPosition: Vec3,
    val distanceMeters: Float,
)

/**
 * Pure-JVM representation of the interpolated SnowGlobe stage root pose.
 */
data class StagePose(
    val scale: Float,
    val position: Vec3,
    val domeOpacity: Float,
    val yawDeg: Float,
)

/**
 * Pure-JVM math utilities for magnetic ornament snapping, damped sinusoidal pendulum swings,
 * tabletop <-> room smooth interpolation, eye-gaze focus zoom, and particle budget calculations.
 *
 * Intentionally free of Android/PICO JNI dependencies so `SceneMathTest` can run fast and
 * deterministically on JVM via `:app:testDebugUnitTest`.
 */
object SceneMath {
    const val TABLETOP_DOME_OPACITY: Float = 0.24f
    const val ROOM_DOME_OPACITY: Float = 0.0f
    const val DOME_HIDE_THRESHOLD: Float = 0.015f
    const val DOME_VISIBLE_MAX_SCALE: Float = 1.45f

    const val DEFAULT_TRANSITION_SPEED: Float = 5.5f
    const val EYE_GAZE_FOCUS_MULTIPLIER: Float = 1.12f

    const val DEFAULT_PENDULUM_FREQ_HZ: Float = 2.4f
    const val DEFAULT_PENDULUM_DAMPING: Float = 2.6f
    const val DEFAULT_PENDULUM_SETTLE_EPS_DEG: Float = 0.25f

    const val MAX_SNOW_PARTICLES_HARD_CAP: Int = 800
    const val MAX_FIREWORK_PARTICLES_HARD_CAP: Int = 500

    /**
     * The 6 ornament snap slots translated into `stageRoot` local coordinates
     * (i.e., `y = slot.y + SNOW_GLOBE_BASE_TOP_Y_M`).
     */
    val STAGE_LOCAL_ORNAMENT_SLOTS: List<Vec3> = SpatialConstants.ORNAMENT_SLOTS.map { slot ->
        Vec3(
            x = slot.x,
            y = slot.y + SpatialConstants.SNOW_GLOBE_BASE_TOP_Y_M,
            z = slot.z,
        )
    }

    /**
     * Tray positions in `stageRoot` local coordinates arranged in a welcoming arc in front of
     * the snow-globe pedestal so the user can effortlessly pinch-grab or tap any earned ornament.
     */
    val ORNAMENT_TRAY_LOCAL_POSITIONS: List<Vec3> = listOf(
        Vec3(-0.18f, 0.045f, 0.31f), // BAUBLE
        Vec3(-0.06f, 0.045f, 0.34f), // STAR
        Vec3(0.06f, 0.045f, 0.34f),  // CANDY_CANE
        Vec3(0.18f, 0.045f, 0.31f),  // SNOWMAN
    )

    fun distance(a: Vec3, b: Vec3): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        val dz = a.z - b.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    /**
     * Finds the nearest ornament slot within [snapRadiusMeters].
     */
    fun findNearestOrnamentSlot(
        position: Vec3,
        slots: List<Vec3> = STAGE_LOCAL_ORNAMENT_SLOTS,
        occupiedSlots: Set<Int> = emptySet(),
        snapRadiusMeters: Float = SpatialConstants.ORNAMENT_SNAP_RADIUS_M,
        allowOccupied: Boolean = true,
    ): SlotSnapResult? {
        if (snapRadiusMeters < 0f || slots.isEmpty()) return null
        var bestIndex = -1
        var bestDist = Float.POSITIVE_INFINITY

        for (index in slots.indices) {
            if (!allowOccupied && index in occupiedSlots) continue
            val d = distance(position, slots[index])
            if (d <= snapRadiusMeters && d < bestDist) {
                bestDist = d
                bestIndex = index
            }
        }

        return if (bestIndex >= 0) {
            SlotSnapResult(
                slotIndex = bestIndex,
                slotPosition = slots[bestIndex],
                distanceMeters = bestDist,
            )
        } else {
            null
        }
    }

    /**
     * Returns the lowest-index unoccupied ornament slot, or `null` if all slots are filled.
     */
    fun findFirstAvailableSlot(
        occupiedSlots: Set<Int>,
        totalSlots: Int = SpatialConstants.ORNAMENT_SLOT_COUNT,
    ): Int? {
        for (i in 0 until totalSlots) {
            if (i !in occupiedSlots) return i
        }
        return null
    }

    /**
     * Evaluates a damped sinusoidal pendulum swing angle in degrees:
     * `theta(t) = amplitudeDeg * exp(-dampingRate * t) * sin(2 * pi * frequencyHz * t)`.
     */
    fun evaluatePendulumAngleDeg(
        amplitudeDeg: Float,
        elapsedSec: Float,
        frequencyHz: Float = DEFAULT_PENDULUM_FREQ_HZ,
        dampingRate: Float = DEFAULT_PENDULUM_DAMPING,
    ): Float {
        if (elapsedSec <= 0f || amplitudeDeg == 0f) return 0f
        val envelope = exp(-dampingRate.coerceAtLeast(0f) * elapsedSec)
        val oscillation = sin(2.0 * PI * frequencyHz * elapsedSec).toFloat()
        return amplitudeDeg * envelope * oscillation
    }

    /**
     * Evaluates the decaying envelope magnitude of a damped pendulum in degrees.
     */
    fun evaluatePendulumEnvelopeDeg(
        amplitudeDeg: Float,
        elapsedSec: Float,
        dampingRate: Float = DEFAULT_PENDULUM_DAMPING,
    ): Float {
        if (elapsedSec <= 0f) return abs(amplitudeDeg)
        return abs(amplitudeDeg) * exp(-dampingRate.coerceAtLeast(0f) * elapsedSec)
    }

    /**
     * Returns true once the pendulum's remaining envelope has decayed below [epsilonDeg].
     */
    fun isPendulumSettled(
        amplitudeDeg: Float,
        elapsedSec: Float,
        dampingRate: Float = DEFAULT_PENDULUM_DAMPING,
        epsilonDeg: Float = DEFAULT_PENDULUM_SETTLE_EPS_DEG,
    ): Boolean = evaluatePendulumEnvelopeDeg(amplitudeDeg, elapsedSec, dampingRate) <= epsilonDeg

    fun lerp(start: Float, end: Float, t: Float): Float {
        val clamped = t.coerceIn(0f, 1f)
        return start + (end - start) * clamped
    }

    fun lerpVec3(start: Vec3, end: Vec3, t: Float): Vec3 {
        val clamped = t.coerceIn(0f, 1f)
        return Vec3(
            x = lerp(start.x, end.x, clamped),
            y = lerp(start.y, end.y, clamped),
            z = lerp(start.z, end.z, clamped),
        )
    }

    /**
     * Wraps an angle in degrees into `[0, 360)`.
     */
    fun normalizeYawDeg(deg: Float): Float = ((deg % 360f) + 360f) % 360f

    /**
     * Shortest-arc angular linear interpolation in degrees across the 0/360 boundary.
     */
    fun lerpAngleDeg(currentDeg: Float, targetDeg: Float, t: Float): Float {
        val clamped = t.coerceIn(0f, 1f)
        val cur = normalizeYawDeg(currentDeg)
        val tgt = normalizeYawDeg(targetDeg)
        var diff = tgt - cur
        if (diff > 180f) diff -= 360f
        if (diff < -180f) diff += 360f
        return normalizeYawDeg(cur + diff * clamped)
    }

    /**
     * Frame-rate-independent exponential smoothing factor `1 - exp(-speed * dt)` in `[0, 1]`.
     */
    fun expSmoothingAlpha(deltaSec: Float, speed: Float = DEFAULT_TRANSITION_SPEED): Float {
        if (deltaSec <= 0f || speed <= 0f) return 0f
        return (1f - exp(-speed * deltaSec)).coerceIn(0f, 1f)
    }

    /**
     * Computes target display scale honoring continuous `treeScale`, `state.effectiveDisplayScale`,
     * and the smooth `1.12f` Eye-Gaze focus magnification when gazing at the Christmas tree.
     */
    fun targetDisplayScale(state: WonderlandState): Float {
        val base = state.treeScale.coerceIn(
            SpatialConstants.TREE_SCALE_MIN,
            SpatialConstants.TREE_SCALE_MAX,
        )
        return if (state.eyeGazeScaleEnabled && state.isGazingTree) {
            val focusZoom = (base * EYE_GAZE_FOCUS_MULTIPLIER)
                .coerceAtMost(SpatialConstants.TREE_SCALE_MAX)
            max(state.effectiveDisplayScale, focusZoom)
        } else {
            state.effectiveDisplayScale.coerceIn(
                SpatialConstants.TREE_SCALE_MIN,
                SpatialConstants.TREE_SCALE_MAX,
            )
        }
    }

    /**
     * Target stage pose for a given [SpaceMode] preset and user yaw rotation.
     */
    fun targetStagePose(mode: SpaceMode, yawDeg: Float = 0f): StagePose = when (mode) {
        SpaceMode.TABLETOP -> StagePose(
            scale = SpatialConstants.TABLETOP_SCALE,
            position = SpatialConstants.TABLETOP_ANCHOR_OFFSET,
            domeOpacity = TABLETOP_DOME_OPACITY,
            yawDeg = normalizeYawDeg(yawDeg),
        )

        SpaceMode.ROOM_SCALE -> StagePose(
            scale = SpatialConstants.ROOM_SCALE,
            position = SpatialConstants.ROOM_ANCHOR_OFFSET,
            domeOpacity = ROOM_DOME_OPACITY,
            yawDeg = normalizeYawDeg(yawDeg),
        )
    }

    /**
     * V2 target stage pose driven by free 3D `treePosition`, continuous `treeScale`,
     * Eye-Gaze focus magnification, and crystal-dome visibility threshold.
     */
    fun targetStagePose(state: WonderlandState): StagePose {
        val displayScale = targetDisplayScale(state)
        val showDome = state.treeScale < DOME_VISIBLE_MAX_SCALE &&
            state.placementSurface != PlacementSurface.FLOOR_SNAP
        return StagePose(
            scale = displayScale,
            position = state.treePosition,
            domeOpacity = if (showDome) TABLETOP_DOME_OPACITY else ROOM_DOME_OPACITY,
            yawDeg = normalizeYawDeg(state.stageYawDeg),
        )
    }

    /**
     * Advances [current] smoothly toward [target] over [deltaSec].
     */
    fun stepStagePose(
        current: StagePose,
        target: StagePose,
        deltaSec: Float,
        speed: Float = DEFAULT_TRANSITION_SPEED,
    ): StagePose {
        val dt = deltaSec.coerceIn(0f, 0.25f)
        val alpha = expSmoothingAlpha(dt, speed)
        return StagePose(
            scale = lerp(current.scale, target.scale, alpha),
            position = lerpVec3(current.position, target.position, alpha),
            domeOpacity = lerp(current.domeOpacity, target.domeOpacity, alpha),
            yawDeg = lerpAngleDeg(current.yawDeg, target.yawDeg, alpha),
        )
    }

    /**
     * Computes a safe active particle budget for continuous 3D snowfall, boosting cleanly during
     * a snow-globe shake gust while always staying under [MAX_SNOW_PARTICLES_HARD_CAP].
     */
    fun snowParticleBudget(mode: SpaceMode, gustActive: Boolean): Int {
        val base = when (mode) {
            SpaceMode.TABLETOP -> SpatialConstants.SNOW_PARTICLES_TABLETOP
            SpaceMode.ROOM_SCALE -> SpatialConstants.SNOW_PARTICLES_ROOM
        }
        val boosted = if (gustActive) (base * 2.5f).toInt() else base
        return boosted.coerceIn(32, MAX_SNOW_PARTICLES_HARD_CAP)
    }

    /**
     * V2 snowfall particle budget adapting to both `EnvironmentMode.VIRTUAL_SANCTUARY` and
     * continuous `treeScale`.
     */
    fun snowParticleBudget(state: WonderlandState, gustActive: Boolean): Int {
        val base = if (state.environmentMode == EnvironmentMode.VIRTUAL_SANCTUARY ||
            state.treeScale >= 1.5f ||
            state.spaceMode == SpaceMode.ROOM_SCALE
        ) {
            SpatialConstants.SNOW_PARTICLES_ROOM
        } else {
            SpatialConstants.SNOW_PARTICLES_TABLETOP
        }
        val boosted = if (gustActive) (base * 2.5f).toInt() else base
        return boosted.coerceIn(32, MAX_SNOW_PARTICLES_HARD_CAP)
    }
}
