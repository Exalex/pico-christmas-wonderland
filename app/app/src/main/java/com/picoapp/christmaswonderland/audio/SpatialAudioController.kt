package com.picoapp.christmaswonderland.audio

import android.os.SystemClock
import android.util.Log
import com.pico.spatial.core.ecs.ChannelAudioComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.ObjectAudioComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.audio.AudioInterpolatorType
import com.pico.spatial.core.ecs.audio.AudioPlayerController
import com.pico.spatial.core.ecs.audio.Directivity
import com.pico.spatial.core.ecs.audio.DistanceAttenuationMode
import com.pico.spatial.core.ecs.resource.AudioResource
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.container.SpatialViewContent
import com.picoapp.christmaswonderland.contract.AssetManifest
import com.picoapp.christmaswonderland.contract.AudioCue
import com.picoapp.christmaswonderland.contract.SpatialConstants
import com.picoapp.christmaswonderland.contract.Vec3
import com.picoapp.christmaswonderland.contract.WonderlandState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Spatial audio controller for SnowGlobe Room MR (`ChristmasWonderland`) on PICO Spatial SDK 6.3.4.
 *
 * Architecture & SDK compliance:
 * - Stereo BGM (`bgm_musicbox.wav`) runs on a single long-lived [ChannelAudioComponent] entity
 *   with looping enabled (`setLoop(true)`).
 * - All 9 mono SFX run on pre-loaded, bounded [ObjectAudioComponent] emitter pools (3D HRTF with
 *   [DistanceAttenuationMode.INVERSE_SQUARED]).
 * - Strictly respects the PICO Spatial SDK 40-instance [AudioPlayerController] cap:
 *   1 BGM + 19 pooled SFX controllers = 20 total active controllers maximum, zero per-event allocations.
 * - Includes a short per-asset retrigger guard (35 ms) to prevent native AudioTrack lifecycle spikes
 *   on rapid taps/throws (per SDK PERF-K080 guidance).
 */
class SpatialAudioController {

    private data class PooledEmitter(
        val entity: Entity,
        val controller: AudioPlayerController,
    )

    private data class EmitterPool(
        val emitters: List<PooledEmitter>,
        var cursor: Int = 0,
        var lastPlayedMs: Long = 0L,
    )

    private var audioRoot: Entity? = null
    private var bgmEntity: Entity? = null
    private var bgmController: AudioPlayerController? = null

    private val loadedResources = LinkedHashMap<String, AudioResource>()
    private val sfxPools = LinkedHashMap<String, EmitterPool>()

    private var initialized: Boolean = false
    private var released: Boolean = false

    private var muted: Boolean = false
    private var bgmEnabled: Boolean = true
    private var sfxEnabled: Boolean = true
    private var bgmStarted: Boolean = false

    private var lastHandledCueSeqId: Long = -1L

    /**
     * Convenience initializer attaching the spatial audio root directly into a [SpatialViewContent].
     */
    suspend fun initialize(content: SpatialViewContent) {
        initialize(attachRoot = { root -> content.addEntity(root) })
    }

    /**
     * Convenience initializer attaching the spatial audio root as a child of [parentEntity].
     */
    suspend fun initialize(parentEntity: Entity) {
        initialize(attachRoot = { root -> parentEntity.addChild(root) })
    }

