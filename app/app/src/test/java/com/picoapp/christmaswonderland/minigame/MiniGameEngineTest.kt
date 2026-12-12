package com.picoapp.christmaswonderland.minigame

import com.picoapp.christmaswonderland.contract.MiniGamePhase
import com.picoapp.christmaswonderland.contract.SpatialConstants
import com.picoapp.christmaswonderland.contract.TutorialStep
import com.picoapp.christmaswonderland.contract.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for V2 [ScoreComboEngine]: unified scoring & combo decay, Golden Topper
 * unlock, S/A/B rank boundaries, 30s countdown, snowball packing charge ramp, aim-arc point
 * sampling, guided tutorial progression, 3-2-1 countdown ticking, parabolic trajectory physics,
 * and sphere collision detection.
 */
class MiniGameEngineTest {

    @Test
    fun unifiedScoring_matchesSpatialConstantsAndWonderlandStore() {
        val engine = ScoreComboEngine()

        // Imp Hit 1: 100 + (1 - 1) * 25 = 100 (combo 1)
        val r1 = engine.recordSnowImpHit()
        assertEquals(1, r1.comboCount)
        assertEquals(SpatialConstants.IMP_HIT_BASE_SCORE, r1.pointsAwarded)
        assertEquals(100, r1.totalScore)

        // Imp Hit 2: 100 + (2 - 1) * 25 = 125 (total 225, combo 2)
        val r2 = engine.recordSnowImpHit()
        assertEquals(2, r2.comboCount)
        assertEquals(125, r2.pointsAwarded)
        assertEquals(225, r2.totalScore)

        // Gift catch: +150 (total 375), preserves active combo 2
        val r3 = engine.recordGiftCaught()
        assertEquals(SpatialConstants.GIFT_CATCH_SCORE, r3.pointsAwarded)
        assertEquals(375, r3.totalScore)
        assertEquals(2, r3.comboCount)

        // Imp Hit 3: 100 + (3 - 1) * 25 = 150 (total 525 >= 500 -> unlocks Golden Topper!)
        val r4 = engine.recordSnowImpHit()
        assertEquals(3, r4.comboCount)
        assertEquals(150, r4.pointsAwarded)
        assertEquals(525, r4.totalScore)
        assertTrue(r4.unlockedGoldenTopper)

        val snap = engine.snapshot()
        assertEquals(3, snap.maxCombo)
        assertEquals(1, snap.giftsCaught)
        assertEquals(3, snap.snowImpsHit)
        assertTrue(snap.goldenTopperUnlocked)
    }

    @Test
    fun comboDecayWindow_preservesStreakWithinWindowAndResetsAfterTimeoutOrMiss() {
        val engine = ScoreComboEngine(comboDecayWindowSec = 3.0f)

        engine.recordSnowImpHit() // combo 1
        engine.recordSnowImpHit() // combo 2
        assertEquals(2, engine.currentCombo)

        // Tick 2.5s -> still inside 3.0s decay window
        val midSnap = engine.tick(2.5f)
        assertEquals(2, midSnap.combo)
        assertEquals(0.5f, midSnap.comboDecayRemainingSec, 0.0001f)

        // Gift catch refreshes decay window while keeping combo alive
        engine.recordGiftCaught()
        assertEquals(3.0f, engine.snapshot().comboDecayRemainingSec, 0.0001f)

        // Expire decay window completely -> resets back to 0
        val expiredSnap = engine.tick(3.05f)
        assertEquals(0, expiredSnap.combo)
        assertEquals(0f, expiredSnap.comboDecayRemainingSec, 0.0001f)

        // Build streak again then miss -> immediate reset to 0
        engine.recordSnowImpHit() // combo 1
        engine.recordSnowImpHit() // combo 2
        assertEquals(2, engine.currentCombo)
        engine.recordMiss()
        assertEquals(0, engine.currentCombo)
    }

