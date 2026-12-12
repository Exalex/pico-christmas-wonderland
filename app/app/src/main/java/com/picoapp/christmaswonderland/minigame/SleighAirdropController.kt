package com.picoapp.christmaswonderland.minigame

import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.PointLightComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.picoapp.christmaswonderland.contract.AssetManifest
import com.picoapp.christmaswonderland.contract.MiniGamePhase
import com.picoapp.christmaswonderland.contract.SpaceMode
import com.picoapp.christmaswonderland.contract.SpatialConstants
import com.picoapp.christmaswonderland.contract.TutorialStep
import com.picoapp.christmaswonderland.contract.Vec3
import com.picoapp.christmaswonderland.contract.WonderlandState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Drives Santa's overhead curved figure-8 sleigh flight, the interactive frosted snow mound
 * (`game_snow_mound`) with its growing packing snowball preview, tutorial practice targets
 * (`game_imp_practice`, `game_gift_practice`), and live airdrop targets (`game_gift_*`, `game_imp_*`).
 *
 * Adapts dynamically to the user's movable/scalable Christmas tree (`treePosition` & `treeScale`)
 * and loads `.glb` prototypes via [Entity.loadSuspend] with procedural [MeshResource] fallbacks.
 */
class SleighAirdropController {

    data class ActiveTarget(
        val id: String,
        val kind: ScoreTargetKind,
        val entity: Entity,
        var position: Vec3,
        val baseX: Float,
        val baseY: Float,
        val baseZ: Float,
        val fallSpeedMps: Float,
        val swayAmpM: Float,
        val swayFreqHz: Float,
        val phaseOffsetRad: Float,
        val spinSpeedDegPerSec: Float,
        val hitRadiusM: Float,
        val isPractice: Boolean = false,
        var yawDeg: Float = 0f,
        var ageSec: Float = 0f,
        val maxLifetimeSec: Float = 6.0f,
    )

    private var rootEntity: Entity? = null
    private var sleighEntity: Entity? = null
    private var snowMoundEntity: Entity? = null
    private var packingSnowballEntity: Entity? = null

    private var sleighPrototype: Entity? = null
    private var giftPrototype: Entity? = null
    private var impPrototype: Entity? = null
    private var snowMoundPrototype: Entity? = null

    private val targets = LinkedHashMap<String, ActiveTarget>()
    private var nextSpawnId: Long = 1L
    private var spawnCountThisRound: Int = 0

    private var currentSpaceMode: SpaceMode = SpaceMode.TABLETOP
    private var currentTreePosition: Vec3 = SpatialConstants.TABLETOP_ANCHOR_OFFSET
    private var currentTreeScale: Float = SpatialConstants.TREE_SCALE_DEFAULT
    private var currentPhase: MiniGamePhase = MiniGamePhase.IDLE
    private var currentTutorialStep: TutorialStep = TutorialStep.PACK_SNOWBALL
    private var currentSnowballCharge: Float = 0f
    private var customPackingPreviewPos: Vec3? = null

    private var flightTimeSec: Float = 0f
    private var spawnAccumulatorSec: Float = 0f
    private var lastSleighPosition: Vec3 = Vec3(0f, 1.55f, -1.05f)
    private var snowMoundPos: Vec3 = computeSnowMoundPosition(
        SpatialConstants.TABLETOP_ANCHOR_OFFSET,
        SpatialConstants.TREE_SCALE_DEFAULT,
    )
    private var initialized: Boolean = false

    val isInitialized: Boolean
        get() = initialized