    /**
     * Pre-loads all 10 WAV [AudioResource]s on [Dispatchers.IO] and prepares bounded
     * [ChannelAudioComponent] / [ObjectAudioComponent] controllers on [Dispatchers.Main].
     */
    suspend fun initialize(attachRoot: (Entity) -> Unit) {
        if (initialized || released) return

        // 1. Load all 11 audio assets off the UI thread.
        val resourcesByKey = withContext(Dispatchers.IO) {
            val map = LinkedHashMap<String, AudioResource>(AssetManifest.Audio.ALL.size)
            for (relativePath in AssetManifest.Audio.ALL) {
                val uri = AssetManifest.toAssetUri(relativePath)
                val resName = relativePath.substringAfterLast('/').substringBeforeLast('.')
                runCatching {
                    AudioResource.load(
                        name = resName,
                        path = uri,
                        loadType = LoadType.FROM_ASSETS,
                    )
                }.onSuccess { resource ->
                    if (resource.valid) {
                        map[relativePath] = resource
                    } else {
                        Log.w(TAG, "AudioResource invalid after load: $uri")
                    }
                }.onFailure { err ->
                    Log.e(TAG, "Failed to load AudioResource: $uri", err)
                }
            }
            map
        }

        // 2. Build ECS entities and prepare bounded controllers on MainThread.
        withContext(Dispatchers.Main) {
            if (released) {
                resourcesByKey.values.forEach { runCatching { it.close() } }
                return@withContext
            }

            loadedResources.putAll(resourcesByKey)

            val root = Entity().apply {
                setName("spatial_audio_root")
            }
            audioRoot = root
            attachRoot(root)

            // Prepare dedicated stereo looping BGM entity (1 controller).
            loadedResources[AssetManifest.Audio.BGM_MUSICBOX]?.let { bgmRes ->
                val entity = Entity().apply {
                    setName("audio_bgm_musicbox")
                    components.set(ChannelAudioComponent(volume = BGM_DEFAULT_VOLUME))
                }
                root.addChild(entity)
                val ctrl = entity.prepareAudio(bgmRes)
                if (ctrl.valid) {
                    ctrl.setLoop(true)
                    ctrl.setVolume(if (muted || !bgmEnabled) 0f else BGM_DEFAULT_VOLUME)
                    bgmEntity = entity
                    bgmController = ctrl
                } else {
                    Log.w(TAG, "Failed to prepare BGM AudioPlayerController")
                }
            }

            // Prepare pooled 3D HRTF ObjectAudioComponent emitters for all 10 mono SFX.
            var totalControllers = if (bgmController != null) 1 else 0
            for (relativePath in AssetManifest.Audio.ALL) {
                if (relativePath == AssetManifest.Audio.BGM_MUSICBOX) continue
                val res = loadedResources[relativePath] ?: continue
                val poolSize = poolSizeForAsset(relativePath)
                val emitters = ArrayList<PooledEmitter>(poolSize)
                val baseName = relativePath.substringAfterLast('/').substringBeforeLast('.')
                val isUiSound = relativePath == AssetManifest.Audio.SFX_UI_CLICK

                for (slot in 0 until poolSize) {
                    if (totalControllers >= MAX_CONTROLLER_BUDGET) {
                        Log.w(TAG, "Reached safe controller budget ($MAX_CONTROLLER_BUDGET); skipping extra pool slot for $baseName")
                        break
                    }
                    val emitterEntity = Entity().apply {
                        setName("audio_sfx_${baseName}_$slot")
                        components.get<TransformComponent>()?.position = DEFAULT_STAGE_CENTER
                        components.set(
                            ObjectAudioComponent(
                                volume = volumeForAsset(relativePath),
                                directivity = Directivity(pattern = 0.0f, sharpness = 0.0f),
                                distanceAttenuationMode = if (isUiSound) {
                                    DistanceAttenuationMode.FIXED
                                } else {
                                    DistanceAttenuationMode.INVERSE_SQUARED
                                },
                                reverbVolume = if (isUiSound) 0.15f else 0.42f,
                                soundRadiusLevel = 0.15f,
                            )
                        )
                    }
                    root.addChild(emitterEntity)
                    val ctrl = emitterEntity.prepareAudio(res)
                    if (ctrl.valid) {
                        ctrl.setLoop(false)
                        ctrl.setVolume(if (muted || !sfxEnabled) 0f else volumeForAsset(relativePath))
                        emitters.add(PooledEmitter(emitterEntity, ctrl))
                        totalControllers++
                    } else {
                        Log.w(TAG, "Failed to prepare SFX AudioPlayerController for $baseName[$slot]")
                    }
                }
                if (emitters.isNotEmpty()) {
                    sfxPools[relativePath] = EmitterPool(emitters)
                }
            }

            initialized = true
            Log.i(TAG, "SpatialAudioController ready: ${loadedResources.size} resources, $totalControllers/$MAX_CONTROLLER_BUDGET pooled controllers.")

            if (bgmStarted && bgmEnabled && !muted) {
                startBgmInternal()
            }
        }
    }

