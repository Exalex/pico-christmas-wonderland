package com.picoapp.christmaswonderland.core

import com.picoapp.christmaswonderland.contract.AssetManifest
import com.picoapp.christmaswonderland.contract.AudioCue
import com.picoapp.christmaswonderland.contract.EnvironmentMode
import com.picoapp.christmaswonderland.contract.MiniGamePhase
import com.picoapp.christmaswonderland.contract.MiniGameState
import com.picoapp.christmaswonderland.contract.OrnamentType
import com.picoapp.christmaswonderland.contract.PlacedOrnament
import com.picoapp.christmaswonderland.contract.PlacementSurface
import com.picoapp.christmaswonderland.contract.SpaceMode
import com.picoapp.christmaswonderland.contract.SpatialConstants
import com.picoapp.christmaswonderland.contract.TutorialStep
import com.picoapp.christmaswonderland.contract.Vec3
import com.picoapp.christmaswonderland.contract.WonderlandAction
import com.picoapp.christmaswonderland.contract.WonderlandState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max

/**
 * Unidirectional V2 StateFlow store for 《冬日魔盒：空间圣诞奇境工坊》 (SnowGlobe Room MR).
 *
 * Pure JVM (zero Android/JNI dependencies) so all environment toggles, free tree placement &
 * scaling, eye-gaze zoom, ornament inventory/earning loop, guided snowball tutorial, countdown,
 * combo scoring, and topper unlock logic are deterministically verified in `testDebugUnitTest`.
 */
