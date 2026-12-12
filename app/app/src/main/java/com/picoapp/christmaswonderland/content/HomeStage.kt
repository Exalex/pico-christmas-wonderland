package com.picoapp.christmaswonderland.content

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.event.SceneEvents
import com.pico.spatial.core.lifecycle.Cancellable
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sense.base.AnchorUpdate
import com.pico.spatial.sense.base.SemanticLabelType
import com.pico.spatial.sense.base.TrackingState
import com.pico.spatial.sense.plane.PlaneAnchor
import com.pico.spatial.sense.plane.PlaneOrientation
import com.pico.spatial.sense.plane.PlaneTrackingManager
import com.pico.spatial.tracking.eye.EyeTrackingProvider
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialScaleGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import com.picoapp.christmaswonderland.audio.SpatialAudioController
import com.picoapp.christmaswonderland.contract.MiniGamePhase
import com.picoapp.christmaswonderland.contract.SpatialConstants
import com.picoapp.christmaswonderland.contract.Vec3
import com.picoapp.christmaswonderland.contract.WonderlandAction
import com.picoapp.christmaswonderland.core.WonderlandStore
import com.picoapp.christmaswonderland.minigame.MiniGameCoordinator
import com.picoapp.christmaswonderland.scene.DetectedPlane
import com.picoapp.christmaswonderland.scene.SnowGlobeStageController
import com.picoapp.christmaswonderland.ui.ControlDockPanel
import com.picoapp.christmaswonderland.ui.MiniGameHudPanel
import com.picoapp.christmaswonderland.ui.SpatialUiLayout
import kotlinx.coroutines.delay
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.sqrt

/**
 * V2 Root MR Stage composable integrating all 4 upgraded feature slices of
 * 《冬日魔盒：空间圣诞奇境工坊》 (SnowGlobe Room MR):
 * - [WonderlandStore]: pure-JVM V2 StateFlow store (no Wish Card; inventory + guided tutorial)
 * - [SnowGlobeStageController]: Nordic architectural luxury diorama, free 3D move/scale, real
 *   table/floor plane snapping, eye-gaze focus zoom, and instant 360° Virtual Sanctuary toggle
 * - [MiniGameCoordinator]: interactive snow mound packing, aim dots, tutorial -> 3-2-1 -> 30s
 *   sleigh airdrop snowball challenge rewarding ornaments directly into tree inventory
 * - [SpatialAudioController]: stereo music-box BGM + 20/40 pooled 3D HRTF SFX (incl. snow pack)
 * - Nordic frosted-glass [ControlDockPanel] and guided [MiniGameHudPanel] attachments
 */