    /**
     * Synchronizes mute flags and consumes new one-shot [AudioCue]s from [WonderlandState].
     * Safe to invoke from `SpatialView(update = ...)` or a state collector on the Main thread.
     */
    fun syncState(state: WonderlandState) {
        setBgmEnabled(state.bgmEnabled)
        setSfxEnabled(state.sfxEnabled)

        val cue = state.lastAudioEvent ?: return
        if (cue.sequenceId > lastHandledCueSeqId) {
            lastHandledCueSeqId = cue.sequenceId
            playSfx(cue.assetPath, cue.worldPosition)
        }
    }

    /**
     * Starts (or resumes) looping stereo music-box BGM.
     */
    fun startBgm() {
        bgmStarted = true
        if (!initialized || released) return
        if (muted || !bgmEnabled) return
        startBgmInternal()
    }

    /**
     * Master mute switch affecting both BGM and all 3D spatial SFX.
     */
    fun setMuted(isMuted: Boolean) {
        if (muted == isMuted) return
        muted = isMuted
        applyVolumeState()
    }

    /**
     * Independent BGM toggle aligned with [WonderlandState.bgmEnabled].
     */
    fun setBgmEnabled(enabled: Boolean) {
        if (bgmEnabled == enabled) return
        bgmEnabled = enabled
        applyVolumeState()
    }

    /**
     * Independent SFX toggle aligned with [WonderlandState.sfxEnabled].
     */
    fun setSfxEnabled(enabled: Boolean) {
        if (sfxEnabled == enabled) return
        sfxEnabled = enabled
        applyVolumeState()
    }

    /**
     * Plays one of the 3 harmonious pentatonic sleigh-bell chimes (`sfx_bell_1..3`) at [worldPos].
     */
    fun playBell(slotIndex: Int, worldPos: Vector3? = null) {
        val bellPath = AssetManifest.bellSfxForSlot(slotIndex)
        playSfx(bellPath, worldPos ?: slotWorldFallback(slotIndex))
    }

    /**
     * Overload accepting pure-JVM [Vec3] from the frozen contract package.
     */
    fun playBell(slotIndex: Int, worldPos: Vec3?) {
        playBell(slotIndex, worldPos?.toSdkVector3())
    }

    /**
     * Plays the magical ~2.55s rising harp/chime lighting ceremony cue at the Christmas tree center.
     */
    fun playLightingCeremony(worldPos: Vector3? = null) {
        playSfx(
            assetPath = AssetManifest.Audio.SFX_LIGHTING_CEREMONY,
            worldPos = worldPos ?: DEFAULT_TREE_CENTER,
        )
    }

    /**
     * Overload accepting pure-JVM [Vec3].
     */
    fun playLightingCeremony(worldPos: Vec3?) {
        playLightingCeremony(worldPos?.toSdkVector3())
    }

    /**
     * Plays the tactile powdery snow-packing crunch (`sfx_snow_pack.wav`) at [worldPos].
     */
    fun playSnowPack(worldPos: Vector3? = null) {
        playSfx(
            assetPath = AssetManifest.Audio.SFX_SNOW_PACK,
            worldPos = worldPos ?: DEFAULT_STAGE_CENTER,
        )
    }

    /**
     * Overload accepting pure-JVM [Vec3].
     */
    fun playSnowPack(worldPos: Vec3?) {
        playSnowPack(worldPos?.toSdkVector3())
    }

