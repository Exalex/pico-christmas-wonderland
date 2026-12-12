package com.picoapp.christmaswonderland.scene

import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Component
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.EntityQueryCondition
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.OpacityControllerComponent
import com.pico.spatial.core.ecs.PointLightComponent
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.event.SceneEvents
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.lifecycle.Cancellable
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.picoapp.christmaswonderland.contract.AssetManifest
import com.picoapp.christmaswonderland.contract.EnvironmentMode
import com.picoapp.christmaswonderland.contract.PlacementSurface
import com.picoapp.christmaswonderland.contract.SpatialConstants
import com.picoapp.christmaswonderland.contract.Vec3
import com.picoapp.christmaswonderland.contract.WeatherTheme
import com.picoapp.christmaswonderland.contract.WonderlandAction
import com.picoapp.christmaswonderland.contract.WonderlandState
import com.picoapp.christmaswonderland.scene.ProceduralChristmasMeshes.toVec3
import com.picoapp.christmaswonderland.scene.ProceduralChristmasMeshes.toVector3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Custom ECS [Component] storing the live & target [StagePose] for smooth 3D position,
 * continuous scale (including Eye-Gaze focus magnification), and yaw interpolation.
 */
class StageTransitionComponent : Component() {
    var currentScale: Float = SpatialConstants.TREE_SCALE_DEFAULT
    var targetScale: Float = SpatialConstants.TREE_SCALE_DEFAULT

    var currentPosX: Float = SpatialConstants.TABLETOP_ANCHOR_OFFSET.x
    var currentPosY: Float = SpatialConstants.TABLETOP_ANCHOR_OFFSET.y
    var currentPosZ: Float = SpatialConstants.TABLETOP_ANCHOR_OFFSET.z

    var targetPosX: Float = SpatialConstants.TABLETOP_ANCHOR_OFFSET.x
    var targetPosY: Float = SpatialConstants.TABLETOP_ANCHOR_OFFSET.y
    var targetPosZ: Float = SpatialConstants.TABLETOP_ANCHOR_OFFSET.z

    var currentYawDeg: Float = 0f
    var targetYawDeg: Float = 0f

    var transitionSpeed: Float = SceneMath.DEFAULT_TRANSITION_SPEED

    fun applyTarget(pose: StagePose) {
        targetScale = pose.scale
        targetPosX = pose.position.x
        targetPosY = pose.position.y
        targetPosZ = pose.position.z
        targetYawDeg = pose.yawDeg
    }

    fun applyTargetPositionOnly(pos: Vec3) {
        targetPosX = pos.x
        targetPosY = pos.y
        targetPosZ = pos.z
    }

    fun snapTo(pose: StagePose) {
        currentScale = pose.scale
        currentPosX = pose.position.x
        currentPosY = pose.position.y
        currentPosZ = pose.position.z
        currentYawDeg = pose.yawDeg
        applyTarget(pose)
    }

    override fun clone(): Component = StageTransitionComponent().also { copy ->
        copy.currentScale = currentScale
        copy.targetScale = targetScale
        copy.currentPosX = currentPosX
        copy.currentPosY = currentPosY
        copy.currentPosZ = currentPosZ
        copy.targetPosX = targetPosX
        copy.targetPosY = targetPosY
        copy.targetPosZ = targetPosZ
        copy.currentYawDeg = currentYawDeg
        copy.targetYawDeg = targetYawDeg
        copy.transitionSpeed = transitionSpeed
    }
}

/**
 * Custom ECS [Component] smoothly dissolving the translucent crystal snow-globe dome
 * when expanding to room/floor scale.
 */
class DomeFadeComponent : Component() {
    var currentAlpha: Float = 1.0f
    var targetAlpha: Float = 1.0f
    var transitionSpeed: Float = 6.0f

    override fun clone(): Component = DomeFadeComponent().also { copy ->
        copy.currentAlpha = currentAlpha
        copy.targetAlpha = targetAlpha
        copy.transitionSpeed = transitionSpeed
    }
}

/**
 * Custom ECS [Component] gently spinning & floating the unlocked Golden Star Topper.
 */
class TopperSpinComponent : Component() {
    var active: Boolean = false
    var baseY: Float = SpatialConstants.TREE_HEIGHT_M
    var yawDeg: Float = 0f
    var elapsedSec: Float = 0f
    var spinSpeedDegPerSec: Float = 36f
    var bobAmplitudeMeters: Float = 0.007f

    override fun clone(): Component = TopperSpinComponent().also { copy ->
        copy.active = active
        copy.baseY = baseY
        copy.yawDeg = yawDeg
        copy.elapsedSec = elapsedSec
        copy.spinSpeedDegPerSec = spinSpeedDegPerSec
        copy.bobAmplitudeMeters = bobAmplitudeMeters
    }
}

/**
 * ECS [System] running per frame to smoothly interpolate:
 * 1. Stage root position, continuous scale (+ Eye-Gaze focus zoom), and yaw ([StageTransitionComponent])
 * 2. Crystal snow-globe dome dissolve/reappear ([DomeFadeComponent])
 * 3. Golden topper spin & hover ([TopperSpinComponent])
 */
