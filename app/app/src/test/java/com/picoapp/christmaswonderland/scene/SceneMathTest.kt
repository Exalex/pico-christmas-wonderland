package com.picoapp.christmaswonderland.scene

import com.picoapp.christmaswonderland.contract.EnvironmentMode
import com.picoapp.christmaswonderland.contract.PlacementSurface
import com.picoapp.christmaswonderland.contract.SpaceMode
import com.picoapp.christmaswonderland.contract.SpatialConstants
import com.picoapp.christmaswonderland.contract.Vec3
import com.picoapp.christmaswonderland.contract.WonderlandState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Pure-JVM unit tests for `SceneMath` and `PlaneSnapHelper`:
 * 1. Nearest-slot magnetic ornament snapping & occupied-slot filtering
 * 2. Damped sinusoidal pendulum swing decay & settling threshold
 * 3. Tabletop <-> Room & V2 Eye-Gaze focus magnification smooth interpolation
 * 4. Real MR horizontal table/floor plane snapping (`PASSTHROUGH_MR`)
 * 5. Virtual Winter Sanctuary snowfield/alpine-table snapping (`VIRTUAL_SANCTUARY`)
 * 6. Eye-gaze ray-sphere hit detection against tree bounds
 * 7. Snowfall particle budget safety caps
 */
class SceneMathTest {

    @Test
    fun `findNearestOrnamentSlot snaps to closest slot within magnetic radius`() {
        val targetSlot = SceneMath.STAGE_LOCAL_ORNAMENT_SLOTS[2]
        val slightlyOffset = Vec3(
            x = targetSlot.x + 0.02f,
            y = targetSlot.y - 0.015f,
            z = targetSlot.z + 0.01f,
        )

        val snap = SceneMath.findNearestOrnamentSlot(
            position = slightlyOffset,
            snapRadiusMeters = SpatialConstants.ORNAMENT_SNAP_RADIUS_M,
        )

        assertNotNull(snap)
        assertEquals(2, snap!!.slotIndex)
        assertTrue(snap.distanceMeters < SpatialConstants.ORNAMENT_SNAP_RADIUS_M)
    }

    @Test
    fun `findNearestOrnamentSlot returns null when outside magnetic radius`() {
        val farAway = Vec3(1.5f, 2.0f, 1.5f)
        val snap = SceneMath.findNearestOrnamentSlot(
            position = farAway,
            snapRadiusMeters = SpatialConstants.ORNAMENT_SNAP_RADIUS_M,
        )
        assertNull(snap)
    }

    @Test
    fun `findNearestOrnamentSlot skips occupied slots when allowOccupied is false`() {
        val slot0 = SceneMath.STAGE_LOCAL_ORNAMENT_SLOTS[0]
        val snapBlocked = SceneMath.findNearestOrnamentSlot(
            position = slot0,
            occupiedSlots = setOf(0),
            snapRadiusMeters = SpatialConstants.ORNAMENT_SNAP_RADIUS_M,
            allowOccupied = false,
        )
        assertNull(snapBlocked)

        val snapAllowed = SceneMath.findNearestOrnamentSlot(
            position = slot0,
            occupiedSlots = setOf(0),
            snapRadiusMeters = SpatialConstants.ORNAMENT_SNAP_RADIUS_M,
            allowOccupied = true,
        )
        assertNotNull(snapAllowed)
        assertEquals(0, snapAllowed!!.slotIndex)
    }

    @Test
    fun `findFirstAvailableSlot finds lowest open index and returns null when full`() {
        assertEquals(0, SceneMath.findFirstAvailableSlot(emptySet()))
        assertEquals(2, SceneMath.findFirstAvailableSlot(setOf(0, 1, 3)))
        assertNull(SceneMath.findFirstAvailableSlot(setOf(0, 1, 2, 3, 4, 5)))
    }

    @Test
    fun `damped pendulum decays monotonically in envelope and settles smoothly`() {
        val amplitude = 30f
        val freq = 2.0f
        val damping = 2.5f

        assertEquals(0f, SceneMath.evaluatePendulumAngleDeg(amplitude, 0f, freq, damping), 1e-4f)

        val quarterPeriod = 1f / (4f * freq)
        val peak1 = SceneMath.evaluatePendulumAngleDeg(amplitude, quarterPeriod, freq, damping)
        assertTrue("First swing peak should be positive, got $peak1", peak1 > 10f)

        val peak2 = SceneMath.evaluatePendulumAngleDeg(amplitude, quarterPeriod + 1f / freq, freq, damping)
        assertTrue("Second peak ($peak2) must decay below first peak ($peak1)", abs(peak2) < abs(peak1))

        val envEarly = SceneMath.evaluatePendulumEnvelopeDeg(amplitude, 0.2f, damping)
        val envMid = SceneMath.evaluatePendulumEnvelopeDeg(amplitude, 1.0f, damping)
        val envLate = SceneMath.evaluatePendulumEnvelopeDeg(amplitude, 3.0f, damping)
        assertTrue(envEarly > envMid && envMid > envLate)

        assertFalse(SceneMath.isPendulumSettled(amplitude, 0.2f, damping))
        assertTrue(SceneMath.isPendulumSettled(amplitude, 3.0f, damping))
    }

