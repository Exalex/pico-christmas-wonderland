package com.picoapp.christmaswonderland.contract

/**
 * Pure-JVM 3D vector (meters, Y-up right-handed) shared across contract/core/scene
 * without pulling native SDK JNI classes into pure-JVM unit tests.
 */
data class Vec3(
    val x: Float,
    val y: Float,
    val z: Float,
)

/**
 * Frozen V2 spatial dimensions, slot coordinates, free-move/scale bounds, eye-gaze zoom,
 * virtual sanctuary heights, particle budgets, and guided mini-game tuning numbers.
 *
 * Stage Coordinate Convention (verified on PICO OS 6.3.1):
 * `DefaultStage` (`StageStyle.Mixed`) uses floor-level `Y = 0.0m` with standing eye height ~1.45m
 * and forward along `-Z`. Switching between `PASSTHROUGH_MR` and `VIRTUAL_SANCTUARY` toggles the
 * 360-degree opaque `virtual_sanctuary_dome.glb` + snowfield floor inside the same `Mixed` Stage
 * for instant zero-reload switching while keeping `PlaneTrackingManager`, `EyeTrackingProvider`,
 * `SpatialAudioController`, and real upper-limb rendering (`upperlimb=1`) continuously alive.
 */
object SpatialConstants {
    // --- Stage Scale & Free-Scale Bounds ---
    const val TABLETOP_SCALE: Float = 1.0f
    const val ROOM_SCALE: Float = 2.0f
    const val TREE_SCALE_MIN: Float = 0.45f
    const val TREE_SCALE_MAX: Float = 2.60f
    const val TREE_SCALE_DEFAULT: Float = 1.0f
    const val TREE_SCALE_TABLE_SNAP: Float = 0.85f
    const val TREE_SCALE_FLOOR_SNAP: Float = 2.0f
    const val EYE_GAZE_ZOOM_MULTIPLIER: Float = 1.06f

    // --- Stage Anchor Offsets (meters, Y-up, -Z forward; DefaultStage Y=0 is floor) ---
    val TABLETOP_ANCHOR_OFFSET: Vec3 = Vec3(0f, 0.98f, -1.05f)
    val ROOM_ANCHOR_OFFSET: Vec3 = Vec3(0f, 0.0f, -1.85f)

    // --- Virtual Sanctuary Surface Heights ---
    const val VIRTUAL_SANCTUARY_FLOOR_Y_M: Float = 0.0f
    const val VIRTUAL_SANCTUARY_TABLE_Y_M: Float = 0.86f
    const val PLANE_SNAP_VERTICAL_TOLERANCE_M: Float = 0.22f
    const val TABLE_MIN_HEIGHT_M: Float = 0.35f
    const val TABLE_MAX_HEIGHT_M: Float = 1.35f

    // --- Verified Model Dimensions (tabletop 1.0x baseline, meters) ---
    const val SNOW_GLOBE_DIAMETER_M: Float = 0.567f
    const val SNOW_GLOBE_BASE_HEIGHT_M: Float = 0.115f
    const val SNOW_GLOBE_BASE_TOP_Y_M: Float = 0.092f
    const val TREE_HEIGHT_M: Float = 0.451f
    const val TOPPER_SOCKET_Y_M: Float = SNOW_GLOBE_BASE_TOP_Y_M + TREE_HEIGHT_M // 0.543m

    // --- Interactive Snow Mound & Auxiliary Props (local to stage root, meters) ---
    val SNOW_MOUND_LOCAL_OFFSET: Vec3 = Vec3(-0.32f, 0.0f, 0.24f)
    val CABIN_LOCAL_POS: Vec3 = Vec3(-0.145f, SNOW_GLOBE_BASE_TOP_Y_M, 0.075f)
    const val CABIN_YAW_DEG: Float = 28f