@Composable
fun HomeStage() {
    val context = LocalContext.current
    val density = LocalDensity.current
    val lengthConverter = LocalPhysicalLengthConverter.current

    val store = remember { WonderlandStore() }
    val state by store.state.collectAsState()
    val latestState by rememberUpdatedState(state)

    val audioController = remember { SpatialAudioController() }
    val stageController = remember(store, audioController) {
        SnowGlobeStageController(
            dispatch = store::dispatch,
            onOrnamentPoked = { slotIndex, stageLocalPos ->
                audioController.playBell(slotIndex, stageLocalPos)
            },
        )
    }
    val miniGame = remember(store, audioController) {
        MiniGameCoordinator(
            onDispatch = store::dispatch,
            onSnowPack = { pos -> audioController.playSnowPack(pos) },
        )
    }

    var dockCollapsed by remember { mutableStateOf(false) }
    var miniGameTickSub by remember { mutableStateOf<Cancellable?>(null) }

    var hasSpatialDataPerm by remember {
        mutableStateOf(context.hasPermission(PERMISSION_SPATIAL_DATA))
    }
    var hasEyeTrackingPerm by remember {
        mutableStateOf(context.hasPermission(PERMISSION_EYE_TRACKING))
    }

    // Request PICO OS 6 runtime permissions safely without crashing if denied
    LaunchedEffect(Unit) {
        val needed = listOf(
            PERMISSION_SPATIAL_DATA,
            PERMISSION_EYE_TRACKING,
            PERMISSION_HAND_TRACKING,
        ).filterNot { context.hasPermission(it) }

        if (needed.isNotEmpty()) {
            context.findActivity()?.let { activity ->
                runCatching {
                    ActivityCompat.requestPermissions(
                        activity,
                        needed.toTypedArray(),
                        PERMISSION_REQUEST_CODE,
                    )
                }.onFailure { err ->
                    Log.w(TAG, "Runtime permission request skipped: ${err.message}")
                }
            }
        }

        // Poll briefly after prompt so granting permission activates Plane & Eye tracking live
        repeat(15) {
            delay(1500L)
            val nextSpatial = context.hasPermission(PERMISSION_SPATIAL_DATA)
            val nextEye = context.hasPermission(PERMISSION_EYE_TRACKING)
            if (nextSpatial != hasSpatialDataPerm) hasSpatialDataPerm = nextSpatial
            if (nextEye != hasEyeTrackingPerm) hasEyeTrackingPerm = nextEye
            if (hasSpatialDataPerm && hasEyeTrackingPerm) return@LaunchedEffect
        }
    }

    // Real-world horizontal plane detection (TABLE / FLOOR / CABINET / SOFA / BED)
    DisposableEffect(hasSpatialDataPerm) {
        if (!hasSpatialDataPerm) {
            onDispose { }
        } else {
            val planeMap = ConcurrentHashMap<String, DetectedPlane>()
            var planeSub: Cancellable? = null

            runCatching {
                planeSub = PlaneTrackingManager.subscribeAnchorUpdate { update ->
                    val anchor = update.anchor
                    val id = anchor.anchorUUID.toString()
                    when (update.event) {
                        AnchorUpdate.Event.REMOVED -> planeMap.remove(id)
                        AnchorUpdate.Event.ADDED,
                        AnchorUpdate.Event.UPDATED,
                        AnchorUpdate.Event.LOADED -> {
                            val mapped = mapPlaneAnchor(anchor)
                            if (mapped != null) {
                                planeMap[id] = mapped
                            } else {
                                planeMap.remove(id)
                            }
                        }
                        AnchorUpdate.Event.UNKNOWN -> Unit
                    }
                    stageController.updateDetectedPlanes(planeMap.values.toList())
                }
                PlaneTrackingManager.start()
            }.onFailure { err ->
                Log.w(TAG, "PlaneTrackingManager start failed (fallback to free/virtual snap): ${err.message}")
            }

            onDispose {
                runCatching { planeSub?.cancel() }
                runCatching { PlaneTrackingManager.stop() }
                stageController.updateDetectedPlanes(emptyList())
            }
        }
    }

    // Load initial snapshot of tracked planes once PlaneTrackingManager is RUNNING
    LaunchedEffect(hasSpatialDataPerm) {
        if (!hasSpatialDataPerm) return@LaunchedEffect
        delay(600L)
        runCatching {
            if (PlaneTrackingManager.state == TrackingState.RUNNING) {
                val initialPlanes = PlaneTrackingManager.loadAllAnchors()
                    .mapNotNull(::mapPlaneAnchor)
                if (initialPlanes.isNotEmpty()) {
                    stageController.updateDetectedPlanes(initialPlanes)
                }
            }
        }.onFailure { err ->
            Log.w(TAG, "PlaneTrackingManager loadAllAnchors skipped: ${err.message}")
        }
    }

    // Eye-Tracking gaze focus zoom (~15Hz throttled, only dispatches on hit state changes)
    val eyeTrackingProvider = remember { EyeTrackingProvider() }
    DisposableEffect(hasEyeTrackingPerm) {
        if (!hasEyeTrackingPerm) {
            onDispose { }
        } else {
            runCatching { eyeTrackingProvider.start() }
                .onFailure { err ->
                    Log.w(TAG, "EyeTrackingProvider start failed: ${err.message}")
                }
            onDispose {
                runCatching { eyeTrackingProvider.stop() }
                store.dispatch(WonderlandAction.SetGazingTree(false))
            }
        }
    }

    LaunchedEffect(hasEyeTrackingPerm, eyeTrackingProvider) {
        if (!hasEyeTrackingPerm) return@LaunchedEffect
        var lastEvalMs = 0L
        var lastHitState = false
        runCatching {
            eyeTrackingProvider.dataFlow.collect { data ->
                val now = SystemClock.elapsedRealtime()
                if (now - lastEvalMs < EYE_GAZE_THROTTLE_MS) return@collect
                lastEvalMs = now

                val current = latestState
                if (!current.eyeGazeScaleEnabled) {
                    if (lastHitState) {
                        lastHitState = false
                        store.dispatch(WonderlandAction.SetGazingTree(false))
                    }
                    return@collect
                }

                val pose = data.eyePose
                val forward = rotateForwardVector(pose.rotation)
                val hit = stageController.checkGazeHitTree(pose.position, forward)
                if (hit != lastHitState) {
                    lastHitState = hit
                    store.dispatch(WonderlandAction.SetGazingTree(hit))
                }
            }
        }.onFailure { err ->
            Log.w(TAG, "EyeTrackingProvider dataFlow stopped: ${err.message}")
        }
    }

    // Master cleanup of all controllers & tick subscriptions
    DisposableEffect(Unit) {
        onDispose {
            runCatching { miniGameTickSub?.cancel() }
            miniGameTickSub = null
            runCatching { miniGame.dispose() }
            runCatching { stageController.dispose() }
            runCatching { audioController.release() }
        }
    }

    SpatialView(
        modifier = Modifier
            .fillMaxSize()
            // Separate pointerInput #1: Spatial Tap
            .pointerInput(Unit) {
                detectSpatialTapGesture(
                    context = context,
                    targetedToEntity = TargetEntity.any(),
                ) { tap ->
                    val tapMeters = Vector3(
                        x = with(density) {
                            lengthConverter.dpToLength(tap.position.x.toDp(), LengthUnit.Meters)
                        },
                        y = with(density) {
                            -lengthConverter.dpToLength(tap.position.y.toDp(), LengthUnit.Meters)
                        },
                        z = with(density) {
                            lengthConverter.dpToLength(tap.position.z.toDp(), LengthUnit.Meters)
                        },
                    )
                    val target = tap.targetEntity
                    val current = latestState

                    if (current.isMiniGameSessionActive) {
                        val consumed = miniGame.handleTap(
                            tapEntity = target,
                            worldPos = tapMeters,
                        )
                        if (!consumed && target != null) {
                            stageController.handleTap(target)
                        }
                    } else if (target != null) {
                        stageController.handleTap(target)
                    }
                }
            }
            // Separate pointerInput #2: Spatial Drag (snow mound packing/fling OR tree move/ornament drag)
            .pointerInput(Unit) {
                var activeDragEntity: Entity? = null
                var routedToMiniGame = false
                var accumX = 0f
                var accumY = 0f
                var accumZ = 0f
                var dragStartMs = 0L
                var lastStepMs = 0L

                detectSpatialDragGesture(
                    context = context,
                    targetedToEntity = TargetEntity.any(),
                    onDragStart = { _, startVal ->
                        val target = startVal.targetEntity
                        activeDragEntity = target
                        accumX = 0f
                        accumY = 0f
                        accumZ = 0f
                        val now = SystemClock.elapsedRealtime()
                        dragStartMs = now
                        lastStepMs = now

                        val current = latestState
                        routedToMiniGame = current.isMiniGameSessionActive &&
                            (miniGame.isMiniGameEntity(target) || current.miniGame.phase == MiniGamePhase.TUTORIAL)
                    },
                    onDragEnd = { endVal ->
                        val target = endVal.targetEntity ?: activeDragEntity
                        val now = SystemClock.elapsedRealtime()
                        val stepDt = ((now - lastStepMs) / 1000f).coerceIn(0.008f, 0.1f)
                        val elapsedSec = ((now - dragStartMs) / 1000f).coerceAtLeast(0.05f)
                        val flingDistance = sqrt(accumX * accumX + accumY * accumY + accumZ * accumZ)

                        if (routedToMiniGame) {
                            val consumed = miniGame.handleDrag(
                                dragEntity = target,
                                deltaMeters = Vector3.ZERO,
                                isEnd = true,
                                dtSeconds = stepDt,
                            )
                            if (!consumed && latestState.isPlayingMiniGame && flingDistance >= MIN_FLING_DISTANCE_M) {
                                val vx = (accumX / elapsedSec) * FLING_VELOCITY_GAIN
                                val vy = (accumY / elapsedSec) * FLING_VELOCITY_GAIN + 0.65f
                                val vz = ((accumZ / elapsedSec) * FLING_VELOCITY_GAIN).coerceAtMost(-2.2f)
                                miniGame.handleFling(
                                    origin = Vector3(0.12f, 1.18f, -0.42f),
                                    velocity = Vector3(vx, vy, vz),
                                )
                            }
                        } else if (target != null) {
                            stageController.handleDrag(
                                entity = target,
                                deltaMeters = Vector3.ZERO,
                                isEnd = true,
                            )
                        }
                        activeDragEntity = null
                        routedToMiniGame = false
                    },
                    onDragCancel = { cancelVal ->
                        val target = cancelVal.targetEntity ?: activeDragEntity
                        if (routedToMiniGame) {
                            miniGame.handleDrag(
                                dragEntity = target,
                                deltaMeters = Vector3.ZERO,
                                isEnd = true,
                            )
                        } else if (target != null) {
                            stageController.handleDrag(
                                entity = target,
                                deltaMeters = Vector3.ZERO,
                                isEnd = true,
                            )
                        }
                        activeDragEntity = null
                        routedToMiniGame = false
                    },
                ) { drag ->
                    val dx = with(density) {
                        lengthConverter.dpToLength(drag.dragAmount.x.toDp(), LengthUnit.Meters)
                    }
                    val dy = with(density) {
                        -lengthConverter.dpToLength(drag.dragAmount.y.toDp(), LengthUnit.Meters)
                    }
                    val dz = with(density) {
                        lengthConverter.dpToLength(drag.dragAmount.z.toDp(), LengthUnit.Meters)
                    }
                    val now = SystemClock.elapsedRealtime()
                    val stepDt = ((now - lastStepMs) / 1000f).coerceIn(0.008f, 0.1f)
                    lastStepMs = now

                    accumX += dx
                    accumY += dy
                    accumZ += dz

                    val target = drag.targetEntity ?: activeDragEntity
                    if (activeDragEntity == null && target != null) {
                        activeDragEntity = target
                        val current = latestState
                        routedToMiniGame = current.isMiniGameSessionActive &&
                            (miniGame.isMiniGameEntity(target) || current.miniGame.phase == MiniGamePhase.TUTORIAL)
                    }

                    if (routedToMiniGame) {
                        miniGame.handleDrag(
                            dragEntity = target,
                            deltaMeters = Vector3(dx, dy, dz),
                            isEnd = false,
                            dtSeconds = stepDt,
                        )
                    } else if (target != null) {
                        stageController.handleDrag(
                            entity = target,
                            deltaMeters = Vector3(dx, dy, dz),
                            isEnd = false,
                        )
                    }
                }
            }
            // Separate pointerInput #3: Spatial Two-Hand / Gaze-Anchored Pinch Scale (0.45x..2.60x)
            .pointerInput(Unit) {
                detectSpatialScaleGesture(
                    context = context,
                    targetedToEntity = TargetEntity.any(),
                ) { scaleVal ->
                    if (!latestState.isMiniGameSessionActive) {
                        stageController.handleScale(scaleVal.scaleValue)
                    }
                }
            },
        attachments = {
            AttachmentPanel(id = SpatialUiLayout.CONTROL_DOCK_ATTACHMENT_ID) {
                ControlDockPanel(
                    state = state,
                    onAction = store::dispatch,
                    isCollapsed = dockCollapsed,
                    onCollapsedChange = { dockCollapsed = it },
                    onShakeGlobe = {
                        stageController.triggerSnowGust()
                        store.dispatch(
                            WonderlandAction.TriggerFireworks(java.lang.System.currentTimeMillis()),
                        )
                    },
                )
            }

            AttachmentPanel(id = SpatialUiLayout.MINIGAME_HUD_ATTACHMENT_ID) {
                MiniGameHudPanel(
                    miniGame = state.miniGame,
                    weatherTheme = state.weatherTheme,
                    goldenTopperUnlocked = state.goldenTopperUnlocked,
                    onAction = store::dispatch,
                )
            }
        },
        initial = { content, attachments ->
            // 1. Initialize 3D MR snow-globe stage, mini-game sleigh/snow-mound/snowballs, and audio
            stageController.initialize(content)
            miniGame.initialize(content = content, parentEntity = null)
            audioController.initialize(content)
            audioController.startBgm()

            // 2. Mount Right-Hand Nordic Frosted Control Dock (DefaultStage eye level)
            attachments.entity(SpatialUiLayout.CONTROL_DOCK_ATTACHMENT_ID)?.let { dockEntity ->
                dockEntity.setName("panel_control_dock")
                dockEntity.components.get<TransformComponent>()?.apply {
                    position = Vector3(
                        SpatialUiLayout.CONTROL_DOCK_POSITION_M.x,
                        SpatialUiLayout.CONTROL_DOCK_POSITION_M.y,
                        SpatialUiLayout.CONTROL_DOCK_POSITION_M.z,
                    )
                    eulerAngles = EulerAngles(0f, SpatialUiLayout.CONTROL_DOCK_YAW_DEG, 0f)
                }
                content.addEntity(dockEntity)
            }

            // 3. Mount Left-Hand Guided Mini-Game HUD Panel (no Wish Card in V2)
            attachments.entity(SpatialUiLayout.MINIGAME_HUD_ATTACHMENT_ID)?.let { hudEntity ->
                hudEntity.setName("panel_minigame_hud")
                hudEntity.components.get<TransformComponent>()?.apply {
                    position = Vector3(
                        SpatialUiLayout.MINIGAME_HUD_POSITION_M.x,
                        SpatialUiLayout.MINIGAME_HUD_POSITION_M.y,
                        SpatialUiLayout.MINIGAME_HUD_POSITION_M.z,
                    )
                    eulerAngles = EulerAngles(0f, SpatialUiLayout.MINIGAME_HUD_YAW_DEG, 0f)
                }
                content.addEntity(hudEntity)
            }

            // 4. Drive 72/90Hz sleigh orbit, tutorial aim dots, 3-2-1 countdown, and 30s gameplay
            miniGameTickSub = content.subscribe(SceneEvents.Update::class.java) { event ->
                miniGame.tick(event.deltaTime)
            }

            // 5. Push initial state into all controllers
            val initialSnapshot = latestState
            stageController.syncState(initialSnapshot)
            miniGame.syncState(initialSnapshot)
            audioController.syncState(initialSnapshot)
        },
        update = { _, _ ->
            // Reading `state` subscribes SpatialView.update to every WonderlandStore emission
            stageController.syncState(state)
            miniGame.syncState(state)
            audioController.syncState(state)
        },
    )
}

