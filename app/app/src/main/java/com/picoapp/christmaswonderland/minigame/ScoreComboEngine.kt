package com.picoapp.christmaswonderland.minigame

import com.picoapp.christmaswonderland.contract.MiniGamePhase
import com.picoapp.christmaswonderland.contract.SpatialConstants
import com.picoapp.christmaswonderland.contract.TutorialStep
import com.picoapp.christmaswonderland.contract.Vec3
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * End-of-round performance rank medal for 《圣诞空投打雪仗》.
 * Thresholds unified with `ui/UiFormatting.kt` (`S >= 1500`, `A >= 800`, `B < 800`).
 */
enum class MiniGameRank(
    val code: String,
    val titleZh: String,
) {
    S("S", "圣诞奇境传说"),
    A("A", "极光神射手"),
    B("B", "冬日雪球新星"),
}

/**
 * Target category spawned by Santa's overhead sleigh airdrop or tutorial practice.
 */
enum class ScoreTargetKind {
    GIFT,
    SNOW_IMP,
}

/**
 * Result emitted whenever a target is caught or hit.
 */
data class ScoreEventResult(
    val kind: ScoreTargetKind,
    val pointsAwarded: Int,
    val totalScore: Int,
    val comboCount: Int,
    val unlockedGoldenTopper: Boolean,
)

/**
 * Pure-JVM kinematic state for a parabolic snowball projectile (meters, Y-up).
 */
data class ProjectileState(
    val position: Vec3,
    val velocity: Vec3,
    val ageSec: Float = 0f,
)

/**
 * Pure-JVM pose evaluated along Santa's curved overhead figure-8 / arc path.
 */
data class SleighOrbitPose(
    val position: Vec3,
    val yawDeg: Float,
    val bankRollDeg: Float,
)

/**
 * Pure-JVM state model for the guided `TUTORIAL -> COUNTDOWN -> PLAYING` onboarding loop.
 */
data class TutorialCountdownProgress(
    val phase: MiniGamePhase = MiniGamePhase.TUTORIAL,
    val step: TutorialStep = TutorialStep.PACK_SNOWBALL,
    val snowballCharge: Float = 0f,
    val countdownSeconds: Int = SpatialConstants.MINIGAME_COUNTDOWN_SEC,
    val countdownAccumulatorSec: Float = 0f,
) {
    val isSnowballReady: Boolean
        get() = snowballCharge >= SpatialConstants.SNOWBALL_READY_THRESHOLD
}

/**
 * Immutable snapshot of the live mini-game score, combo, timer, and rank state.
 */
data class ScoreSnapshot(
    val score: Int,
    val combo: Int,
    val maxCombo: Int,
    val comboDecayRemainingSec: Float,
    val timeRemainingSec: Float,
    val giftsCaught: Int,
    val snowImpsHit: Int,
    val goldenTopperUnlocked: Boolean,
    val rank: MiniGameRank,
    val isFinished: Boolean,
)

/**
 * Pure-JVM scoring, combo, countdown, tutorial, snowball-packing, aim-arc, and projectile
 * physics engine for 《圣诞空投打雪仗》 (zero Android/XR imports for deterministic JVM unit tests).
 *
 * Scoring rules (unified 100% with [SpatialConstants] and `core/WonderlandStore.kt`):
 * - Snow-Imp hit: `IMP_HIT_BASE_SCORE (100) + (combo - 1) * IMP_COMBO_BONUS (25)`
 * - Gift catch: `GIFT_CATCH_SCORE (150)`
 * - Golden Topper unlock: `score >= TOPPER_UNLOCK_SCORE (500)` OR `snowImpsHit >= TOPPER_UNLOCK_HITS (5)`
 * - Final ranks: `S >= 1500`, `A >= 800`, `B < 800`
 * - Round duration: `30.0s` countdown.
 */