    @Test
    fun `tabletop to room stage transition converges smoothly to target pose`() {
        var pose = SceneMath.targetStagePose(SpaceMode.TABLETOP, yawDeg = 0f)
        val roomTarget = SceneMath.targetStagePose(SpaceMode.ROOM_SCALE, yawDeg = 0f)

        assertEquals(SpatialConstants.TABLETOP_SCALE, pose.scale, 1e-4f)
        assertEquals(SpatialConstants.TABLETOP_ANCHOR_OFFSET.y, pose.position.y, 1e-4f)
        assertTrue(pose.domeOpacity > 0.2f)

        var prevScale = pose.scale
        repeat(120) {
            pose = SceneMath.stepStagePose(pose, roomTarget, deltaSec = 1f / 60f)
            assertTrue("Scale should increase monotonically toward room target", pose.scale >= prevScale)
            prevScale = pose.scale
        }

        assertEquals(SpatialConstants.ROOM_SCALE, pose.scale, 0.01f)
        assertEquals(SpatialConstants.ROOM_ANCHOR_OFFSET.y, pose.position.y, 0.01f)
        assertEquals(SpatialConstants.ROOM_ANCHOR_OFFSET.z, pose.position.z, 0.01f)
        assertTrue(pose.domeOpacity < SceneMath.DOME_HIDE_THRESHOLD)
    }

    @Test
    fun `eye gaze focus magnification boosts target scale to 1_12x and clamps at max`() {
        val calm = WonderlandState(treeScale = 1.0f, eyeGazeScaleEnabled = true, isGazingTree = false)
        val gazing = calm.copy(isGazingTree = true)
        val disabled = gazing.copy(eyeGazeScaleEnabled = false)
        val maxGazing = WonderlandState(
            treeScale = SpatialConstants.TREE_SCALE_MAX,
            eyeGazeScaleEnabled = true,
            isGazingTree = true,
        )

        assertEquals(1.0f, SceneMath.targetDisplayScale(calm), 1e-4f)
        assertEquals(1.12f, SceneMath.targetDisplayScale(gazing), 1e-4f)
        assertEquals(1.0f, SceneMath.targetDisplayScale(disabled), 1e-4f)
        assertEquals(SpatialConstants.TREE_SCALE_MAX, SceneMath.targetDisplayScale(maxGazing), 1e-4f)
    }

    @Test
    fun `lerpAngleDeg takes shortest arc across 350 to 10 degree boundary`() {
        val mid = SceneMath.lerpAngleDeg(currentDeg = 350f, targetDeg = 10f, t = 0.5f)
        assertEquals(0f, mid, 1e-3f)

        val midReverse = SceneMath.lerpAngleDeg(currentDeg = 10f, targetDeg = 350f, t = 0.5f)
        assertEquals(0f, midReverse, 1e-3f)
    }

    @Test
    fun `plane snap resolves real MR table and floor planes and respects snap toggle`() {
        val tablePlane = DetectedPlane(
            id = "table_1",
            centerPos = Vec3(0f, 0.78f, -1.0f),
            halfExtents = 0.60f to 0.40f,
            isFloor = false,
            label = "已吸附桌面",
        )
        val floorPlane = DetectedPlane(
            id = "floor_1",
            centerPos = Vec3(0f, 0.0f, -1.5f),
            halfExtents = 2.5f to 2.5f,
            isFloor = true,
            label = "已贴合地面",
        )
        val planes = listOf(tablePlane, floorPlane)

        // Near table -> TABLE_SNAP
        val tableSnap = PlaneSnapHelper.resolveSnap(
            candidatePos = Vec3(0.15f, 0.90f, -1.05f),
            environmentMode = EnvironmentMode.PASSTHROUGH_MR,
            planeSnapEnabled = true,
            detectedPlanes = planes,
        )
        assertTrue(tableSnap.isSnapped)
        assertEquals(PlacementSurface.TABLE_SNAP, tableSnap.surface)
        assertEquals(0.78f, tableSnap.snappedPosition.y, 1e-4f)
        assertEquals("已吸附桌面", tableSnap.surfaceLabel)

        // Near floor -> FLOOR_SNAP
        val floorSnap = PlaneSnapHelper.resolveSnap(
            candidatePos = Vec3(0.20f, 0.14f, -1.60f),
            environmentMode = EnvironmentMode.PASSTHROUGH_MR,
            planeSnapEnabled = true,
            detectedPlanes = planes,
        )
        assertTrue(floorSnap.isSnapped)
        assertEquals(PlacementSurface.FLOOR_SNAP, floorSnap.surface)
        assertEquals(0.0f, floorSnap.snappedPosition.y, 1e-4f)
        assertEquals("已贴合地面", floorSnap.surfaceLabel)

        // High mid-air -> FREE_FLOAT
        val midAir = PlaneSnapHelper.resolveSnap(
            candidatePos = Vec3(0f, 1.55f, -1.0f),
            environmentMode = EnvironmentMode.PASSTHROUGH_MR,
            planeSnapEnabled = true,
            detectedPlanes = planes,
        )
        assertFalse(midAir.isSnapped)
        assertEquals(PlacementSurface.FREE_FLOAT, midAir.surface)
        assertNull(midAir.surfaceLabel)

        // Snap disabled -> always FREE_FLOAT
        val disabled = PlaneSnapHelper.resolveSnap(
            candidatePos = Vec3(0f, 0.79f, -1.0f),
            environmentMode = EnvironmentMode.PASSTHROUGH_MR,
            planeSnapEnabled = false,
            detectedPlanes = planes,
        )
        assertFalse(disabled.isSnapped)
        assertEquals(PlacementSurface.FREE_FLOAT, disabled.surface)
    }