private fun mapPlaneAnchor(anchor: PlaneAnchor): DetectedPlane? {
    if (anchor.planeOrientation != PlaneOrientation.HORIZONTAL_UPWARD) return null
    val pos = anchor.transform.position
    val halfW = (anchor.boundingBoxSize.x * 0.5f).coerceAtLeast(0.15f)
    val halfD = (anchor.boundingBoxSize.y * 0.5f).coerceAtLeast(0.15f)

    val isFloor = anchor.semantics == SemanticLabelType.FLOOR || pos.y < 0.25f
    val isSupportedSurface = isFloor ||
        anchor.semantics == SemanticLabelType.TABLE ||
        anchor.semantics == SemanticLabelType.SOFA ||
        anchor.semantics == SemanticLabelType.CHAIR ||
        (pos.y in SpatialConstants.TABLE_MIN_HEIGHT_M..SpatialConstants.TABLE_MAX_HEIGHT_M)

    if (!isSupportedSurface) return null

    val label = if (isFloor) "已贴合地面" else "已吸附桌面"
    return DetectedPlane(
        id = anchor.anchorUUID.toString(),
        centerPos = Vec3(pos.x, pos.y, pos.z),
        halfExtents = Pair(halfW, halfD),
        isFloor = isFloor,
        label = label,
    )
}