    @Test
    fun goldenTopperUnlock_triggersByScore500Or5Hits() {
        assertFalse(ScoreComboEngine.isGoldenTopperUnlocked(score = 499, impsHit = 4))
        assertTrue(ScoreComboEngine.isGoldenTopperUnlocked(score = 500, impsHit = 0))
        assertTrue(ScoreComboEngine.isGoldenTopperUnlocked(score = 300, impsHit = 5))

        // 4 gifts (600 pts) unlocks by score threshold
        val engine = ScoreComboEngine()
        assertFalse(engine.recordGiftCaught().unlockedGoldenTopper) // 150
        assertFalse(engine.recordGiftCaught().unlockedGoldenTopper) // 300
        assertFalse(engine.recordGiftCaught().unlockedGoldenTopper) // 450
        assertTrue(engine.recordGiftCaught().unlockedGoldenTopper)  // 600 >= 500
    }

    @Test
    fun rankBoundaries_matchUnifiedSABThresholds() {
        assertEquals(MiniGameRank.B, ScoreComboEngine.rankForScore(0))
        assertEquals(MiniGameRank.B, ScoreComboEngine.rankForScore(799))
        assertEquals(MiniGameRank.A, ScoreComboEngine.rankForScore(800))
        assertEquals(MiniGameRank.A, ScoreComboEngine.rankForScore(1499))
        assertEquals(MiniGameRank.S, ScoreComboEngine.rankForScore(1500))
        assertEquals(MiniGameRank.S, ScoreComboEngine.rankForScore(3200))
    }

    @Test
    fun snowballPackingChargeRamp_growsSmoothlyAndScalesPreviewRadius() {
        var charge = 0f
        assertFalse(ScoreComboEngine.isSnowballReady(charge))
        assertEquals(
            ScoreComboEngine.PACK_SNOWBALL_MIN_RADIUS_M,
            ScoreComboEngine.previewSnowballRadiusMeters(charge),
            0.0001f,
        )

        // Not packing -> charge stays constant
        charge = ScoreComboEngine.stepSnowballCharge(charge, dtSec = 0.5f, isPacking = false)
        assertEquals(0f, charge, 0.0001f)

        // Pack for 0.25s at 1.6/s -> 0.40 (not yet ready)
        charge = ScoreComboEngine.stepSnowballCharge(charge, dtSec = 0.25f, isPacking = true)
        assertEquals(0.40f, charge, 0.0001f)
        assertFalse(ScoreComboEngine.isSnowballReady(charge))

        // Pack another 0.25s -> 0.80 (>= 0.65 ready threshold!)
        charge = ScoreComboEngine.stepSnowballCharge(charge, dtSec = 0.25f, isPacking = true)
        assertEquals(0.80f, charge, 0.0001f)
        assertTrue(ScoreComboEngine.isSnowballReady(charge))

        // Over-packing clamps cleanly to 1.0f and max visual radius 0.044m
        charge = ScoreComboEngine.stepSnowballCharge(charge, dtSec = 1.0f, isPacking = true)
        assertEquals(1.0f, charge, 0.0001f)
        assertEquals(
            ScoreComboEngine.PACK_SNOWBALL_MAX_RADIUS_M,
            ScoreComboEngine.previewSnowballRadiusMeters(charge),
            0.0001f,
        )
    }

    @Test
    fun sampleAimArcPoints_matchesAnalyticalParabolicTrajectory() {
        val origin = Vec3(-0.32f, 1.14f, -0.81f)
        val velocity = Vec3(0.8f, 1.6f, -1.5f)
        val totalTime = 0.42f
        val gravity = ScoreComboEngine.DEFAULT_GRAVITY_M_S2

        // Edge cases
        assertTrue(ScoreComboEngine.sampleAimArcPoints(origin, velocity, dotCount = 0).isEmpty())
        assertTrue(ScoreComboEngine.sampleAimArcPoints(origin, velocity, totalTimeSec = 0f).isEmpty())

        val dots = ScoreComboEngine.sampleAimArcPoints(
            origin = origin,
            velocity = velocity,
            dotCount = 6,
            totalTimeSec = totalTime,
            gravityY = gravity,
        )
        assertEquals(6, dots.size)

        // Last dot at t = totalTime must match exact parabolic formula
        val expectedLastX = origin.x + velocity.x * totalTime
        val expectedLastY = origin.y + velocity.y * totalTime + 0.5f * gravity * totalTime * totalTime
        val expectedLastZ = origin.z + velocity.z * totalTime
        assertEquals(expectedLastX, dots.last().x, 0.0001f)
        assertEquals(expectedLastY, dots.last().y, 0.0001f)
        assertEquals(expectedLastZ, dots.last().z, 0.0001f)

        // Trajectory moves forward along -Z monotonically
        for (i in 1 until dots.size) {
            assertTrue(dots[i].z < dots[i - 1].z)
        }
    }

