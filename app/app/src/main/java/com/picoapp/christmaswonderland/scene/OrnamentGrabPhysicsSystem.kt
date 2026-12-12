package com.picoapp.christmaswonderland.scene

import com.pico.spatial.core.ecs.Component
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.EntityQueryCondition
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.picoapp.christmaswonderland.contract.AssetManifest
import com.picoapp.christmaswonderland.contract.OrnamentType
import com.picoapp.christmaswonderland.contract.PlacedOrnament
import com.picoapp.christmaswonderland.contract.SpatialConstants
import com.picoapp.christmaswonderland.contract.Vec3
import com.picoapp.christmaswonderland.contract.WonderlandAction
import com.picoapp.christmaswonderland.contract.WonderlandState
import com.picoapp.christmaswonderland.scene.ProceduralChristmasMeshes.toVec3
import com.picoapp.christmaswonderland.scene.ProceduralChristmasMeshes.toVector3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Custom ECS [Component] driving damped sinusoidal pendulum swings on placed tree ornaments
 * when snapped into a slot or poked by the user.
 */
class OrnamentSwingComponent : Component() {
    var amplitudeDeg: Float = 0f
    var elapsedSec: Float = 0f
    var frequencyHz: Float = SceneMath.DEFAULT_PENDULUM_FREQ_HZ
    var dampingRate: Float = SceneMath.DEFAULT_PENDULUM_DAMPING
    var baseYawDeg: Float = 0f
    var rollWeight: Float = 0.85f
    var pitchWeight: Float = 0.45f
    var active: Boolean = false

    fun triggerImpulse(impulseDeg: Float = 26f, yawDeg: Float = baseYawDeg) {
        amplitudeDeg = impulseDeg
        elapsedSec = 0f
        baseYawDeg = yawDeg
        active = true
    }

    override fun clone(): Component = OrnamentSwingComponent().also { copy ->
        copy.amplitudeDeg = amplitudeDeg
        copy.elapsedSec = elapsedSec
        copy.frequencyHz = frequencyHz
        copy.dampingRate = dampingRate
        copy.baseYawDeg = baseYawDeg
        copy.rollWeight = rollWeight
        copy.pitchWeight = pitchWeight
        copy.active = active
    }
}

/**
 * ECS [System] running at headset refresh rate (72/90Hz) to animate damped sinusoidal pendulum
 * swings on every entity carrying an active [OrnamentSwingComponent].
 */
class OrnamentSwingSystem : System() {
    override fun update(context: SceneUpdateContext) {
        val dt = context.deltaTime.coerceIn(0f, 0.1f)
        if (dt <= 0f) return

        val swingingEntities = context.scene.queryEntity(
            EntityQueryCondition.hasComponent(OrnamentSwingComponent::class.java),
        )
        for (entity in swingingEntities) {
            val swing = entity.components.get<OrnamentSwingComponent>() ?: continue
            if (!swing.active) continue

            swing.elapsedSec += dt
            val angleDeg = SceneMath.evaluatePendulumAngleDeg(
                amplitudeDeg = swing.amplitudeDeg,
                elapsedSec = swing.elapsedSec,
                frequencyHz = swing.frequencyHz,
                dampingRate = swing.dampingRate,
            )

            entity.components.get<TransformComponent>()?.eulerAngles = EulerAngles(
                pitch = angleDeg * swing.pitchWeight,
                yaw = swing.baseYawDeg,
                roll = angleDeg * swing.rollWeight,
            )

            if (SceneMath.isPendulumSettled(swing.amplitudeDeg, swing.elapsedSec, swing.dampingRate)) {
                swing.active = false
                entity.components.get<TransformComponent>()?.eulerAngles = EulerAngles(
                    pitch = 0f,
                    yaw = swing.baseYawDeg,
                    roll = 0f,
                )
            }
        }
    }
}

