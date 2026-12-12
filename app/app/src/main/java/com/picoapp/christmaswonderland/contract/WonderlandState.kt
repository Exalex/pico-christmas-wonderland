package com.picoapp.christmaswonderland.contract

/**
 * Environment backdrop presentation mode — switchable live at any time without forcing passthrough.
 * Implemented inside the single `Mixed` Stage by toggling the 360-degree opaque
 * `virtual_sanctuary_dome.glb` + snowfield floor for instant zero-reload transitions.
 */
enum class EnvironmentMode(
    val displayNameZh: String,
    val displayNameEn: String,
) {
    PASSTHROUGH_MR("现实融合", "Passthrough MR"),
    VIRTUAL_SANCTUARY("雪夜幻境", "Winter Sanctuary"),
}

/**
 * Spatial surface anchoring mode for the movable & scalable Christmas tree / snow globe.
 */
enum class PlacementSurface(
    val displayNameZh: String,
) {
    FREE_FLOAT("自由悬浮"),
    TABLE_SNAP("已吸附桌面"),
    FLOOR_SNAP("已贴合地面"),
}

/**
 * Spatial scale preset mode inside the Stage.
 */
enum class SpaceMode(
    val displayNameZh: String,
    val displayNameEn: String,
    val stageScale: Float,
) {
    TABLETOP(
        displayNameZh = "桌面魔盒",
        displayNameEn = "Tabletop",
        stageScale = SpatialConstants.TABLETOP_SCALE,
    ),
    ROOM_SCALE(
        displayNameZh = "客厅奇境",
        displayNameEn = "Room Scale",
        stageScale = SpatialConstants.ROOM_SCALE,
    ),
}

/**
 * Refined Nordic winter lighting, snowfall, and aurora theme presets.
 */
enum class WeatherTheme(
    val displayNameZh: String,
    val displayNameEn: String,
) {
    COZY_SNOW("暖冬壁炉", "Nordic Fireside"),
    AURORA_NIGHT("极光星夜", "Aurora Night"),
    FIREWORK_EVE("雪夜焰火", "Firework Eve"),
}

/**
 * Interactive Christmas ornament types earned in the snowball mini-game and hung onto the 6 tree slots.
 */
enum class OrnamentType(
    val displayNameZh: String,
    val displayNameEn: String,
) {
    BAUBLE("鎏金彩球", "Gilded Bauble"),
    STAR("晨星金芒", "Champagne Star"),
    CANDY_CANE("绯红拐杖糖", "Velvet Candy Cane"),
    SNOWMAN("霜雪小人", "Frosted Snowman"),
}

/**
 * Guided Snowball Challenge lifecycle phases:
 * `IDLE -> TUTORIAL -> COUNTDOWN (3..2..1) -> PLAYING (30s) -> COMPLETED`
 */
enum class MiniGamePhase {
    IDLE,
    TUTORIAL,
    COUNTDOWN,
    PLAYING,
    COMPLETED,
}

/**
 * Interactive step-by-step onboarding before the 30s Snowball Guardian challenge begins.
 */
enum class TutorialStep(
    val titleZh: String,
    val instructionZh: String,
) {
    PACK_SNOWBALL(
        titleZh = "步骤 1/2 · 捏雪球",
        instructionZh = "靠近雪堆捏合双指或按住扳机，蓄力揉出一枚冰晶雪球",
    ),
    THROW_SNOWBALL(
        titleZh = "步骤 2/2 · 抛掷命中",
        instructionZh = "瞄准前方目标松手抛掷或轻点发射，体验雪球弧线弹道",
    ),
    DONE(
        titleZh = "准备就绪",
        instructionZh = "倒计时开始，接住礼盒与击中雪怪赢取圣诞树挂件！",
    ),
}

/**
 * An ornament currently snapped into one of the 6 tree slots.
 */
data class PlacedOrnament(
    val slotIndex: Int,
    val type: OrnamentType,
    val scale: Float = 1.0f,
    val placedAtMs: Long = 0L,
)

/**
 * One-shot spatial audio cue emitted by the store for the audio controller to play.
 */
data class AudioCue(
    val assetPath: String,
    val sequenceId: Long,
    val worldPosition: Vec3? = null,
)

/**
 * State slice for the guided Snowball Tutorial & 30-second Snowball Guardian mini-game.
 */
