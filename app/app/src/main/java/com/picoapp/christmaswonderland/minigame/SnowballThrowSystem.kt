package com.picoapp.christmaswonderland.minigame

import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.picoapp.christmaswonderland.contract.MiniGamePhase
import com.picoapp.christmaswonderland.contract.SpaceMode
import com.picoapp.christmaswonderland.contract.SpatialConstants
import com.picoapp.christmaswonderland.contract.TutorialStep
import com.picoapp.christmaswonderland.contract.Vec3
import com.picoapp.christmaswonderland.contract.WonderlandAction
import com.picoapp.christmaswonderland.contract.WonderlandState
import kotlin.math.sqrt

/**
 * Pooled 3D parabolic snowball projectile, impact-burst, and 6-dot parabolic aim-preview system
 * for 《圣诞空投打雪仗》.
 *
 * Pre-allocates:
 * - [MAX_ACTIVE_SNOWBALLS] (`12`) glowing icy snowball spheres (`game_snowball_0..11`)
 * - [MAX_BURST_FX] (`6`) additive frost-burst impact spheres (`game_burst_0..5`)
 * - [AIM_DOT_COUNT] (`6`) delicate translucent frost-white parabolic aim dots (`aim_dot_0..5`)
 *
 * Zero dynamic allocation during gameplay for steady 72/90 FPS on PICO OS 6.
 */
class SnowballThrowSystem {

    private class PooledSnowball(
        val entity: Entity,
        var active: Boolean = false,
        var state: ProjectileState = ProjectileState(Vec3(0f, 0f, 0f), Vec3(0f, 0f, 0f), 0f),
        var spinDeg: Float = 0f,
        var isChargedBonus: Boolean = false,
        var isTutorialShot: Boolean = false,
    )

    private class PooledBurst(
        val entity: Entity,
        var active: Boolean = false,
        var ageSec: Float = 0f,
        var maxAgeSec: Float = 0.28f,
    )

    private var rootEntity: Entity? = null
    private val snowballPool = mutableListOf<PooledSnowball>()
    private val burstPool = mutableListOf<PooledBurst>()
    private val aimDotEntities = mutableListOf<Entity>()
    private var nextPoolCursor: Int = 0
    private var nextBurstCursor: Int = 0
    private var initialized: Boolean = false

    val activeProjectileCount: Int
        get() = snowballPool.count { it.active }

    /**
     * Pre-allocates the 12-snowball pool, 6-burst pop pool, and 6 parabolic aim preview dots
     * inside [SpatialViewContent].
     */
    fun initialize(
        content: SpatialViewContent,
        parentEntity: Entity? = null,
    ) {
        if (initialized) return

        val root = Entity().apply {
            setName(NAME_PROJECTILE_ROOT)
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

        val snowballMesh = MeshResource.createSphere(SNOWBALL_RADIUS_M)
        val snowballMaterial = PhysicallyBasedMaterial.create().apply {
            setBaseColor(Color4(0.90f, 0.96f, 1.0f, 1.0f))
            setEmissiveColor(Color4(0.32f, 0.72f, 1.0f, 1.0f))
            setRoughness(0.30f)
            setMetallic(0.05f)
        }

        for (i in 0 until MAX_ACTIVE_SNOWBALLS) {
            val ball = ModelEntity(snowballMesh, snowballMaterial).apply {
                setName("${PREFIX_SNOWBALL}$i")
                enabled = false
                components.get<TransformComponent>()?.apply {
                    position = Vector3(0f, -10f, 0f)
                    scaleVector = Vector3.ONE
                }
            }
            root.addChild(ball)
            snowballPool.add(PooledSnowball(entity = ball))
        }

        val burstMesh = MeshResource.createSphere(BURST_BASE_RADIUS_M)
        val burstMaterial = UnlitMaterial.create(BlendingMode.ADD).apply {
            setBaseColor(Color4(0.68f, 0.92f, 1.0f, 0.85f))
            setOpacity(0.72f)
        }
        for (i in 0 until MAX_BURST_FX) {
            val burst = ModelEntity(burstMesh, burstMaterial).apply {
                setName("${PREFIX_BURST}$i")
                enabled = false
                components.get<TransformComponent>()?.apply {
                    position = Vector3(0f, -10f, 0f)
                    scaleVector = Vector3.ONE
                }
            }
            root.addChild(burst)
            burstPool.add(PooledBurst(entity = burst))
        }

        // 6 delicate translucent frost-white parabolic aim preview dots (`aim_dot_0..5`)
        val dotMesh = MeshResource.createSphere(AIM_DOT_BASE_RADIUS_M)
        val dotMaterial = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(0.92f, 0.96f, 1.0f, 0.68f))
            setOpacity(0.62f)
        }
        for (i in 0 until AIM_DOT_COUNT) {
            val dot = ModelEntity(dotMesh, dotMaterial).apply {
                setName("${PREFIX_AIM_DOT}$i")
                enabled = false
                components.get<TransformComponent>()?.apply {
                    position = Vector3(0f, -10f, 0f)
                    scaleVector = Vector3.ONE
                }
            }
            root.addChild(dot)
            aimDotEntities.add(dot)
        }