    /**
     * Plays any pre-loaded mono spatial SFX (by relative [AssetManifest.Audio] path or `asset://` URI)
     * positioned at [worldPos]. Uses round-robin pooled emitters with zero runtime allocations.
     */
    fun playSfx(assetPath: String, worldPos: Vector3? = null) {
        if (!initialized || released || muted || !sfxEnabled) return

        val key = normalizeAssetKey(assetPath)
        val pool = sfxPools[key]
        if (pool == null) {
            Log.w(TAG, "No pooled emitter registered for SFX: $assetPath (normalized=$key)")
            return
        }

        val nowMs = SystemClock.elapsedRealtime()
        if (nowMs - pool.lastPlayedMs < MIN_RETRIGGER_INTERVAL_MS) {
            return
        }
        pool.lastPlayedMs = nowMs

        // Prefer an idle emitter first; fall back to round-robin voice stealing.
        val chosen = pool.emitters.firstOrNull { it.controller.valid && !it.controller.isPlaying() }
            ?: pool.emitters[pool.cursor % pool.emitters.size].also {
                pool.cursor = (pool.cursor + 1) % pool.emitters.size
            }

        val targetPos = worldPos ?: DEFAULT_STAGE_CENTER
        chosen.entity.components.get<TransformComponent>()?.position = targetPos

        val ctrl = chosen.controller
        if (!ctrl.valid) return

        val vol = volumeForAsset(key)
        runCatching {
            if (ctrl.isPlaying()) {
                ctrl.stop()
            }
            ctrl.setVolume(vol)
            ctrl.seekTo(0L)
            ctrl.play()
        }.onFailure { err ->
            Log.w(TAG, "Error playing spatial SFX $key", err)
        }
    }

    /**
     * Overload accepting pure-JVM [Vec3] from [AudioCue.worldPosition].
     */
    fun playSfx(assetPath: String, worldPos: Vec3?) {
        playSfx(assetPath, worldPos?.toSdkVector3())
    }

    /**
     * Stops all playback, closes every [AudioPlayerController] & [AudioResource], and destroys ECS entities.
     */
    fun release() {
        if (released) return
        released = true
        initialized = false

        bgmController?.let { ctrl ->
            runCatching {
                if (ctrl.valid && ctrl.isPlaying()) ctrl.stop()
                ctrl.close()
            }
        }
        bgmController = null
        bgmEntity = null

        sfxPools.values.forEach { pool ->
            pool.emitters.forEach { emitter ->
                runCatching {
                    if (emitter.controller.valid && emitter.controller.isPlaying()) {
                        emitter.controller.stop()
                    }
                    emitter.controller.close()
                }
            }
        }
        sfxPools.clear()

        loadedResources.values.forEach { res ->
            runCatching { res.close() }
        }
        loadedResources.clear()

        audioRoot?.let { root ->
            runCatching {
                if (root.valid) root.destroy(recursively = true)
            }
        }
        audioRoot = null
    }

    private fun startBgmInternal() {
        val ctrl = bgmController ?: return
        if (!ctrl.valid) return
        runCatching {
            ctrl.setLoop(true)
            ctrl.setVolume(BGM_DEFAULT_VOLUME)
            if (!ctrl.isPlaying()) {
                ctrl.play()
            }
        }.onFailure { err ->
            Log.w(TAG, "Failed to start BGM", err)
        }
    }