    @Test
    fun tutorialProgressionAnd321Countdown_transitionsSmoothlyToPlaying() {
        var progress = TutorialCountdownProgress()
        assertEquals(MiniGamePhase.TUTORIAL, progress.phase)
        assertEquals(TutorialStep.PACK_SNOWBALL, progress.step)

        // Sub-threshold charge keeps PACK_SNOWBALL step
        progress = ScoreComboEngine.advanceTutorialWithCharge(progress, 0.45f)
        assertEquals(TutorialStep.PACK_SNOWBALL, progress.step)
        assertFalse(progress.isSnowballReady)

        // Reaching ready threshold advances to THROW_SNOWBALL
        progress = ScoreComboEngine.advanceTutorialWithCharge(progress, 0.70f)
        assertEquals(TutorialStep.THROW_SNOWBALL, progress.step)
        assertTrue(progress.isSnowballReady)

        // Completing tutorial throw enters 3-second COUNTDOWN
        progress = ScoreComboEngine.completeTutorialToCountdown(progress)
        assertEquals(MiniGamePhase.COUNTDOWN, progress.phase)
        assertEquals(TutorialStep.DONE, progress.step)
        assertEquals(3, progress.countdownSeconds)
        assertEquals(0f, progress.snowballCharge, 0.0001f)

        // Sub-second tick accumulates without decrementing yet
        progress = ScoreComboEngine.stepCountdown(progress, 0.6f)
        assertEquals(3, progress.countdownSeconds)

        // Crossing 1.0s decrements 3 -> 2
        progress = ScoreComboEngine.stepCountdown(progress, 0.5f)
        assertEquals(2, progress.countdownSeconds)
        assertEquals(MiniGamePhase.COUNTDOWN, progress.phase)

        // Next 1.0s decrements 2 -> 1
        progress = ScoreComboEngine.stepCountdown(progress, 1.0f)
        assertEquals(1, progress.countdownSeconds)

        // Final 1.0s enters PLAYING!
        progress = ScoreComboEngine.stepCountdown(progress, 1.0f)
        assertEquals(0, progress.countdownSeconds)
        assertEquals(MiniGamePhase.PLAYING, progress.phase)
    }

    @Test
    fun countdown30Seconds_finishesCleanlyAndStopsScoringAfterCompletion() {
        val engine = ScoreComboEngine()
        assertEquals(SpatialConstants.MINIGAME_DURATION_SEC, engine.snapshot().timeRemainingSec, 0.0001f)
        assertFalse(engine.snapshot().isFinished)

        // Non-positive dt is safely ignored
        val unchanged = engine.tick(-1.0f)
        assertEquals(30.0f, unchanged.timeRemainingSec, 0.0001f)

        engine.tick(12.5f)
        assertEquals(17.5f, engine.snapshot().timeRemainingSec, 0.001f)
        assertFalse(engine.snapshot().isFinished)

        // Finish countdown past 0 -> clamps to 0f and marks finished
        val endSnap = engine.tick(20.0f)
        assertEquals(0f, endSnap.timeRemainingSec, 0.0001f)
        assertTrue(endSnap.isFinished)

        // Scoring after completion awards 0 points
        val postFinish = engine.recordSnowImpHit()
        assertEquals(0, postFinish.pointsAwarded)
        assertEquals(0, postFinish.totalScore)

        // Reset restores fresh 30s state
        engine.reset()
        val fresh = engine.snapshot()
        assertEquals(30.0f, fresh.timeRemainingSec, 0.0001f)
        assertFalse(fresh.isFinished)
        assertEquals(0, fresh.score)
        assertEquals(0, fresh.combo)
    }