    /**
     * Loads `.glb` prototypes (`santa_sleigh`, `gift_box`, `snow_imp`, `snow_mound`) with
     * procedural fallbacks and mounts the mini-game root, Santa's sleigh, interactive snow mound,
     * and growing packing snowball preview into [SpatialViewContent].
     */
    suspend fun initialize(
        content: SpatialViewContent,
        parentEntity: Entity? = null,
    ) {
        if (initialized) return

        val root = Entity().apply {
            setName(NAME_MINIGAME_ROOT)
            components.get<TransformComponent>()?.apply {
                position = Vector3.ZERO
                scaleVector = Vector3.ONE
            }
        }
        if (parentEntity != null) {
            parentEntity.addChild(root)
        } else {
            content.addEntity(root)
        }
        rootEntity = root

        sleighPrototype = loadPrototypeOrFallback(AssetManifest.Models.SANTA_SLEIGH) {
            buildProceduralSleigh()
        }
        giftPrototype = loadPrototypeOrFallback(AssetManifest.Models.GIFT_BOX) {
            buildProceduralGiftBox()
        }
        impPrototype = loadPrototypeOrFallback(AssetManifest.Models.SNOW_IMP) {
            buildProceduralSnowImp()
        }
        snowMoundPrototype = loadPrototypeOrFallback(AssetManifest.Models.SNOW_MOUND) {
            buildProceduralSnowMound()
        }

        val sleigh = cloneOrFallback(sleighPrototype) { buildProceduralSleigh() }.apply {
            setName(NAME_SLEIGH)
            val glow = Entity().apply {
                setName("${NAME_SLEIGH}_lantern")
                components.get<TransformComponent>()?.position = Vector3(0f, 0.04f, 0.08f)
                components.set(
                    PointLightComponent(
                        color = Color4(1.0f, 0.90f, 0.68f, 1.0f),
                        intensity = 420f,
                        attenuationRadius = 1.4f,
                    )
                )
            }
            addChild(glow)
        }
        root.addChild(sleigh)
        sleighEntity = sleigh

        // Interactive snow mound (`game_snow_mound`) for packing snowballs in TUTORIAL / PLAYING
        val mound = cloneOrFallback(snowMoundPrototype) { buildProceduralSnowMound() }.apply {
            setName(NAME_SNOW_MOUND)
            enabled = false
            attachInteractionComponents(SNOW_MOUND_HIT_RADIUS_M)
            val frostGlow = Entity().apply {
                setName("${NAME_SNOW_MOUND}_glow")
                components.get<TransformComponent>()?.position = Vector3(0f, 0.14f, 0f)
                components.set(
                    PointLightComponent(
                        color = Color4(0.75f, 0.90f, 1.0f, 1.0f),
                        intensity = 220f,
                        attenuationRadius = 0.75f,
                    )
                )
            }
            addChild(frostGlow)
        }
        root.addChild(mound)
        snowMoundEntity = mound

        // Visible held/packing preview snowball hovering above `game_snow_mound`
        // Unit-radius sphere scaled smoothly to 0.008m..0.044m as charge rises 0f..1f
        val previewMesh = MeshResource.createSphere(1.0f)
        val previewMat = PhysicallyBasedMaterial.create().apply {
            setBaseColor(Color4(0.92f, 0.97f, 1.0f, 1.0f))
            setEmissiveColor(Color4(0.36f, 0.72f, 0.98f, 1.0f))
            setRoughness(0.28f)
            setMetallic(0.05f)
        }
        val previewBall = ModelEntity(previewMesh, previewMat).apply {
            setName(NAME_PACKING_SNOWBALL)
            enabled = false
            components.get<TransformComponent>()?.apply {
                position = Vector3(snowMoundPos.x, snowMoundPos.y + 0.16f, snowMoundPos.z)
                scaleVector = Vector3(
                    ScoreComboEngine.PACK_SNOWBALL_MIN_RADIUS_M,
                    ScoreComboEngine.PACK_SNOWBALL_MIN_RADIUS_M,
                    ScoreComboEngine.PACK_SNOWBALL_MIN_RADIUS_M,
                )
            }
        }
        root.addChild(previewBall)
        packingSnowballEntity = previewBall

        initialized = true
        updateSleighTransform(0f)
        updateSnowMoundAndPreview(0f)
    }

    /**
     * Synchronizes full V2 [WonderlandState] (tree position/scale, phase, tutorial step, charge).
     */
    fun syncState(state: WonderlandState) {
        val previousPhase = currentPhase
        val previousStep = currentTutorialStep

        currentSpaceMode = state.spaceMode
        currentTreePosition = state.treePosition
        currentTreeScale = state.treeScale.coerceIn(
            SpatialConstants.TREE_SCALE_MIN,
            SpatialConstants.TREE_SCALE_MAX,
        )
        currentPhase = state.miniGame.phase
        currentTutorialStep = state.miniGame.tutorialStep
        currentSnowballCharge = state.miniGame.snowballCharge.coerceIn(0f, 1f)

        val sessionActive = state.isMiniGameSessionActive
        snowMoundEntity?.enabled = sessionActive
        if (!sessionActive) {
            customPackingPreviewPos = null
        }

        // Phase transitions
        if (currentPhase == MiniGamePhase.PLAYING && previousPhase != MiniGamePhase.PLAYING) {
            clearAllTargets()
            spawnAccumulatorSec = SPAWN_INTERVAL_SEC - INITIAL_SPAWN_DELAY_SEC
            spawnCountThisRound = 0
        } else if (currentPhase == MiniGamePhase.TUTORIAL) {
            if (previousPhase != MiniGamePhase.TUTORIAL) {
                clearAllTargets()
            }
            if (currentTutorialStep == TutorialStep.THROW_SNOWBALL &&
                (previousPhase != MiniGamePhase.TUTORIAL || previousStep != TutorialStep.THROW_SNOWBALL || targets.isEmpty())
            ) {
                spawnTutorialPracticeTargets()
            } else if (currentTutorialStep == TutorialStep.PACK_SNOWBALL && targets.isNotEmpty()) {
                clearAllTargets()
            }
        } else if (currentPhase != previousPhase) {
            // COUNTDOWN, COMPLETED, IDLE: clear targets cleanly
            clearAllTargets()
            spawnAccumulatorSec = 0f
        }

        if (initialized) {
            updateSnowMoundAndPreview(0f)
        }
    }