/**
 * V2 inventory-driven ornament workshop managing:
 * - Front festive ornament tray reflecting `state.ornamentInventory` (only ornaments with
 *   `count > 0` are active & pickable, completing the Snowball Mini-Game -> Tree Decor loop).
 * - Delicate `0.011m` frosted ivory/champagne starlight crystal slot points on the 6 tree slots,
 *   glowing subtly ONLY when `state.totalInventoryCount > 0` or while dragging an ornament.
 * - Drag-and-snap placement, tap-to-attach convenience (consuming inventory), and tap/drag-to-poke
 *   damped pendulum swings.
 */
class OrnamentGrabPhysicsSystem(
    private val dispatch: (WonderlandAction) -> Unit,
    private val onOrnamentPoked: ((slotIndex: Int, stageLocalPos: Vec3) -> Unit)? = null,
) {
    private val prototypes = mutableMapOf<OrnamentType, Entity>()
    private val trayEntities = mutableMapOf<OrnamentType, Entity>()
    private val trayBasePositions = mutableMapOf<OrnamentType, Vec3>()

    private val slotMarkerEntities = mutableListOf<Entity>()
    private val slotMarkerMaterials = mutableListOf<UnlitMaterial>()

    private val placedEntities = mutableMapOf<Int, Entity>()
    private val placedTypes = mutableMapOf<Int, OrnamentType>()

    private var stageRootRef: Entity? = null
    private var treeRootRef: Entity? = null
    private var trayRoot: Entity? = null
    private var trayLedgeEntity: Entity? = null

    private var latestState: WonderlandState = WonderlandState()
    private var currentStageScale: Float = SpatialConstants.TABLETOP_SCALE
    private var currentStageYawDeg: Float = 0f

    private var draggingType: OrnamentType? = null
    private var highlightedSlotIndex: Int? = null
    private var placedDragAccumMeters: Float = 0f

    /**
     * Loads the 4 `.glb` ornament prototypes (with procedural fallbacks), spawns the front
     * interactive ornament tray, and mounts the 6 delicate starlight slot markers on [treeRoot].
     */
    suspend fun initialize(stageRoot: Entity, treeRoot: Entity) {
        stageRootRef = stageRoot
        treeRootRef = treeRoot

        for (type in OrnamentType.entries) {
            val proto = ProceduralChristmasMeshes.loadModelOrFallback(
                assetRelativePath = AssetManifest.modelPathForOrnament(type),
                fallback = { ProceduralChristmasMeshes.createOrnamentFallback(type) },
            )
            prototypes[type] = proto
        }

        // 6 delicate 1.1cm frosted starlight crystal points on the tree
        for (slotIndex in 0 until SpatialConstants.ORNAMENT_SLOT_COUNT) {
            val slotPos = SpatialConstants.ORNAMENT_SLOTS[slotIndex]
            val (markerEntity, markerMaterial) = ProceduralChristmasMeshes.createSlotMarkerEntity(slotIndex)
            markerEntity.components.get<TransformComponent>()?.position = slotPos.toVector3()
            treeRoot.addChild(markerEntity)
            slotMarkerEntities += markerEntity
            slotMarkerMaterials += markerMaterial
        }

        // Minimalist dark-walnut front tray ledge + 4 inventory-reactive ornament slots
        val trayContainer = Entity().apply { setName("ornament_tray_root") }
        val ledgeMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.16f, 0.11f, 0.08f, 1f))
            setRoughness(0.50f)
            setMetallic(0.10f)
        }
        val trayLedge = ModelEntity(
            MeshResource.createBox(Vector3(0.42f, 0.011f, 0.085f), 0.005f),
            ledgeMat,
        ).apply {
            setName("ornament_tray_ledge")
            components.get<TransformComponent>()?.position = Vector3(0f, 0.0055f, 0.325f)
        }
        trayContainer.addChild(trayLedge)
        trayLedgeEntity = trayLedge

        OrnamentType.entries.forEachIndexed { index, type ->
            val trayPos = SceneMath.ORNAMENT_TRAY_LOCAL_POSITIONS[index]
            trayBasePositions[type] = trayPos

            val trayItem = Entity().apply {
                setName(trayEntityName(type))
                components.get<TransformComponent>()?.position = trayPos.toVector3()
            }
            val visual = instantiateOrnamentVisual(type)
            trayItem.addChild(visual)
            ProceduralChristmasMeshes.attachSphereInteraction(trayItem, radiusMeters = 0.042f)

            trayContainer.addChild(trayItem)
            trayEntities[type] = trayItem
        }

        stageRoot.addChild(trayContainer)
        trayRoot = trayContainer
        refreshTrayVisuals()
        refreshSlotMarkerVisuals()
    }

    /**
     * Synchronizes placed ornaments, inventory-filtered tray items, and subtle starlight slot
     * markers with the latest immutable [WonderlandState].
     */
    fun syncState(state: WonderlandState) {
        latestState = state
        currentStageScale = SceneMath.targetDisplayScale(state)
        currentStageYawDeg = state.stageYawDeg

        val treeRoot = treeRootRef ?: return

        val existingSlots = placedEntities.keys.toList()
        for (slotIndex in existingSlots) {
            val desired = state.placedOrnaments[slotIndex]
            if (desired == null || placedTypes[slotIndex] != desired.type) {
                placedEntities.remove(slotIndex)?.destroy(recursively = true)
                placedTypes.remove(slotIndex)
            }
        }

        for ((slotIndex, placed) in state.placedOrnaments) {
            if (slotIndex !in 0 until SpatialConstants.ORNAMENT_SLOT_COUNT) continue
            if (placedEntities.containsKey(slotIndex)) continue
            mountPlacedOrnament(treeRoot, placed)
        }

        refreshTrayVisuals()
        refreshSlotMarkerVisuals()
    }

    /**
     * Updates the live interpolated stage transform values so drag deltas convert accurately
     * between world/view meters and stage-local coordinates mid-transition.
     */
    fun updateLiveStageTransform(scale: Float, yawDeg: Float) {
        currentStageScale = scale.coerceAtLeast(0.1f)
        currentStageYawDeg = yawDeg
    }

    /**
     * Handles spatial tap gestures on inventory-active tray ornaments, starlight slot points,
     * or placed tree ornaments.
     */
    fun handleTap(entity: Entity): Boolean {
        val nowMs = java.lang.System.currentTimeMillis()

        // 1. Tap on an owned tray ornament -> select & quick-attach to next open slot
        findNamedAncestor(entity, TRAY_ORNAMENT_PREFIX)?.let { trayEntity ->
            val type = parseTrayOrnamentType(trayEntity.getName()) ?: return false
            if (!latestState.hasOrnamentInInventory(type)) return true
            dispatch(WonderlandAction.SelectOrnament(type))
            val nextSlot = SceneMath.findFirstAvailableSlot(latestState.placedOrnaments.keys)
            if (nextSlot != null) {
                dispatch(
                    WonderlandAction.PlaceOrnament(
                        slotIndex = nextSlot,
                        type = type,
                        timestampMs = nowMs,
                        consumeInventory = true,
                    ),
                )
            }
            return true
        }

        // 2. Tap on a glowing starlight slot point -> hang selected (or first owned) ornament
        findNamedAncestor(entity, SLOT_MARKER_PREFIX)?.let { slotEntity ->
            val slotIndex = parseSlotIndex(slotEntity.getName(), SLOT_MARKER_PREFIX) ?: return false
            val ornamentToPlace = resolveOwnedOrnamentToPlace() ?: return true
            dispatch(
                WonderlandAction.PlaceOrnament(
                    slotIndex = slotIndex,
                    type = ornamentToPlace,
                    timestampMs = nowMs,
                    consumeInventory = true,
                ),
            )
            return true
        }

        // 3. Tap on a placed ornament -> damped sinusoidal pendulum swing + bell poke callback
        findNamedAncestor(entity, PLACED_ORNAMENT_PREFIX)?.let { placedEntity ->
            val slotIndex = parseSlotIndex(placedEntity.getName(), PLACED_ORNAMENT_PREFIX) ?: return false
            pokeOrnament(slotIndex, impulseDeg = 28f)
            return true
        }

        return false
    }

    /**
     * Handles 3D spatial drag gestures on owned tray ornaments (drag-and-snap onto the 6 tree
     * slots) and placed ornaments (gentle pendulum nudge).
     */
    fun handleDrag(entity: Entity, deltaMeters: Vector3, isEnd: Boolean): Boolean {
        // Case A: Dragging an owned tray ornament toward a magnetic tree slot
        findNamedAncestor(entity, TRAY_ORNAMENT_PREFIX)?.let { trayEntity ->
            val type = parseTrayOrnamentType(trayEntity.getName()) ?: return false
            if (!latestState.hasOrnamentInInventory(type) && draggingType != type) {
                return true
            }
            draggingType = type

            val localDelta = worldDeltaToStageLocal(deltaMeters)
            val transform = trayEntity.components.get<TransformComponent>()
            val currentPos = transform?.position ?: (trayBasePositions[type]?.toVector3() ?: Vector3())
            val nextPos = Vector3(
                currentPos.x + localDelta.x,
                (currentPos.y + localDelta.y).coerceIn(0.02f, SpatialConstants.TOPPER_SOCKET_Y_M + 0.10f),
                currentPos.z + localDelta.z,
            )
            transform?.position = nextPos
            transform?.scaleVector = Vector3(1.20f, 1.20f, 1.20f)

            val snapCandidate = SceneMath.findNearestOrnamentSlot(
                position = nextPos.toVec3(),
                slots = SceneMath.STAGE_LOCAL_ORNAMENT_SLOTS,
                occupiedSlots = latestState.placedOrnaments.keys,
                snapRadiusMeters = SpatialConstants.ORNAMENT_SNAP_RADIUS_M,
                allowOccupied = true,
            )
            highlightedSlotIndex = snapCandidate?.slotIndex
            refreshSlotMarkerVisuals()

            if (isEnd) {
                if (snapCandidate != null && latestState.hasOrnamentInInventory(type)) {
                    dispatch(WonderlandAction.SelectOrnament(type))
                    dispatch(
                        WonderlandAction.PlaceOrnament(
                            slotIndex = snapCandidate.slotIndex,
                            type = type,
                            timestampMs = java.lang.System.currentTimeMillis(),
                            consumeInventory = true,
                        ),
                    )
                }
                draggingType = null
                highlightedSlotIndex = null
                resetTrayOrnament(type)
                refreshTrayVisuals()
                refreshSlotMarkerVisuals()
            }
            return true
        }

        // Case B: Dragging an already-placed ornament nudges it into a pendulum swing
        findNamedAncestor(entity, PLACED_ORNAMENT_PREFIX)?.let { placedEntity ->
            val slotIndex = parseSlotIndex(placedEntity.getName(), PLACED_ORNAMENT_PREFIX) ?: return false
            placedDragAccumMeters += sqrt(
                deltaMeters.x * deltaMeters.x +
                    deltaMeters.y * deltaMeters.y +
                    deltaMeters.z * deltaMeters.z,
            )
            if (isEnd) {
                val impulse = (18f + placedDragAccumMeters * 160f).coerceIn(18f, 38f)
                placedDragAccumMeters = 0f
                pokeOrnament(slotIndex, impulseDeg = impulse)
            }
            return true
        }

        return false
    }

    /**
     * Triggers a damped sinusoidal pendulum swing on the ornament mounted at [slotIndex] and
     * notifies [onOrnamentPoked] with its stage-local position.
     */
    fun pokeOrnament(slotIndex: Int, impulseDeg: Float = 26f) {
        val placed = placedEntities[slotIndex] ?: return
        val swing = placed.components.get<OrnamentSwingComponent>() ?: OrnamentSwingComponent().also {
            placed.components.set(it)
        }
        swing.triggerImpulse(impulseDeg = impulseDeg, yawDeg = slotFacingYaw(slotIndex))

        val stageLocalPos = SceneMath.STAGE_LOCAL_ORNAMENT_SLOTS.getOrNull(slotIndex)
        if (stageLocalPos != null) {
            onOrnamentPoked?.invoke(slotIndex, stageLocalPos)
        }
    }

    /**
     * Triggers a joyful ripple swing across all mounted ornaments.
     */
    fun rippleSwingAll(impulseDeg: Float = 20f) {
        for (slotIndex in placedEntities.keys) {
            val placed = placedEntities[slotIndex] ?: continue
            val swing = placed.components.get<OrnamentSwingComponent>() ?: OrnamentSwingComponent().also {
                placed.components.set(it)
            }
            swing.triggerImpulse(impulseDeg = impulseDeg, yawDeg = slotFacingYaw(slotIndex))
        }
    }

    fun dispose() {
        placedEntities.values.forEach { it.destroy(recursively = true) }
        placedEntities.clear()
        placedTypes.clear()

        slotMarkerEntities.forEach { it.destroy(recursively = true) }
        slotMarkerEntities.clear()
        slotMarkerMaterials.clear()

        trayRoot?.destroy(recursively = true)
        trayRoot = null
        trayLedgeEntity = null
        trayEntities.clear()
        trayBasePositions.clear()

        prototypes.values.forEach { it.destroy(recursively = true) }
        prototypes.clear()

        stageRootRef = null
        treeRootRef = null
    }

    private fun resolveOwnedOrnamentToPlace(): OrnamentType? {
        if (latestState.hasOrnamentInInventory(latestState.selectedOrnament)) {
            return latestState.selectedOrnament
        }
        return OrnamentType.entries.firstOrNull { latestState.hasOrnamentInInventory(it) }
    }

    private fun mountPlacedOrnament(treeRoot: Entity, placed: PlacedOrnament) {
        val slotIndex = placed.slotIndex
        val slotPos = SpatialConstants.ORNAMENT_SLOTS[slotIndex]
        val facingYaw = slotFacingYaw(slotIndex)

        val holder = Entity().apply {
            setName("$PLACED_ORNAMENT_PREFIX$slotIndex")
            components.get<TransformComponent>()?.apply {
                position = slotPos.toVector3()
                eulerAngles = EulerAngles(0f, facingYaw, 0f)
                scaleVector = Vector3(placed.scale, placed.scale, placed.scale)
            }
        }

        val visual = instantiateOrnamentVisual(placed.type)
        holder.addChild(visual)
        ProceduralChristmasMeshes.attachSphereInteraction(holder, radiusMeters = 0.036f)

        val swing = OrnamentSwingComponent().apply {
            triggerImpulse(impulseDeg = 22f, yawDeg = facingYaw)
        }
        holder.components.set(swing)

        treeRoot.addChild(holder)
        placedEntities[slotIndex] = holder
        placedTypes[slotIndex] = placed.type
    }

    private fun instantiateOrnamentVisual(type: OrnamentType): Entity {
        val proto = prototypes[type]
        val cloned = proto?.clone(
            Entity.CloneOptions(recursive = true, shouldShareMaterialInstance = true),
        )
        return cloned ?: ProceduralChristmasMeshes.createOrnamentFallback(type)
    }

    private fun refreshTrayVisuals() {
        val hasAnyInventory = latestState.totalInventoryCount > 0 || draggingType != null
        trayLedgeEntity?.let { ledge ->
            if (ledge.selfEnabled != hasAnyInventory) {
                ledge.enabled = hasAnyInventory
            }
        }

        for ((type, entity) in trayEntities) {
            if (type == draggingType) {
                if (!entity.selfEnabled) entity.enabled = true
                continue
            }
            val count = latestState.inventoryCount(type)
            val isAvailable = count > 0
            if (entity.selfEnabled != isAvailable) {
                entity.enabled = isAvailable
            }
            if (isAvailable) {
                resetTrayOrnament(type)
            }
        }
    }

    private fun resetTrayOrnament(type: OrnamentType) {
        val entity = trayEntities[type] ?: return
        val basePos = trayBasePositions[type] ?: return
        val count = latestState.inventoryCount(type)
        val isSelected = type == latestState.selectedOrnament
        val yBoost = if (isSelected) 0.012f else 0f
        val countScaleBonus = if (count > 1) 0.06f else 0f
        val scale = (if (isSelected) 1.15f else 1.0f) + countScaleBonus
        entity.components.get<TransformComponent>()?.apply {
            position = Vector3(basePos.x, basePos.y + yBoost, basePos.z)
            scaleVector = Vector3(scale, scale, scale)
        }
    }

    private fun refreshSlotMarkerVisuals() {
        val shouldRevealEmptySlots = latestState.totalInventoryCount > 0 || draggingType != null

        for (slotIndex in slotMarkerEntities.indices) {
            val markerEntity = slotMarkerEntities[slotIndex]
            val markerMat = slotMarkerMaterials[slotIndex]
            val isOccupied = latestState.placedOrnaments.containsKey(slotIndex)
            val isHighlighted = highlightedSlotIndex == slotIndex

            when {
                isHighlighted -> {
                    markerEntity.enabled = true
                    markerEntity.components.get<TransformComponent>()?.scaleVector =
                        Vector3(1.55f, 1.55f, 1.55f)
                    markerMat.setBaseColor(Color4(0.95f, 0.96f, 0.90f, 1.0f))
                    markerMat.setOpacity(0.92f)
                }

                isOccupied || !shouldRevealEmptySlots -> {
                    markerEntity.enabled = false
                }

                else -> {
                    // Subtle frosted ivory/champagne starlight point (0.011m)
                    markerEntity.enabled = true
                    val scale = if (draggingType != null) 1.18f else 0.95f
                    markerEntity.components.get<TransformComponent>()?.scaleVector =
                        Vector3(scale, scale, scale)
                    markerMat.setBaseColor(Color4(0.96f, 0.93f, 0.85f, 1.0f))
                    markerMat.setOpacity(
                        when {
                            draggingType != null -> 0.72f
                            latestState.isTreeLit -> 0.56f
                            else -> 0.42f
                        },
                    )
                }
            }
        }
    }

    private fun worldDeltaToStageLocal(deltaMeters: Vector3): Vector3 {
        val invScale = 1f / currentStageScale.coerceAtLeast(0.1f)
        val sx = deltaMeters.x * invScale
        val sy = deltaMeters.y * invScale
        val sz = deltaMeters.z * invScale

        val rad = (-currentStageYawDeg * PI / 180.0).toFloat()
        val c = cos(rad)
        val s = sin(rad)
        return Vector3(
            x = sx * c + sz * s,
            y = sy,
            z = -sx * s + sz * c,
        )
    }

    private fun slotFacingYaw(slotIndex: Int): Float =
        if (slotIndex % 2 == 0) -18f else 18f

    companion object {
        const val TRAY_ORNAMENT_PREFIX: String = "tray_ornament_"
        const val PLACED_ORNAMENT_PREFIX: String = "placed_ornament_"
        const val SLOT_MARKER_PREFIX: String = "ornament_slot_"

        fun trayEntityName(type: OrnamentType): String =
            "$TRAY_ORNAMENT_PREFIX${type.name.lowercase()}"

        fun parseTrayOrnamentType(entityName: String): OrnamentType? {
            if (!entityName.startsWith(TRAY_ORNAMENT_PREFIX)) return null
            val suffix = entityName.removePrefix(TRAY_ORNAMENT_PREFIX).uppercase()
            return OrnamentType.entries.firstOrNull { it.name == suffix }
        }

        fun parseSlotIndex(entityName: String, prefix: String): Int? {
            if (!entityName.startsWith(prefix)) return null
            val idx = entityName.removePrefix(prefix).toIntOrNull() ?: return null
            return if (idx in 0 until SpatialConstants.ORNAMENT_SLOT_COUNT) idx else null
        }

        internal fun findNamedAncestor(entity: Entity, prefix: String, maxDepth: Int = 8): Entity? {
            var current: Entity? = entity
            var depth = 0
            while (current != null && depth <= maxDepth) {
                if (current.getName().startsWith(prefix)) return current
                current = current.getParent()
                depth++
            }
            return null
        }
    }
}