class WonderlandStore(
    initialState: WonderlandState = WonderlandState(),
) {
    private val _state = MutableStateFlow(initialState)
    val state: StateFlow<WonderlandState> = _state.asStateFlow()

    private val audioSeq = AtomicLong(0L)

    fun dispatch(action: WonderlandAction) {
        _state.update { current -> reduce(current, action) }
    }

    private fun nextCue(
        state: WonderlandState,
        assetPath: String,
        worldPosition: Vec3? = null,
    ): AudioCue? {
        if (!state.sfxEnabled) return state.lastAudioEvent
        return AudioCue(
            assetPath = assetPath,
            sequenceId = audioSeq.incrementAndGet(),
            worldPosition = worldPosition,
        )
    }

    internal fun reduce(current: WonderlandState, action: WonderlandAction): WonderlandState {
        return when (action) {
            is WonderlandAction.SetEnvironmentMode -> {
                if (current.environmentMode == action.mode) {
                    current
                } else {
                    val label = when {
                        action.mode == EnvironmentMode.VIRTUAL_SANCTUARY &&
                            current.placementSurface == PlacementSurface.FLOOR_SNAP -> "虚拟雪地"
                        action.mode == EnvironmentMode.VIRTUAL_SANCTUARY &&
                            current.placementSurface == PlacementSurface.TABLE_SNAP -> "雪境木桌"
                        else -> current.snappedSurfaceLabel
                    }
                    current.copy(
                        environmentMode = action.mode,
                        snappedSurfaceLabel = label,
                        lastAudioEvent = nextCue(current, AssetManifest.Audio.SFX_UI_CLICK),
                    )
                }
            }

            WonderlandAction.ToggleEnvironmentMode -> {
                val nextEnv = when (current.environmentMode) {
                    EnvironmentMode.PASSTHROUGH_MR -> EnvironmentMode.VIRTUAL_SANCTUARY
                    EnvironmentMode.VIRTUAL_SANCTUARY -> EnvironmentMode.PASSTHROUGH_MR
                }
                reduce(current, WonderlandAction.SetEnvironmentMode(nextEnv))
            }

            is WonderlandAction.SetSpaceMode -> {
                if (current.spaceMode == action.mode) {
                    current
                } else {
                    val targetPos = when (action.mode) {
                        SpaceMode.TABLETOP -> SpatialConstants.TABLETOP_ANCHOR_OFFSET
                        SpaceMode.ROOM_SCALE -> SpatialConstants.ROOM_ANCHOR_OFFSET
                    }
                    val targetSurface = when (action.mode) {
                        SpaceMode.TABLETOP -> PlacementSurface.FREE_FLOAT
                        SpaceMode.ROOM_SCALE -> PlacementSurface.FLOOR_SNAP
                    }
                    val label = when {
                        action.mode == SpaceMode.ROOM_SCALE &&
                            current.environmentMode == EnvironmentMode.VIRTUAL_SANCTUARY -> "虚拟雪地"
                        action.mode == SpaceMode.ROOM_SCALE -> PlacementSurface.FLOOR_SNAP.displayNameZh
                        else -> null
                    }
                    current.copy(
                        spaceMode = action.mode,
                        treePosition = targetPos,
                        treeScale = action.mode.stageScale,
                        placementSurface = targetSurface,
                        snappedSurfaceLabel = label,
                        lastAudioEvent = nextCue(current, AssetManifest.Audio.SFX_UI_CLICK),
                    )
                }
            }

            WonderlandAction.ToggleSpaceMode -> {
                val nextMode = when (current.spaceMode) {
                    SpaceMode.TABLETOP -> SpaceMode.ROOM_SCALE
                    SpaceMode.ROOM_SCALE -> SpaceMode.TABLETOP
                }
                reduce(current, WonderlandAction.SetSpaceMode(nextMode))
            }

            is WonderlandAction.MoveTree -> {
                val adjustedScale = if (action.autoAdjustScale) {
                    when (action.surface) {
                        PlacementSurface.TABLE_SNAP -> SpatialConstants.TREE_SCALE_TABLE_SNAP
                        PlacementSurface.FLOOR_SNAP -> SpatialConstants.TREE_SCALE_FLOOR_SNAP
                        PlacementSurface.FREE_FLOAT -> current.treeScale
                    }
                } else {
                    current.treeScale
                }.coerceIn(SpatialConstants.TREE_SCALE_MIN, SpatialConstants.TREE_SCALE_MAX)

                val derivedSpaceMode = when (action.surface) {
                    PlacementSurface.FLOOR_SNAP -> SpaceMode.ROOM_SCALE
                    PlacementSurface.TABLE_SNAP -> SpaceMode.TABLETOP
                    PlacementSurface.FREE_FLOAT -> if (adjustedScale >= 1.5f) {
                        SpaceMode.ROOM_SCALE
                    } else {
                        SpaceMode.TABLETOP
                    }
                }

                val resolvedLabel = action.surfaceLabel ?: when (action.surface) {
                    PlacementSurface.FREE_FLOAT -> null
                    PlacementSurface.TABLE_SNAP -> if (current.environmentMode == EnvironmentMode.VIRTUAL_SANCTUARY) {
                        "雪境木桌"
                    } else {
                        PlacementSurface.TABLE_SNAP.displayNameZh
                    }
                    PlacementSurface.FLOOR_SNAP -> if (current.environmentMode == EnvironmentMode.VIRTUAL_SANCTUARY) {
                        "虚拟雪地"
                    } else {
                        PlacementSurface.FLOOR_SNAP.displayNameZh
                    }
                }

                current.copy(
                    treePosition = action.position,
                    treeScale = adjustedScale,
                    spaceMode = derivedSpaceMode,
                    placementSurface = action.surface,
                    snappedSurfaceLabel = resolvedLabel,
                )
            }

            is WonderlandAction.SetTreeScale -> {
                val clamped = action.scale.coerceIn(
                    SpatialConstants.TREE_SCALE_MIN,
                    SpatialConstants.TREE_SCALE_MAX,
                )
                val derivedSpaceMode = if (clamped >= 1.5f) {
                    SpaceMode.ROOM_SCALE
                } else {
                    SpaceMode.TABLETOP
                }
                current.copy(
                    treeScale = clamped,
                    spaceMode = derivedSpaceMode,
                )
            }

            is WonderlandAction.SetPlaneSnapEnabled -> current.copy(
                planeSnapEnabled = action.enabled,
                lastAudioEvent = nextCue(current, AssetManifest.Audio.SFX_UI_CLICK),
            )

            is WonderlandAction.SetEyeGazeScaleEnabled -> current.copy(
                eyeGazeScaleEnabled = action.enabled,
                isGazingTree = if (action.enabled) current.isGazingTree else false,
                lastAudioEvent = nextCue(current, AssetManifest.Audio.SFX_UI_CLICK),
            )

            is WonderlandAction.SetGazingTree -> {
                val nextGazing = current.eyeGazeScaleEnabled && action.gazing
                if (current.isGazingTree == nextGazing) current else current.copy(isGazingTree = nextGazing)
            }

            is WonderlandAction.SetWeatherTheme -> {
                current.copy(
                    weatherTheme = action.theme,
                    lastAudioEvent = nextCue(current, AssetManifest.Audio.SFX_UI_CLICK),
                )
            }

            is WonderlandAction.RotateStage -> {
                val wrapped = ((current.stageYawDeg + action.deltaYawDeg) % 360f + 360f) % 360f
                current.copy(stageYawDeg = wrapped)
            }

            WonderlandAction.ResetStageTransform -> {
                current.copy(
                    spaceMode = SpaceMode.TABLETOP,
                    treePosition = SpatialConstants.TABLETOP_ANCHOR_OFFSET,
                    treeScale = SpatialConstants.TREE_SCALE_DEFAULT,
                    placementSurface = PlacementSurface.FREE_FLOAT,
                    snappedSurfaceLabel = null,
                    stageYawDeg = 0f,
                    lastAudioEvent = nextCue(current, AssetManifest.Audio.SFX_UI_CLICK),
                )
            }

            is WonderlandAction.SelectOrnament -> {
                current.copy(
                    selectedOrnament = action.type,
                    lastAudioEvent = nextCue(current, AssetManifest.Audio.SFX_UI_CLICK),
                )
            }

            is WonderlandAction.PlaceOrnament -> {
                if (action.slotIndex !in 0 until SpatialConstants.ORNAMENT_SLOT_COUNT) {
                    return current
                }

                val existing = current.placedOrnaments[action.slotIndex]
                val nextInventory = current.ornamentInventory.toMutableMap()

                if (action.consumeInventory) {
                    val available = nextInventory[action.type] ?: 0
                    val sameTypeReplace = existing?.type == action.type
                    if (!sameTypeReplace && available <= 0) {
                        // Cannot hang an ornament the user doesn't own yet
                        return current
                    }
                    if (!sameTypeReplace) {
                        nextInventory[action.type] = available - 1
                        if (existing != null) {
                            nextInventory[existing.type] = (nextInventory[existing.type] ?: 0) + 1
                        }
                    }
                }

                val updatedMap = current.placedOrnaments.toMutableMap().apply {
                    put(
                        action.slotIndex,
                        PlacedOrnament(
                            slotIndex = action.slotIndex,
                            type = action.type,
                            placedAtMs = action.timestampMs,
                        ),
                    )
                }.toMap()

                val justFilledAllSlots =
                    !current.allSlotsFilled && updatedMap.size >= SpatialConstants.ORNAMENT_SLOT_COUNT

                val slotPos = SpatialConstants.ORNAMENT_SLOTS[action.slotIndex]
                val treeLocalPos = Vec3(
                    slotPos.x,
                    slotPos.y + SpatialConstants.SNOW_GLOBE_BASE_TOP_Y_M,
                    slotPos.z,
                )

                if (justFilledAllSlots) {
                    current.copy(
                        ornamentInventory = nextInventory.toMap(),
                        placedOrnaments = updatedMap,
                        isTreeLit = true,
                        lightingCeremonyCount = current.lightingCeremonyCount + 1,
                        lastFireworkTriggerMs = max(current.lastFireworkTriggerMs, action.timestampMs),
                        lastAudioEvent = nextCue(
                            current,
                            AssetManifest.Audio.SFX_LIGHTING_CEREMONY,
                            treeLocalPos,
                        ),
                    )
                } else {
                    current.copy(
                        ornamentInventory = nextInventory.toMap(),
                        placedOrnaments = updatedMap,
                        lastAudioEvent = nextCue(
                            current,
                            AssetManifest.bellSfxForSlot(action.slotIndex),
                            treeLocalPos,
                        ),
                    )
                }
            }

            is WonderlandAction.RemoveOrnament -> {
                val removed = current.placedOrnaments[action.slotIndex] ?: return current
                val updatedMap = current.placedOrnaments - action.slotIndex
                val nextInventory = current.ornamentInventory.toMutableMap().apply {
                    put(removed.type, (get(removed.type) ?: 0) + 1)
                }.toMap()
                current.copy(
                    ornamentInventory = nextInventory,
                    placedOrnaments = updatedMap,
                    lastAudioEvent = nextCue(current, AssetManifest.Audio.SFX_UI_CLICK),
                )
            }

            WonderlandAction.ClearOrnaments -> {
                if (current.placedOrnaments.isEmpty()) return current
                val nextInventory = current.ornamentInventory.toMutableMap()
                for (placed in current.placedOrnaments.values) {
                    nextInventory[placed.type] = (nextInventory[placed.type] ?: 0) + 1
                }
                current.copy(
                    ornamentInventory = nextInventory.toMap(),
                    placedOrnaments = emptyMap(),
                    lastAudioEvent = nextCue(current, AssetManifest.Audio.SFX_UI_CLICK),
                )
            }

            is WonderlandAction.ClaimEarnedGiftsToTree -> {
                val openSlots = (0 until SpatialConstants.ORNAMENT_SLOT_COUNT)
                    .filterNot { current.placedOrnaments.containsKey(it) }
                if (openSlots.isEmpty()) return current

                val nextInventory = current.ornamentInventory.toMutableMap()
                val nextPlaced = current.placedOrnaments.toMutableMap()
                val preferredOrder = (current.miniGame.earnedGifts + OrnamentType.entries)
                var placedCount = 0

                for (slot in openSlots) {
                    val chosen = preferredOrder.firstOrNull { (nextInventory[it] ?: 0) > 0 } ?: break
                    nextInventory[chosen] = (nextInventory[chosen] ?: 1) - 1
                    nextPlaced[slot] = PlacedOrnament(
                        slotIndex = slot,
                        type = chosen,
                        placedAtMs = action.timestampMs,
                    )
                    placedCount++
                }

                if (placedCount == 0) return current

                val justFilledAll =
                    !current.allSlotsFilled && nextPlaced.size >= SpatialConstants.ORNAMENT_SLOT_COUNT
                val cueAsset = if (justFilledAll) {
                    AssetManifest.Audio.SFX_LIGHTING_CEREMONY
                } else {
                    AssetManifest.Audio.SFX_BELL_2
                }
                current.copy(
                    ornamentInventory = nextInventory.toMap(),
                    placedOrnaments = nextPlaced.toMap(),
                    isTreeLit = current.isTreeLit || justFilledAll,
                    lightingCeremonyCount = current.lightingCeremonyCount + if (justFilledAll) 1 else 0,
                    lastFireworkTriggerMs = if (justFilledAll) {
                        max(current.lastFireworkTriggerMs, action.timestampMs)
                    } else {
                        current.lastFireworkTriggerMs
                    },
                    lastAudioEvent = nextCue(current, cueAsset, current.treePosition),
                )
            }

            is WonderlandAction.TriggerLightingCeremony -> {
                current.copy(
                    isTreeLit = true,
                    lightingCeremonyCount = current.lightingCeremonyCount + 1,
                    lastFireworkTriggerMs = max(current.lastFireworkTriggerMs, action.timestampMs),
                    lastAudioEvent = nextCue(
                        current,
                        AssetManifest.Audio.SFX_LIGHTING_CEREMONY,
                        Vec3(
                            current.treePosition.x,
                            current.treePosition.y + SpatialConstants.SNOW_GLOBE_BASE_TOP_Y_M + 0.25f,
                            current.treePosition.z,
                        ),
                    ),
                )
            }

            WonderlandAction.ToggleTreeLights -> {
                val nowLit = !current.isTreeLit
                current.copy(
                    isTreeLit = nowLit,
                    lastAudioEvent = nextCue(
                        current,
                        if (nowLit) AssetManifest.Audio.SFX_BELL_3 else AssetManifest.Audio.SFX_UI_CLICK,
                    ),
                )
            }

            is WonderlandAction.TriggerFireworks -> {
                current.copy(
                    lastFireworkTriggerMs = max(current.lastFireworkTriggerMs, action.timestampMs),
                    lastAudioEvent = nextCue(
                        current,
                        AssetManifest.Audio.SFX_FIREWORK_BURST,
                        Vec3(
                            current.treePosition.x,
                            current.treePosition.y + SpatialConstants.TOPPER_SOCKET_Y_M + 0.35f,
                            current.treePosition.z,
                        ),
                    ),
                )
            }

            WonderlandAction.ToggleGoldenTopper -> {
                if (!current.goldenTopperUnlocked) return current
                current.copy(
                    goldenTopperMounted = !current.goldenTopperMounted,
                    lastAudioEvent = nextCue(
                        current,
                        AssetManifest.Audio.SFX_BELL_2,
                        Vec3(
                            current.treePosition.x,
                            current.treePosition.y + SpatialConstants.TOPPER_SOCKET_Y_M,
                            current.treePosition.z,
                        ),
                    ),
                )
            }

            is WonderlandAction.SetBgmEnabled -> current.copy(bgmEnabled = action.enabled)

            is WonderlandAction.SetSfxEnabled -> current.copy(sfxEnabled = action.enabled)

            WonderlandAction.StartTutorial -> {
                current.copy(
                    miniGame = MiniGameState(
                        phase = MiniGamePhase.TUTORIAL,
                        tutorialStep = TutorialStep.PACK_SNOWBALL,
                        countdownSeconds = SpatialConstants.MINIGAME_COUNTDOWN_SEC,
                        countdownAccumulatorSec = 0f,
                        snowballCharge = 0f,
                        timeRemainingSec = SpatialConstants.MINIGAME_DURATION_SEC,
                        bestScore = current.miniGame.bestScore,
                    ),
                    lastAudioEvent = nextCue(current, AssetManifest.Audio.SFX_BELL_1),
                )
            }

            is WonderlandAction.AdvanceTutorialStep -> {
                if (current.miniGame.phase != MiniGamePhase.TUTORIAL) return current
                if (action.step == TutorialStep.DONE) {
                    enterCountdown(current)
                } else {
                    current.copy(
                        miniGame = current.miniGame.copy(tutorialStep = action.step),
                        lastAudioEvent = nextCue(current, AssetManifest.Audio.SFX_BELL_2),
                    )
                }
            }

            WonderlandAction.SkipTutorialToCountdown -> {
                if (current.miniGame.phase != MiniGamePhase.TUTORIAL &&
                    current.miniGame.phase != MiniGamePhase.IDLE &&
                    current.miniGame.phase != MiniGamePhase.COMPLETED
                ) {
                    return current
                }
                enterCountdown(current)
            }

            is WonderlandAction.UpdateSnowballCharge -> {
                if (!current.isMiniGameSessionActive) return current
                val clamped = action.charge.coerceIn(0f, 1f)
                val startedPacking = current.miniGame.snowballCharge < 0.05f && clamped >= 0.05f
                val advanceTutorial = current.miniGame.phase == MiniGamePhase.TUTORIAL &&
                    current.miniGame.tutorialStep == TutorialStep.PACK_SNOWBALL &&
                    clamped >= SpatialConstants.SNOWBALL_READY_THRESHOLD

                val nextStep = if (advanceTutorial) {
                    TutorialStep.THROW_SNOWBALL
                } else {
                    current.miniGame.tutorialStep
                }
                val cue = when {
                    advanceTutorial -> nextCue(current, AssetManifest.Audio.SFX_BELL_2)
                    startedPacking -> nextCue(current, AssetManifest.Audio.SFX_SNOW_PACK)
                    else -> current.lastAudioEvent
                }
                current.copy(
                    miniGame = current.miniGame.copy(
                        snowballCharge = clamped,
                        tutorialStep = nextStep,
                    ),
                    lastAudioEvent = cue,
                )
            }

            is WonderlandAction.TickCountdown -> {
                if (current.miniGame.phase != MiniGamePhase.COUNTDOWN || action.deltaSec <= 0f) {
                    return current
                }
                val accum = current.miniGame.countdownAccumulatorSec + action.deltaSec
                val wholeSteps = accum.toInt()
                if (wholeSteps <= 0) {
                    return current.copy(
                        miniGame = current.miniGame.copy(countdownAccumulatorSec = accum),
                    )
                }
                val remainder = accum - wholeSteps
                val nextCount = (current.miniGame.countdownSeconds - wholeSteps).coerceAtLeast(0)
                if (nextCount <= 0) {
                    current.copy(
                        miniGame = current.miniGame.copy(
                            phase = MiniGamePhase.PLAYING,
                            tutorialStep = TutorialStep.DONE,
                            countdownSeconds = 0,
                            countdownAccumulatorSec = 0f,
                            timeRemainingSec = SpatialConstants.MINIGAME_DURATION_SEC,
                            score = 0,
                            combo = 0,
                            maxCombo = 0,
                            impsHit = 0,
                            giftsCaught = 0,
                            snowballsThrown = 0,
                            earnedGifts = emptyList(),
                            unlockedTopperThisRound = false,
                        ),
                        lastAudioEvent = nextCue(current, AssetManifest.Audio.SFX_BELL_3),
                    )
                } else {
                    current.copy(
                        miniGame = current.miniGame.copy(
                            countdownSeconds = nextCount,
                            countdownAccumulatorSec = remainder,
                        ),
                        lastAudioEvent = nextCue(current, AssetManifest.Audio.SFX_BELL_1),
                    )
                }
            }

            WonderlandAction.StartMiniGame -> {
                current.copy(
                    miniGame = MiniGameState(
                        phase = MiniGamePhase.PLAYING,
                        tutorialStep = TutorialStep.DONE,
                        countdownSeconds = 0,
                        countdownAccumulatorSec = 0f,
                        snowballCharge = 0f,
                        timeRemainingSec = SpatialConstants.MINIGAME_DURATION_SEC,
                        score = 0,
                        combo = 0,
                        maxCombo = 0,
                        impsHit = 0,
                        giftsCaught = 0,
                        snowballsThrown = 0,
                        bestScore = current.miniGame.bestScore,
                        earnedGifts = emptyList(),
                        unlockedTopperThisRound = false,
                    ),
                    lastAudioEvent = nextCue(current, AssetManifest.Audio.SFX_BELL_1),
                )
            }

            is WonderlandAction.TickMiniGame -> {
                if (current.miniGame.phase != MiniGamePhase.PLAYING || action.deltaSec <= 0f) {
                    return current
                }
                val remaining = (current.miniGame.timeRemainingSec - action.deltaSec).coerceAtLeast(0f)
                if (remaining <= 0f) {
                    finishMiniGame(current.copy(miniGame = current.miniGame.copy(timeRemainingSec = 0f)))
                } else {
                    current.copy(miniGame = current.miniGame.copy(timeRemainingSec = remaining))
                }
            }

            WonderlandAction.RecordSnowballThrown -> {
                if (current.miniGame.phase == MiniGamePhase.TUTORIAL) {
                    val resetCharge = current.copy(
                        miniGame = current.miniGame.copy(snowballCharge = 0f),
                        lastAudioEvent = nextCue(current, AssetManifest.Audio.SFX_SNOWBALL_THROW),
                    )
                    return if (current.miniGame.tutorialStep == TutorialStep.THROW_SNOWBALL) {
                        enterCountdown(resetCharge)
                    } else {
                        resetCharge
                    }
                }
                if (current.miniGame.phase != MiniGamePhase.PLAYING) return current
                current.copy(
                    miniGame = current.miniGame.copy(
                        snowballCharge = 0f,
                        snowballsThrown = current.miniGame.snowballsThrown + 1,
                    ),
                    lastAudioEvent = nextCue(current, AssetManifest.Audio.SFX_SNOWBALL_THROW),
                )
            }

            is WonderlandAction.RecordSnowImpHit -> {
                if (current.miniGame.phase != MiniGamePhase.PLAYING) return current
                val nextCombo = current.miniGame.combo + 1
                val points = SpatialConstants.IMP_HIT_BASE_SCORE +
                    (nextCombo - 1) * SpatialConstants.IMP_COMBO_BONUS
                val nextScore = current.miniGame.score + points
                val nextHits = current.miniGame.impsHit + 1
                val reward = nextRewardOrnament(current.miniGame.earnedGifts.size)
                val nextInventory = addOrnamentToInventory(current.ornamentInventory, reward)

                val updatedGame = current.miniGame.copy(
                    score = nextScore,
                    combo = nextCombo,
                    maxCombo = max(current.miniGame.maxCombo, nextCombo),
                    impsHit = nextHits,
                    bestScore = max(current.miniGame.bestScore, nextScore),
                    earnedGifts = current.miniGame.earnedGifts + reward,
                )
                current.copy(
                    ornamentInventory = nextInventory,
                    miniGame = updatedGame,
                    lastAudioEvent = nextCue(
                        current,
                        AssetManifest.Audio.SFX_SNOW_IMP_HIT,
                        action.worldPosition,
                    ),
                )
            }

            WonderlandAction.RecordSnowballMiss -> {
                if (current.miniGame.phase != MiniGamePhase.PLAYING) return current
                current.copy(miniGame = current.miniGame.copy(combo = 0))
            }

            is WonderlandAction.RecordGiftCaught -> {
                if (current.miniGame.phase != MiniGamePhase.PLAYING) return current
                val nextScore = current.miniGame.score + SpatialConstants.GIFT_CATCH_SCORE
                val reward = nextRewardOrnament(current.miniGame.earnedGifts.size)
                val nextInventory = addOrnamentToInventory(current.ornamentInventory, reward)

                val updatedGame = current.miniGame.copy(
                    score = nextScore,
                    giftsCaught = current.miniGame.giftsCaught + 1,
                    bestScore = max(current.miniGame.bestScore, nextScore),
                    earnedGifts = current.miniGame.earnedGifts + reward,
                )
                current.copy(
                    ornamentInventory = nextInventory,
                    miniGame = updatedGame,
                    lastAudioEvent = nextCue(
                        current,
                        AssetManifest.Audio.SFX_GIFT_CATCH,
                        action.worldPosition,
                    ),
                )
            }

            WonderlandAction.EndMiniGame -> {
                if (!current.isMiniGameSessionActive) return current
                if (current.miniGame.phase == MiniGamePhase.PLAYING) {
                    finishMiniGame(current)
                } else {
                    current.copy(
                        miniGame = current.miniGame.copy(
                            phase = MiniGamePhase.IDLE,
                            snowballCharge = 0f,
                            countdownSeconds = SpatialConstants.MINIGAME_COUNTDOWN_SEC,
                            countdownAccumulatorSec = 0f,
                        ),
                        lastAudioEvent = nextCue(current, AssetManifest.Audio.SFX_UI_CLICK),
                    )
                }
            }

            WonderlandAction.DismissMiniGameResult -> {
                if (current.miniGame.phase != MiniGamePhase.COMPLETED) return current
                current.copy(
                    miniGame = current.miniGame.copy(
                        phase = MiniGamePhase.IDLE,
                        snowballCharge = 0f,
                    ),
                    lastAudioEvent = nextCue(current, AssetManifest.Audio.SFX_UI_CLICK),
                )
            }
        }
    }

    private fun enterCountdown(current: WonderlandState): WonderlandState = current.copy(
        miniGame = current.miniGame.copy(
            phase = MiniGamePhase.COUNTDOWN,
            tutorialStep = TutorialStep.DONE,
            countdownSeconds = SpatialConstants.MINIGAME_COUNTDOWN_SEC,
            countdownAccumulatorSec = 0f,
            snowballCharge = 0f,
        ),
        lastAudioEvent = nextCue(current, AssetManifest.Audio.SFX_BELL_2),
    )

    private fun nextRewardOrnament(earnedSoFar: Int): OrnamentType {
        // Prioritize variety across all 4 ornament types so user collects a balanced festive set
        val cycle = listOf(
            OrnamentType.CANDY_CANE,
            OrnamentType.SNOWMAN,
            OrnamentType.BAUBLE,
            OrnamentType.STAR,
        )
        return cycle[earnedSoFar % cycle.size]
    }

    private fun addOrnamentToInventory(
        inventory: Map<OrnamentType, Int>,
        type: OrnamentType,
    ): Map<OrnamentType, Int> = inventory.toMutableMap().apply {
        put(type, (get(type) ?: 0) + 1)
    }.toMap()

    private fun finishMiniGame(current: WonderlandState): WonderlandState {
        val game = current.miniGame
        val unlockedNow = game.meetsTopperUnlockThreshold
        val newlyUnlocked = unlockedNow && !current.goldenTopperUnlocked
        val finalBest = max(game.bestScore, game.score)

        return current.copy(
            goldenTopperUnlocked = current.goldenTopperUnlocked || unlockedNow,
            goldenTopperMounted = current.goldenTopperMounted || unlockedNow,
            isTreeLit = current.isTreeLit || unlockedNow,
            miniGame = game.copy(
                phase = MiniGamePhase.COMPLETED,
                snowballCharge = 0f,
                bestScore = finalBest,
                unlockedTopperThisRound = newlyUnlocked || (unlockedNow && !current.goldenTopperMounted),
            ),
            lastAudioEvent = nextCue(
                current,
                if (unlockedNow) {
                    AssetManifest.Audio.SFX_LIGHTING_CEREMONY
                } else {
                    AssetManifest.Audio.SFX_FIREWORK_BURST
                },
                Vec3(
                    current.treePosition.x,
                    current.treePosition.y + SpatialConstants.TOPPER_SOCKET_Y_M,
                    current.treePosition.z,
                ),
            ),
        )
    }
}
