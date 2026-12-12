package com.picoapp.christmaswonderland.contract

/**
 * Frozen V2 unidirectional actions processed by `WonderlandStore`.
 */
sealed interface WonderlandAction {
    // --- Environment, Placement, Free Scale & Eye-Gaze Control ---
    data class SetEnvironmentMode(val mode: EnvironmentMode) : WonderlandAction
    data object ToggleEnvironmentMode : WonderlandAction
    data class SetSpaceMode(val mode: SpaceMode) : WonderlandAction
    data object ToggleSpaceMode : WonderlandAction
    data class MoveTree(
        val position: Vec3,
        val surface: PlacementSurface = PlacementSurface.FREE_FLOAT,
        val surfaceLabel: String? = null,
        val autoAdjustScale: Boolean = true,
    ) : WonderlandAction
    data class SetTreeScale(val scale: Float) : WonderlandAction
    data class SetPlaneSnapEnabled(val enabled: Boolean) : WonderlandAction
    data class SetEyeGazeScaleEnabled(val enabled: Boolean) : WonderlandAction
    data class SetGazingTree(val gazing: Boolean) : WonderlandAction
    data class SetWeatherTheme(val theme: WeatherTheme) : WonderlandAction
    data class RotateStage(val deltaYawDeg: Float) : WonderlandAction
    data object ResetStageTransform : WonderlandAction

    // --- Ornament Inventory & Tree Decoration Workshop ---
    data class SelectOrnament(val type: OrnamentType) : WonderlandAction
    data class PlaceOrnament(
        val slotIndex: Int,
        val type: OrnamentType,
        val timestampMs: Long = 0L,
        val consumeInventory: Boolean = true,
    ) : WonderlandAction
    data class RemoveOrnament(val slotIndex: Int) : WonderlandAction
    data object ClearOrnaments : WonderlandAction
    data class ClaimEarnedGiftsToTree(val timestampMs: Long = 0L) : WonderlandAction

    // --- Lighting Ceremony, Fireworks & Topper ---
    data class TriggerLightingCeremony(val timestampMs: Long = 0L) : WonderlandAction
    data object ToggleTreeLights : WonderlandAction
    data class TriggerFireworks(val timestampMs: Long = 0L) : WonderlandAction
    data object ToggleGoldenTopper : WonderlandAction

    // --- Audio Settings ---
    data class SetBgmEnabled(val enabled: Boolean) : WonderlandAction
    data class SetSfxEnabled(val enabled: Boolean) : WonderlandAction

    // --- Guided Snowball Tutorial & Mini-Game ---
    data object StartTutorial : WonderlandAction
    data class AdvanceTutorialStep(val step: TutorialStep) : WonderlandAction
    data object SkipTutorialToCountdown : WonderlandAction
    data class UpdateSnowballCharge(val charge: Float) : WonderlandAction
    data class TickCountdown(val deltaSec: Float) : WonderlandAction
    data object StartMiniGame : WonderlandAction
    data class TickMiniGame(val deltaSec: Float) : WonderlandAction
    data object RecordSnowballThrown : WonderlandAction
    data class RecordSnowImpHit(val worldPosition: Vec3? = null) : WonderlandAction
    data object RecordSnowballMiss : WonderlandAction
    data class RecordGiftCaught(val worldPosition: Vec3? = null) : WonderlandAction
    data object EndMiniGame : WonderlandAction
    data object DismissMiniGameResult : WonderlandAction
}