    /**
     * Backward-compatible overload for syncing mode & phase.
     */
    fun syncModeAndPhase(spaceMode: SpaceMode, phase: MiniGamePhase) {
        val previousPhase = currentPhase
        currentSpaceMode = spaceMode
        currentPhase = phase
        snowMoundEntity?.enabled = phase == MiniGamePhase.TUTORIAL ||
            phase == MiniGamePhase.COUNTDOWN ||
            phase == MiniGamePhase.PLAYING

        if (phase == MiniGamePhase.PLAYING && previousPhase != MiniGamePhase.PLAYING) {
            clearAllTargets()
            spawnAccumulatorSec = SPAWN_INTERVAL_SEC - INITIAL_SPAWN_DELAY_SEC
            spawnCountThisRound = 0
        } else if (phase != MiniGamePhase.PLAYING && previousPhase == MiniGamePhase.PLAYING) {
            clearAllTargets()
            spawnAccumulatorSec = 0f
        }
    }

    /**
     * Updates the local packing charge visual immediately (between store recompositions)
     * and optionally moves the preview snowball along the user's hand/drag position.
     */
    fun updatePackingPreview(charge: Float, dragWorldPos: Vec3? = null) {
        currentSnowballCharge = charge.coerceIn(0f, 1f)
        customPackingPreviewPos = dragWorldPos
        if (initialized) {
            updateSnowMoundAndPreview(0f)
        }
    }

    /**
     * Advances Santa's overhead flight every frame, animates the snow mound / packing preview,
     * gently bobs tutorial practice targets, and spawns/animates live airdrop targets in [MiniGamePhase.PLAYING].
     */
    fun tick(dtSeconds: Float) {
        if (!initialized || dtSeconds <= 0f) return

        val speedFactor = when (currentPhase) {
            MiniGamePhase.PLAYING -> 1.32f
            MiniGamePhase.COUNTDOWN -> 1.05f
            else -> 0.72f
        }
        flightTimeSec += dtSeconds * speedFactor
        updateSleighTransform(flightTimeSec)
        updateSnowMoundAndPreview(dtSeconds)

        if (currentPhase == MiniGamePhase.TUTORIAL) {
            updateActiveTargets(dtSeconds)
            return
        }

        if (currentPhase != MiniGamePhase.PLAYING) return

        spawnAccumulatorSec += dtSeconds
        if (spawnAccumulatorSec >= SPAWN_INTERVAL_SEC) {
            spawnAccumulatorSec -= SPAWN_INTERVAL_SEC
            spawnNextTarget()
        }

        updateActiveTargets(dtSeconds)
    }

    /**
     * Returns a snapshot list of all currently active gift and snow-imp targets.
     */
    fun activeTargets(): List<ActiveTarget> = targets.values.toList()

    /**
     * Returns the current world position of `game_snow_mound` (meters).
     */
    fun snowMoundWorldPosition(): Vec3 = snowMoundPos

    /**
     * Returns the natural launch origin hovering right above `game_snow_mound` (or custom drag spot).
     */
    fun snowballLaunchOrigin(): Vec3 = customPackingPreviewPos ?: Vec3(
        x = snowMoundPos.x,
        y = snowMoundPos.y + PACKING_BALL_HEIGHT_OFFSET_M,
        z = snowMoundPos.z,
    )

    /**
     * Returns a helpful default aim target position (nearest active snow-imp, practice target,
     * or front-center above the tree) for rendering the 6 parabolic aim preview dots.
     */
    fun suggestedAimTarget(): Vec3 {
        val imp = targets.values.firstOrNull { it.kind == ScoreTargetKind.SNOW_IMP }
        if (imp != null) return imp.position
        val anyTarget = targets.values.firstOrNull()
        if (anyTarget != null) return anyTarget.position
        return Vec3(
            x = currentTreePosition.x,
            y = currentTreePosition.y + 0.36f * currentTreeScale.coerceIn(0.6f, 1.5f),
            z = currentTreePosition.z,
        )
    }

    /**
     * Checks whether [entity] (or any of its ancestors inside a `.glb` subtree) is `game_snow_mound`.
     */
    fun isSnowMoundEntity(entity: Entity?): Boolean {
        var cursor: Entity? = entity
        var guard = 0
        while (cursor != null && guard < MAX_ANCESTOR_DEPTH) {
            val name = runCatching { cursor.getName() }.getOrNull().orEmpty()
            if (name == NAME_SNOW_MOUND) return true
            cursor = runCatching { cursor.getParent() }.getOrNull()
            guard += 1
        }
        return false
    }