data class MiniGameState(
    val phase: MiniGamePhase = MiniGamePhase.IDLE,
    val tutorialStep: TutorialStep = TutorialStep.PACK_SNOWBALL,
    val countdownSeconds: Int = SpatialConstants.MINIGAME_COUNTDOWN_SEC,
    val countdownAccumulatorSec: Float = 0f,
    val snowballCharge: Float = 0f,
    val timeRemainingSec: Float = SpatialConstants.MINIGAME_DURATION_SEC,
    val score: Int = 0,
    val combo: Int = 0,
    val maxCombo: Int = 0,
    val impsHit: Int = 0,
    val giftsCaught: Int = 0,
    val snowballsThrown: Int = 0,
    val bestScore: Int = 0,
    val earnedGifts: List<OrnamentType> = emptyList(),
    val unlockedTopperThisRound: Boolean = false,
) {
    val meetsTopperUnlockThreshold: Boolean
        get() = score >= SpatialConstants.TOPPER_UNLOCK_SCORE ||
            impsHit >= SpatialConstants.TOPPER_UNLOCK_HITS

    val isSnowballReady: Boolean
        get() = snowballCharge >= SpatialConstants.SNOWBALL_READY_THRESHOLD
}

/**
 * Single immutable V2 source of truth for 《冬日魔盒：空间圣诞奇境工坊》 (SnowGlobe Room MR).
 * Wish Card is intentionally removed per V2 design direction.
 */
data class WonderlandState(
    val environmentMode: EnvironmentMode = EnvironmentMode.PASSTHROUGH_MR,
    val spaceMode: SpaceMode = SpaceMode.TABLETOP,
    val weatherTheme: WeatherTheme = WeatherTheme.COZY_SNOW,
    val treePosition: Vec3 = SpatialConstants.TABLETOP_ANCHOR_OFFSET,
    val treeScale: Float = SpatialConstants.TREE_SCALE_DEFAULT,
    val placementSurface: PlacementSurface = PlacementSurface.FREE_FLOAT,
    val planeSnapEnabled: Boolean = true,
    val eyeGazeScaleEnabled: Boolean = true,
    val isGazingTree: Boolean = false,
    val snappedSurfaceLabel: String? = null,
    val selectedOrnament: OrnamentType = OrnamentType.BAUBLE,
    val ornamentInventory: Map<OrnamentType, Int> = SpatialConstants.STARTER_ORNAMENT_INVENTORY,
    val placedOrnaments: Map<Int, PlacedOrnament> = emptyMap(),
    val isTreeLit: Boolean = false,
    val lightingCeremonyCount: Int = 0,
    val goldenTopperUnlocked: Boolean = false,
    val goldenTopperMounted: Boolean = false,
    val bgmEnabled: Boolean = true,
    val sfxEnabled: Boolean = true,
    val stageYawDeg: Float = 0f,
    val lastFireworkTriggerMs: Long = 0L,
    val lastAudioEvent: AudioCue? = null,
    val miniGame: MiniGameState = MiniGameState(),
) {
    val placedOrnamentCount: Int
        get() = placedOrnaments.size

    val allSlotsFilled: Boolean
        get() = placedOrnaments.size >= SpatialConstants.ORNAMENT_SLOT_COUNT

    val totalInventoryCount: Int
        get() = ornamentInventory.values.sum()

    fun inventoryCount(type: OrnamentType): Int = ornamentInventory[type] ?: 0

    fun hasOrnamentInInventory(type: OrnamentType): Boolean = inventoryCount(type) > 0

    val isPlayingMiniGame: Boolean
        get() = miniGame.phase == MiniGamePhase.PLAYING

    val isMiniGameSessionActive: Boolean
        get() = miniGame.phase == MiniGamePhase.TUTORIAL ||
            miniGame.phase == MiniGamePhase.COUNTDOWN ||
            miniGame.phase == MiniGamePhase.PLAYING

    val effectiveDisplayScale: Float
        get() = if (eyeGazeScaleEnabled && isGazingTree) {
            (treeScale * SpatialConstants.EYE_GAZE_ZOOM_MULTIPLIER)
                .coerceAtMost(SpatialConstants.TREE_SCALE_MAX)
        } else {
            treeScale
        }

    val snowParticleBudget: Int
        get() = when {
            environmentMode == EnvironmentMode.VIRTUAL_SANCTUARY -> SpatialConstants.SNOW_PARTICLES_ROOM
            spaceMode == SpaceMode.ROOM_SCALE || treeScale >= 1.5f -> SpatialConstants.SNOW_PARTICLES_ROOM
            else -> SpatialConstants.SNOW_PARTICLES_TABLETOP
        }
}
