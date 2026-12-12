package com.picoapp.christmaswonderland.scene

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.util.Log
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.OpacityControllerComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.picoapp.christmaswonderland.contract.AssetManifest
import com.picoapp.christmaswonderland.contract.OrnamentType
import com.picoapp.christmaswonderland.contract.SpatialConstants
import com.picoapp.christmaswonderland.contract.Vec3
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

/**
 * Nordic architectural-luxury procedural primitive mesh builders, resilient `.glb` asset loader
 * with procedural fallback, translucent crystal snow-globe dome, delicate 1.1cm starlight slot
 * crystal points, frosted glass plane-snap ring, 360-degree virtual sanctuary fallback, and
 * soft radial particle textures.
 *
 * Verified against PICO Spatial SDK 6.3.4 (`MeshResource.createSphere/createBox/createCone/
 * createCylinder/createTorus`, `PhysicallyBasedMaterial.create`, `UnlitMaterial.create`).
 */
object ProceduralChristmasMeshes {
    private const val TAG = "ProceduralChristmas"

    fun Vec3.toVector3(): Vector3 = Vector3(x, y, z)

    fun Vector3.toVec3(): Vec3 = Vec3(x, y, z)

    /**
     * Loads a `.glb` asset from APK assets via [Entity.loadSuspend] off the main thread,
     * falling back transparently to [fallback] if the asset is missing or fails to parse.
     */
    suspend fun loadModelOrFallback(
        assetRelativePath: String,
        fallback: () -> Entity,
    ): Entity {
        val uri = AssetManifest.toAssetUri(assetRelativePath)
        val loaded = runCatching {
            withContext(Dispatchers.IO) {
                Entity.loadSuspend(uri)
            }
        }.onFailure { err ->
            Log.w(TAG, "Failed to load $uri, using procedural fallback: ${err.message}")
        }.getOrNull()

        return loaded ?: fallback()
    }

    /**
     * Attaches sphere collision + interaction + hover highlight components so an entity responds
     * to PICO hand pinch, controller ray, and gaze-pinch gestures.
     */
    fun attachSphereInteraction(entity: Entity, radiusMeters: Float) {
        val safeRadius = radiusMeters.coerceAtLeast(0.015f)
        entity.components.set(
            CollisionComponent(
                collisionShape = listOf(ShapeResource.createSphere(safeRadius)),
                physicsMaterial = PhysicsMaterialResource(),
            ),
        )
        entity.components.set(InteractableComponent())
        entity.components.set(HoverEffectComponent())
    }

    /**
     * Attaches box collision + interaction + hover highlight components.
     */
    fun attachBoxInteraction(entity: Entity, sizeMeters: Vector3) {
        val safeSize = Vector3(
            sizeMeters.x.coerceAtLeast(0.02f),
            sizeMeters.y.coerceAtLeast(0.02f),
            sizeMeters.z.coerceAtLeast(0.02f),
        )
        entity.components.set(
            CollisionComponent(
                collisionShape = listOf(ShapeResource.createBox(safeSize)),
                physicsMaterial = PhysicsMaterialResource(),
            ),
        )
        entity.components.set(InteractableComponent())
        entity.components.set(HoverEffectComponent())
    }