    /**
     * Resolves a tapped/hit [Entity] (or any of its descendants inside a `.glb` subtree)
     * back to its tracked [ActiveTarget].
     */
    fun findTargetForEntity(entity: Entity?): ActiveTarget? {
        var cursor: Entity? = entity
        var guard = 0
        while (cursor != null && guard < MAX_ANCESTOR_DEPTH) {
            val name = runCatching { cursor.getName() }.getOrNull().orEmpty()
            if (name.startsWith(PREFIX_GIFT) || name.startsWith(PREFIX_IMP)) {
                targets[name]?.let { return it }
            }
            cursor = runCatching { cursor.getParent() }.getOrNull()
            guard += 1
        }
        return null
    }

    /**
     * Removes and destroys a scored target cleanly, returning its last known data.
     */
    fun consumeTarget(targetId: String): ActiveTarget? {
        val target = targets.remove(targetId) ?: return null
        destroyTargetEntity(target.entity)
        return target
    }

    /**
     * Gracefully removes and destroys all spawned gift and snow-imp targets.
     */
    fun clearAllTargets() {
        if (targets.isEmpty()) return
        val snapshot = targets.values.toList()
        targets.clear()
        snapshot.forEach { destroyTargetEntity(it.entity) }
    }

    /**
     * Disposes all entities and prototypes owned by this controller.
     */
    fun dispose() {
        clearAllTargets()

        listOf(packingSnowballEntity, snowMoundEntity, sleighEntity, rootEntity).forEach { ent ->
            ent?.let {
                runCatching { it.removeFromParent() }
                runCatching { it.destroy(recursively = true) }
            }
        }
        packingSnowballEntity = null
        snowMoundEntity = null
        sleighEntity = null
        rootEntity = null

        listOf(sleighPrototype, giftPrototype, impPrototype, snowMoundPrototype).forEach { proto ->
            proto?.let { runCatching { it.destroy(recursively = true) } }
        }
        sleighPrototype = null
        giftPrototype = null
        impPrototype = null
        snowMoundPrototype = null

        initialized = false
    }

    private fun spawnTutorialPracticeTargets() {
        val root = rootEntity ?: return
        clearAllTargets()

        val anchor = currentTreePosition
        val visualScale = currentTreeScale.coerceIn(0.85f, 1.45f)
        val practiceY = max(anchor.y + 0.34f * visualScale, 1.18f)
        val practiceZ = max(anchor.z + 0.14f, -1.25f)

        // Friendly bobbing practice snow-imp directly ahead
        val impPos = Vec3(x = anchor.x + 0.16f, y = practiceY, z = practiceZ)
        val impHitRadius = (SpatialConstants.SNOWBALL_HIT_RADIUS_M + 0.06f) * visualScale
        val impEntity = cloneOrFallback(impPrototype) { buildProceduralSnowImp() }.apply {
            setName(NAME_PRACTICE_IMP)
            components.get<TransformComponent>()?.apply {
                position = Vector3(impPos.x, impPos.y, impPos.z)
                scaleVector = Vector3(visualScale * 1.15f, visualScale * 1.15f, visualScale * 1.15f)
            }
            attachInteractionComponents(impHitRadius)
        }
        root.addChild(impEntity)
        targets[NAME_PRACTICE_IMP] = ActiveTarget(
            id = NAME_PRACTICE_IMP,
            kind = ScoreTargetKind.SNOW_IMP,
            entity = impEntity,
            position = impPos,
            baseX = impPos.x,
            baseY = impPos.y,
            baseZ = impPos.z,
            fallSpeedMps = 0f,
            swayAmpM = 0.045f,
            swayFreqHz = 0.75f,
            phaseOffsetRad = 0f,
            spinSpeedDegPerSec = 32f,
            hitRadiusM = impHitRadius,
            isPractice = true,
            maxLifetimeSec = 999f,
        )

        // Floating practice gift beside it so user sees both target types immediately
        val giftPos = Vec3(x = anchor.x - 0.16f, y = practiceY + 0.06f, z = practiceZ)
        val giftHitRadius = 0.11f * visualScale
        val giftEntity = cloneOrFallback(giftPrototype) { buildProceduralGiftBox() }.apply {
            setName(NAME_PRACTICE_GIFT)
            components.get<TransformComponent>()?.apply {
                position = Vector3(giftPos.x, giftPos.y, giftPos.z)
                scaleVector = Vector3(visualScale, visualScale, visualScale)
            }
            attachInteractionComponents(giftHitRadius)
        }
        root.addChild(giftEntity)
        targets[NAME_PRACTICE_GIFT] = ActiveTarget(
            id = NAME_PRACTICE_GIFT,
            kind = ScoreTargetKind.GIFT,
            entity = giftEntity,
            position = giftPos,
            baseX = giftPos.x,
            baseY = giftPos.y,
            baseZ = giftPos.z,
            fallSpeedMps = 0f,
            swayAmpM = 0.03f,
            swayFreqHz = 0.55f,
            phaseOffsetRad = 1.6f,
            spinSpeedDegPerSec = 55f,
            hitRadiusM = giftHitRadius,
            isPractice = true,
            maxLifetimeSec = 999f,
        )
    }