    private fun applyVolumeState() {
        if (!initialized || released) return

        val bgmActive = !muted && bgmEnabled
        bgmController?.let { ctrl ->
            if (ctrl.valid) {
                runCatching {
                    if (bgmActive) {
                        if (bgmStarted && !ctrl.isPlaying()) {
                            ctrl.play()
                        }
                        ctrl.fade(BGM_DEFAULT_VOLUME, FADE_MS, AudioInterpolatorType.CUBIC)
                    } else {
                        ctrl.fade(0f, FADE_MS, AudioInterpolatorType.CUBIC)
                        if (ctrl.isPlaying()) {
                            ctrl.pause()
                        }
                    }
                }
            }
        }

        val sfxActive = !muted && sfxEnabled
        sfxPools.forEach { (key, pool) ->
            val vol = if (sfxActive) volumeForAsset(key) else 0f
            pool.emitters.forEach { emitter ->
                if (emitter.controller.valid) {
                    runCatching {
                        emitter.controller.setVolume(vol)
                        if (!sfxActive && emitter.controller.isPlaying()) {
                            emitter.controller.stop()
                        }
                    }
                }
            }
        }
    }

    private fun normalizeAssetKey(assetPath: String): String =
        assetPath.removePrefix(AssetManifest.ASSET_URI_PREFIX)

    private fun poolSizeForAsset(relativePath: String): Int = when (relativePath) {
        AssetManifest.Audio.SFX_LIGHTING_CEREMONY -> 1
        AssetManifest.Audio.SFX_SNOWBALL_THROW,
        AssetManifest.Audio.SFX_SNOW_IMP_HIT,
        AssetManifest.Audio.SFX_FIREWORK_BURST,
        AssetManifest.Audio.SFX_BELL_1,
        AssetManifest.Audio.SFX_BELL_2,
        AssetManifest.Audio.SFX_BELL_3,
        AssetManifest.Audio.SFX_GIFT_CATCH,
        AssetManifest.Audio.SFX_UI_CLICK,
        AssetManifest.Audio.SFX_SNOW_PACK -> 2
        else -> 1
    }

    private fun volumeForAsset(relativePath: String): Float = when (relativePath) {
        AssetManifest.Audio.SFX_UI_CLICK -> 0.55f
        AssetManifest.Audio.SFX_SNOWBALL_THROW -> 0.78f
        AssetManifest.Audio.SFX_SNOW_PACK -> 0.84f
        AssetManifest.Audio.SFX_LIGHTING_CEREMONY -> 0.95f
        AssetManifest.Audio.SFX_FIREWORK_BURST -> 0.92f
        else -> 0.88f
    }

    private fun slotWorldFallback(slotIndex: Int): Vector3 {
        val slots = SpatialConstants.ORNAMENT_SLOTS
        val safe = ((slotIndex % slots.size) + slots.size) % slots.size
        val local = slots[safe]
        val anchor = SpatialConstants.TABLETOP_ANCHOR_OFFSET
        return Vector3(
            anchor.x + local.x,
            anchor.y + SpatialConstants.SNOW_GLOBE_BASE_TOP_Y_M + local.y,
            anchor.z + local.z,
        )
    }

    private fun Vec3.toSdkVector3(): Vector3 = Vector3(x, y, z)

    companion object {
        private const val TAG = "SpatialAudioController"

        // Hard SDK limit is 40 active Object/Ambient controllers; reserve plenty of headroom.
        const val MAX_CONTROLLER_BUDGET: Int = 24

        private const val BGM_DEFAULT_VOLUME: Float = 0.52f
        private const val FADE_MS: Long = 240L
        private const val MIN_RETRIGGER_INTERVAL_MS: Long = 35L

        private val DEFAULT_STAGE_CENTER = Vector3(
            SpatialConstants.TABLETOP_ANCHOR_OFFSET.x,
            SpatialConstants.TABLETOP_ANCHOR_OFFSET.y + 0.25f,
            SpatialConstants.TABLETOP_ANCHOR_OFFSET.z,
        )

        private val DEFAULT_TREE_CENTER = Vector3(
            SpatialConstants.TABLETOP_ANCHOR_OFFSET.x,
            SpatialConstants.TABLETOP_ANCHOR_OFFSET.y + SpatialConstants.SNOW_GLOBE_BASE_TOP_Y_M + 0.26f,
            SpatialConstants.TABLETOP_ANCHOR_OFFSET.z,
        )
    }
}