        initialized = true
    }

    /**
     * Computes launch velocity from [origin] to arc cleanly into [targetPos].
     */
    fun computeThrowTowardVelocity(origin: Vec3, targetPos: Vec3): Vec3 {
        val dx = targetPos.x - origin.x
        val dy = targetPos.y - origin.y
        val dz = targetPos.z - origin.z
        val dist = sqrt(dx * dx + dy * dy + dz * dz)
        val flightTime = (dist / TARGET_ARC_SPEED_MPS).coerceIn(MIN_ARC_FLIGHT_SEC, MAX_ARC_FLIGHT_SEC)
        return ScoreComboEngine.computeArcVelocity(
            origin = origin,
            target = targetPos,
            flightTimeSec = flightTime,
            gravityY = ScoreComboEngine.DEFAULT_GRAVITY_M_S2,
        )
    }

    /**
     * Launches a parabolic snowball from [origin] designed to arc cleanly into [targetPos].
     */
    fun throwToward(
        origin: Vector3,
        targetPos: Vector3,
        chargedBonus: Boolean = false,
        isTutorialShot: Boolean = false,
    ): Boolean {
        if (!initialized) return false
        val start = origin.toVec3()
        val velocity = computeThrowTowardVelocity(start, targetPos.toVec3())
        return launchSnowball(start, velocity, chargedBonus, isTutorialShot)
    }

    /**
     * Clamps raw Spatial Drag fling velocity into a joyful, controllable MR throw arc.
     */
    fun clampFlingVelocity(velocity: Vec3): Vec3 {
        val speed = sqrt(
            velocity.x * velocity.x +
                velocity.y * velocity.y +
                velocity.z * velocity.z,
        )
        return if (speed < 0.001f) {
            Vec3(0f, 1.05f, -3.1f)
        } else {
            val targetSpeed = speed.coerceIn(MIN_FLING_SPEED_MPS, MAX_FLING_SPEED_MPS)
            val ratio = targetSpeed / speed
            Vec3(
                x = velocity.x * ratio,
                y = (velocity.y * ratio + 0.45f).coerceIn(-2.0f, 4.5f),
                z = velocity.z * ratio,
            )
        }
    }

    /**
     * Launches a snowball along a Spatial Drag fling vector.
     */
    fun throwWithVelocity(
        origin: Vector3,
        velocity: Vector3,
        chargedBonus: Boolean = false,
        isTutorialShot: Boolean = false,
    ): Boolean {
        if (!initialized) return false
        val clampedVel = clampFlingVelocity(velocity.toVec3())
        return launchSnowball(origin.toVec3(), clampedVel, chargedBonus, isTutorialShot)
    }

    /**
     * Positions or hides the 6 delicate frost-white parabolic aim preview dots (`aim_dot_0..5`).
     */
    fun updateAimPreview(
        visible: Boolean,
        origin: Vec3,
        velocity: Vec3,
        totalTimeSec: Float = ScoreComboEngine.DEFAULT_AIM_ARC_PREVIEW_SEC,
    ) {
        if (!initialized || aimDotEntities.isEmpty()) return
        if (!visible) {
            hideAimPreview()
            return
        }
        val points = ScoreComboEngine.sampleAimArcPoints(
            origin = origin,
            velocity = velocity,
            dotCount = aimDotEntities.size,
            totalTimeSec = totalTimeSec,
            gravityY = ScoreComboEngine.DEFAULT_GRAVITY_M_S2,
        )
        for (i in aimDotEntities.indices) {
            val dot = aimDotEntities[i]
            val p = points.getOrNull(i)
            if (p == null) {
                dot.enabled = false
            } else {
                dot.enabled = true
                // Gentle distance taper so the arc feels light and architectural
                val taper = (1.0f - (i.toFloat() / aimDotEntities.size.toFloat()) * 0.42f)
                    .coerceAtLeast(0.45f)
                dot.components.get<TransformComponent>()?.apply {
                    position = Vector3(p.x, p.y, p.z)
                    scaleVector = Vector3(taper, taper, taper)
                }
            }
        }
    }

    fun hideAimPreview() {
        aimDotEntities.forEach { runCatching { it.enabled = false } }
    }

    /**
     * Triggers a short icy sparkle burst at [worldPos] (e.g. on snow-imp pop or gift catch).
     */
    fun spawnImpactBurst(worldPos: Vec3) {
        if (!initialized || burstPool.isEmpty()) return
        val burst = burstPool[nextBurstCursor]
        nextBurstCursor = (nextBurstCursor + 1) % burstPool.size
        burst.active = true
        burst.ageSec = 0f
        burst.entity.enabled = true
        burst.entity.components.get<TransformComponent>()?.apply {
            position = Vector3(worldPos.x, worldPos.y, worldPos.z)
            scaleVector = Vector3(0.55f, 0.55f, 0.55f)
        }
    }

    /**
     * Advances all active snowballs along parabolic arcs, checks sphere-sphere collisions against
     * active snow-imps (and airborne gifts), and updates impact burst animations.
     */
    fun tick(
        dtSeconds: Float,
        floorY: Float,
        activeTargets: List<SleighAirdropController.ActiveTarget>,
        onTargetHit: (SleighAirdropController.ActiveTarget, Vec3, Boolean) -> Unit,
        onMiss: (Boolean) -> Unit,
    ) {
        if (!initialized || dtSeconds <= 0f) return

        val hitTargetIds = HashSet<String>()

        for (ball in snowballPool) {
            if (!ball.active) continue

            val nextState = ScoreComboEngine.stepProjectile(
                state = ball.state,
                dtSec = dtSeconds,
                gravityY = ScoreComboEngine.DEFAULT_GRAVITY_M_S2,
            )
            ball.state = nextState
            ball.spinDeg = (ball.spinDeg + 420f * dtSeconds) % 360f

            ball.entity.components.get<TransformComponent>()?.apply {
                position = Vector3(nextState.position.x, nextState.position.y, nextState.position.z)
                eulerAngles = EulerAngles(pitch = ball.spinDeg, yaw = ball.spinDeg * 0.5f, roll = 0f)
            }

            val hitRadius = if (ball.isChargedBonus) {
                SNOWBALL_COLLISION_RADIUS_M * 1.28f
            } else {
                SNOWBALL_COLLISION_RADIUS_M
            }

            val collided = activeTargets.firstOrNull { target ->
                !hitTargetIds.contains(target.id) &&
                    ScoreComboEngine.intersectsSphere(
                        centerA = nextState.position,
                        radiusA = hitRadius,
                        centerB = target.position,
                        radiusB = target.hitRadiusM,
                    )
            }

            if (collided != null) {
                val wasTutorial = ball.isTutorialShot
                hitTargetIds.add(collided.id)
                deactivateSnowball(ball)
                spawnImpactBurst(collided.position)
                onTargetHit(collided, collided.position, wasTutorial)
                continue
            }

            if (nextState.ageSec >= MAX_FLIGHT_LIFETIME_SEC || nextState.position.y < floorY) {
                val wasTutorial = ball.isTutorialShot
                deactivateSnowball(ball)
                onMiss(wasTutorial)
            }
        }

        // Update frost-burst visual pops
        for (burst in burstPool) {
            if (!burst.active) continue
            burst.ageSec += dtSeconds
            val progress = (burst.ageSec / burst.maxAgeSec).coerceIn(0f, 1f)
            if (progress >= 1f) {
                burst.active = false
                burst.entity.enabled = false
            } else {
                val scale = if (progress < 0.45f) {
                    0.55f + (progress / 0.45f) * 1.45f
                } else {
                    2.0f * (1f - ((progress - 0.45f) / 0.55f))
                }.coerceAtLeast(0.05f)
                burst.entity.components.get<TransformComponent>()?.scaleVector =
                    Vector3(scale, scale, scale)
            }
        }
    }

    /**
     * Hides all active snowballs, impact bursts, and aim preview dots without destroying pools.
     */
    fun clearActiveProjectiles() {
        snowballPool.forEach { deactivateSnowball(it) }
        burstPool.forEach {
            it.active = false
            runCatching { it.entity.enabled = false }
        }
        hideAimPreview()
    }

    /**
     * Destroys all pooled entities and the projectile root.
     */
    fun dispose() {
        clearActiveProjectiles()
        snowballPool.forEach { runCatching { it.entity.destroy(recursively = true) } }
        snowballPool.clear()
        burstPool.forEach { runCatching { it.entity.destroy(recursively = true) } }
        burstPool.clear()
        aimDotEntities.forEach { runCatching { it.destroy(recursively = true) } }
        aimDotEntities.clear()
        rootEntity?.let {
            runCatching { it.removeFromParent() }
            runCatching { it.destroy(recursively = true) }
        }
        rootEntity = null
        initialized = false
    }

    private fun launchSnowball(
        origin: Vec3,
        velocity: Vec3,
        chargedBonus: Boolean,
        isTutorialShot: Boolean,
    ): Boolean {
        if (snowballPool.isEmpty()) return false
        val slot = snowballPool.firstOrNull { !it.active } ?: run {
            val recycled = snowballPool[nextPoolCursor]
            nextPoolCursor = (nextPoolCursor + 1) % snowballPool.size
            recycled
        }
        val visualScale = if (chargedBonus) 1.24f else 1.0f
        slot.active = true
        slot.isChargedBonus = chargedBonus
        slot.isTutorialShot = isTutorialShot
        slot.state = ProjectileState(position = origin, velocity = velocity, ageSec = 0f)
        slot.spinDeg = 0f
        slot.entity.enabled = true
        slot.entity.components.get<TransformComponent>()?.apply {
            position = Vector3(origin.x, origin.y, origin.z)
            scaleVector = Vector3(visualScale, visualScale, visualScale)
        }
        return true
    }

    private fun deactivateSnowball(ball: PooledSnowball) {
        ball.active = false
        ball.isChargedBonus = false
        ball.isTutorialShot = false
        runCatching { ball.entity.enabled = false }
    }

    companion object {
        const val MAX_ACTIVE_SNOWBALLS: Int = 12
        const val AIM_DOT_COUNT: Int = ScoreComboEngine.DEFAULT_AIM_DOT_COUNT
        private const val MAX_BURST_FX: Int = 6
        const val SNOWBALL_RADIUS_M: Float = 0.036f
        const val SNOWBALL_COLLISION_RADIUS_M: Float = 0.058f
        private const val BURST_BASE_RADIUS_M: Float = 0.065f
        private const val AIM_DOT_BASE_RADIUS_M: Float = 0.010f

        private const val TARGET_ARC_SPEED_MPS: Float = 3.2f
        private const val MIN_ARC_FLIGHT_SEC: Float = 0.22f
        private const val MAX_ARC_FLIGHT_SEC: Float = 0.65f
        private const val MIN_FLING_SPEED_MPS: Float = 2.0f
        private const val MAX_FLING_SPEED_MPS: Float = 6.2f
        private const val MAX_FLIGHT_LIFETIME_SEC: Float = 2.2f

        const val NAME_PROJECTILE_ROOT: String = "minigame_snowball_root"
        const val PREFIX_SNOWBALL: String = "game_snowball_"
        const val PREFIX_BURST: String = "game_burst_"
        const val PREFIX_AIM_DOT: String = "aim_dot_"
    }
}