    private fun updateSleighTransform(timeSec: Float) {
        val sleigh = sleighEntity ?: return
        val orbitRadius = (SpatialConstants.SLEIGH_ORBIT_RADIUS_TABLETOP_M * currentTreeScale)
            .coerceIn(0.42f, SpatialConstants.SLEIGH_ORBIT_RADIUS_ROOM_M)
        val orbitHeight = (SpatialConstants.SLEIGH_ORBIT_HEIGHT_M * currentTreeScale)
            .coerceIn(0.46f, ROOM_SLEIGH_ORBIT_HEIGHT_M)

        val pose = ScoreComboEngine.evaluateSleighPose(
            timeSec = timeSec,
            centerOffset = currentTreePosition,
            orbitRadiusM = orbitRadius,
            orbitHeightM = orbitHeight,
        )
        lastSleighPosition = pose.position

        val sleighScale = (currentTreeScale * 0.85f).coerceIn(0.75f, 1.55f)
        sleigh.components.get<TransformComponent>()?.apply {
            position = Vector3(pose.position.x, pose.position.y, pose.position.z)
            eulerAngles = EulerAngles(pitch = 4f, yaw = pose.yawDeg, roll = pose.bankRollDeg)
            scaleVector = Vector3(sleighScale, sleighScale, sleighScale)
        }
    }

    private fun updateSnowMoundAndPreview(dtSeconds: Float) {
        snowMoundPos = computeSnowMoundPosition(currentTreePosition, currentTreeScale)
        val activeSession = currentPhase == MiniGamePhase.TUTORIAL ||
            currentPhase == MiniGamePhase.COUNTDOWN ||
            currentPhase == MiniGamePhase.PLAYING

        snowMoundEntity?.let { mound ->
            mound.enabled = activeSession
            if (activeSession) {
                val gentlePulse = if (currentPhase == MiniGamePhase.TUTORIAL &&
                    currentTutorialStep == TutorialStep.PACK_SNOWBALL
                ) {
                    1.0f + 0.045f * sin((flightTimeSec * 4.2f).toDouble()).toFloat()
                } else {
                    1.0f
                }
                mound.components.get<TransformComponent>()?.apply {
                    position = Vector3(snowMoundPos.x, snowMoundPos.y, snowMoundPos.z)
                    scaleVector = Vector3(gentlePulse, gentlePulse, gentlePulse)
                }
            }
        }

        packingSnowballEntity?.let { ball ->
            val showBall = activeSession &&
                currentPhase != MiniGamePhase.COUNTDOWN &&
                currentSnowballCharge > 0.02f
            ball.enabled = showBall
            if (showBall) {
                val baseRadius = ScoreComboEngine.previewSnowballRadiusMeters(currentSnowballCharge)
                val readyPulse = if (ScoreComboEngine.isSnowballReady(currentSnowballCharge)) {
                    1.0f + 0.06f * sin((flightTimeSec * 7.5f).toDouble()).toFloat()
                } else {
                    1.0f
                }
                val finalRadius = baseRadius * readyPulse
                val pos = snowballLaunchOrigin()
                ball.components.get<TransformComponent>()?.apply {
                    position = Vector3(pos.x, pos.y, pos.z)
                    scaleVector = Vector3(finalRadius, finalRadius, finalRadius)
                    eulerAngles = EulerAngles(
                        pitch = (flightTimeSec * 90f) % 360f,
                        yaw = (flightTimeSec * 120f) % 360f,
                        roll = 0f,
                    )
                }
            }
        }
    }