    val BASE_GIFT_POSITIONS: List<Vec3> = listOf(
        Vec3(0.130f, SNOW_GLOBE_BASE_TOP_Y_M, 0.095f),
        Vec3(0.065f, SNOW_GLOBE_BASE_TOP_Y_M, 0.145f),
        Vec3(-0.080f, SNOW_GLOBE_BASE_TOP_Y_M, 0.145f),
    )

    // --- 6 Ornament Snap Slots (local to tree base y=0, meters) ---
    const val ORNAMENT_SLOT_COUNT: Int = 6
    const val ORNAMENT_SNAP_RADIUS_M: Float = 0.075f

    val ORNAMENT_SLOTS: List<Vec3> = listOf(
        Vec3(-0.115f, 0.145f, 0.095f), // Slot 0: lower front-left
        Vec3(0.115f, 0.145f, 0.095f),  // Slot 1: lower front-right
        Vec3(-0.095f, 0.235f, 0.055f), // Slot 2: mid left
        Vec3(0.095f, 0.235f, 0.055f),  // Slot 3: mid right
        Vec3(-0.052f, 0.325f, 0.058f), // Slot 4: upper front-left
        Vec3(0.052f, 0.325f, 0.058f),  // Slot 5: upper front-right
    )

    // --- Starter Ornament Inventory (user earns additional ornaments via Snowball Mini-Game!) ---
    val STARTER_ORNAMENT_INVENTORY: Map<OrnamentType, Int> = mapOf(
        OrnamentType.BAUBLE to 1,
        OrnamentType.STAR to 1,
        OrnamentType.CANDY_CANE to 0,
        OrnamentType.SNOWMAN to 0,
    )

    // --- Santa Sleigh Orbit Parameters ---
    const val SLEIGH_ORBIT_RADIUS_TABLETOP_M: Float = 0.55f
    const val SLEIGH_ORBIT_RADIUS_ROOM_M: Float = 1.45f
    const val SLEIGH_ORBIT_HEIGHT_M: Float = 0.62f
    const val SLEIGH_ANGULAR_SPEED_RAD_S: Float = 0.55f
    const val SLEIGH_BOB_AMPLITUDE_M: Float = 0.035f
    const val SLEIGH_BOB_FREQ_HZ: Float = 0.45f

    // --- Floating Spatial Control Panel Defaults (DefaultStage floor-space Y) ---
    val CONTROL_PANEL_OFFSET_M: Vec3 = Vec3(0.56f, 1.32f, -1.00f)
    const val CONTROL_PANEL_YAW_DEG: Float = -22f

    // --- Particle Budgets (Mobile XR 72/90Hz Safe) ---
    const val SNOW_PARTICLES_TABLETOP: Int = 80
    const val SNOW_PARTICLES_ROOM: Int = 160
    const val FIREWORK_BURST_PARTICLES: Int = 32
    const val MAX_ACTIVE_PARTICLES: Int = 220

    // --- Guided Snowball Tutorial & Mini-Game Constants ---
    const val MINIGAME_COUNTDOWN_SEC: Int = 3
    const val MINIGAME_DURATION_SEC: Float = 30.0f
    const val SNOWBALL_PACK_CHARGE_RATE: Float = 1.6f
    const val SNOWBALL_READY_THRESHOLD: Float = 0.65f
    const val MAX_CONCURRENT_SNOW_IMPS: Int = 3
    const val IMP_SPAWN_MIN_RADIUS_M: Float = 0.42f
    const val IMP_SPAWN_MAX_RADIUS_M: Float = 0.75f
    const val IMP_LIFETIME_SEC: Float = 3.2f
    const val SNOWBALL_HIT_RADIUS_M: Float = 0.07f
    const val GIFT_DROP_INTERVAL_SEC: Float = 7.0f

    const val IMP_HIT_BASE_SCORE: Int = 100
    const val IMP_COMBO_BONUS: Int = 25
    const val GIFT_CATCH_SCORE: Int = 150
    const val TOPPER_UNLOCK_SCORE: Int = 500
    const val TOPPER_UNLOCK_HITS: Int = 5
}