    @Test
    fun stepProjectile_integratesParabolicGravityAccurately() {
        val initial = ProjectileState(
            position = Vec3(0f, 1.0f, 0f),
            velocity = Vec3(2.0f, 4.0f, -3.0f),
            ageSec = 0f,
        )

        assertEquals(initial, ScoreComboEngine.stepProjectile(initial, 0f, gravityY = -9.8f))
        assertEquals(initial, ScoreComboEngine.stepProjectile(initial, -0.1f, gravityY = -9.8f))

        val stepped = ScoreComboEngine.stepProjectile(initial, dtSec = 0.5f, gravityY = -4.0f)
        assertEquals(1.0f, stepped.position.x, 0.0001f)
        assertEquals(2.5f, stepped.position.y, 0.0001f)
        assertEquals(-1.5f, stepped.position.z, 0.0001f)
        assertEquals(2.0f, stepped.velocity.x, 0.0001f)
        assertEquals(2.0f, stepped.velocity.y, 0.0001f)
        assertEquals(-3.0f, stepped.velocity.z, 0.0001f)
        assertEquals(0.5f, stepped.ageSec, 0.0001f)
    }

    @Test
    fun computeArcVelocity_landsPreciselyOnTargetAfterFlightTime() {
        val origin = Vec3(-0.32f, 1.14f, -0.81f)
        val target = Vec3(0.16f, 1.32f, -1.05f)
        val flightTime = 0.40f
        val gravity = ScoreComboEngine.DEFAULT_GRAVITY_M_S2

        val launchVel = ScoreComboEngine.computeArcVelocity(origin, target, flightTime, gravity)
        var state = ProjectileState(origin, launchVel)
        val steps = 40
        val dt = flightTime / steps
        repeat(steps) {
            state = ScoreComboEngine.stepProjectile(state, dt, gravity)
        }

        assertEquals(target.x, state.position.x, 0.002f)
        assertEquals(target.y, state.position.y, 0.002f)
        assertEquals(target.z, state.position.z, 0.002f)
    }

    @Test
    fun intersectsSphere_handlesOverlapTangentMissAndNegativeRadiusEdgeCases() {
        val origin = Vec3(0f, 0f, 0f)

        assertTrue(ScoreComboEngine.intersectsSphere(origin, 0.05f, Vec3(0.06f, 0f, 0f), 0.05f))
        assertTrue(ScoreComboEngine.intersectsSphere(origin, 0.04f, Vec3(0.10f, 0f, 0f), 0.06f))
        assertFalse(ScoreComboEngine.intersectsSphere(origin, 0.04f, Vec3(0.101f, 0f, 0f), 0.06f))
        assertTrue(ScoreComboEngine.intersectsSphere(origin, 0.10f, Vec3(0.1f, 0.1f, 0.1f), 0.08f))
        assertFalse(ScoreComboEngine.intersectsSphere(origin, 0.10f, Vec3(0.1f, 0.1f, 0.1f), 0.07f))
        assertTrue(ScoreComboEngine.intersectsSphere(origin, 0.0f, Vec3(0.03f, 0.04f, 0f), 0.05f))
        assertFalse(ScoreComboEngine.intersectsSphere(origin, -0.05f, origin, 0.10f))
        assertFalse(ScoreComboEngine.intersectsSphere(origin, 0.10f, origin, -0.01f))
    }

    @Test
    fun evaluateSleighPose_adaptsRadiusAndHeightSmoothlyBetweenModes() {
        val tabletopPose = ScoreComboEngine.evaluateSleighPose(
            timeSec = 1.25f,
            centerOffset = SpatialConstants.TABLETOP_ANCHOR_OFFSET,
            orbitRadiusM = SpatialConstants.SLEIGH_ORBIT_RADIUS_TABLETOP_M,
            orbitHeightM = SpatialConstants.SLEIGH_ORBIT_HEIGHT_M,
        )
        val roomPose = ScoreComboEngine.evaluateSleighPose(
            timeSec = 1.25f,
            centerOffset = SpatialConstants.ROOM_ANCHOR_OFFSET,
            orbitRadiusM = SpatialConstants.SLEIGH_ORBIT_RADIUS_ROOM_M,
            orbitHeightM = 1.48f,
        )

        assertTrue(tabletopPose.position.x.isFinite())
        assertTrue(tabletopPose.yawDeg.isFinite())
        assertTrue(kotlin.math.abs(roomPose.position.x) > kotlin.math.abs(tabletopPose.position.x))
    }
}