class SceneTransitionSystem : System() {
    override fun update(context: SceneUpdateContext) {
        val dt = context.deltaTime.coerceIn(0f, 0.1f)
        if (dt <= 0f) return

        // 1. Stage root smooth 3D position, continuous scale & yaw lerp
        val stageEntities = context.scene.queryEntity(
            EntityQueryCondition.hasComponent(StageTransitionComponent::class.java),
        )
        for (entity in stageEntities) {
            val comp = entity.components.get<StageTransitionComponent>() ?: continue
            val currentPose = StagePose(
                scale = comp.currentScale,
                position = Vec3(comp.currentPosX, comp.currentPosY, comp.currentPosZ),
                domeOpacity = 0f,
                yawDeg = comp.currentYawDeg,
            )
            val targetPose = StagePose(
                scale = comp.targetScale,
                position = Vec3(comp.targetPosX, comp.targetPosY, comp.targetPosZ),
                domeOpacity = 0f,
                yawDeg = comp.targetYawDeg,
            )
            val next = SceneMath.stepStagePose(currentPose, targetPose, dt, comp.transitionSpeed)
            comp.currentScale = next.scale
            comp.currentPosX = next.position.x
            comp.currentPosY = next.position.y
            comp.currentPosZ = next.position.z
            comp.currentYawDeg = next.yawDeg

            entity.components.get<TransformComponent>()?.apply {
                position = next.position.toVector3()
                scaleVector = Vector3(next.scale, next.scale, next.scale)
                eulerAngles = EulerAngles(0f, next.yawDeg, 0f)
            }
        }

        // 2. Crystal dome dissolve/hide at room/floor scale
        val domeEntities = context.scene.queryEntity(
            EntityQueryCondition.hasComponent(DomeFadeComponent::class.java),
        )
        for (entity in domeEntities) {
            val fade = entity.components.get<DomeFadeComponent>() ?: continue
            val alpha = SceneMath.expSmoothingAlpha(dt, fade.transitionSpeed)
            fade.currentAlpha = SceneMath.lerp(fade.currentAlpha, fade.targetAlpha, alpha)
            val visible = fade.currentAlpha > SceneMath.DOME_HIDE_THRESHOLD
            if (entity.selfEnabled != visible) {
                entity.enabled = visible
            }
            if (visible) {
                entity.components.get<OpacityControllerComponent>()?.opacity =
                    fade.currentAlpha.coerceIn(0f, 1f)
            }
        }

        // 3. Golden topper rotation + subtle hover
        val topperEntities = context.scene.queryEntity(
            EntityQueryCondition.hasComponent(TopperSpinComponent::class.java),
        )
        for (entity in topperEntities) {
            val spin = entity.components.get<TopperSpinComponent>() ?: continue
            if (!spin.active || !entity.selfEnabled) continue
            spin.elapsedSec += dt
            spin.yawDeg = SceneMath.normalizeYawDeg(spin.yawDeg + spin.spinSpeedDegPerSec * dt)
            val bobOffset = sin(spin.elapsedSec * 2.2f) * spin.bobAmplitudeMeters
            entity.components.get<TransformComponent>()?.apply {
                position = Vector3(0f, spin.baseY + bobOffset, 0f)
                eulerAngles = EulerAngles(0f, spin.yawDeg, 0f)
            }
        }
    }
}

/**
 * V2 Root 3D MR / Virtual Sanctuary scene controller for 《冬日魔盒：空间圣诞奇境工坊》.
 *
 * Supports:
 * - Instant 0ms switching between `EnvironmentMode.PASSTHROUGH_MR` and 360-degree Nordic
 *   `EnvironmentMode.VIRTUAL_SANCTUARY` (`models/virtual_sanctuary_dome.glb` + snowfield fallback)
 * - Free 3D dragging of `snow_globe_base` or `christmas_tree` with real horizontal plane snapping
 *   (`updateDetectedPlanes`) and virtual floor/table snapping + delicate frosted glass snap ring
 * - Continuous scaling (`handleScale`) and Eye-Gaze focus magnification (`checkGazeHitTree`)
 * - Inventory-driven ornament tray, subtle `0.011m` starlight slot crystal points, refined Nordic
 *   luxury lighting across all 3 themes, snowfall, and fireworks.
 */
