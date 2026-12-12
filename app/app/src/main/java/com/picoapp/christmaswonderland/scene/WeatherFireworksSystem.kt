package com.picoapp.christmaswonderland.scene

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ParticleComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.particle.ParticleBlendingMode
import com.pico.spatial.core.ecs.particle.ParticleColorGradient
import com.pico.spatial.core.ecs.particle.ParticleColorVaryingProperty
import com.pico.spatial.core.ecs.particle.ParticleCurveType
import com.pico.spatial.core.ecs.particle.ParticleEmissionLocation
import com.pico.spatial.core.ecs.particle.ParticleEmitterShape
import com.pico.spatial.core.ecs.particle.ParticleEmitterShapeType
import com.pico.spatial.core.ecs.particle.ParticleFacingMode
import com.pico.spatial.core.ecs.particle.ParticleFloatProperty
import com.pico.spatial.core.ecs.particle.ParticleFloatVaryingProperty
import com.pico.spatial.core.ecs.particle.ParticleIntVaryingProperty
import com.pico.spatial.core.ecs.particle.ParticleMaterialType
import com.pico.spatial.core.ecs.particle.ParticlePropertyType
import com.pico.spatial.core.ecs.particle.ParticleSortOrder
import com.pico.spatial.core.ecs.particle.ParticleSpace
import com.pico.spatial.core.ecs.particle.ParticleType
import com.pico.spatial.core.ecs.particle.ParticleVaryingPropertyType
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.picoapp.christmaswonderland.contract.EnvironmentMode
import com.picoapp.christmaswonderland.contract.SpaceMode
import com.picoapp.christmaswonderland.contract.SpatialConstants
import com.picoapp.christmaswonderland.contract.WeatherTheme
import com.picoapp.christmaswonderland.contract.WonderlandState

/**
 * GPU particle controller for continuous 3D snowfall and refined festive fireworks bursts
 * built on PICO Spatial SDK 6.3.4 [ParticleComponent].
 *
 * Strictly mutates `ParticleComponent.mainSimulation` in place (never constructs
 * `ParticleSimulation` or `ParticleMaterial` directly) and attaches `ParticleComponent` to an
 * entity before mutating runtime properties.
 */
class WeatherFireworksSystem {
    private var glowTexture: TextureResource? = null

    private var snowEntity: Entity? = null
    private var snowParticle: ParticleComponent? = null

    private val fireworkEntities = mutableListOf<Entity>()
    private val fireworkParticles = mutableListOf<ParticleComponent>()

    private var latestState: WonderlandState = WonderlandState()
    private var lastWideCanopy: Boolean = false
    private var currentTheme: WeatherTheme = WeatherTheme.COZY_SNOW

    private var lastFireworkTriggerMs: Long = 0L
    private var lastLightingCeremonyCount: Int = 0
    private var lastGoldenTopperUnlocked: Boolean = false

    private var snowGustRemainingSec: Float = 0f
    private var fireworkActiveRemainingSec: Float = 0f
    private var fireworkEvePulseCooldownSec: Float = 0f

    fun initialize(stageRoot: Entity) {
        val tex = ProceduralChristmasMeshes.createSoftGlowTexture(64).also { it.toGlobal() }
        glowTexture = tex

        val snow = Entity().apply {
            setName("weather_snowfall_emitter")
            components.get<TransformComponent>()?.position = Vector3(0f, 0.54f, 0f)
        }
        stageRoot.addChild(snow)
        val snowPc = ParticleComponent()
        snow.components.set(snowPc)
        configureSnowfall(snowPc, tex, latestState, gustActive = false)
        snowEntity = snow
        snowParticle = snowPc

        // 3 refined Nordic-luxury firework burst emitters around & above the Christmas tree apex
        val burstSpecs = listOf(
            FireworkBurstSpec(
                name = "firework_burst_champagne_gold",
                localPos = Vector3(0.0f, SpatialConstants.TOPPER_SOCKET_Y_M + 0.16f, 0.0f),
                colorA = Color4(0.98f, 0.90f, 0.64f, 1.0f),
                colorB = Color4(0.92f, 0.72f, 0.44f, 1.0f),
            ),
            FireworkBurstSpec(
                name = "firework_burst_aurora_mist",
                localPos = Vector3(-0.18f, SpatialConstants.TOPPER_SOCKET_Y_M + 0.08f, -0.04f),
                colorA = Color4(0.45f, 0.90f, 0.86f, 1.0f),
                colorB = Color4(0.62f, 0.70f, 0.98f, 1.0f),
            ),
            FireworkBurstSpec(
                name = "firework_burst_frost_rose",
                localPos = Vector3(0.18f, SpatialConstants.TOPPER_SOCKET_Y_M + 0.10f, 0.03f),
                colorA = Color4(0.96f, 0.76f, 0.84f, 1.0f),
                colorB = Color4(0.98f, 0.94f, 0.82f, 1.0f),
            ),
        )

        for (spec in burstSpecs) {
            val emitter = Entity().apply {
                setName(spec.name)
                components.get<TransformComponent>()?.position = spec.localPos
            }
            stageRoot.addChild(emitter)
            val pc = ParticleComponent()
            emitter.components.set(pc)
            configureFireworkEmitter(pc, tex, spec.colorA, spec.colorB)
            fireworkEntities += emitter
            fireworkParticles += pc
        }
    }