    private fun spawnNextTarget() {
        val root = rootEntity ?: return

        val activeImps = targets.values.count { it.kind == ScoreTargetKind.SNOW_IMP }
        val activeGifts = targets.values.count { it.kind == ScoreTargetKind.GIFT }

        // Alternate cheerfully: imp, gift, imp, gift — while respecting concurrent target caps
        val preferImp = (spawnCountThisRound % 2 == 0)
        val kind = when {
            preferImp && activeImps < SpatialConstants.MAX_CONCURRENT_SNOW_IMPS -> ScoreTargetKind.SNOW_IMP
            activeGifts < MAX_CONCURRENT_GIFTS -> ScoreTargetKind.GIFT
            activeImps < SpatialConstants.MAX_CONCURRENT_SNOW_IMPS -> ScoreTargetKind.SNOW_IMP
            else -> return
        }
        spawnCountThisRound += 1

        val idNum = nextSpawnId++
        val scaleFactor = currentTreeScale.coerceIn(0.85f, 1.60f)
        val anchor = currentTreePosition

        val entityName = if (kind == ScoreTargetKind.GIFT) "$PREFIX_GIFT$idNum" else "$PREFIX_IMP$idNum"
        val prototype = if (kind == ScoreTargetKind.GIFT) giftPrototype else impPrototype
        val fallbackBuilder = if (kind == ScoreTargetKind.GIFT) {
            { buildProceduralGiftBox() }
        } else {
            { buildProceduralSnowImp() }
        }

        val spawnPos = if (kind == ScoreTargetKind.GIFT) {
            Vec3(
                x = lastSleighPosition.x,
                y = lastSleighPosition.y - 0.08f * scaleFactor,
                z = lastSleighPosition.z,
            )
        } else {
            val angle = ((idNum * 137.5f) % 140f) - 70f
            val angleRad = Math.toRadians(angle.toDouble())
            val minR = SpatialConstants.IMP_SPAWN_MIN_RADIUS_M * scaleFactor
            val maxR = SpatialConstants.IMP_SPAWN_MAX_RADIUS_M * scaleFactor
            val radius = minR + ((idNum % 4) / 3f) * (maxR - minR)
            Vec3(
                x = anchor.x + (sin(angleRad) * radius).toFloat(),
                y = anchor.y + (0.56f * scaleFactor).coerceIn(0.52f, 1.35f),
                z = anchor.z + (cos(angleRad) * radius * 0.40f).toFloat(),
            )
        }

        val hitRadius = if (kind == ScoreTargetKind.GIFT) {
            0.095f * scaleFactor
        } else {
            (SpatialConstants.SNOWBALL_HIT_RADIUS_M + 0.05f) * scaleFactor
        }

        val targetEntity = cloneOrFallback(prototype, fallbackBuilder).apply {
            setName(entityName)
            components.get<TransformComponent>()?.apply {
                position = Vector3(spawnPos.x, spawnPos.y, spawnPos.z)
                scaleVector = Vector3(scaleFactor, scaleFactor, scaleFactor)
            }
            attachInteractionComponents(hitRadius)
        }

        // Subtle champagne-gold halo on up to 2 falling gifts for clear MR readability
        if (kind == ScoreTargetKind.GIFT && activeGifts < 2) {
            val halo = Entity().apply {
                setName("${entityName}_glow")
                components.set(
                    PointLightComponent(
                        color = Color4(0.98f, 0.88f, 0.56f, 1.0f),
                        intensity = 190f,
                        attenuationRadius = 0.65f * scaleFactor,
                    )
                )
            }
            targetEntity.addChild(halo)
        }

        root.addChild(targetEntity)

        val phaseRad = ((idNum * 1.618f) % (2f * PI.toFloat()))
        val target = ActiveTarget(
            id = entityName,
            kind = kind,
            entity = targetEntity,
            position = spawnPos,
            baseX = spawnPos.x,
            baseY = spawnPos.y,
            baseZ = spawnPos.z,
            fallSpeedMps = if (kind == ScoreTargetKind.GIFT) {
                0.105f * scaleFactor
            } else {
                0.062f * scaleFactor
            },
            swayAmpM = if (kind == ScoreTargetKind.GIFT) {
                0.045f * scaleFactor
            } else {
                0.09f * scaleFactor
            },
            swayFreqHz = if (kind == ScoreTargetKind.GIFT) 0.65f else 1.15f,
            phaseOffsetRad = phaseRad,
            spinSpeedDegPerSec = if (kind == ScoreTargetKind.GIFT) 64f else 40f,
            hitRadiusM = hitRadius,
            isPractice = false,
            maxLifetimeSec = if (kind == ScoreTargetKind.GIFT) 5.8f else 5.2f,
        )
        targets[entityName] = target
    }

