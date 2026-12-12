package com.picoapp.christmaswonderland.ui

import com.picoapp.christmaswonderland.contract.EnvironmentMode
import com.picoapp.christmaswonderland.contract.OrnamentType
import com.picoapp.christmaswonderland.contract.PlacementSurface
import com.picoapp.christmaswonderland.contract.SpatialConstants
import com.picoapp.christmaswonderland.contract.TutorialStep
import com.picoapp.christmaswonderland.contract.Vec3
import com.picoapp.christmaswonderland.contract.WeatherTheme
import com.picoapp.christmaswonderland.contract.WonderlandAction
import com.picoapp.christmaswonderland.contract.WonderlandState
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Shared SpatialView `AttachmentPanel` IDs and recommended physical dimensions/positions
 * for V2 `HomeStage.kt` integration (DefaultStage floor-space Y, meters, -Z forward).
 *
 * Wish Card is intentionally removed in V2.
 */
object SpatialUiLayout {
    const val CONTROL_DOCK_ATTACHMENT_ID: String = "control_dock"
    const val MINIGAME_HUD_ATTACHMENT_ID: String = "minigame_hud"

    // Recommended dp dimensions for each AttachmentPanel
    const val CONTROL_DOCK_WIDTH_DP: Int = 440
    const val CONTROL_DOCK_HEIGHT_DP: Int = 520
    const val MINIGAME_HUD_WIDTH_DP: Int = 390
    const val MINIGAME_HUD_HEIGHT_DP: Int = 340

    // Recommended 3D positions in DefaultStage floor-space (meters, Y=0 floor, ~1.45m eye height)
    val CONTROL_DOCK_POSITION_M: Vec3 = SpatialConstants.CONTROL_PANEL_OFFSET_M
    const val CONTROL_DOCK_YAW_DEG: Float = SpatialConstants.CONTROL_PANEL_YAW_DEG

    /** Symmetrical left-side floating HUD opposite the right-hand control dock. */
    val MINIGAME_HUD_POSITION_M: Vec3 = Vec3(-0.56f, 1.34f, -1.00f)
    const val MINIGAME_HUD_YAW_DEG: Float = 22f
}

/**
 * Minimalist S / A / B rank classification for Snowball Challenge harvest summary.
 */
enum class MiniGameRank(
    val code: String,
    val titleZh: String,
    val praiseZh: String,
    val minScore: Int,
) {
    S(
        code = "S",
        titleZh = "奇境大师",
        praiseZh = "精准从容，满载圣诞挂饰而归",
        minScore = 1500,
    ),
    A(
        code = "A",
        titleZh = "极光投手",
        praiseZh = "手感渐入佳境，已收获多件精致礼饰",
        minScore = 800,
    ),
    B(
        code = "B",
        titleZh = "初雪旅人",
        praiseZh = "轻松热身，随时可以再来一局收集更多挂饰",
        minScore = 0,
    );

    companion object {
        fun fromScore(score: Int): MiniGameRank = when {
            score >= S.minScore -> S
            score >= A.minScore -> A
            else -> B
        }
    }
}

/**
 * Pure-JVM formatting and UI helper utilities (100% unit-testable without Android runtime).
 * Follows V2 Nordic Architectural Glass copy rules: clean Chinese typography, zero emojis.
 */
object UiFormatting {
    const val URGENT_COUNTDOWN_THRESHOLD_SEC: Float = 5.0f

    fun computeRank(score: Int): MiniGameRank = MiniGameRank.fromScore(score)

    fun formatRankHeadline(rank: MiniGameRank): String = "${rank.code}级 · ${rank.titleZh}"

    fun formatCountdownSeconds(timeRemainingSec: Float): String {
        if (timeRemainingSec.isNaN() || timeRemainingSec <= 0f) return "0s"
        val roundedUp = ceil(timeRemainingSec.toDouble()).toInt().coerceAtLeast(0)
        return "${roundedUp}s"
    }

    fun isCountdownUrgent(timeRemainingSec: Float): Boolean =
        !timeRemainingSec.isNaN() &&
            timeRemainingSec > 0f &&
            timeRemainingSec <= URGENT_COUNTDOWN_THRESHOLD_SEC

    fun formatScore(score: Int): String =
        String.format(Locale.US, "%,d", score.coerceAtLeast(0))

    fun formatComboBadge(combo: Int): String? =
        if (combo >= 2) "x$combo" else null

    fun formatScaleMultiplier(scale: Float): String {
        val safe = if (scale.isNaN()) SpatialConstants.TREE_SCALE_DEFAULT else {
            scale.coerceIn(SpatialConstants.TREE_SCALE_MIN, SpatialConstants.TREE_SCALE_MAX)
        }
        return String.format(Locale.US, "缩放 %.2f×", safe)
    }

    fun formatChargePercent(charge: Float): String {
        val clamped = if (charge.isNaN()) 0f else charge.coerceIn(0f, 1f)
        return "${(clamped * 100f).roundToInt()}%"
    }

    fun computeTopperProgress(
        score: Int,
        targetScore: Int = SpatialConstants.TOPPER_UNLOCK_SCORE,
    ): Float {
        if (targetScore <= 0) return 1f
        return (score.coerceAtLeast(0).toFloat() / targetScore.toFloat()).coerceIn(0f, 1f)
    }