    /**
     * Refined Nordic fallback for `snow_globe_base.glb`: dark architectural walnut pedestal +
     * brushed champagne-gold bevel rim + matte alabaster snow mound.
     */
    fun createSnowGlobeBaseFallback(): Entity {
        val root = Entity().apply { setName("fallback_snow_globe_base") }
        val radius = SpatialConstants.SNOW_GLOBE_DIAMETER_M * 0.50f
        val height = SpatialConstants.SNOW_GLOBE_BASE_TOP_Y_M

        val woodMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.16f, 0.11f, 0.08f, 1f))
            setRoughness(0.46f)
            setMetallic(0.08f)
        }
        val pedestal = ModelEntity(
            MeshResource.createCylinder(height = height * 0.85f, radius = radius),
            woodMat,
        ).apply {
            components.get<TransformComponent>()?.position = Vector3(0f, height * 0.425f, 0f)
        }

        val champagneMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.84f, 0.76f, 0.58f, 1f))
            setRoughness(0.28f)
            setMetallic(0.85f)
        }
        val rim = ModelEntity(
            MeshResource.createTorus(outerRingRadius = radius * 0.98f, innerRingRadius = 0.006f),
            champagneMat,
        ).apply {
            components.get<TransformComponent>()?.position = Vector3(0f, height * 0.86f, 0f)
        }

        val snowMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.91f, 0.93f, 0.96f, 1f))
            setRoughness(0.82f)
            setMetallic(0.0f)
        }
        val snowCap = ModelEntity(
            MeshResource.createCylinder(height = 0.018f, radius = radius * 0.93f),
            snowMat,
        ).apply {
            components.get<TransformComponent>()?.position = Vector3(0f, height - 0.005f, 0f)
        }

        root.addChild(pedestal)
        root.addChild(rim)
        root.addChild(snowCap)
        return root
    }

    /**
     * Refined Nordic spruce fallback for `christmas_tree.glb`: deep Scandinavian pine greens.
     */
    fun createChristmasTreeFallback(): Entity {
        val root = Entity().apply { setName("fallback_christmas_tree") }

        val trunkMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.22f, 0.14f, 0.09f, 1f))
            setRoughness(0.86f)
            setMetallic(0.0f)
        }
        val trunk = ModelEntity(
            MeshResource.createCylinder(height = 0.08f, radius = 0.030f),
            trunkMat,
        ).apply {
            components.get<TransformComponent>()?.position = Vector3(0f, 0.04f, 0f)
        }
        root.addChild(trunk)

        val tierSpecs = listOf(
            Triple(0.18f, 0.165f, 0.15f) to Color4(0.118f, 0.263f, 0.208f, 1f), // #1E4335
            Triple(0.16f, 0.125f, 0.25f) to Color4(0.157f, 0.329f, 0.263f, 1f), // #285443
            Triple(0.14f, 0.080f, 0.35f) to Color4(0.204f, 0.400f, 0.322f, 1f), // #346652
        )
        tierSpecs.forEach { (dims, color) ->
            val (h, r, cy) = dims
            val foliageMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(color)
                setRoughness(0.76f)
                setMetallic(0.03f)
            }
            val cone = ModelEntity(MeshResource.createCone(height = h, radius = r), foliageMat).apply {
                components.get<TransformComponent>()?.position = Vector3(0f, cy, 0f)
            }
            root.addChild(cone)
        }

        return root
    }

    /**
     * Refined alpine timber cabin fallback for `snow_cabin.glb`.
     */
    fun createSnowCabinFallback(): Entity {
        val root = Entity().apply { setName("fallback_snow_cabin") }

        val wallMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.32f, 0.21f, 0.14f, 1f))
            setRoughness(0.80f)
            setMetallic(0.0f)
        }
        val walls = ModelEntity(
            MeshResource.createBox(Vector3(0.085f, 0.062f, 0.072f), 0.004f),
            wallMat,
        ).apply {
            components.get<TransformComponent>()?.position = Vector3(0f, 0.031f, 0f)
        }

        val roofMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.92f, 0.94f, 0.97f, 1f))
            setRoughness(0.72f)
            setMetallic(0.0f)
        }
        val roof = ModelEntity(
            MeshResource.createCone(height = 0.052f, radius = 0.068f),
            roofMat,
        ).apply {
            components.get<TransformComponent>()?.apply {
                position = Vector3(0f, 0.082f, 0f)
                eulerAngles = EulerAngles(0f, 45f, 0f)
            }
        }

        val windowMat = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.96f, 0.84f, 0.58f, 1f))
        }
        val window = ModelEntity(
            MeshResource.createBox(Vector3(0.022f, 0.020f, 0.004f), 0.002f),
            windowMat,
        ).apply {
            components.get<TransformComponent>()?.position = Vector3(0f, 0.034f, 0.037f)
        }

        root.addChild(walls)
        root.addChild(roof)
        root.addChild(window)
        return root
    }

    /**
     * Refined brushed champagne-gold fallback for `golden_topper.glb`.
     */
    fun createGoldenTopperFallback(): Entity {
        val root = Entity().apply { setName("fallback_golden_topper") }
        val goldMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.92f, 0.82f, 0.56f, 1f))
            setEmissiveColor(Color4(0.65f, 0.54f, 0.28f, 1f))
            setRoughness(0.22f)
            setMetallic(0.90f)
        }

        val starBarA = ModelEntity(
            MeshResource.createBox(Vector3(0.052f, 0.052f, 0.014f), 0.003f),
            goldMat,
        )
        val starBarB = ModelEntity(
            MeshResource.createBox(Vector3(0.052f, 0.052f, 0.014f), 0.003f),
            goldMat,
        ).apply {
            components.get<TransformComponent>()?.eulerAngles = EulerAngles(0f, 0f, 45f)
        }

        root.addChild(starBarA)
        root.addChild(starBarB)
        return root
    }

    /**
     * Refined luxury gift box fallback for `gift_box.glb`.
     */
    fun createGiftBoxFallback(
        wrapColor: Color4 = Color4(0.54f, 0.14f, 0.19f, 1f),
    ): Entity {
        val root = Entity().apply { setName("fallback_gift_box") }
        val boxMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(wrapColor)
            setRoughness(0.50f)
            setMetallic(0.10f)
        }
        val ribbonMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.88f, 0.78f, 0.54f, 1f))
            setRoughness(0.28f)
            setMetallic(0.78f)
        }
        val body = ModelEntity(
            MeshResource.createBox(Vector3(0.048f, 0.044f, 0.048f), 0.004f),
            boxMat,
        ).apply {
            components.get<TransformComponent>()?.position = Vector3(0f, 0.022f, 0f)
        }
        val ribbonX = ModelEntity(
            MeshResource.createBox(Vector3(0.051f, 0.046f, 0.009f), 0.001f),
            ribbonMat,
        ).apply {
            components.get<TransformComponent>()?.position = Vector3(0f, 0.022f, 0f)
        }
        val ribbonZ = ModelEntity(
            MeshResource.createBox(Vector3(0.009f, 0.046f, 0.051f), 0.001f),
            ribbonMat,
        ).apply {
            components.get<TransformComponent>()?.position = Vector3(0f, 0.022f, 0f)
        }
        root.addChild(body)
        root.addChild(ribbonX)
        root.addChild(ribbonZ)
        return root
    }

    /**
     * Muted luxury procedural fallback for each collectible [OrnamentType].
     */
    fun createOrnamentFallback(type: OrnamentType): Entity = when (type) {
        OrnamentType.BAUBLE -> {
            val root = Entity().apply { setName("fallback_ornament_bauble") }
            val burgundyMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(Color4(0.58f, 0.13f, 0.19f, 1f))
                setRoughness(0.20f)
                setMetallic(0.68f)
            }
            val capMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(Color4(0.88f, 0.78f, 0.54f, 1f))
                setRoughness(0.24f)
                setMetallic(0.86f)
            }
            val ball = ModelEntity(MeshResource.createSphere(0.023f), burgundyMat)
            val cap = ModelEntity(MeshResource.createCylinder(0.008f, 0.007f), capMat).apply {
                components.get<TransformComponent>()?.position = Vector3(0f, 0.023f, 0f)
            }
            root.addChild(ball)
            root.addChild(cap)
            root
        }

        OrnamentType.STAR -> {
            val root = Entity().apply { setName("fallback_ornament_star") }
            val champagneMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(Color4(0.92f, 0.83f, 0.58f, 1f))
                setEmissiveColor(Color4(0.45f, 0.38f, 0.22f, 1f))
                setRoughness(0.22f)
                setMetallic(0.88f)
            }
            val boxA = ModelEntity(MeshResource.createBox(Vector3(0.034f, 0.034f, 0.010f), 0.002f), champagneMat)
            val boxB = ModelEntity(MeshResource.createBox(Vector3(0.034f, 0.034f, 0.010f), 0.002f), champagneMat).apply {
                components.get<TransformComponent>()?.eulerAngles = EulerAngles(0f, 0f, 45f)
            }
            root.addChild(boxA)
            root.addChild(boxB)
            root
        }

        OrnamentType.CANDY_CANE -> {
            val root = Entity().apply { setName("fallback_ornament_candy_cane") }
            val crimsonMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(Color4(0.62f, 0.15f, 0.20f, 1f))
                setRoughness(0.32f)
                setMetallic(0.06f)
            }
            val ivoryMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(Color4(0.95f, 0.93f, 0.89f, 1f))
                setRoughness(0.34f)
                setMetallic(0.04f)
            }
            val shaft = ModelEntity(MeshResource.createCylinder(0.046f, 0.0055f), ivoryMat)
            val stripe = ModelEntity(MeshResource.createCylinder(0.020f, 0.0061f), crimsonMat)
            val hook = ModelEntity(MeshResource.createTorus(0.011f, 0.005f), crimsonMat).apply {
                components.get<TransformComponent>()?.apply {
                    position = Vector3(0.007f, 0.021f, 0f)
                    eulerAngles = EulerAngles(90f, 0f, 0f)
                }
            }
            root.addChild(shaft)
            root.addChild(stripe)
            root.addChild(hook)
            root
        }

        OrnamentType.SNOWMAN -> {
            val root = Entity().apply { setName("fallback_ornament_snowman") }
            val frostMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(Color4(0.93f, 0.95f, 0.97f, 1f))
                setRoughness(0.68f)
                setMetallic(0.02f)
            }
            val scarfMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(Color4(0.56f, 0.15f, 0.20f, 1f))
                setRoughness(0.58f)
                setMetallic(0.0f)
            }
            val body = ModelEntity(MeshResource.createSphere(0.019f), frostMat).apply {
                components.get<TransformComponent>()?.position = Vector3(0f, -0.010f, 0f)
            }
            val head = ModelEntity(MeshResource.createSphere(0.013f), frostMat).apply {
                components.get<TransformComponent>()?.position = Vector3(0f, 0.015f, 0f)
            }
            val scarf = ModelEntity(MeshResource.createTorus(0.012f, 0.0032f), scarfMat).apply {
                components.get<TransformComponent>()?.position = Vector3(0f, 0.004f, 0f)
            }
            root.addChild(body)
            root.addChild(head)
            root.addChild(scarf)
            root
        }
    }

    /**
     * Translucent icy crystal snow-globe dome visible at tabletop scale and smoothly dissolved
     * at room/floor scale.
     */
    fun createCrystalDomeEntity(
        radiusMeters: Float = SpatialConstants.SNOW_GLOBE_DIAMETER_M * 0.50f,
    ): Pair<Entity, PhysicallyBasedMaterial> {
        val domeMat = PhysicallyBasedMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(0.80f, 0.90f, 0.97f, 1.0f))
            setEmissiveColor(Color4(0.06f, 0.11f, 0.17f, 1.0f))
            setOpacity(SceneMath.TABLETOP_DOME_OPACITY)
            setRoughness(0.06f)
            setMetallic(0.14f)
            setDepthWrite(false)
            setDepthTest(true)
            setCullingMode(MaterialCullingMode.BACK)
        }
        val domeEntity = ModelEntity(
            MeshResource.createSphere(radiusMeters),
            domeMat,
        ).apply {
            setName("snow_globe_crystal_dome")
            components.set(OpacityControllerComponent(1.0f))
        }
        return domeEntity to domeMat
    }

    /**
     * V2 Nordic Luxury ornament slot indicator: replaces the clunky yellow disc with a delicate
     * `0.011m` frosted ivory/champagne starlight crystal point that stays whisper-subtle and
     * glows softly only when the user has ornaments in inventory or is dragging one nearby.
     */
    fun createSlotMarkerEntity(
        slotIndex: Int,
    ): Pair<Entity, UnlitMaterial> {
        val crystalMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(0.96f, 0.93f, 0.86f, 1.0f))
            setOpacity(0.52f)
            setDepthWrite(false)
        }
        val root = Entity().apply {
            setName("${OrnamentGrabPhysicsSystem.SLOT_MARKER_PREFIX}$slotIndex")
        }
        // Delicate 0.011m frosted ivory/champagne starlight crystal point
        val crystalCore = ModelEntity(
            MeshResource.createSphere(0.011f),
            crystalMat,
        )
        root.addChild(crystalCore)
        attachSphereInteraction(root, radiusMeters = 0.036f)
        return root to crystalMat
    }

    /**
     * Delicate frosted translucent glass snap ring shown underneath the snow-globe pedestal
     * ONLY while dragging & magnetically snapping onto a real or virtual surface.
     */
    fun createSnapRingEntity(): Pair<Entity, UnlitMaterial> {
        val ringMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(0.88f, 0.94f, 0.99f, 1.0f))
            setOpacity(0.58f)
            setDepthWrite(false)
            setDepthTest(true)
        }
        val outerRing = ModelEntity(
            MeshResource.createTorus(
                outerRingRadius = SpatialConstants.SNOW_GLOBE_DIAMETER_M * 0.56f,
                innerRingRadius = 0.0042f,
            ),
            ringMat,
        ).apply {
            setName("plane_snap_ring")
            enabled = false
        }
        return outerRing to ringMat
    }

    /**
     * Clean procedural 360-degree Nordic twilight-indigo sky dome + matte snowfield floor (`y = 0m`)
     * fallback if `models/virtual_sanctuary_dome.glb` is unavailable.
     */
    fun createVirtualSanctuaryFallback(): Entity {
        val root = Entity().apply { setName("fallback_virtual_sanctuary") }

        val skyMat = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.045f, 0.075f, 0.145f, 1.0f))
            setCullingMode(MaterialCullingMode.FRONT) // Render interior of 360 sky dome
        }
        val skyDome = ModelEntity(MeshResource.createSphere(9.0f), skyMat).apply {
            setName("fallback_sanctuary_sky")
            components.get<TransformComponent>()?.position = Vector3(0f, 1.0f, 0f)
        }

        val snowFloorMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.84f, 0.89f, 0.95f, 1.0f))
            setRoughness(0.88f)
            setMetallic(0.02f)
        }
        val snowFloor = ModelEntity(
            MeshResource.createCylinder(height = 0.02f, radius = 8.8f),
            snowFloorMat,
        ).apply {
            setName("fallback_sanctuary_floor")
            components.get<TransformComponent>()?.position =
                Vector3(0f, SpatialConstants.VIRTUAL_SANCTUARY_FLOOR_Y_M - 0.01f, 0f)
        }

        val auroraMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(0.18f, 0.56f, 0.58f, 1.0f))
            setOpacity(0.32f)
            setDepthWrite(false)
            setCullingMode(MaterialCullingMode.NONE)
        }
        val auroraBand = ModelEntity(
            MeshResource.createTorus(outerRingRadius = 8.2f, innerRingRadius = 0.18f),
            auroraMat,
        ).apply {
            setName("fallback_sanctuary_aurora")
            components.get<TransformComponent>()?.apply {
                position = Vector3(0f, 3.0f, 0f)
                eulerAngles = EulerAngles(10f, 0f, -8f)
            }
        }

        root.addChild(skyDome)
        root.addChild(snowFloor)
        root.addChild(auroraBand)
        return root
    }

    /**
     * Minimalist Nordic alpine wood pedestal table aligned with `VIRTUAL_SANCTUARY_TABLE_Y_M` (`0.86m`),
     * shown quietly inside `VIRTUAL_SANCTUARY` whenever the diorama snaps to the virtual tabletop.
     */
    fun createVirtualAlpineTableEntity(): Entity {
        val root = Entity().apply { setName("virtual_alpine_table") }
        val tableHeight = SpatialConstants.VIRTUAL_SANCTUARY_TABLE_Y_M
        val topThickness = 0.036f

        val oakMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.24f, 0.17f, 0.12f, 1.0f))
            setRoughness(0.62f)
            setMetallic(0.05f)
        }
        val rimMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.76f, 0.69f, 0.54f, 1.0f))
            setRoughness(0.32f)
            setMetallic(0.72f)
        }
        val tabletop = ModelEntity(
            MeshResource.createCylinder(height = topThickness, radius = 0.44f),
            oakMat,
        ).apply {
            components.get<TransformComponent>()?.position =
                Vector3(0f, tableHeight - topThickness * 0.5f, 0f)
        }
        val brassTrim = ModelEntity(
            MeshResource.createTorus(outerRingRadius = 0.442f, innerRingRadius = 0.005f),
            rimMat,
        ).apply {
            components.get<TransformComponent>()?.position =
                Vector3(0f, tableHeight - topThickness * 0.45f, 0f)
        }
        val pillar = ModelEntity(
            MeshResource.createCylinder(height = tableHeight - topThickness, radius = 0.055f),
            oakMat,
        ).apply {
            components.get<TransformComponent>()?.position =
                Vector3(0f, (tableHeight - topThickness) * 0.5f, 0f)
        }
        val foot = ModelEntity(
            MeshResource.createCylinder(height = 0.025f, radius = 0.24f),
            oakMat,
        ).apply {
            components.get<TransformComponent>()?.position = Vector3(0f, 0.0125f, 0f)
        }

        root.addChild(tabletop)
        root.addChild(brassTrim)
        root.addChild(pillar)
        root.addChild(foot)
        return root
    }

    /**
     * Procedural frosty snowball sphere builder (shared fallback / projectile visual).
     */
    fun createSnowballEntity(radiusMeters: Float = 0.028f): Entity {
        val snowMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.92f, 0.96f, 0.99f, 1.0f))
            setEmissiveColor(Color4(0.16f, 0.30f, 0.44f, 1.0f))
            setRoughness(0.48f)
            setMetallic(0.04f)
        }
        return ModelEntity(MeshResource.createSphere(radiusMeters), snowMat).apply {
            setName("procedural_snowball")
        }
    }

    /**
     * Generates a soft radial glow texture for GPU snowfall & firework particles.
     */
    fun createSoftGlowTexture(size: Int = 64): TextureResource {
        val safeSize = size.coerceIn(16, 128)
        val cx = safeSize / 2f
        val cy = safeSize / 2f
        val maxDist = cx
        val bitmap = Bitmap.createBitmap(safeSize, safeSize, Bitmap.Config.ARGB_8888)
        for (y in 0 until safeSize) {
            for (x in 0 until safeSize) {
                val dx = x - cx
                val dy = y - cy
                val normalized = (sqrt(dx * dx + dy * dy) / maxDist).coerceIn(0f, 1f)
                val falloff = (1f - normalized) * (1f - normalized)
                val alpha = (255f * falloff).toInt().coerceIn(0, 255)
                bitmap.setPixel(x, y, AndroidColor.argb(alpha, 255, 255, 255))
            }
        }
        return TextureResource.create(bitmap)
    }
}
