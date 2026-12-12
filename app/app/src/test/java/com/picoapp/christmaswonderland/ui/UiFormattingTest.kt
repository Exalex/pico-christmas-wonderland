package com.picoapp.christmaswonderland.ui

import com.picoapp.christmaswonderland.contract.EnvironmentMode
import com.picoapp.christmaswonderland.contract.OrnamentType
import com.picoapp.christmaswonderland.contract.PlacementSurface
import com.picoapp.christmaswonderland.contract.SpatialConstants
import com.picoapp.christmaswonderland.contract.TutorialStep
import com.picoapp.christmaswonderland.contract.WeatherTheme
import com.picoapp.christmaswonderland.contract.WonderlandState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UiFormattingTest {

    @Test
    fun rankCalculationRespectsS_A_B_BoundariesAndFormatsMinimalistHeadline() {
        assertEquals(MiniGameRank.B, UiFormatting.computeRank(0))
        assertEquals(MiniGameRank.B, UiFormatting.computeRank(799))
        assertEquals(MiniGameRank.A, UiFormatting.computeRank(800))
        assertEquals(MiniGameRank.A, UiFormatting.computeRank(1499))
        assertEquals(MiniGameRank.S, UiFormatting.computeRank(1500))
        assertEquals(MiniGameRank.S, UiFormatting.computeRank(3200))

        assertEquals("S级 · 奇境大师", UiFormatting.formatRankHeadline(MiniGameRank.S))
        assertEquals("A级 · 极光投手", UiFormatting.formatRankHeadline(MiniGameRank.A))
        assertEquals("B级 · 初雪旅人", UiFormatting.formatRankHeadline(MiniGameRank.B))
    }

    @Test
    fun countdownFormattingRoundsUpSafelyAndDetectsUrgency() {
        assertEquals("30s", UiFormatting.formatCountdownSeconds(30.0f))
        assertEquals("6s", UiFormatting.formatCountdownSeconds(5.01f))
        assertEquals("5s", UiFormatting.formatCountdownSeconds(5.0f))
        assertEquals("1s", UiFormatting.formatCountdownSeconds(0.05f))
        assertEquals("0s", UiFormatting.formatCountdownSeconds(0f))
        assertEquals("0s", UiFormatting.formatCountdownSeconds(-3.5f))
        assertEquals("0s", UiFormatting.formatCountdownSeconds(Float.NaN))

        assertFalse(UiFormatting.isCountdownUrgent(10f))
        assertTrue(UiFormatting.isCountdownUrgent(5f))
        assertTrue(UiFormatting.isCountdownUrgent(0.5f))
        assertFalse(UiFormatting.isCountdownUrgent(0f))
        assertFalse(UiFormatting.isCountdownUrgent(Float.NaN))
    }

    @Test
    fun scoreComboScaleChargeAndTopperProgressFormatCleanly() {
        assertEquals("0", UiFormatting.formatScore(-25))
        assertEquals("450", UiFormatting.formatScore(450))
        assertEquals("1,500", UiFormatting.formatScore(1500))

        assertNull(UiFormatting.formatComboBadge(0))
        assertNull(UiFormatting.formatComboBadge(1))
        assertEquals("x2", UiFormatting.formatComboBadge(2))
        assertEquals("x5", UiFormatting.formatComboBadge(5))

        assertEquals("缩放 0.45×", UiFormatting.formatScaleMultiplier(0.10f))
        assertEquals("缩放 1.00×", UiFormatting.formatScaleMultiplier(1.0f))
        assertEquals("缩放 2.60×", UiFormatting.formatScaleMultiplier(4.0f))
        assertEquals("缩放 1.00×", UiFormatting.formatScaleMultiplier(Float.NaN))

        assertEquals("0%", UiFormatting.formatChargePercent(-0.2f))
        assertEquals("65%", UiFormatting.formatChargePercent(0.65f))
        assertEquals("100%", UiFormatting.formatChargePercent(1.5f))
        assertEquals("0%", UiFormatting.formatChargePercent(Float.NaN))

        assertEquals(0f, UiFormatting.computeTopperProgress(0, 500), 0.0001f)
        assertEquals(0.5f, UiFormatting.computeTopperProgress(250, 500), 0.0001f)
        assertEquals(1f, UiFormatting.computeTopperProgress(900, 500), 0.0001f)
        assertEquals(1f, UiFormatting.computeTopperProgress(100, 0), 0.0001f)

        val inProgress = UiFormatting.formatTopperProgressLabel(score = 300, targetScore = 500, unlocked = false)
        assertTrue(inProgress.contains("300"))
        assertTrue(inProgress.contains("500"))
        assertEquals(
            "金星树顶已解锁",
            UiFormatting.formatTopperProgressLabel(score = 500, targetScore = 500, unlocked = true),
        )
    }

    @Test
    fun tutorialCopyAndEarnedGiftsSummaryMatchV2Design() {
        assertEquals("教学 1/2", UiFormatting.tutorialStepBadge(TutorialStep.PACK_SNOWBALL))
        assertEquals("教学 2/2", UiFormatting.tutorialStepBadge(TutorialStep.THROW_SNOWBALL))
        assertEquals("准备就绪", UiFormatting.tutorialStepBadge(TutorialStep.DONE))
        assertEquals("第一步 · 搓出雪球", UiFormatting.tutorialStepHeadline(TutorialStep.PACK_SNOWBALL))
        assertEquals("第二步 · 掷出雪球", UiFormatting.tutorialStepHeadline(TutorialStep.THROW_SNOWBALL))
        assertTrue(UiFormatting.tutorialStepDescription(TutorialStep.PACK_SNOWBALL).contains("雪堆"))
        assertTrue(UiFormatting.tutorialStepDescription(TutorialStep.THROW_SNOWBALL).contains("礼盒"))

        assertEquals("本局暂未获得新礼饰", UiFormatting.formatEarnedGiftsSummary(emptyList()))
        assertEquals(
            "鎏金彩球 ×2 · 绯红拐杖糖 ×1",
            UiFormatting.formatEarnedGiftsSummary(
                listOf(OrnamentType.CANDY_CANE, OrnamentType.BAUBLE, OrnamentType.BAUBLE),
            ),
        )
    }

    @Test
    fun surfaceSubtitlePlacementActionsAndLabelsAlignWithV2Contracts() {
        val defaultState = WonderlandState()
        assertEquals("自由摆放 · 可挂饰品 2", UiFormatting.formatSurfaceAndInventorySubtitle(defaultState))

        val gazingSnapped = defaultState.copy(
            snappedSurfaceLabel = "已吸附桌面",
            isGazingTree = true,
            eyeGazeScaleEnabled = true,
        )
        assertEquals("已吸附桌面 · 可挂饰品 2 · 凝视放大", UiFormatting.formatSurfaceAndInventorySubtitle(gazingSnapped))

        assertEquals("现实透视", UiFormatting.environmentModeLabel(EnvironmentMode.PASSTHROUGH_MR))
        assertEquals("雪夜幻境", UiFormatting.environmentModeLabel(EnvironmentMode.VIRTUAL_SANCTUARY))
        assertEquals("暖冬微光", UiFormatting.weatherThemeLabel(WeatherTheme.COZY_SNOW))
        assertEquals("北欧极光", UiFormatting.weatherThemeLabel(WeatherTheme.AURORA_NIGHT))
        assertEquals("静谧星夜", UiFormatting.weatherThemeLabel(WeatherTheme.FIREWORK_EVE))

        val tableVirtual = UiFormatting.buildTabletopPlacementAction(EnvironmentMode.VIRTUAL_SANCTUARY)
        assertEquals(PlacementSurface.TABLE_SNAP, tableVirtual.surface)
        assertEquals("虚拟木桌", tableVirtual.surfaceLabel)
        assertEquals(SpatialConstants.VIRTUAL_SANCTUARY_TABLE_Y_M, tableVirtual.position.y, 0.001f)

        val floorMr = UiFormatting.buildFloorPlacementAction(EnvironmentMode.PASSTHROUGH_MR)
        assertEquals(PlacementSurface.FLOOR_SNAP, floorMr.surface)
        assertEquals("已贴合地面", floorMr.surfaceLabel)
        assertEquals(SpatialConstants.ROOM_ANCHOR_OFFSET, floorMr.position)

        assertEquals("control_dock", SpatialUiLayout.CONTROL_DOCK_ATTACHMENT_ID)
        assertEquals("minigame_hud", SpatialUiLayout.MINIGAME_HUD_ATTACHMENT_ID)
    }
}