    @Test
    fun `plane snap resolves virtual winter sanctuary floor and alpine tabletop`() {
        val virtualFloor = PlaneSnapHelper.resolveSnap(
            candidatePos = Vec3(0.2f, 0.12f, -1.8f),
            environmentMode = EnvironmentMode.VIRTUAL_SANCTUARY,
            planeSnapEnabled = true,
            detectedPlanes = emptyList(),
        )
        assertTrue(virtualFloor.isSnapped)
        assertEquals(PlacementSurface.FLOOR_SNAP, virtualFloor.surface)
        assertEquals(SpatialConstants.VIRTUAL_SANCTUARY_FLOOR_Y_M, virtualFloor.snappedPosition.y, 1e-4f)
        assertEquals(PlaneSnapHelper.VIRTUAL_FLOOR_LABEL, virtualFloor.surfaceLabel)

        val virtualTable = PlaneSnapHelper.resolveSnap(
            candidatePos = Vec3(-0.1f, 0.94f, -1.1f),
            environmentMode = EnvironmentMode.VIRTUAL_SANCTUARY,
            planeSnapEnabled = true,
            detectedPlanes = emptyList(),
        )
        assertTrue(virtualTable.isSnapped)
        assertEquals(PlacementSurface.TABLE_SNAP, virtualTable.surface)
        assertEquals(SpatialConstants.VIRTUAL_SANCTUARY_TABLE_Y_M, virtualTable.snappedPosition.y, 1e-4f)
        assertEquals(PlaneSnapHelper.VIRTUAL_TABLE_LABEL, virtualTable.surfaceLabel)

        val floating = PlaneSnapHelper.resolveSnap(
            candidatePos = Vec3(0f, 1.45f, -1.1f),
            environmentMode = EnvironmentMode.VIRTUAL_SANCTUARY,
            planeSnapEnabled = true,
            detectedPlanes = emptyList(),
        )
        assertFalse(floating.isSnapped)
        assertEquals(PlacementSurface.FREE_FLOAT, floating.surface)
    }

    @Test
    fun `eye gaze ray sphere intersection detects direct look and rejects look-away`() {
        val stagePos = Vec3(0f, 0.98f, -1.05f)
        val (center, radius) = PlaneSnapHelper.computeTreeGazeSphere(stagePos, stageScale = 1.0f)

        // User standing at (0, 1.45, 0) looking straight toward tree center
        val eyeOrigin = Vec3(0f, 1.45f, 0f)
        val aimAtTree = Vec3(
            center.x - eyeOrigin.x,
            center.y - eyeOrigin.y,
            center.z - eyeOrigin.z,
        )
        assertTrue(PlaneSnapHelper.rayIntersectsSphere(eyeOrigin, aimAtTree, center, radius))

        // Looking 90 degrees to the right misses the tree
        assertFalse(PlaneSnapHelper.rayIntersectsSphere(eyeOrigin, Vec3(1f, 0f, 0f), center, radius))

        // Looking straight backward (+Z) misses the tree
        assertFalse(PlaneSnapHelper.rayIntersectsSphere(eyeOrigin, Vec3(0f, 0f, 1f), center, radius))
    }

    @Test
    fun `snowParticleBudget respects tabletop room virtual sanctuary and gust hard cap`() {
        val tabletopCalm = SceneMath.snowParticleBudget(SpaceMode.TABLETOP, gustActive = false)
        val roomCalm = SceneMath.snowParticleBudget(SpaceMode.ROOM_SCALE, gustActive = false)
        val roomGust = SceneMath.snowParticleBudget(SpaceMode.ROOM_SCALE, gustActive = true)
        val sanctuaryState = WonderlandState(environmentMode = EnvironmentMode.VIRTUAL_SANCTUARY)
        val sanctuaryCalm = SceneMath.snowParticleBudget(sanctuaryState, gustActive = false)

        assertEquals(SpatialConstants.SNOW_PARTICLES_TABLETOP, tabletopCalm)
        assertEquals(SpatialConstants.SNOW_PARTICLES_ROOM, roomCalm)
        assertEquals(SpatialConstants.SNOW_PARTICLES_ROOM, sanctuaryCalm)
        assertTrue(roomGust > roomCalm)
        assertTrue(roomGust <= SceneMath.MAX_SNOW_PARTICLES_HARD_CAP)
    }
}