    fun formatTopperProgressLabel(
        score: Int,
        targetScore: Int = SpatialConstants.TOPPER_UNLOCK_SCORE,
        unlocked: Boolean = false,
    ): String {
        val clampedScore = score.coerceAtLeast(0)
        return if (unlocked || clampedScore >= targetScore) {
            "金星树顶已解锁"
        } else {
            "金星树顶进度 ${formatScore(clampedScore)} / ${formatScore(targetScore)}"
        }
    }

    fun formatSurfaceAndInventorySubtitle(state: WonderlandState): String {
        val surface = state.snappedSurfaceLabel ?: when (state.placementSurface) {
            PlacementSurface.FREE_FLOAT -> "自由摆放"
            PlacementSurface.TABLE_SNAP -> "已吸附桌面"
            PlacementSurface.FLOOR_SNAP -> "已贴合地面"
        }
        val gazeNote = if (state.eyeGazeScaleEnabled && state.isGazingTree) " · 凝视放大" else ""
        return "$surface · 可挂饰品 ${state.totalInventoryCount}$gazeNote"
    }

    fun environmentModeLabel(mode: EnvironmentMode): String = when (mode) {
        EnvironmentMode.PASSTHROUGH_MR -> "现实透视"
        EnvironmentMode.VIRTUAL_SANCTUARY -> "雪夜幻境"
    }

    fun weatherThemeLabel(theme: WeatherTheme): String = when (theme) {
        WeatherTheme.COZY_SNOW -> "暖冬微光"
        WeatherTheme.AURORA_NIGHT -> "北欧极光"
        WeatherTheme.FIREWORK_EVE -> "静谧星夜"
    }

    fun tutorialStepBadge(step: TutorialStep): String = when (step) {
        TutorialStep.PACK_SNOWBALL -> "教学 1/2"
        TutorialStep.THROW_SNOWBALL -> "教学 2/2"
        TutorialStep.DONE -> "准备就绪"
    }

    fun tutorialStepHeadline(step: TutorialStep): String = when (step) {
        TutorialStep.PACK_SNOWBALL -> "第一步 · 搓出雪球"
        TutorialStep.THROW_SNOWBALL -> "第二步 · 掷出雪球"
        TutorialStep.DONE -> "教学完成"
    }

    fun tutorialStepDescription(step: TutorialStep): String = when (step) {
        TutorialStep.PACK_SNOWBALL -> "轻捏或按住眼前雪堆，搓出一颗完整雪球"
        TutorialStep.THROW_SNOWBALL -> "松手向前轻甩，或点击空中目标掷出雪球；接住礼盒可获得圣诞挂饰"
        TutorialStep.DONE -> "即将进入倒计时，收集礼物装扮你的圣诞树"
    }

    /**
     * Groups earned ornaments in canonical enum order into a calm single-line summary,
     * e.g. `"鎏金彩球 ×2 · 晨星金芒 ×1"`.
     */
    fun formatEarnedGiftsSummary(earnedGifts: List<OrnamentType>): String {
        if (earnedGifts.isEmpty()) return "本局暂未获得新礼饰"
        val counts = earnedGifts.groupingBy { it }.eachCount()
        return OrnamentType.entries
            .mapNotNull { type ->
                val count = counts[type] ?: 0
                if (count > 0) "${type.displayNameZh} ×$count" else null
            }
            .joinToString(" · ")
    }

    /**
     * Builds the `MoveTree` action for the `桌面尺寸` quick placement button.
     */
    fun buildTabletopPlacementAction(environmentMode: EnvironmentMode): WonderlandAction.MoveTree {
        val pos = if (environmentMode == EnvironmentMode.VIRTUAL_SANCTUARY) {
            Vec3(
                SpatialConstants.TABLETOP_ANCHOR_OFFSET.x,
                SpatialConstants.VIRTUAL_SANCTUARY_TABLE_Y_M,
                SpatialConstants.TABLETOP_ANCHOR_OFFSET.z,
            )
        } else {
            SpatialConstants.TABLETOP_ANCHOR_OFFSET
        }
        val label = if (environmentMode == EnvironmentMode.VIRTUAL_SANCTUARY) {
            "虚拟木桌"
        } else {
            "已吸附桌面"
        }
        return WonderlandAction.MoveTree(
            position = pos,
            surface = PlacementSurface.TABLE_SNAP,
            surfaceLabel = label,
            autoAdjustScale = true,
        )
    }

    /**
     * Builds the `MoveTree` action for the `落地摆放` quick placement button.
     */
    fun buildFloorPlacementAction(environmentMode: EnvironmentMode): WonderlandAction.MoveTree {
        val label = if (environmentMode == EnvironmentMode.VIRTUAL_SANCTUARY) {
            "虚拟雪地"
        } else {
            "已贴合地面"
        }
        return WonderlandAction.MoveTree(
            position = SpatialConstants.ROOM_ANCHOR_OFFSET,
            surface = PlacementSurface.FLOOR_SNAP,
            surfaceLabel = label,
            autoAdjustScale = true,
        )
    }
}