    /**
     * Synchronizes snowfall volume/tint and triggers fireworks bursts whenever the store records
     * a new firework timestamp, lighting ceremony, or Golden Topper unlock.
     */
    fun syncState(state: WonderlandState) {
        val wideCanopy = isWideSnowCanopy(state)
        val canopyChanged = wideCanopy != lastWideCanopy
        val themeChanged = state.weatherTheme != currentTheme

        latestState = state
        lastWideCanopy = wideCanopy
        currentTheme = state.weatherTheme

        if (canopyChanged || themeChanged) {
            applySnowfallSettings(gustActive = snowGustRemainingSec > 0f)
        }

        val shouldBurstFireworks =
            state.lastFireworkTriggerMs > lastFireworkTriggerMs ||
                state.lightingCeremonyCount > lastLightingCeremonyCount ||
                (state.goldenTopperUnlocked && !lastGoldenTopperUnlocked)

        lastFireworkTriggerMs = state.lastFireworkTriggerMs
        lastLightingCeremonyCount = state.lightingCeremonyCount
        lastGoldenTopperUnlocked = state.goldenTopperUnlocked

        if (shouldBurstFireworks) {
            triggerFireworksBurst()
        }
    }

    /**
     * Intensifies snowfall with a lively vortex gust.
     */
    fun triggerSnowGust(durationSec: Float = 3.2f) {
        val wasActive = snowGustRemainingSec > 0f
        snowGustRemainingSec = durationSec.coerceIn(0.5f, 8.0f)
        if (!wasActive) {
            applySnowfallSettings(gustActive = true)
        }
    }

    /**
     * Fires a refined festive fireworks salvo above the Christmas tree.
     * Total budget across all 3 emitters stays strictly <= 500 particles.
     */
    fun triggerFireworksBurst() {
        fireworkActiveRemainingSec = FIREWORK_BURST_ACTIVE_SEC
        val spreadScale = if (isWideSnowCanopy(latestState)) 1.30f else 1.0f
        for (pc in fireworkParticles) {
            pc.isEmitting = false
            pc.mainSimulation.apply {
                startSpeed = ParticleFloatVaryingProperty(
                    ParticleVaryingPropertyType.RANDOM,
                    0.32f * spreadScale,
                    0.66f * spreadScale,
                )
            }
            pc.isEmitting = true
        }
    }

    /**
     * Per-frame timer tick driven by `SceneEvents.Update` to decay snow gusts, stop finished
     * firework bursts cleanly, and fire gentle starlight sparkles in `FIREWORK_EVE` theme.
     */
    fun tick(deltaSec: Float) {
        val dt = deltaSec.coerceIn(0f, 0.25f)
        if (dt <= 0f) return

        if (snowGustRemainingSec > 0f) {
            snowGustRemainingSec = (snowGustRemainingSec - dt).coerceAtLeast(0f)
            if (snowGustRemainingSec == 0f) {
                applySnowfallSettings(gustActive = false)
            }
        }

        if (fireworkActiveRemainingSec > 0f) {
            fireworkActiveRemainingSec = (fireworkActiveRemainingSec - dt).coerceAtLeast(0f)
            if (fireworkActiveRemainingSec == 0f) {
                for (pc in fireworkParticles) {
                    pc.isEmitting = false
                }
            }
        }

        if (currentTheme == WeatherTheme.FIREWORK_EVE) {
            fireworkEvePulseCooldownSec -= dt
            if (fireworkEvePulseCooldownSec <= 0f) {
                fireworkEvePulseCooldownSec = 8.5f
                triggerFireworksBurst()
            }
        } else {
            fireworkEvePulseCooldownSec = 2.5f
        }
    }

    fun dispose() {
        snowEntity?.destroy(recursively = true)
        snowEntity = null
        snowParticle = null

        fireworkEntities.forEach { it.destroy(recursively = true) }
        fireworkEntities.clear()
        fireworkParticles.clear()

        glowTexture?.close()
        glowTexture = null
    }

    private fun isWideSnowCanopy(state: WonderlandState): Boolean =
        state.environmentMode == EnvironmentMode.VIRTUAL_SANCTUARY ||
            state.spaceMode == SpaceMode.ROOM_SCALE ||
            state.treeScale >= 1.5f