/**
 * Clean single-entry V2 facade wiring [SleighAirdropController], [SnowballThrowSystem], and
 * [ScoreComboEngine] into `HomeStage.kt` and `WonderlandStore`.
 *
 * Supports the full guided loop:
 * `IDLE -> TUTORIAL (PACK_SNOWBALL -> THROW_SNOWBALL) -> COUNTDOWN (3..2..1) -> PLAYING (30s) -> COMPLETED`
 * with interactive `game_snow_mound` packing, 6-dot parabolic aim preview, hand/controller
 * tap & drag-fling throws, and gift-to-tree ornament rewards.
 */
class MiniGameCoordinator(
    private val onDispatch: (WonderlandAction) -> Unit = {},
    private val onSnowPack: ((Vec3) -> Unit)? = null,
    private val scoreEngine: ScoreComboEngine = ScoreComboEngine(),
    private val airdropController: SleighAirdropController = SleighAirdropController(),
    private val throwSystem: SnowballThrowSystem = SnowballThrowSystem(),
) {
    private var currentSpaceMode: SpaceMode = SpaceMode.TABLETOP
    private var currentTreePosition: Vec3 = SpatialConstants.TABLETOP_ANCHOR_OFFSET
    private var currentPhase: MiniGamePhase = MiniGamePhase.IDLE
    private var currentTutorialStep: TutorialStep = TutorialStep.PACK_SNOWBALL
    private var localSnowballCharge: Float = 0f

    // Drag-to-pack & fling tracking state
    private var isPackingDragActive: Boolean = false
    private var dragPreviewPos: Vec3? = null
    private var smoothedDragVelocity: Vec3 = Vec3(0f, 0f, 0f)
    private var hasRecentDragMotion: Boolean = false

    private var initialized: Boolean = false

    /** Live immutable snapshot from [ScoreComboEngine] (unified with `SpatialConstants`). */
    val scoreSnapshot: ScoreSnapshot
        get() = scoreEngine.snapshot()

    val activeTargetCount: Int
        get() = airdropController.activeTargets().size

    val activeSnowballCount: Int
        get() = throwSystem.activeProjectileCount

    val isSnowballReady: Boolean
        get() = ScoreComboEngine.isSnowballReady(localSnowballCharge)

    /**
     * Initializes Santa's sleigh, `game_snow_mound`, target `.glb` prototypes (with procedural
     * fallbacks), the 12-snowball pool, and 6 parabolic aim preview dots inside [SpatialViewContent].
     */
    suspend fun initialize(
        content: SpatialViewContent,
        parentEntity: Entity? = null,
    ) {
        if (initialized) return
        airdropController.initialize(content, parentEntity)
        throwSystem.initialize(content, parentEntity)
        initialized = true
    }

    /**
     * Mirrors the latest V2 [WonderlandState] into the mini-game controllers.
     */
    fun syncState(state: WonderlandState) {
        val previousPhase = currentPhase
        currentSpaceMode = state.spaceMode
        currentTreePosition = state.treePosition
        currentPhase = state.miniGame.phase
        currentTutorialStep = state.miniGame.tutorialStep

        if (!isPackingDragActive) {
            localSnowballCharge = state.miniGame.snowballCharge.coerceIn(0f, 1f)
        }

        if (currentPhase == MiniGamePhase.PLAYING && previousPhase != MiniGamePhase.PLAYING) {
            scoreEngine.reset()
            resetDragState()
            throwSystem.clearActiveProjectiles()
        } else if (currentPhase == MiniGamePhase.TUTORIAL && previousPhase != MiniGamePhase.TUTORIAL) {
            resetDragState()
            throwSystem.clearActiveProjectiles()
        } else if (currentPhase == MiniGamePhase.COUNTDOWN && previousPhase != MiniGamePhase.COUNTDOWN) {
            resetDragState()
            throwSystem.clearActiveProjectiles()
        } else if (
            (currentPhase == MiniGamePhase.IDLE || currentPhase == MiniGamePhase.COMPLETED) &&
            previousPhase != currentPhase
        ) {
            resetDragState()
            throwSystem.clearActiveProjectiles()
            if (currentPhase == MiniGamePhase.IDLE) {
                scoreEngine.reset()
            } else {
                scoreEngine.finishEarly()
            }
        }

        airdropController.syncState(state)
    }

    /**
     * Returns true if [entity] belongs to the mini-game (`game_snow_mound`, `game_gift_*`, `game_imp_*`).
     */
    fun isMiniGameEntity(entity: Entity?): Boolean =
        airdropController.isSnowMoundEntity(entity) ||
            airdropController.findTargetForEntity(entity) != null

    /**
     * Per-frame update driven from `SceneEvents.Update` or ECS `System`.
     */
    fun tick(dtSeconds: Float) {
        if (!initialized || dtSeconds <= 0f) return
        val clampedDt = dtSeconds.coerceAtMost(MAX_FRAME_DT_SEC)

        airdropController.tick(clampedDt)

        when (currentPhase) {
            MiniGamePhase.TUTORIAL -> {
                tickAimPreview()
                tickProjectiles(clampedDt)
            }

            MiniGamePhase.COUNTDOWN -> {
                throwSystem.hideAimPreview()
                onDispatch(WonderlandAction.TickCountdown(clampedDt))
            }

            MiniGamePhase.PLAYING -> {
                scoreEngine.tick(clampedDt)
                onDispatch(WonderlandAction.TickMiniGame(clampedDt))
                tickAimPreview()
                tickProjectiles(clampedDt)
            }

            MiniGamePhase.IDLE,
            MiniGamePhase.COMPLETED,
            -> {
                throwSystem.hideAimPreview()
            }
        }
    }

    /**
     * Handles a Spatial Tap gesture from `HomeStage.kt`.
     *
     * - Tap `game_snow_mound` (during `TUTORIAL` or `PLAYING`): instantly packs a ready snowball
     *   (`UpdateSnowballCharge(1f)`), invokes [onSnowPack], and advances `PACK_SNOWBALL -> THROW_SNOWBALL`.
     * - Tap `game_gift_*` (or `game_gift_practice`): immediate gift catch + burst!
     * - Tap `game_imp_*` (or `game_imp_practice`): launches a visible parabolic snowball toward the imp!
     * - Tap open space with [worldPos]: launches a snowball toward [worldPos] when ready / in `PLAYING`.
     *
     * @return `true` if the tap was consumed by the mini-game.
     */
    fun handleTap(tapEntity: Entity?, worldPos: Vector3?): Boolean =
        handleTap(tapEntity = tapEntity, worldPos = worldPos, aimOrigin = null)

    /**
     * Overload of [handleTap] accepting an optional hand/controller [aimOrigin] in `SpatialView` meters.
     */
    fun handleTap(
        tapEntity: Entity?,
        worldPos: Vector3?,
        aimOrigin: Vector3?,
    ): Boolean {
        if (!initialized) return false
        if (currentPhase != MiniGamePhase.TUTORIAL && currentPhase != MiniGamePhase.PLAYING) {
            return false
        }

        // 1. Tap on `game_snow_mound` -> instant foolproof pack for both Hand & Controller!
        if (airdropController.isSnowMoundEntity(tapEntity)) {
            packSnowballInstantly()
            return true
        }

        // 2. Tap on a spawned gift or snow-imp target (live or tutorial practice)
        val matchedTarget = airdropController.findTargetForEntity(tapEntity)
        if (matchedTarget != null) {
            return handleTargetTap(matchedTarget, aimOrigin)
        }

        // 3. Tap open space during TUTORIAL (step 2 when snowball ready) or PLAYING
        if (worldPos != null) {
            if (currentPhase == MiniGamePhase.TUTORIAL) {
                if (currentTutorialStep == TutorialStep.PACK_SNOWBALL) {
                    return false
                }
                if (!isSnowballReady) {
                    packSnowballInstantly()
                }
                val origin = aimOrigin ?: airdropController.snowballLaunchOrigin().toVector3()
                // Gently assist tutorial open-air taps toward practice target if present
                val practiceImp = airdropController.activeTargets()
                    .firstOrNull { it.isPractice && it.kind == ScoreTargetKind.SNOW_IMP }
                val targetVec = practiceImp?.position?.toVector3() ?: worldPos
                launchTutorialShot(origin, targetVec)
                return true
            }

            if (currentPhase == MiniGamePhase.PLAYING) {
                val origin = aimOrigin ?: defaultThrowOrigin(currentSpaceMode)
                val charged = consumeSnowballCharge()
                if (throwSystem.throwToward(origin, worldPos, chargedBonus = charged)) {
                    onDispatch(WonderlandAction.RecordSnowballThrown)
                    return true
                }
            }
        }

        return false
    }

    /**
     * Handles continuous Spatial Drag gestures for packing a snowball at `game_snow_mound` and
     * flinging it on release!
     *
     * @param dragEntity Entity hit when the drag started (or currently targeted).
     * @param deltaMeters Frame drag delta in `SpatialView` meters.
     * @param isEnd True when the user releases the pinch/trigger.
     * @param dtSeconds Optional frame duration for smooth velocity estimation (defaults to ~1/72s).
     * @return `true` if the drag was consumed by the mini-game.
     */
    fun handleDrag(
        dragEntity: Entity?,
        deltaMeters: Vector3,
        isEnd: Boolean,
        dtSeconds: Float = DEFAULT_DRAG_DT_SEC,
    ): Boolean {
        if (!initialized) return false
        if (currentPhase != MiniGamePhase.TUTORIAL && currentPhase != MiniGamePhase.PLAYING) {
            resetDragState()
            return false
        }

        val startedOnMound = !isPackingDragActive && airdropController.isSnowMoundEntity(dragEntity)
        val startedFreePackInTutorial = !isPackingDragActive &&
            currentPhase == MiniGamePhase.TUTORIAL &&
            dragEntity == null

        if (startedOnMound || startedFreePackInTutorial) {
            isPackingDragActive = true
            dragPreviewPos = airdropController.snowballLaunchOrigin()
            smoothedDragVelocity = Vec3(0f, 0f, 0f)
            hasRecentDragMotion = false
            onSnowPack?.invoke(airdropController.snowMoundWorldPosition())
        }

        if (!isPackingDragActive) return false

        val safeDt = dtSeconds.coerceIn(0.005f, 0.08f)
        val deltaMag = sqrt(
            deltaMeters.x * deltaMeters.x +
                deltaMeters.y * deltaMeters.y +
                deltaMeters.z * deltaMeters.z,
        )

        // Ramp snowball charge smoothly with time + tactile hand motion
        val prevReady = isSnowballReady
        val timeCharged = ScoreComboEngine.stepSnowballCharge(
            currentCharge = localSnowballCharge,
            dtSec = safeDt,
            isPacking = true,
        )
        localSnowballCharge = (timeCharged + deltaMag * 1.4f).coerceIn(0f, 1f)

        val currentPos = dragPreviewPos ?: airdropController.snowballLaunchOrigin()
        val updatedPos = Vec3(
            x = currentPos.x + deltaMeters.x,
            y = currentPos.y + deltaMeters.y,
            z = currentPos.z + deltaMeters.z,
        )
        dragPreviewPos = updatedPos

        if (deltaMag > 0.001f) {
            val instVx = deltaMeters.x / safeDt
            val instVy = deltaMeters.y / safeDt
            val instVz = deltaMeters.z / safeDt
            // Exponential moving average for clean, jitter-free release velocity
            smoothedDragVelocity = Vec3(
                x = smoothedDragVelocity.x * 0.55f + instVx * 0.45f,
                y = smoothedDragVelocity.y * 0.55f + instVy * 0.45f,
                z = smoothedDragVelocity.z * 0.55f + instVz * 0.45f,
            )
            hasRecentDragMotion = true
        }

        airdropController.updatePackingPreview(localSnowballCharge, updatedPos)
        onDispatch(WonderlandAction.UpdateSnowballCharge(localSnowballCharge))

        if (!prevReady && isSnowballReady) {
            throwSystem.spawnImpactBurst(updatedPos)
            onSnowPack?.invoke(updatedPos)
        }

        if (isEnd) {
            val releaseOrigin = updatedPos.toVector3()
            val releaseVel = smoothedDragVelocity
            val ready = isSnowballReady
            val hadMotion = hasRecentDragMotion
            resetDragState()

            if (ready) {
                if (hadMotion && vectorLength(releaseVel) >= MIN_FLING_RELEASE_SPEED_MPS) {
                    // Forward-biased fling so natural hand pushes toward the tree always feel great
                    val biasedVel = Vector3(
                        releaseVel.x * 1.4f,
                        releaseVel.y * 1.2f + 0.5f,
                        if (releaseVel.z < -0.35f) releaseVel.z * 1.5f else -2.8f,
                    )
                    handleFling(releaseOrigin, biasedVel)
                } else if (currentPhase == MiniGamePhase.TUTORIAL &&
                    currentTutorialStep == TutorialStep.THROW_SNOWBALL
                ) {
                    // Gentle release in step 2 launches cleanly toward practice target
                    val aim = airdropController.suggestedAimTarget().toVector3()
                    launchTutorialShot(releaseOrigin, aim)
                } else {
                    // Keep the newly packed snowball ready above the snow mound for tap-to-throw
                    localSnowballCharge = 1f
                    airdropController.updatePackingPreview(1f, null)
                    onDispatch(WonderlandAction.UpdateSnowballCharge(1f))
                }
            }
        }

        return true
    }

    /**
     * Handles a Spatial Drag fling release during `TUTORIAL` (`THROW_SNOWBALL`) or `PLAYING`,
     * throwing a glowing snowball from [origin] along [velocity].
     *
     * @return `true` if a snowball was launched.
     */
    fun handleFling(origin: Vector3, velocity: Vector3): Boolean {
        if (!initialized) return false
        if (currentPhase == MiniGamePhase.TUTORIAL) {
            if (currentTutorialStep != TutorialStep.THROW_SNOWBALL) return false
            val charged = consumeSnowballCharge()
            val thrown = throwSystem.throwWithVelocity(
                origin = origin,
                velocity = velocity,
                chargedBonus = charged,
                isTutorialShot = true,
            )
            if (thrown) {
                onDispatch(WonderlandAction.UpdateSnowballCharge(0f))
            }
            return thrown
        }

        if (currentPhase != MiniGamePhase.PLAYING) return false
        val charged = consumeSnowballCharge()
        val thrown = throwSystem.throwWithVelocity(
            origin = origin,
            velocity = velocity,
            chargedBonus = charged,
            isTutorialShot = false,
        )
        if (thrown) {
            onDispatch(WonderlandAction.RecordSnowballThrown)
        }
        return thrown
    }

    /**
     * Releases all mini-game ECS entities and resources cleanly.
     */
    fun dispose() {
        resetDragState()
        throwSystem.dispose()
        airdropController.dispose()
        initialized = false
    }

    private fun packSnowballInstantly() {
        val moundPos = airdropController.snowMoundWorldPosition()
        localSnowballCharge = 1f
        airdropController.updatePackingPreview(1f, null)
        throwSystem.spawnImpactBurst(airdropController.snowballLaunchOrigin())
        onSnowPack?.invoke(moundPos)
        onDispatch(WonderlandAction.UpdateSnowballCharge(1f))
    }

    private fun handleTargetTap(
        matchedTarget: SleighAirdropController.ActiveTarget,
        aimOrigin: Vector3?,
    ): Boolean {
        return when (matchedTarget.kind) {
            ScoreTargetKind.GIFT -> {
                val consumed = airdropController.consumeTarget(matchedTarget.id)
                val pos = consumed?.position ?: matchedTarget.position
                throwSystem.spawnImpactBurst(pos)
                if (currentPhase == MiniGamePhase.TUTORIAL || matchedTarget.isPractice) {
                    onDispatch(WonderlandAction.AdvanceTutorialStep(TutorialStep.DONE))
                } else {
                    scoreEngine.recordGiftCaught()
                    onDispatch(WonderlandAction.RecordGiftCaught(pos))
                }
                true
            }

            ScoreTargetKind.SNOW_IMP -> {
                val launchOrigin = aimOrigin ?: if (isSnowballReady) {
                    airdropController.snowballLaunchOrigin().toVector3()
                } else {
                    defaultThrowOrigin(currentSpaceMode)
                }

                if (currentPhase == MiniGamePhase.TUTORIAL || matchedTarget.isPractice) {
                    if (currentTutorialStep == TutorialStep.PACK_SNOWBALL) {
                        packSnowballInstantly()
                        return true
                    }
                    launchTutorialShot(launchOrigin, matchedTarget.position.toVector3())
                    return true
                }

                // Auto-pack quick throw if user taps imp directly; extra frost bonus if pre-packed!
                val charged = consumeSnowballCharge()
                val leadTarget = Vector3(
                    matchedTarget.position.x,
                    matchedTarget.position.y - matchedTarget.fallSpeedMps * 0.18f,
                    matchedTarget.position.z,
                )
                if (throwSystem.throwToward(launchOrigin, leadTarget, chargedBonus = charged)) {
                    onDispatch(WonderlandAction.RecordSnowballThrown)
                }
                true
            }
        }
    }

    private fun launchTutorialShot(origin: Vector3, target: Vector3) {
        val charged = consumeSnowballCharge()
        throwSystem.throwToward(
            origin = origin,
            targetPos = target,
            chargedBonus = charged,
            isTutorialShot = true,
        )
        // Reset charge while practice snowball visibly flies into target before entering COUNTDOWN
        onDispatch(WonderlandAction.UpdateSnowballCharge(0f))
    }

    private fun tickAimPreview() {
        val shouldShow = isSnowballReady && (
            (currentPhase == MiniGamePhase.TUTORIAL && currentTutorialStep == TutorialStep.THROW_SNOWBALL) ||
                currentPhase == MiniGamePhase.PLAYING
            )
        if (!shouldShow) {
            throwSystem.hideAimPreview()
            return
        }

        val origin = airdropController.snowballLaunchOrigin()
        val velocity = if (isPackingDragActive && hasRecentDragMotion &&
            vectorLength(smoothedDragVelocity) >= MIN_FLING_RELEASE_SPEED_MPS
        ) {
            throwSystem.clampFlingVelocity(
                Vec3(
                    smoothedDragVelocity.x * 1.4f,
                    smoothedDragVelocity.y * 1.2f + 0.5f,
                    if (smoothedDragVelocity.z < -0.35f) smoothedDragVelocity.z * 1.5f else -2.8f,
                ),
            )
        } else {
            throwSystem.computeThrowTowardVelocity(origin, airdropController.suggestedAimTarget())
        }
        throwSystem.updateAimPreview(
            visible = true,
            origin = origin,
            velocity = velocity,
        )
    }

    private fun tickProjectiles(dtSeconds: Float) {
        val floorY = currentTreePosition.y - 0.65f
        throwSystem.tick(
            dtSeconds = dtSeconds,
            floorY = floorY,
            activeTargets = airdropController.activeTargets(),
            onTargetHit = { target, hitPos, wasTutorial ->
                handleTargetScored(target, hitPos, wasTutorial)
            },
            onMiss = { wasTutorial ->
                if (wasTutorial && currentPhase == MiniGamePhase.TUTORIAL) {
                    // Even if user flung wildly in tutorial step 2, advance smoothly to countdown!
                    onDispatch(WonderlandAction.AdvanceTutorialStep(TutorialStep.DONE))
                } else if (currentPhase == MiniGamePhase.PLAYING) {
                    scoreEngine.recordMiss()
                    onDispatch(WonderlandAction.RecordSnowballMiss)
                }
            },
        )
    }

    private fun handleTargetScored(
        target: SleighAirdropController.ActiveTarget,
        hitPos: Vec3,
        wasTutorial: Boolean,
    ) {
        val consumed = airdropController.consumeTarget(target.id) ?: return
        if (wasTutorial || consumed.isPractice || currentPhase == MiniGamePhase.TUTORIAL) {
            onDispatch(WonderlandAction.AdvanceTutorialStep(TutorialStep.DONE))
            return
        }
        when (consumed.kind) {
            ScoreTargetKind.SNOW_IMP -> {
                scoreEngine.recordSnowImpHit()
                onDispatch(WonderlandAction.RecordSnowImpHit(hitPos))
            }

            ScoreTargetKind.GIFT -> {
                scoreEngine.recordGiftCaught()
                onDispatch(WonderlandAction.RecordGiftCaught(hitPos))
            }
        }
    }

    private fun consumeSnowballCharge(): Boolean {
        val wasCharged = isSnowballReady
        localSnowballCharge = 0f
        airdropController.updatePackingPreview(0f, null)
        return wasCharged
    }

    private fun resetDragState() {
        isPackingDragActive = false
        dragPreviewPos = null
        smoothedDragVelocity = Vec3(0f, 0f, 0f)
        hasRecentDragMotion = false
        airdropController.updatePackingPreview(localSnowballCharge, null)
    }

    private fun defaultThrowOrigin(mode: SpaceMode): Vector3 {
        val moundOrigin = airdropController.snowballLaunchOrigin()
        return when (mode) {
            SpaceMode.TABLETOP -> Vector3(moundOrigin.x + 0.16f, moundOrigin.y + 0.04f, moundOrigin.z + 0.16f)
            SpaceMode.ROOM_SCALE -> Vector3(moundOrigin.x + 0.22f, moundOrigin.y + 0.06f, moundOrigin.z + 0.20f)
        }
    }

    private fun vectorLength(v: Vec3): Float = sqrt(v.x * v.x + v.y * v.y + v.z * v.z)

    companion object {
        private const val MAX_FRAME_DT_SEC: Float = 0.1f
        private const val DEFAULT_DRAG_DT_SEC: Float = 1f / 72f
        private const val MIN_FLING_RELEASE_SPEED_MPS: Float = 0.25f
    }
}

private fun Vector3.toVec3(): Vec3 = Vec3(x, y, z)
private fun Vec3.toVector3(): Vector3 = Vector3(x, y, z)