    private fun updateActiveTargets(dtSeconds: Float) {
        if (targets.isEmpty()) return

        val floorY = currentTreePosition.y + SpatialConstants.SNOW_GLOBE_BASE_TOP_Y_M
        val expiredIds = mutableListOf<String>()

        for (target in targets.values) {
            target.ageSec += dtSeconds
            val omega = (2.0 * PI * target.swayFreqHz * target.ageSec + target.phaseOffsetRad)
            val swayX = target.swayAmpM * sin(omega).toFloat()
            val swayZ = (target.swayAmpM * 0.55f) * cos(omega * 0.85).toFloat()

            val nextY = if (target.isPractice) {
                target.baseY + 0.028f * sin(omega * 1.2).toFloat()
            } else {
                val bobY = if (target.kind == ScoreTargetKind.SNOW_IMP) {
                    0.030f * sin(omega * 1.4).toFloat()
                } else {
                    0f
                }
                target.position.y - target.fallSpeedMps * dtSeconds + bobY * dtSeconds * 6f
            }

            val nextPos = Vec3(
                x = target.baseX + swayX,
                y = nextY,
                z = target.baseZ + swayZ,
            )
            target.position = nextPos
            target.yawDeg = (target.yawDeg + target.spinSpeedDegPerSec * dtSeconds) % 360f

            val wobbleRoll = if (target.kind == ScoreTargetKind.SNOW_IMP) {
                sin(omega).toFloat() * 12f
            } else {
                sin(omega * 0.7).toFloat() * 7f
            }

            target.entity.components.get<TransformComponent>()?.apply {
                position = Vector3(nextPos.x, nextPos.y, nextPos.z)
                eulerAngles = EulerAngles(pitch = 0f, yaw = target.yawDeg, roll = wobbleRoll)
            }

            if (!target.isPractice && (target.ageSec >= target.maxLifetimeSec || nextPos.y <= floorY)) {
                expiredIds.add(target.id)
            }
        }

        expiredIds.forEach { id ->
            targets.remove(id)?.let { destroyTargetEntity(it.entity) }
        }
    }

    private fun Entity.attachInteractionComponents(hitRadius: Float) {
        components.set(
            CollisionComponent(
                collisionShape = listOf(ShapeResource.createSphere(hitRadius)),
                physicsMaterial = PhysicsMaterialResource(),
            )
        )
        components.set(InteractableComponent())
        components.set(HoverEffectComponent())
    }

    private suspend fun loadPrototypeOrFallback(
        relativePath: String,
        fallback: () -> Entity,
    ): Entity {
        val uri = AssetManifest.toAssetUri(relativePath)
        val loaded = runCatching {
            Entity.loadSuspend(uri)
        }.getOrNull()
        return loaded ?: fallback()
    }

    private fun cloneOrFallback(prototype: Entity?, fallback: () -> Entity): Entity {
        val cloned = prototype?.let {
            runCatching {
                it.clone(
                    Entity.CloneOptions(
                        recursive = true,
                        shouldShareMaterialInstance = true,
                    )
                )
            }.getOrNull()
        }
        return cloned ?: fallback()
    }

    private fun destroyTargetEntity(entity: Entity) {
        runCatching { entity.enabled = false }
        runCatching { entity.removeFromParent() }
        runCatching { entity.destroy(recursively = true) }
    }

    private fun buildProceduralSnowMound(): Entity {
        val root = Entity()
        val baseMesh = MeshResource.createSphere(0.115f)
        val snowMat = PhysicallyBasedMaterial.create().apply {
            setBaseColor(Color4(0.91f, 0.95f, 0.99f, 1.0f))
            setEmissiveColor(Color4(0.10f, 0.18f, 0.28f, 1.0f))
            setRoughness(0.68f)
            setMetallic(0.02f)
        }
        val basin = ModelEntity(baseMesh, snowMat).apply {
            components.get<TransformComponent>()?.apply {
                position = Vector3(0f, 0.045f, 0f)
                scaleVector = Vector3(1.1f, 0.55f, 1.1f)
            }
        }
        val capMesh = MeshResource.createSphere(0.068f)
        val cap = ModelEntity(capMesh, snowMat).apply {
            components.get<TransformComponent>()?.apply {
                position = Vector3(0.02f, 0.088f, -0.01f)
                scaleVector = Vector3(1.0f, 0.65f, 1.0f)
            }
        }
        root.addChild(basin)
        root.addChild(cap)
        return root
    }

    private fun buildProceduralSleigh(): Entity {
        val root = Entity()
        val bodyMesh = MeshResource.createBox(Vector3(0.16f, 0.055f, 0.24f), 0.014f)
        val bodyMat = PhysicallyBasedMaterial.create().apply {
            setBaseColor(Color4(0.58f, 0.14f, 0.18f, 1.0f))
            setEmissiveColor(Color4(0.12f, 0.03f, 0.03f, 1.0f))
            setRoughness(0.38f)
            setMetallic(0.18f)
        }
        val trimMesh = MeshResource.createBox(Vector3(0.17f, 0.015f, 0.25f), 0.005f)
        val trimMat = PhysicallyBasedMaterial.create().apply {
            setBaseColor(Color4(0.86f, 0.76f, 0.52f, 1.0f))
            setEmissiveColor(Color4(0.22f, 0.18f, 0.08f, 1.0f))
            setMetallic(0.85f)
            setRoughness(0.26f)
        }
        root.addChild(ModelEntity(bodyMesh, bodyMat))
        root.addChild(
            ModelEntity(trimMesh, trimMat).apply {
                components.get<TransformComponent>()?.position = Vector3(0f, -0.025f, 0f)
            }
        )
        return root
    }