    private fun applySnowfallSettings(gustActive: Boolean) {
        val pc = snowParticle ?: return
        val tex = glowTexture ?: return
        val entity = snowEntity ?: return

        val emitterY = if (isWideSnowCanopy(latestState)) 0.80f else 0.54f
        entity.components.get<TransformComponent>()?.position = Vector3(0f, emitterY, 0f)
        configureSnowfall(pc, tex, latestState, gustActive)
    }

    private fun configureSnowfall(
        pc: ParticleComponent,
        tex: TextureResource,
        state: WonderlandState,
        gustActive: Boolean,
    ) {
        val wide = isWideSnowCanopy(state)
        val budget = SceneMath.snowParticleBudget(state, gustActive)
            .coerceAtMost(SceneMath.MAX_SNOW_PARTICLES_HARD_CAP)

        val emitterBox = if (wide) {
            Vector3(1.15f, 0.16f, 1.15f)
        } else {
            Vector3(0.38f, 0.06f, 0.38f)
        }

        val birthRate = when {
            gustActive && wide -> 90f
            gustActive -> 56f
            wide -> 40f
            else -> 22f
        }

        val (colorA, colorB) = when (state.weatherTheme) {
            WeatherTheme.COZY_SNOW ->
                Color4(0.98f, 0.96f, 0.92f, 0.88f) to Color4(0.88f, 0.93f, 0.98f, 0.80f)

            WeatherTheme.AURORA_NIGHT ->
                Color4(0.80f, 0.96f, 0.98f, 0.88f) to Color4(0.84f, 0.88f, 0.98f, 0.82f)

            WeatherTheme.FIREWORK_EVE ->
                Color4(0.97f, 0.95f, 0.89f, 0.90f) to Color4(0.86f, 0.90f, 0.98f, 0.82f)
        }

        val flakeMinSize = if (wide) 0.0075f else 0.0055f
        val flakeMaxSize = if (wide) 0.0155f else 0.0120f
        val lifeMin = if (wide) 2.6f else 2.0f
        val lifeMax = if (wide) 4.2f else 3.2f

        pc.isEmitting = true
        pc.isLoop = true
        pc.isMainSimulationEnabled = true
        pc.isSubSimulationEnabled = false
        pc.warmupDuration = 1.5f
        pc.emitterShape = ParticleEmitterShape(
            type = ParticleEmitterShapeType.BOX,
            size = emitterBox,
            emissionLocation = ParticleEmissionLocation.VOLUME,
        )
        pc.birthRateFull = ParticleFloatVaryingProperty(
            ParticleVaryingPropertyType.CONSTANT,
            birthRate,
            birthRate,
        )

        pc.mainSimulation.apply {
            maxParticleCount = budget
            simulationSpace = ParticleSpace.LOCAL
            startColor = ParticleColorVaryingProperty(
                ParticleVaryingPropertyType.RANDOM,
                colorA,
                colorB,
            )
            startSize = ParticleFloatVaryingProperty(
                ParticleVaryingPropertyType.RANDOM,
                flakeMinSize,
                flakeMaxSize,
            )
            startSpeed = ParticleFloatVaryingProperty(
                ParticleVaryingPropertyType.RANDOM,
                if (gustActive) 0.06f else 0.018f,
                if (gustActive) 0.14f else 0.045f,
            )
            startRotation = ParticleFloatVaryingProperty(
                ParticleVaryingPropertyType.RANDOM,
                0f,
                360f,
            )
            lifetime = ParticleFloatVaryingProperty(
                ParticleVaryingPropertyType.RANDOM,
                lifeMin,
                lifeMax,
            )
            emitSpreadingAngle = 45f

            isMotionEnabled = true
            acceleration = Vector3(
                x = if (gustActive) 0.08f else 0.0f,
                y = if (gustActive) -0.21f else -0.12f,
                z = 0f,
            )
            drag = ParticleFloatVaryingProperty(
                ParticleVaryingPropertyType.CONSTANT,
                0.38f,
                0.38f,
            )

            isNoiseEnabled = true
            noiseStrength = if (gustActive) 0.15f else 0.055f
            noiseScale = 1.4f
            noiseAnimationSpeed = if (gustActive) 1.4f else 0.45f

            isVortexEnabled = gustActive
            vortexStrength = if (gustActive) 1.5f else 0f
            vortexDirection = Vector3(0f, 1f, 0f)
            vortexInflow = 0.15f

            isColorGradientEnabled = true
            colorGradient = ParticleColorGradient(
                startColor = Color4(1f, 1f, 1f, 0.92f),
                endColor = Color4(1f, 1f, 1f, 0.0f),
            )

            isSizeCurveEnabled = true
            sizeCurveX.apply {
                curveType = ParticleCurveType.LINEAR
                start = 1.0f
                end = 0.45f
            }
            sizeCurveY.apply {
                curveType = ParticleCurveType.LINEAR
                start = 1.0f
                end = 0.45f
            }
            sizeCurveZ.apply {
                curveType = ParticleCurveType.LINEAR
                start = 1.0f
                end = 0.45f
            }

            particleType = ParticleType.BILLBOARD
            facingMode = ParticleFacingMode.CAMERA_POSITION
            sortOrder = ParticleSortOrder.INCREASING_AGE

            material.apply {
                materialType = ParticleMaterialType.DEFAULT_UNLIT
                blendingMode = ParticleBlendingMode.ADDITIVE
                baseColorMap = tex
            }
        }
    }