class SnowGlobeStageController(
    private val dispatch: (WonderlandAction) -> Unit,
    private val onOrnamentPoked: ((slotIndex: Int, stageLocalPos: Vec3) -> Unit)? = null,
) {
    val rootEntity: Entity = Entity().apply { setName(STAGE_ROOT_NAME) }
    val treeRootEntity: Entity = Entity().apply { setName(TREE_ROOT_NAME) }

    private val virtualSanctuaryRoot: Entity = Entity().apply {
        setName(VIRTUAL_SANCTUARY_ROOT_NAME)
        enabled = false
    }
    private var virtualAlpineTableEntity: Entity? = null

    private var snapRingEntity: Entity? = null
    private var snapRingMaterial: UnlitMaterial? = null

    private val ornamentSystem = OrnamentGrabPhysicsSystem(
        dispatch = dispatch,
        onOrnamentPoked = onOrnamentPoked,
    )
    private val weatherFireworksSystem = WeatherFireworksSystem()

    private var stageTransition: StageTransitionComponent? = null
    private var domeEntity: Entity? = null
    private var domeMaterial: PhysicallyBasedMaterial? = null
    private var domeFade: DomeFadeComponent? = null

    private var goldenTopperEntity: Entity? = null
    private var topperSpin: TopperSpinComponent? = null

    private var keyLightEntity: Entity? = null
    private var accentLightEntity: Entity? = null
    private var topperLightEntity: Entity? = null

    private val fairyLightMaterials = mutableListOf<UnlitMaterial>()
    private var updateSubscription: Cancellable? = null

    private var initialized: Boolean = false
    private var disposed: Boolean = false
    private var registeredSystemsLocally: Boolean = false
    private var latestState: WonderlandState = WonderlandState()
    private var lastCeremonyCount: Int = 0

    @Volatile
    private var detectedPlanes: List<DetectedPlane> = emptyList()

    private var isDraggingStage: Boolean = false
    private var dragCandidatePosition: Vec3 = SpatialConstants.TABLETOP_ANCHOR_OFFSET

    /**
     * Loads core `.glb` stage assets & 360-degree virtual sanctuary dome (with procedural fallbacks),
     * sets up Nordic luxury lighting, frosted snap ring, crystal dome, inventory-driven ornament
     * workshop, and GPU snowfall/fireworks inside [content].
     */
    suspend fun initialize(content: SpatialViewContent) {
        if (initialized || disposed) return

        registerSystemsIfNeeded()

        // 0. Mount 360-degree Virtual Winter Sanctuary at stage world origin (0, 0, 0)
        val sanctuaryModel = ProceduralChristmasMeshes.loadModelOrFallback(
            assetRelativePath = AssetManifest.Models.VIRTUAL_SANCTUARY_DOME,
            fallback = { ProceduralChristmasMeshes.createVirtualSanctuaryFallback() },
        )
        sanctuaryModel.setName("virtual_sanctuary_dome_model")
        virtualSanctuaryRoot.addChild(sanctuaryModel)

        val alpineTable = ProceduralChristmasMeshes.createVirtualAlpineTableEntity().apply {
            enabled = false
        }
        virtualSanctuaryRoot.addChild(alpineTable)
        virtualAlpineTableEntity = alpineTable
        virtualSanctuaryRoot.enabled = latestState.environmentMode == EnvironmentMode.VIRTUAL_SANCTUARY
        content.addEntity(virtualSanctuaryRoot)

        // Frosted translucent glass snap ring (world-space sibling, shown only while snapping)
        val (ringEntity, ringMat) = ProceduralChristmasMeshes.createSnapRingEntity()
        content.addEntity(ringEntity)
        snapRingEntity = ringEntity
        snapRingMaterial = ringMat

        // Configure root transform & smooth transition component
        val initialPose = SceneMath.targetStagePose(latestState)
        val transition = StageTransitionComponent().apply { snapTo(initialPose) }
        rootEntity.components.set(transition)
        rootEntity.components.get<TransformComponent>()?.apply {
            position = initialPose.position.toVector3()
            scaleVector = Vector3(initialPose.scale, initialPose.scale, initialPose.scale)
            eulerAngles = EulerAngles(0f, initialPose.yawDeg, 0f)
        }
        stageTransition = transition
        dragCandidatePosition = initialPose.position

        // Attach root to SpatialView first so scene & particles initialize cleanly
        content.addEntity(rootEntity)

        // 1. Load & mount Snow Globe Base (drag moves diorama freely; tap triggers snow gust)
        val baseModel = ProceduralChristmasMeshes.loadModelOrFallback(
            assetRelativePath = AssetManifest.Models.SNOW_GLOBE_BASE,
            fallback = { ProceduralChristmasMeshes.createSnowGlobeBaseFallback() },
        )
        val baseHolder = Entity().apply { setName(SNOW_GLOBE_BASE_NAME) }
        baseHolder.addChild(baseModel)
        ProceduralChristmasMeshes.attachBoxInteraction(
            baseHolder,
            Vector3(
                SpatialConstants.SNOW_GLOBE_DIAMETER_M * 0.92f,
                SpatialConstants.SNOW_GLOBE_BASE_TOP_Y_M,
                SpatialConstants.SNOW_GLOBE_DIAMETER_M * 0.92f,
            ),
        )
        rootEntity.addChild(baseHolder)

        // 2. Mount Christmas Tree Root at top of snow globe pedestal (also draggable for free move)
        treeRootEntity.components.get<TransformComponent>()?.position =
            Vector3(0f, SpatialConstants.SNOW_GLOBE_BASE_TOP_Y_M, 0f)
        rootEntity.addChild(treeRootEntity)

        val treeModel = ProceduralChristmasMeshes.loadModelOrFallback(
            assetRelativePath = AssetManifest.Models.CHRISTMAS_TREE,
            fallback = { ProceduralChristmasMeshes.createChristmasTreeFallback() },
        )
        val treeDragHolder = Entity().apply { setName(CHRISTMAS_TREE_NAME) }
        treeDragHolder.addChild(treeModel)
        ProceduralChristmasMeshes.attachBoxInteraction(
            treeDragHolder,
            Vector3(0.28f, SpatialConstants.TREE_HEIGHT_M * 0.90f, 0.28f),
        )
        treeRootEntity.addChild(treeDragHolder)

        // Delicate micro fairy-light garland beads wrapping the tree
        mountFairyLightGarland(treeRootEntity)

        // 3. Load & mount Snow Cabin on the snow globe base
        val cabinModel = ProceduralChristmasMeshes.loadModelOrFallback(
            assetRelativePath = AssetManifest.Models.SNOW_CABIN,
            fallback = { ProceduralChristmasMeshes.createSnowCabinFallback() },
        )
        val cabinHolder = Entity().apply {
            setName("snow_cabin")
            components.get<TransformComponent>()?.apply {
                position = SpatialConstants.CABIN_LOCAL_POS.toVector3()
                eulerAngles = EulerAngles(0f, SpatialConstants.CABIN_YAW_DEG, 0f)
            }
        }
        cabinHolder.addChild(cabinModel)
        rootEntity.addChild(cabinHolder)

        // 4. Decorative mini gift boxes tucked beneath the tree
        mountBaseGiftBoxes(rootEntity)

        // 5. Load & mount unlockable Golden Topper at tree apex
        val topperModel = ProceduralChristmasMeshes.loadModelOrFallback(
            assetRelativePath = AssetManifest.Models.GOLDEN_TOPPER,
            fallback = { ProceduralChristmasMeshes.createGoldenTopperFallback() },
        )
        val topperHolder = Entity().apply {
            setName(GOLDEN_TOPPER_NAME)
            components.get<TransformComponent>()?.position =
                Vector3(0f, SpatialConstants.TREE_HEIGHT_M, 0f)
        }
        topperHolder.addChild(topperModel)
        ProceduralChristmasMeshes.attachSphereInteraction(topperHolder, radiusMeters = 0.045f)
        val spinComp = TopperSpinComponent().apply {
            baseY = SpatialConstants.TREE_HEIGHT_M
            active = false
        }
        topperHolder.components.set(spinComp)
        topperHolder.enabled = false
        treeRootEntity.addChild(topperHolder)
        goldenTopperEntity = topperHolder
        topperSpin = spinComp

        // 6. Translucent icy crystal snow-globe dome (visible at tabletop scale, dissolves at floor/room)
        val (dome, domeMat) = ProceduralChristmasMeshes.createCrystalDomeEntity(
            radiusMeters = SpatialConstants.SNOW_GLOBE_DIAMETER_M * 0.52f,
        )
        dome.components.get<TransformComponent>()?.position =
            Vector3(0f, SpatialConstants.SNOW_GLOBE_BASE_TOP_Y_M + 0.23f, 0f)
        val fadeComp = DomeFadeComponent().apply {
            val initialAlpha = if (initialPose.domeOpacity > SceneMath.DOME_HIDE_THRESHOLD) 1.0f else 0.0f
            currentAlpha = initialAlpha
            targetAlpha = initialAlpha
        }
        dome.components.set(fadeComp)
        rootEntity.addChild(dome)
        domeEntity = dome
        domeMaterial = domeMat
        domeFade = fadeComp

        // 7. Refined Nordic luxury point lights reacting to WeatherTheme + isTreeLit
        mountStageLights(rootEntity)

        // 8. Inventory-driven ornament tray & 6 delicate starlight crystal slot points
        ornamentSystem.initialize(rootEntity, treeRootEntity)

        // 9. GPU snowfall & fireworks particle emitters
        weatherFireworksSystem.initialize(rootEntity)

        // 10. Subscribe to SceneEvents.Update for particle timers & live stage transform sync
        updateSubscription?.cancel()
        updateSubscription = content.subscribe(SceneEvents.Update::class.java) { event ->
            if (!disposed) {
                weatherFireworksSystem.tick(event.deltaTime)
                stageTransition?.let { st ->
                    ornamentSystem.updateLiveStageTransform(st.currentScale, st.currentYawDeg)
                }
            }
        }

        initialized = true
        syncState(latestState)
    }

    /**
     * Feeds latest horizontal real-world planes detected by `PlaneTrackingManager` into the
     * stage's magnetic surface snapping resolver.
     */
    fun updateDetectedPlanes(planes: List<DetectedPlane>) {
        detectedPlanes = planes.toList()
    }

    /**
     * Synchronizes all 3D stage elements (virtual sanctuary dome toggle, free 3D position,
     * continuous scale + Eye-Gaze focus magnification, crystal dome dissolve, Nordic lighting,
     * golden topper, inventory-aware ornaments, and snowfall/fireworks) with [state].
     */
    fun syncState(state: WonderlandState) {
        latestState = state
        if (!initialized || disposed) return

        // 1. Instant 0ms 360-degree Virtual Winter Sanctuary toggle
        val inSanctuary = state.environmentMode == EnvironmentMode.VIRTUAL_SANCTUARY
        if (virtualSanctuaryRoot.selfEnabled != inSanctuary) {
            virtualSanctuaryRoot.enabled = inSanctuary
        }
        val showVirtualTable = inSanctuary && state.placementSurface == PlacementSurface.TABLE_SNAP
        virtualAlpineTableEntity?.let { table ->
            if (table.selfEnabled != showVirtualTable) {
                table.enabled = showVirtualTable
            }
            if (showVirtualTable) {
                table.components.get<TransformComponent>()?.position = Vector3(
                    x = state.treePosition.x,
                    y = 0f,
                    z = state.treePosition.z,
                )
            }
        }

        // 2. Smooth 3D position, continuous scale (+ 1.12x Eye-Gaze focus magnification) & yaw
        val targetPose = SceneMath.targetStagePose(state)
        stageTransition?.let { st ->
            if (isDraggingStage) {
                // Keep user's live drag position responsive; still sync scale & yaw
                st.targetScale = targetPose.scale
                st.targetYawDeg = targetPose.yawDeg
            } else {
                st.applyTarget(targetPose)
            }
        }

        // 3. Smoothly show dome at tabletop scale and dissolve/hide at room/floor scale
        domeFade?.targetAlpha =
            if (targetPose.domeOpacity > SceneMath.DOME_HIDE_THRESHOLD) 1.0f else 0.0f

        // 4. Golden topper visibility & spin when unlocked and mounted
        val showTopper = state.goldenTopperMounted
        goldenTopperEntity?.let { topper ->
            if (topper.selfEnabled != showTopper) {
                topper.enabled = showTopper
            }
        }
        topperSpin?.active = showTopper

        // 5. Refined Nordic luxury lighting across all 3 WeatherThemes
        applyThemeLighting(state.weatherTheme, state.isTreeLit, showTopper)

        // 6. Celebrate lighting ceremonies with a gentle ornament ripple
        if (state.lightingCeremonyCount > lastCeremonyCount) {
            ornamentSystem.rippleSwingAll(impulseDeg = 22f)
        }
        lastCeremonyCount = state.lightingCeremonyCount

        // 7. Sync inventory-driven ornaments & GPU particles
        ornamentSystem.syncState(state)
        weatherFireworksSystem.syncState(state)
    }

    /**
     * Routes spatial tap hits on 3D entities belonging to the snow-globe stage or ornament workshop.
     */
    fun handleTap(entity: Entity): Boolean {
        if (!initialized || disposed) return false

        // 1. Ornaments (owned tray quick-attach, slot tap-to-place, placed ornament poke swing)
        if (ornamentSystem.handleTap(entity)) return true

        // 2. Tap on golden topper -> trigger celebratory fireworks sparkle
        if (OrnamentGrabPhysicsSystem.findNamedAncestor(entity, GOLDEN_TOPPER_NAME) != null) {
            dispatch(WonderlandAction.TriggerFireworks(java.lang.System.currentTimeMillis()))
            return true
        }

        // 3. Tap on snow-globe base -> trigger interactive snowfall breeze
        if (OrnamentGrabPhysicsSystem.findNamedAncestor(entity, SNOW_GLOBE_BASE_NAME) != null) {
            triggerSnowGust()
            return true
        }

        return false
    }

    /**
     * Routes spatial drag gestures:
     * 1. Dragging owned tray ornaments -> magnetic snap onto the 6 tree slots.
     * 2. Dragging placed ornaments -> damped pendulum nudge.
     * 3. Dragging `snow_globe_base` or `christmas_tree` -> **Free 3D movement** with real MR
     *    table/floor plane snapping (`PASSTHROUGH_MR`) or virtual snowfield/table snapping
     *    (`VIRTUAL_SANCTUARY`), displaying a delicate frosted glass snap ring while snapping!
     */
    fun handleDrag(entity: Entity, deltaMeters: Vector3, isEnd: Boolean): Boolean {
        if (!initialized || disposed) return false

        // Priority 1: Ornament tray / placed ornaments
        if (ornamentSystem.handleDrag(entity, deltaMeters, isEnd)) return true

        // Priority 2: Free 3D diorama relocation (base or tree)
        val isStageBody =
            OrnamentGrabPhysicsSystem.findNamedAncestor(entity, SNOW_GLOBE_BASE_NAME) != null ||
                OrnamentGrabPhysicsSystem.findNamedAncestor(entity, CHRISTMAS_TREE_NAME) != null ||
                OrnamentGrabPhysicsSystem.findNamedAncestor(entity, TREE_ROOT_NAME) != null
        if (!isStageBody) return false

        if (!isDraggingStage) {
            isDraggingStage = true
            dragCandidatePosition = currentLiveStagePosition()
        }

        dragCandidatePosition = Vec3(
            x = (dragCandidatePosition.x + deltaMeters.x).coerceIn(-3.5f, 3.5f),
            y = (dragCandidatePosition.y + deltaMeters.y).coerceIn(-0.10f, 2.20f),
            z = (dragCandidatePosition.z + deltaMeters.z).coerceIn(-4.50f, -0.35f),
        )

        val snap = PlaneSnapHelper.resolveSnap(
            candidatePos = dragCandidatePosition,
            environmentMode = latestState.environmentMode,
            planeSnapEnabled = latestState.planeSnapEnabled,
            detectedPlanes = detectedPlanes,
        )

        // Smooth live preview during drag
        stageTransition?.applyTargetPositionOnly(snap.snappedPosition)

        // Show delicate frosted glass snap ring ONLY while actively snapping during drag
        updateSnapRingVisual(
            visible = !isEnd && snap.isSnapped,
            position = snap.snappedPosition,
            surface = snap.surface,
        )

        if (isEnd) {
            isDraggingStage = false
            updateSnapRingVisual(visible = false, position = snap.snappedPosition, surface = snap.surface)
            dispatch(
                WonderlandAction.MoveTree(
                    position = snap.snappedPosition,
                    surface = snap.surface,
                    surfaceLabel = snap.surfaceLabel,
                    autoAdjustScale = snap.isSnapped,
                ),
            )
        }

        return true
    }

    /**
     * Handles continuous two-hand / controller scale gestures (`detectSpatialScaleGesture`)
     * by multiplying the current `treeScale` by [scaleFactor] within `[TREE_SCALE_MIN, TREE_SCALE_MAX]`
     * and dispatching [WonderlandAction.SetTreeScale].
     */
    fun handleScale(scaleFactor: Float): Boolean {
        if (!initialized || disposed) return false
        if (!scaleFactor.isFinite() || scaleFactor <= 0f) return false

        val safeFactor = scaleFactor.coerceIn(0.5f, 2.0f)
        val nextScale = (latestState.treeScale * safeFactor).coerceIn(
            SpatialConstants.TREE_SCALE_MIN,
            SpatialConstants.TREE_SCALE_MAX,
        )
        dispatch(WonderlandAction.SetTreeScale(nextScale))
        return true
    }

    /**
     * Performs ray-sphere intersection from the user's eye gaze ray `(eyeOrigin, eyeForward)`
     * against the live snow-globe & Christmas tree bounding sphere so `HomeStage.kt` can feed
     * `EyeTrackingProvider` into `WonderlandAction.SetGazingTree`.
     */
    fun checkGazeHitTree(eyeOrigin: Vector3, eyeForward: Vector3): Boolean {
        if (!initialized || disposed) return false
        val livePos = currentLiveStagePosition()
        val liveScale = stageTransition?.currentScale ?: latestState.treeScale
        val (center, radius) = PlaneSnapHelper.computeTreeGazeSphere(livePos, liveScale)
        return PlaneSnapHelper.rayIntersectsSphere(
            rayOrigin = eyeOrigin.toVec3(),
            rayDirection = eyeForward.toVec3(),
            sphereCenter = center,
            sphereRadius = radius,
        )
    }

    /**
     * Triggers a swirling snowfall breeze and gently sways all placed tree ornaments.
     */
    fun triggerSnowGust(durationSec: Float = 3.2f) {
        if (!initialized || disposed) return
        weatherFireworksSystem.triggerSnowGust(durationSec)
        ornamentSystem.rippleSwingAll(impulseDeg = 18f)
    }

    /**
     * Manually fires a refined festive fireworks burst above the Christmas tree.
     */
    fun triggerFireworksBurst() {
        if (!initialized || disposed) return
        weatherFireworksSystem.triggerFireworksBurst()
    }

    /**
     * Releases all ECS entities, particle textures, scene update subscriptions, and registered
     * ECS systems cleanly when `HomeStage` leaves composition.
     */
    fun dispose() {
        if (disposed) return
        disposed = true

        updateSubscription?.cancel()
        updateSubscription = null

        weatherFireworksSystem.dispose()
        ornamentSystem.dispose()

        fairyLightMaterials.clear()
        domeMaterial = null
        domeEntity = null
        domeFade = null
        goldenTopperEntity = null
        topperSpin = null
        keyLightEntity = null
        accentLightEntity = null
        topperLightEntity = null
        stageTransition = null

        snapRingEntity?.destroy(recursively = true)
        snapRingEntity = null
        snapRingMaterial = null

        virtualAlpineTableEntity = null
        virtualSanctuaryRoot.destroy(recursively = true)
        rootEntity.destroy(recursively = true)

        if (registeredSystemsLocally) {
            unregisterSystems()
            registeredSystemsLocally = false
        }
    }

    private fun currentLiveStagePosition(): Vec3 = stageTransition?.let { st ->
        Vec3(st.currentPosX, st.currentPosY, st.currentPosZ)
    } ?: latestState.treePosition

    private fun updateSnapRingVisual(
        visible: Boolean,
        position: Vec3,
        surface: PlacementSurface,
    ) {
        val ring = snapRingEntity ?: return
        if (ring.selfEnabled != visible) {
            ring.enabled = visible
        }
        if (!visible) return

        val ringScale = when (surface) {
            PlacementSurface.FLOOR_SNAP -> (SpatialConstants.TREE_SCALE_FLOOR_SNAP * 0.72f)
            PlacementSurface.TABLE_SNAP -> SpatialConstants.TREE_SCALE_TABLE_SNAP
            PlacementSurface.FREE_FLOAT -> stageTransition?.currentScale ?: latestState.treeScale
        }
        ring.components.get<TransformComponent>()?.apply {
            this.position = Vector3(position.x, position.y + 0.004f, position.z)
            this.scaleVector = Vector3(ringScale, 1.0f, ringScale)
        }
        snapRingMaterial?.apply {
            val tint = when (surface) {
                PlacementSurface.FLOOR_SNAP -> Color4(0.84f, 0.94f, 0.98f, 1.0f)
                PlacementSurface.TABLE_SNAP -> Color4(0.95f, 0.92f, 0.84f, 1.0f)
                PlacementSurface.FREE_FLOAT -> Color4(0.88f, 0.92f, 0.96f, 1.0f)
            }
            setBaseColor(tint)
            setOpacity(0.55f)
        }
    }

    private fun mountStageLights(parent: Entity) {
        val keyLight = Entity().apply {
            setName("stage_key_point_light")
            components.get<TransformComponent>()?.position = Vector3(0.28f, 0.56f, 0.32f)
            components.set(
                PointLightComponent(
                    color = Color4(1.0f, 0.88f, 0.68f, 1.0f),
                    intensity = 950f,
                    attenuationRadius = 3.2f,
                ),
            )
        }
        val accentLight = Entity().apply {
            setName("stage_accent_point_light")
            components.get<TransformComponent>()?.position = Vector3(-0.32f, 0.36f, -0.22f)
            components.set(
                PointLightComponent(
                    color = Color4(0.92f, 0.70f, 0.48f, 1.0f),
                    intensity = 520f,
                    attenuationRadius = 2.8f,
                ),
            )
        }
        val topperLight = Entity().apply {
            setName("stage_topper_point_light")
            components.get<TransformComponent>()?.position =
                Vector3(0f, SpatialConstants.TOPPER_SOCKET_Y_M + 0.06f, 0.04f)
            components.set(
                PointLightComponent(
                    color = Color4(0.98f, 0.90f, 0.64f, 1.0f),
                    intensity = 350f,
                    attenuationRadius = 2.0f,
                ),
            )
        }
        parent.addChild(keyLight)
        parent.addChild(accentLight)
        parent.addChild(topperLight)
        keyLightEntity = keyLight
        accentLightEntity = accentLight
        topperLightEntity = topperLight
    }

    private suspend fun mountBaseGiftBoxes(parent: Entity) {
        val proto = ProceduralChristmasMeshes.loadModelOrFallback(
            assetRelativePath = AssetManifest.Models.GIFT_BOX,
            fallback = { ProceduralChristmasMeshes.createGiftBoxFallback() },
        )
        val fallbackColors = listOf(
            Color4(0.56f, 0.14f, 0.19f, 1f), // velvet burgundy
            Color4(0.16f, 0.34f, 0.27f, 1f), // Nordic spruce
            Color4(0.20f, 0.26f, 0.38f, 1f), // alpine slate
        )
        SpatialConstants.BASE_GIFT_POSITIONS.forEachIndexed { idx, pos ->
            val gift = proto.clone(
                Entity.CloneOptions(recursive = true, shouldShareMaterialInstance = true),
            ) ?: ProceduralChristmasMeshes.createGiftBoxFallback(
                fallbackColors[idx % fallbackColors.size],
            )
            gift.setName("base_gift_$idx")
            gift.components.get<TransformComponent>()?.apply {
                position = pos.toVector3()
                eulerAngles = EulerAngles(0f, (idx * 37f) - 20f, 0f)
                scaleVector = Vector3(0.85f, 0.85f, 0.85f)
            }
            parent.addChild(gift)
        }
        proto.destroy(recursively = true)
    }

    private fun mountFairyLightGarland(treeRoot: Entity) {
        // Refined micro-lights (5.5mm) for warm Nordic elegance instead of oversized cartoon orbs
        val beadMesh = MeshResource.createSphere(0.0055f)
        val beadCount = 12
        for (i in 0 until beadCount) {
            val t = i.toFloat() / (beadCount - 1).toFloat()
            val y = 0.085f + t * 0.31f
            val radius = (1f - t * 0.72f) * 0.142f
            val angleRad = (i * 1.15f) * PI.toFloat()
            val mat = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(Color4(0.98f, 0.90f, 0.68f, 1.0f))
            }
            val bead = ModelEntity(beadMesh, mat).apply {
                setName("tree_fairy_light_$i")
                components.get<TransformComponent>()?.position = Vector3(
                    x = cos(angleRad) * radius,
                    y = y,
                    z = sin(angleRad) * radius,
                )
            }
            treeRoot.addChild(bead)
            fairyLightMaterials += mat
        }
    }

    private fun applyThemeLighting(
        theme: WeatherTheme,
        isTreeLit: Boolean,
        topperMounted: Boolean,
    ) {
        val litBoost = if (isTreeLit) 1.60f else 1.0f

        // Refined gallery-grade Nordic palettes (calm, warm, atmospheric; zero harsh neon)
        val palette = when (theme) {
            WeatherTheme.COZY_SNOW -> ThemeLightingPalette(
                keyColor = Color4(1.0f, 0.88f, 0.68f, 1.0f),       // warm candlelight ivory-amber
                accentColor = Color4(0.92f, 0.68f, 0.45f, 1.0f),   // soft hearth glow
                topperColor = Color4(0.98f, 0.90f, 0.62f, 1.0f),   // brushed champagne gold
                domeTint = Color4(0.84f, 0.91f, 0.97f, 1.0f),
                domeEmissive = Color4(0.07f, 0.10f, 0.15f, 1.0f),
                beadColorA = Color4(0.98f, 0.90f, 0.66f, 1.0f),
                beadColorB = Color4(0.94f, 0.78f, 0.56f, 1.0f),
            )

            WeatherTheme.AURORA_NIGHT -> ThemeLightingPalette(
                keyColor = Color4(0.46f, 0.88f, 0.84f, 1.0f),      // Nordic aurora teal
                accentColor = Color4(0.54f, 0.48f, 0.88f, 1.0f),   // muted polar slate-violet
                topperColor = Color4(0.76f, 0.94f, 0.96f, 1.0f),   // frost crystal starlight
                domeTint = Color4(0.74f, 0.92f, 0.95f, 1.0f),
                domeEmissive = Color4(0.05f, 0.15f, 0.20f, 1.0f),
                beadColorA = Color4(0.56f, 0.92f, 0.88f, 1.0f),
                beadColorB = Color4(0.74f, 0.68f, 0.94f, 1.0f),
            )

            WeatherTheme.FIREWORK_EVE -> ThemeLightingPalette(
                keyColor = Color4(0.94f, 0.88f, 0.72f, 1.0f),      // calm champagne starlight
                accentColor = Color4(0.42f, 0.50f, 0.82f, 1.0f),   // calm starlight indigo
                topperColor = Color4(0.98f, 0.92f, 0.68f, 1.0f),   // gilded pale gold
                domeTint = Color4(0.86f, 0.88f, 0.96f, 1.0f),
                domeEmissive = Color4(0.08f, 0.10f, 0.19f, 1.0f),
                beadColorA = Color4(0.98f, 0.92f, 0.72f, 1.0f),
                beadColorB = Color4(0.74f, 0.80f, 0.96f, 1.0f),
            )
        }

        keyLightEntity?.components?.get<PointLightComponent>()?.apply {
            color = palette.keyColor
            intensity = 960f * litBoost
        }
        accentLightEntity?.components?.get<PointLightComponent>()?.apply {
            color = palette.accentColor
            intensity = 540f * litBoost
        }
        topperLightEntity?.components?.get<PointLightComponent>()?.apply {
            color = palette.topperColor
            intensity = when {
                topperMounted && isTreeLit -> 1450f
                topperMounted -> 1050f
                isTreeLit -> 850f
                else -> 280f
            }
        }

        domeMaterial?.apply {
            setBaseColor(palette.domeTint)
            setEmissiveColor(
                if (isTreeLit) {
                    Color4(
                        (palette.domeEmissive.red * 1.4f).coerceAtMost(1f),
                        (palette.domeEmissive.green * 1.4f).coerceAtMost(1f),
                        (palette.domeEmissive.blue * 1.4f).coerceAtMost(1f),
                        1f,
                    )
                } else {
                    palette.domeEmissive
                },
            )
        }

        val beadScale = if (isTreeLit) 1.0f else 0.38f
        fairyLightMaterials.forEachIndexed { idx, mat ->
            val src = if (idx % 2 == 0) palette.beadColorA else palette.beadColorB
            mat.setBaseColor(
                Color4(
                    src.red * beadScale,
                    src.green * beadScale,
                    src.blue * beadScale,
                    1.0f,
                ),
            )
        }
    }

    private fun registerSystemsIfNeeded() {
        registerSystems()
        registeredSystemsLocally = true
    }

    private data class ThemeLightingPalette(
        val keyColor: Color4,
        val accentColor: Color4,
        val topperColor: Color4,
        val domeTint: Color4,
        val domeEmissive: Color4,
        val beadColorA: Color4,
        val beadColorB: Color4,
    )

    companion object {
        const val STAGE_ROOT_NAME: String = "wonderland_stage_root"
        const val TREE_ROOT_NAME: String = "christmas_tree_root"
        const val CHRISTMAS_TREE_NAME: String = "christmas_tree"
        const val SNOW_GLOBE_BASE_NAME: String = "snow_globe_base"
        const val GOLDEN_TOPPER_NAME: String = "golden_topper"
        const val VIRTUAL_SANCTUARY_ROOT_NAME: String = "virtual_sanctuary_root"

        private var activeSystemRegistrations: Int = 0

        /**
         * Registers the scene's ECS [System]s (`SceneTransitionSystem` and `OrnamentSwingSystem`)
         * with ref-counted idempotency.
         */
        @Synchronized
        fun registerSystems() {
            if (activeSystemRegistrations == 0) {
                System.register(SceneTransitionSystem::class.java)
                System.register(OrnamentSwingSystem::class.java)
            }
            activeSystemRegistrations++
        }

        /**
         * Unregisters the scene's ECS [System]s once the last active controller disposes.
         */
        @Synchronized
        fun unregisterSystems() {
            if (activeSystemRegistrations <= 0) return
            activeSystemRegistrations--
            if (activeSystemRegistrations == 0) {
                System.unregister(OrnamentSwingSystem::class.java)
                System.unregister(SceneTransitionSystem::class.java)
            }
        }
    }
}