    private fun buildProceduralGiftBox(): Entity {
        val root = Entity()
        val boxMesh = MeshResource.createBox(Vector3(0.085f, 0.085f, 0.085f), 0.01f)
        val boxMat = PhysicallyBasedMaterial.create().apply {
            setBaseColor(Color4(0.64f, 0.16f, 0.22f, 1.0f))
            setEmissiveColor(Color4(0.16f, 0.05f, 0.05f, 1.0f))
            setRoughness(0.34f)
            setMetallic(0.12f)
        }
        val ribbonMesh = MeshResource.createBox(Vector3(0.092f, 0.092f, 0.022f), 0.004f)
        val ribbonMat = PhysicallyBasedMaterial.create().apply {
            setBaseColor(Color4(0.90f, 0.80f, 0.54f, 1.0f))
            setEmissiveColor(Color4(0.32f, 0.25f, 0.10f, 1.0f))
            setMetallic(0.82f)
            setRoughness(0.22f)
        }
        root.addChild(ModelEntity(boxMesh, boxMat))
        root.addChild(ModelEntity(ribbonMesh, ribbonMat))
        return root
    }

    private fun buildProceduralSnowImp(): Entity {
        val root = Entity()
        val bodyMesh = MeshResource.createSphere(0.058f)
        val bodyMat = PhysicallyBasedMaterial.create().apply {
            setBaseColor(Color4(0.82f, 0.93f, 0.99f, 1.0f))
            setEmissiveColor(Color4(0.14f, 0.30f, 0.48f, 1.0f))
            setRoughness(0.42f)
            setMetallic(0.05f)
        }
        val hatMesh = MeshResource.createCone(height = 0.075f, radius = 0.046f)
        val hatMat = PhysicallyBasedMaterial.create().apply {
            setBaseColor(Color4(0.62f, 0.18f, 0.24f, 1.0f))
            setEmissiveColor(Color4(0.14f, 0.04f, 0.05f, 1.0f))
            setRoughness(0.48f)
        }
        root.addChild(ModelEntity(bodyMesh, bodyMat))
        root.addChild(
            ModelEntity(hatMesh, hatMat).apply {
                components.get<TransformComponent>()?.position = Vector3(0f, 0.072f, 0f)
            }
        )
        return root
    }

    companion object {
        const val NAME_MINIGAME_ROOT: String = "minigame_airdrop_root"
        const val NAME_SLEIGH: String = "game_santa_sleigh"
        const val NAME_SNOW_MOUND: String = "game_snow_mound"
        const val NAME_PACKING_SNOWBALL: String = "game_packing_snowball"
        const val NAME_PRACTICE_IMP: String = "game_imp_practice"
        const val NAME_PRACTICE_GIFT: String = "game_gift_practice"
        const val PREFIX_GIFT: String = "game_gift_"
        const val PREFIX_IMP: String = "game_imp_"

        const val SPAWN_INTERVAL_SEC: Float = 1.4f
        private const val INITIAL_SPAWN_DELAY_SEC: Float = 0.35f
        private const val MAX_CONCURRENT_GIFTS: Int = 3
        private const val ROOM_SLEIGH_ORBIT_HEIGHT_M: Float = 1.48f
        private const val SNOW_MOUND_HIT_RADIUS_M: Float = 0.15f
        private const val PACKING_BALL_HEIGHT_OFFSET_M: Float = 0.16f
        private const val MAX_ANCESTOR_DEPTH: Int = 10

        /**
         * Places `game_snow_mound` comfortably reachable in front of the user relative to the tree,
         * clamping height & depth so even floor-snapped trees keep the snow mound at waist level.
         */
        fun computeSnowMoundPosition(treePosition: Vec3, treeScale: Float): Vec3 {
            val offset = SpatialConstants.SNOW_MOUND_LOCAL_OFFSET
            val scaledX = (offset.x * treeScale.coerceIn(0.85f, 1.25f)).coerceIn(-0.46f, -0.24f)
            val reachableY = max(treePosition.y + offset.y, 0.94f).coerceAtMost(1.24f)
            val reachableZ = (treePosition.z + offset.z).coerceIn(-0.92f, -0.58f)
            return Vec3(
                x = (treePosition.x + scaledX).coerceIn(-0.65f, 0.65f),
                y = reachableY,
                z = reachableZ,
            )
        }
    }
}
