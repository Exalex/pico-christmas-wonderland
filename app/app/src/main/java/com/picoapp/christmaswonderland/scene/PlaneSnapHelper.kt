package com.picoapp.christmaswonderland.scene

import com.picoapp.christmaswonderland.contract.EnvironmentMode
import com.picoapp.christmaswonderland.contract.PlacementSurface
import com.picoapp.christmaswonderland.contract.SpatialConstants
import com.picoapp.christmaswonderland.contract.Vec3
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Pure-JVM representation of a horizontal upward plane detected by `PlaneTrackingManager`
 * (or synthesized in tests) for magnetic table/floor snapping in MR.
 */
data class DetectedPlane(
    val id: String,
    val centerPos: Vec3,
    val halfExtents: Pair<Float, Float>,
    val isFloor: Boolean,
    val label: String,
)

/**
 * Result of resolving a candidate 3D stage position against real MR planes or virtual sanctuary surfaces.
 */
data class PlaneSnapResult(
    val snappedPosition: Vec3,
    val surface: PlacementSurface,
    val surfaceLabel: String?,
    val snappedPlaneId: String? = null,
    val isSnapped: Boolean = false,
)

/**
 * Pure-JVM magnetic surface snapping (real MR tables/floors & virtual winter sanctuary surfaces)
 * and eye-gaze ray-sphere intersection helpers.
 */
object PlaneSnapHelper {
    const val VIRTUAL_FLOOR_LABEL: String = "虚拟雪地"
    const val VIRTUAL_TABLE_LABEL: String = "虚拟木桌"
    const val PLANE_EDGE_MARGIN_M: Float = 0.08f
    const val GAZE_MAX_DISTANCE_M: Float = 8.0f

    /**
     * Resolves whether [candidatePos] should snap to a real detected horizontal plane
     * (`PASSTHROUGH_MR`) or virtual snowfield/alpine table (`VIRTUAL_SANCTUARY`).
     */
    fun resolveSnap(
        candidatePos: Vec3,
        environmentMode: EnvironmentMode,
        planeSnapEnabled: Boolean,
        detectedPlanes: List<DetectedPlane>,
        verticalToleranceMeters: Float = SpatialConstants.PLANE_SNAP_VERTICAL_TOLERANCE_M,
    ): PlaneSnapResult {
        if (!planeSnapEnabled || verticalToleranceMeters < 0f) {
            return PlaneSnapResult(
                snappedPosition = candidatePos,
                surface = PlacementSurface.FREE_FLOAT,
                surfaceLabel = null,
                snappedPlaneId = null,
                isSnapped = false,
            )
        }

        return when (environmentMode) {
            EnvironmentMode.VIRTUAL_SANCTUARY -> resolveVirtualSanctuarySnap(
                candidatePos = candidatePos,
                verticalToleranceMeters = verticalToleranceMeters,
            )

            EnvironmentMode.PASSTHROUGH_MR -> resolvePassthroughPlaneSnap(
                candidatePos = candidatePos,
                detectedPlanes = detectedPlanes,
                verticalToleranceMeters = verticalToleranceMeters,
            )
        }
    }

    private fun resolveVirtualSanctuarySnap(
        candidatePos: Vec3,
        verticalToleranceMeters: Float,
    ): PlaneSnapResult {
        val floorDist = abs(candidatePos.y - SpatialConstants.VIRTUAL_SANCTUARY_FLOOR_Y_M)
        val tableDist = abs(candidatePos.y - SpatialConstants.VIRTUAL_SANCTUARY_TABLE_Y_M)

        val canSnapFloor = floorDist <= verticalToleranceMeters
        val canSnapTable = tableDist <= verticalToleranceMeters

        return when {
            canSnapFloor && (!canSnapTable || floorDist <= tableDist) -> PlaneSnapResult(
                snappedPosition = Vec3(
                    x = candidatePos.x,
                    y = SpatialConstants.VIRTUAL_SANCTUARY_FLOOR_Y_M,
                    z = candidatePos.z,
                ),
                surface = PlacementSurface.FLOOR_SNAP,
                surfaceLabel = VIRTUAL_FLOOR_LABEL,
                snappedPlaneId = "virtual_floor",
                isSnapped = true,
            )

            canSnapTable -> PlaneSnapResult(
                snappedPosition = Vec3(
                    x = candidatePos.x,
                    y = SpatialConstants.VIRTUAL_SANCTUARY_TABLE_Y_M,
                    z = candidatePos.z,
                ),
                surface = PlacementSurface.TABLE_SNAP,
                surfaceLabel = VIRTUAL_TABLE_LABEL,
                snappedPlaneId = "virtual_table",
                isSnapped = true,
            )

            else -> PlaneSnapResult(
                snappedPosition = candidatePos,
                surface = PlacementSurface.FREE_FLOAT,
                surfaceLabel = null,
                snappedPlaneId = null,
                isSnapped = false,
            )
        }
    }