    private fun configureFireworkEmitter(
        pc: ParticleComponent,
        tex: TextureResource,
        colorA: Color4,
        colorB: Color4,
    ) {
        val perEmitterBudget = (SceneMath.MAX_FIREWORK_PARTICLES_HARD_CAP / 3).coerceAtMost(150)
        val burstMin = SpatialConstants.FIREWORK_BURST_PARTICLES.coerceAtLeast(24)
        val burstMax = (SpatialConstants.FIREWORK_BURST_PARTICLES + 16).coerceAtMost(perEmitterBudget)

        pc.isEmitting = false
        pc.isLoop = false
        pc.isMainSimulationEnabled = true
        pc.isSubSimulationEnabled = false
        pc.emissionDuration = ParticleFloatProperty(ParticlePropertyType.CONSTANT, 0.35f, 0.35f)
        pc.emitterShape = ParticleEmitterShape(
            type = ParticleEmitterShapeType.SPHERE,
            size = Vector3(0.05f, 0.05f, 0.05f),
            emissionLocation = ParticleEmissionLocation.SURFACE,
        )
        pc.birthRateFull = ParticleFloatVaryingProperty(
            ParticleVaryingPropertyType.CONSTANT,
            0f,
            0f,
        )
        pc.mainBurstCount = ParticleIntVaryingProperty(
            ParticleVaryingPropertyType.RANDOM,
            burstMin,
            burstMax,
        )
        pc.mainBurstCycles = 1
        pc.mainBurstStartTime = 0f
        pc.mainBurstTime = 0.25f
        pc.mainBurstInterval = 0.2f
        pc.mainBurstProbability = 1.0f

        pc.mainSimulation.apply {
            maxParticleCount = perEmitterBudget
            simulationSpace = ParticleSpace.LOCAL
            startColor = ParticleColorVaryingProperty(
                ParticleVaryingPropertyType.RANDOM,
                colorA,
                colorB,
            )
            startSize = ParticleFloatVaryingProperty(
                ParticleVaryingPropertyType.RANDOM,
                0.011f,
                0.023f,
            )
            startSpeed = ParticleFloatVaryingProperty(
                ParticleVaryingPropertyType.RANDOM,
                0.34f,
                0.68f,
            )
            startRotation = ParticleFloatVaryingProperty(
                ParticleVaryingPropertyType.RANDOM,
                0f,
                360f,
            )
            lifetime = ParticleFloatVaryingProperty(
                ParticleVaryingPropertyType.RANDOM,
                1.0f,
                1.8f,
            )
            emitSpreadingAngle = 180f

            isMotionEnabled = true
            acceleration = Vector3(0f, -0.45f, 0f)
            drag = ParticleFloatVaryingProperty(
                ParticleVaryingPropertyType.CONSTANT,
                0.85f,
                0.85f,
            )

            isColorGradientEnabled = true
            colorGradient = ParticleColorGradient(
                startColor = Color4(1f, 1f, 1f, 1f),
                endColor = Color4(1f, 1f, 1f, 0f),
            )

            isSizeCurveEnabled = true
            sizeCurveX.apply {
                curveType = ParticleCurveType.LINEAR
                start = 1.10f
                end = 0.08f
            }
            sizeCurveY.apply {
                curveType = ParticleCurveType.LINEAR
                start = 1.10f
                end = 0.08f
            }
            sizeCurveZ.apply {
                curveType = ParticleCurveType.LINEAR
                start = 1.10f
                end = 0.08f
            }

            particleType = ParticleType.BILLBOARD
            facingMode = ParticleFacingMode.CAMERA_POSITION
            sortOrder = ParticleSortOrder.INCREASING_AGE

            material.apply {
                materialType = ParticleMaterialType.DEFAULT_UNLIT
                blendingMode = ParticleBlendingMode.ADDITIVE
                baseColorMap = tex
            }
        }
    }

    private data class FireworkBurstSpec(
        val name: String,
        val localPos: Vector3,
        val colorA: Color4,
        val colorB: Color4,
    )

    private companion object {
        const val FIREWORK_BURST_ACTIVE_SEC: Float = 2.1f
    }
}