class ScoreComboEngine(
    private val durationSec: Float = SpatialConstants.MINIGAME_DURATION_SEC,
    private val comboDecayWindowSec: Float = DEFAULT_COMBO_DECAY_WINDOW_SEC,
    private val topperScoreThreshold: Int = SpatialConstants.TOPPER_UNLOCK_SCORE,
    private val topperHitsThreshold: Int = SpatialConstants.TOPPER_UNLOCK_HITS,
) {
    private var score: Int = 0
    private var combo: Int = 0
    private var maxCombo: Int = 0
    private var comboDecayRemainingSec: Float = 0f
    private var timeRemainingSec: Float = durationSec.coerceAtLeast(0f)
    private var giftsCaught: Int = 0
    private var snowImpsHit: Int = 0
    private var goldenTopperUnlocked: Boolean = false
    private var finished: Boolean = false

    val currentCombo: Int
        get() = combo

    fun reset() {
        score = 0
        combo = 0
        maxCombo = 0
        comboDecayRemainingSec = 0f
        timeRemainingSec = durationSec.coerceAtLeast(0f)
        giftsCaught = 0
        snowImpsHit = 0
        goldenTopperUnlocked = false
        finished = false
    }

    /**
     * Records catching a falling glowing gift box (`SpatialConstants.GIFT_CATCH_SCORE = 150`).
     */
    fun recordGiftCaught(): ScoreEventResult {
        if (finished) {
            return ScoreEventResult(
                kind = ScoreTargetKind.GIFT,
                pointsAwarded = 0,
                totalScore = score,
                comboCount = combo,
                unlockedGoldenTopper = goldenTopperUnlocked,
            )
        }

        val awarded = SpatialConstants.GIFT_CATCH_SCORE
        score += awarded
        giftsCaught += 1
        if (combo > 0) {
            comboDecayRemainingSec = comboDecayWindowSec.coerceAtLeast(0f)
        }
        updateTopperUnlock()

        return ScoreEventResult(
            kind = ScoreTargetKind.GIFT,
            pointsAwarded = awarded,
            totalScore = score,
            comboCount = combo,
            unlockedGoldenTopper = goldenTopperUnlocked,
        )
    }

    /**
     * Records popping a cheeky snow-imp with a snowball:
     * `IMP_HIT_BASE_SCORE (100) + (nextCombo - 1) * IMP_COMBO_BONUS (25)`.
     */
    fun recordSnowImpHit(): ScoreEventResult {
        if (finished) {
            return ScoreEventResult(
                kind = ScoreTargetKind.SNOW_IMP,
                pointsAwarded = 0,
                totalScore = score,
                comboCount = combo,
                unlockedGoldenTopper = goldenTopperUnlocked,
            )
        }

        combo += 1
        maxCombo = max(maxCombo, combo)
        comboDecayRemainingSec = comboDecayWindowSec.coerceAtLeast(0f)

        val awarded = SpatialConstants.IMP_HIT_BASE_SCORE +
            (combo - 1) * SpatialConstants.IMP_COMBO_BONUS
        score += awarded
        snowImpsHit += 1
        updateTopperUnlock()

        return ScoreEventResult(
            kind = ScoreTargetKind.SNOW_IMP,
            pointsAwarded = awarded,
            totalScore = score,
            comboCount = combo,
            unlockedGoldenTopper = goldenTopperUnlocked,
        )
    }

    /**
     * Resets active combo streak to `0` on a missed snowball throw.
     */
    fun recordMiss() {
        combo = 0
        comboDecayRemainingSec = 0f
    }

    /**
     * Advances countdown timer and combo decay window by [dtSec] seconds.
     */
    fun tick(dtSec: Float): ScoreSnapshot {
        if (dtSec <= 0f || finished) {
            return snapshot()
        }

        timeRemainingSec = (timeRemainingSec - dtSec).coerceAtLeast(0f)
        if (timeRemainingSec <= 0f) {
            finished = true
        }

        if (combo > 0) {
            comboDecayRemainingSec = (comboDecayRemainingSec - dtSec).coerceAtLeast(0f)
            if (comboDecayRemainingSec <= 0f) {
                combo = 0
            }
        }

        return snapshot()
    }

    /**
     * Force-finishes the round early (e.g. user pressed stop).
     */
    fun finishEarly(): ScoreSnapshot {
        finished = true
        return snapshot()
    }

    fun snapshot(): ScoreSnapshot = ScoreSnapshot(
        score = score,
        combo = combo,
        maxCombo = maxCombo,
        comboDecayRemainingSec = comboDecayRemainingSec,
        timeRemainingSec = timeRemainingSec,
        giftsCaught = giftsCaught,
        snowImpsHit = snowImpsHit,
        goldenTopperUnlocked = goldenTopperUnlocked,
        rank = rankForScore(score),
        isFinished = finished,
    )

    private fun updateTopperUnlock() {
        if (isGoldenTopperUnlocked(score, snowImpsHit, topperScoreThreshold, topperHitsThreshold)) {
            goldenTopperUnlocked = true
        }
    }

    companion object {
        const val DEFAULT_COMBO_DECAY_WINDOW_SEC: Float = 4.0f

        const val RANK_S_THRESHOLD: Int = 1500
        const val RANK_A_THRESHOLD: Int = 800

        /** Growing preview snowball radius bounds (meters) while packing at `game_snow_mound`. */
        const val PACK_SNOWBALL_MIN_RADIUS_M: Float = 0.008f
        const val PACK_SNOWBALL_MAX_RADIUS_M: Float = 0.044f

        /** Playful MR gravity so parabolic snowball arcs look crisp and readable in 3D space. */
        const val DEFAULT_GRAVITY_M_S2: Float = -4.2f
        const val DEFAULT_AIM_DOT_COUNT: Int = 6
        const val DEFAULT_AIM_ARC_PREVIEW_SEC: Float = 0.42f

        private const val SPHERE_CONTACT_EPSILON: Double = 1e-7

        /**
         * Evaluates final S / A / B rank from total score (`S >= 1500`, `A >= 800`, `B < 800`).
         */
        fun rankForScore(score: Int): MiniGameRank = when {
            score >= RANK_S_THRESHOLD -> MiniGameRank.S
            score >= RANK_A_THRESHOLD -> MiniGameRank.A
            else -> MiniGameRank.B
        }

        /**
         * Returns true when [score] or [impsHit] meets the Golden Topper unlock threshold
         * (`score >= 500 || impsHit >= 5`), matching `MiniGameState.meetsTopperUnlockThreshold`.
         */
        fun isGoldenTopperUnlocked(
            score: Int,
            impsHit: Int = 0,
            scoreThreshold: Int = SpatialConstants.TOPPER_UNLOCK_SCORE,
            hitsThreshold: Int = SpatialConstants.TOPPER_UNLOCK_HITS,
        ): Boolean = score >= scoreThreshold || impsHit >= hitsThreshold

        /**
         * Advances snowball packing charge smoothly in `[0f, 1f]` at [chargeRate] per second.
         */
        fun stepSnowballCharge(
            currentCharge: Float,
            dtSec: Float,
            isPacking: Boolean,
            chargeRate: Float = SpatialConstants.SNOWBALL_PACK_CHARGE_RATE,
        ): Float {
            val safeCurrent = currentCharge.coerceIn(0f, 1f)
            if (!isPacking || dtSec <= 0f) return safeCurrent
            return (safeCurrent + chargeRate * dtSec).coerceIn(0f, 1f)
        }

        /**
         * Returns true once [charge] reaches [SpatialConstants.SNOWBALL_READY_THRESHOLD].
         */
        fun isSnowballReady(
            charge: Float,
            threshold: Float = SpatialConstants.SNOWBALL_READY_THRESHOLD,
        ): Boolean = charge >= threshold

        /**
         * Interpolates visual radius of the packing snowball hovering above `game_snow_mound`
         * smoothly from `0.008m` to `0.044m` as [charge] rises from `0f` to `1f`.
         */
        fun previewSnowballRadiusMeters(
            charge: Float,
            minRadiusM: Float = PACK_SNOWBALL_MIN_RADIUS_M,
            maxRadiusM: Float = PACK_SNOWBALL_MAX_RADIUS_M,
        ): Float {
            val t = charge.coerceIn(0f, 1f)
            return minRadiusM + (maxRadiusM - minRadiusM) * t
        }

        /**
         * Updates tutorial progress when snowball charge changes; advances
         * `PACK_SNOWBALL -> THROW_SNOWBALL` as soon as [nextCharge] reaches the ready threshold.
         */
        fun advanceTutorialWithCharge(
            progress: TutorialCountdownProgress,
            nextCharge: Float,
        ): TutorialCountdownProgress {
            val clamped = nextCharge.coerceIn(0f, 1f)
            if (progress.phase != MiniGamePhase.TUTORIAL) {
                return progress.copy(snowballCharge = clamped)
            }
            val nextStep = if (
                progress.step == TutorialStep.PACK_SNOWBALL &&
                isSnowballReady(clamped)
            ) {
                TutorialStep.THROW_SNOWBALL
            } else {
                progress.step
            }
            return progress.copy(
                step = nextStep,
                snowballCharge = clamped,
            )
        }

        /**
         * Completes `TUTORIAL / THROW_SNOWBALL` and enters the 3-2-1 [MiniGamePhase.COUNTDOWN].
         */
        fun completeTutorialToCountdown(
            progress: TutorialCountdownProgress,
        ): TutorialCountdownProgress {
            if (progress.phase != MiniGamePhase.TUTORIAL) return progress
            return progress.copy(
                phase = MiniGamePhase.COUNTDOWN,
                step = TutorialStep.DONE,
                snowballCharge = 0f,
                countdownSeconds = SpatialConstants.MINIGAME_COUNTDOWN_SEC,
                countdownAccumulatorSec = 0f,
            )
        }

        /**
         * Steps the 3-2-1 countdown (`MiniGamePhase.COUNTDOWN -> MiniGamePhase.PLAYING`),
         * mirroring `WonderlandStore.reduce(TickCountdown)`.
         */
        fun stepCountdown(
            progress: TutorialCountdownProgress,
            dtSec: Float,
        ): TutorialCountdownProgress {
            if (progress.phase != MiniGamePhase.COUNTDOWN || dtSec <= 0f) return progress
            val accum = progress.countdownAccumulatorSec + dtSec
            val wholeSteps = accum.toInt()
            if (wholeSteps <= 0) {
                return progress.copy(countdownAccumulatorSec = accum)
            }
            val remainder = accum - wholeSteps
            val nextCount = (progress.countdownSeconds - wholeSteps).coerceAtLeast(0)
            return if (nextCount <= 0) {
                progress.copy(
                    phase = MiniGamePhase.PLAYING,
                    step = TutorialStep.DONE,
                    countdownSeconds = 0,
                    countdownAccumulatorSec = 0f,
                )
            } else {
                progress.copy(
                    countdownSeconds = nextCount,
                    countdownAccumulatorSec = remainder,
                )
            }
        }

        /**
         * Samples [dotCount] evenly spaced 3D points along the exact parabolic trajectory
         * from [origin] with initial [velocity] under [gravityY] for subtle aim-arc preview dots.
         */
        fun sampleAimArcPoints(
            origin: Vec3,
            velocity: Vec3,
            dotCount: Int = DEFAULT_AIM_DOT_COUNT,
            totalTimeSec: Float = DEFAULT_AIM_ARC_PREVIEW_SEC,
            gravityY: Float = DEFAULT_GRAVITY_M_S2,
        ): List<Vec3> {
            if (dotCount <= 0 || totalTimeSec <= 0f) return emptyList()
            val points = ArrayList<Vec3>(dotCount)
            for (i in 1..dotCount) {
                val t = totalTimeSec * (i.toFloat() / dotCount.toFloat())
                val halfTSq = 0.5f * t * t
                points.add(
                    Vec3(
                        x = origin.x + velocity.x * t,
                        y = origin.y + velocity.y * t + gravityY * halfTSq,
                        z = origin.z + velocity.z * t,
                    ),
                )
            }
            return points
        }

        /**
         * Advances a projectile one parabolic physics step under constant Y-axis gravity.
         *
         * Uses exact constant-acceleration integration over [dtSec]:
         * `p(t + dt) = p(t) + v(t) * dt + 0.5 * g * dt^2`
         * `v(t + dt) = v(t) + g * dt`
         */
        fun stepProjectile(
            state: ProjectileState,
            dtSec: Float,
            gravityY: Float = DEFAULT_GRAVITY_M_S2,
        ): ProjectileState {
            if (dtSec <= 0f) return state
            val halfDtSq = 0.5f * dtSec * dtSec
            val nextPos = Vec3(
                x = state.position.x + state.velocity.x * dtSec,
                y = state.position.y + state.velocity.y * dtSec + gravityY * halfDtSq,
                z = state.position.z + state.velocity.z * dtSec,
            )
            val nextVel = Vec3(
                x = state.velocity.x,
                y = state.velocity.y + gravityY * dtSec,
                z = state.velocity.z,
            )
            return ProjectileState(
                position = nextPos,
                velocity = nextVel,
                ageSec = state.ageSec + dtSec,
            )
        }

        /**
         * Solves exact initial launch velocity from [origin] to hit [target] after [flightTimeSec]
         * under constant vertical acceleration [gravityY].
         */
        fun computeArcVelocity(
            origin: Vec3,
            target: Vec3,
            flightTimeSec: Float,
            gravityY: Float = DEFAULT_GRAVITY_M_S2,
        ): Vec3 {
            val safeFlight = flightTimeSec.coerceAtLeast(0.05f)
            val vx = (target.x - origin.x) / safeFlight
            val vz = (target.z - origin.z) / safeFlight
            val vy = (target.y - origin.y - 0.5f * gravityY * safeFlight * safeFlight) / safeFlight
            return Vec3(vx, vy, vz)
        }

        /**
         * Pure-JVM sphere-sphere intersection test (inclusive of tangent contact within
         * IEEE-754 float precision). Returns `false` if either radius is negative.
         */
        fun intersectsSphere(
            centerA: Vec3,
            radiusA: Float,
            centerB: Vec3,
            radiusB: Float,
        ): Boolean {
            if (radiusA < 0f || radiusB < 0f) return false
            val dx = centerA.x.toDouble() - centerB.x.toDouble()
            val dy = centerA.y.toDouble() - centerB.y.toDouble()
            val dz = centerA.z.toDouble() - centerB.z.toDouble()
            val combinedRadius = radiusA.toDouble() + radiusB.toDouble()
            val distSq = dx * dx + dy * dy + dz * dz
            return distSq <= combinedRadius * combinedRadius + SPHERE_CONTACT_EPSILON
        }

        /**
         * Evaluates Santa's overhead curved figure-8 / arc path around [centerOffset].
         */
        fun evaluateSleighPose(
            timeSec: Float,
            centerOffset: Vec3,
            orbitRadiusM: Float,
            orbitHeightM: Float,
            angularSpeedRadS: Float = SpatialConstants.SLEIGH_ANGULAR_SPEED_RAD_S,
            bobAmplitudeM: Float = SpatialConstants.SLEIGH_BOB_AMPLITUDE_M,
            bobFreqHz: Float = SpatialConstants.SLEIGH_BOB_FREQ_HZ,
        ): SleighOrbitPose {
            val theta = timeSec * angularSpeedRadS
            val sinT = sin(theta.toDouble()).toFloat()
            val cosT = cos(theta.toDouble()).toFloat()
            val sin2T = sin((2.0 * theta)).toFloat()
            val cos2T = cos((2.0 * theta)).toFloat()

            // Smooth horizontal figure-8 (Lissajous curve) hovering above the wonderland stage
            val localX = orbitRadiusM * sinT
            val localZ = orbitRadiusM * 0.48f * sin2T
            val bobY = bobAmplitudeM * sin((2.0 * PI * bobFreqHz * timeSec)).toFloat()
            val localY = orbitHeightM + bobY

            // Analytical velocity tangent for forward heading & festive banking roll
            val dxDt = orbitRadiusM * angularSpeedRadS * cosT
            val dzDt = orbitRadiusM * 0.96f * angularSpeedRadS * cos2T
            val yawRad = atan2(dxDt.toDouble(), dzDt.toDouble())
            val yawDeg = Math.toDegrees(yawRad).toFloat()
            val bankRollDeg = (-sinT * 10f).coerceIn(-12f, 12f)

            return SleighOrbitPose(
                position = Vec3(
                    x = centerOffset.x + localX,
                    y = centerOffset.y + localY,
                    z = centerOffset.z + localZ,
                ),
                yawDeg = yawDeg,
                bankRollDeg = bankRollDeg,
            )
        }
    }
}