    private fun resolvePassthroughPlaneSnap(
        candidatePos: Vec3,
        detectedPlanes: List<DetectedPlane>,
        verticalToleranceMeters: Float,
    ): PlaneSnapResult {
        var bestPlane: DetectedPlane? = null
        var bestVerticalDist = Float.POSITIVE_INFINITY
        var bestHorizontalDistSq = Float.POSITIVE_INFINITY

        for (plane in detectedPlanes) {
            val halfX = plane.halfExtents.first.coerceAtLeast(0f) + PLANE_EDGE_MARGIN_M
            val halfZ = plane.halfExtents.second.coerceAtLeast(0f) + PLANE_EDGE_MARGIN_M
            val dx = abs(candidatePos.x - plane.centerPos.x)
            val dz = abs(candidatePos.z - plane.centerPos.z)
            if (dx > halfX || dz > halfZ) continue

            val dy = abs(candidatePos.y - plane.centerPos.y)
            if (dy > verticalToleranceMeters) continue

            val horizDistSq = dx * dx + dz * dz
            if (dy < bestVerticalDist - 1e-4f ||
                (abs(dy - bestVerticalDist) <= 1e-4f && horizDistSq < bestHorizontalDistSq)
            ) {
                bestVerticalDist = dy
                bestHorizontalDistSq = horizDistSq
                bestPlane = plane
            }
        }

        val chosen = bestPlane ?: return PlaneSnapResult(
            snappedPosition = candidatePos,
            surface = PlacementSurface.FREE_FLOAT,
            surfaceLabel = null,
            snappedPlaneId = null,
            isSnapped = false,
        )

        val isFloorSurface = chosen.isFloor || chosen.centerPos.y < SpatialConstants.TABLE_MIN_HEIGHT_M
        val surface = if (isFloorSurface) PlacementSurface.FLOOR_SNAP else PlacementSurface.TABLE_SNAP
        val resolvedLabel = chosen.label.takeIf { it.isNotBlank() } ?: surface.displayNameZh

        return PlaneSnapResult(
            snappedPosition = Vec3(
                x = candidatePos.x,
                y = chosen.centerPos.y,
                z = candidatePos.z,
            ),
            surface = surface,
            surfaceLabel = resolvedLabel,
            snappedPlaneId = chosen.id,
            isSnapped = true,
        )
    }

    /**
     * Computes a bounding sphere in stage world space covering the snow globe base and Christmas tree
     * for responsive eye-gaze focus detection.
     */
    fun computeTreeGazeSphere(stagePosition: Vec3, stageScale: Float): Pair<Vec3, Float> {
        val safeScale = stageScale.coerceIn(
            SpatialConstants.TREE_SCALE_MIN,
            SpatialConstants.TREE_SCALE_MAX,
        )
        val centerY = stagePosition.y +
            (SpatialConstants.SNOW_GLOBE_BASE_TOP_Y_M + SpatialConstants.TREE_HEIGHT_M * 0.52f) * safeScale
        val radius = 0.34f * safeScale
        return Vec3(stagePosition.x, centerY, stagePosition.z) to radius
    }

    /**
     * Tests whether a ray `(rayOrigin, rayDirection)` intersects a sphere `(sphereCenter, sphereRadius)`
     * in front of the origin within [maxDistanceMeters].
     */
    fun rayIntersectsSphere(
        rayOrigin: Vec3,
        rayDirection: Vec3,
        sphereCenter: Vec3,
        sphereRadius: Float,
        maxDistanceMeters: Float = GAZE_MAX_DISTANCE_M,
    ): Boolean {
        if (sphereRadius <= 0f || maxDistanceMeters <= 0f) return false
        val dirLenSq = rayDirection.x * rayDirection.x +
            rayDirection.y * rayDirection.y +
            rayDirection.z * rayDirection.z
        if (dirLenSq <= 1e-8f) return false

        val invLen = 1f / sqrt(dirLenSq)
        val dx = rayDirection.x * invLen
        val dy = rayDirection.y * invLen
        val dz = rayDirection.z * invLen

        val ocx = sphereCenter.x - rayOrigin.x
        val ocy = sphereCenter.y - rayOrigin.y
        val ocz = sphereCenter.z - rayOrigin.z
        val ocDistSq = ocx * ocx + ocy * ocy + ocz * ocz
        val radiusSq = sphereRadius * sphereRadius

        // Ray origin is already inside the sphere
        if (ocDistSq <= radiusSq) return true

        val proj = ocx * dx + ocy * dy + ocz * dz
        if (proj < 0f || proj > maxDistanceMeters + sphereRadius) return false

        val perpDistSq = ocDistSq - proj * proj
        if (perpDistSq > radiusSq) return false

        val halfChord = sqrt((radiusSq - perpDistSq).coerceAtLeast(0f))
        val nearestHitT = proj - halfChord
        return nearestHitT <= maxDistanceMeters
    }
}