/**
 * Rotates local forward `(0, 0, -1)` by unit quaternion [q] into world forward direction.
 */
private fun rotateForwardVector(q: Quat): Vector3 {
    val fx = -(2f * (q.x * q.z + q.w * q.y))
    val fy = -(2f * (q.y * q.z - q.w * q.x))
    val fz = -(1f - 2f * (q.x * q.x + q.y * q.y))
    val len = sqrt(fx * fx + fy * fy + fz * fz)
    return if (len > 1e-5f) Vector3(fx / len, fy / len, fz / len) else Vector3(0f, 0f, -1f)
}

private fun Context.hasPermission(permission: String): Boolean =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private const val TAG: String = "HomeStage"
private const val PERMISSION_SPATIAL_DATA: String = "com.picovr.permission.SPATIAL_DATA"
private const val PERMISSION_EYE_TRACKING: String = "com.picovr.permission.EYE_TRACKING"
private const val PERMISSION_HAND_TRACKING: String = "com.picovr.permission.HAND_TRACKING"
private const val PERMISSION_REQUEST_CODE: Int = 6025
private const val EYE_GAZE_THROTTLE_MS: Long = 66L // ~15Hz
private const val MIN_FLING_DISTANCE_M: Float = 0.04f
private const val FLING_VELOCITY_GAIN: Float = 2.6f
