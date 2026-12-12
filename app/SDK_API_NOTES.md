# PICO Spatial SDK 6.3.4 — Verified API Reference (`ChristmasWonderland`)

> **Source of truth**: Verified directly against the scaffolded project (`spatialBom = "6.3.4"`, `agp = "8.13.2"`, `kotlin = "2.1.20"`, `compileSdk/minSdk/targetSdk = 35`) and the official PICO Spatial SDK 6.3 knowledge base at `env\pico-home\6.3\agent-vault\spatial\`.

---

## 1. Project Entry Points & Spatial Container Hosting

- **Application**: `com.picoapp.christmaswonderland.platform.SpatialApplication` calls `launch(::mainApp)` (`com.pico.spatial.ui.foundation.dsl.launch`).
- **LaunchActivity**: `com.picoapp.christmaswonderland.platform.LaunchActivity : SpatialLaunchActivity()`.
- **App DSL (`Main.kt`)**:
  ```kotlin
  fun mainApp(scope: SpatialAppScope) = with(scope) {
      DefaultStage {
          PicoTheme {
              HomeStage()
          }
      }
  }
  ```
- **Stage Manifest Configuration (`AndroidManifest.xml`)**:
  - `pico.spatial.stage.id` = `"YourStage"` (can be updated if desired)
  - `pico.spatial.stage.style` = `"1"` (`StageStyle.Mixed`: 100% VST passthrough + 100% virtual 3D content + real-room IBL; best for BOTH `TABLETOP_MR` and `ROOM_WONDERLAND` passthrough MR without black-background risk from `StageStyle.Full`).
  - Optional: `pico.spatial.stage.upperlimb` = `"1"` (`UpperLimbRenderMode.Visible`) keeps user's real hands/arms visible over virtual objects.
  - Note: `StageStyle` cannot be mutated dynamically on an already-open Stage; scaling our root scene node inside the single `Mixed` `DefaultStage` enables smooth, zero-blink transitions between `TABLETOP_MR` and `ROOM_WONDERLAND`.
- **Gradle Dependency Gotcha**:
  - `app/build.gradle.kts` MUST keep the `configurations.all` exclusion of stock `androidx.compose.ui:ui`, `ui-graphics`, `ui-text`, `androidx.compose.foundation:foundation` because `com.pico.spatial.ui:*` provides spatialized Compose runtime artifacts.
  - All spatial artifacts come from `implementation(platform(libs.spatial.bom))` (`com.pico.spatial:bom:6.3.4`): `spatial-core`, `spatial-ui-platform`, `spatial-ui-foundation`, `spatial-ui-design`, `spatial-ui-sense`, `spatial-ui-tracking`.

---

## 2. `SpatialView` (3D ECS Scene Host + Attached 2D Compose Panels)

Use `SpatialView` (`com.pico.spatial.ui.foundation.content.SpatialView`) for programmable 3D ECS scenes:
```kotlin
@Composable
fun SpatialView(
    modifier: Modifier = Modifier,
    update: ((content: SpatialViewContent, attachments: SpatialViewAttachments) -> Unit)? = null,
    attachments: (AttachmentPanelBuilder.() -> Unit)? = null,
    initial: suspend (content: SpatialViewContent, attachments: SpatialViewAttachments) -> Unit,
)
```
- **Coordinate System**: Right-handed Y-up, meters. `SpatialView` origin `(0, 0, 0)` is at the view's geometric center; negative Z is forward away from the user.
- **Lifecycle**:
  - `initial` runs ONCE as a `suspend` block — load `.glb` models on `Dispatchers.IO`, attach components, and call `content.addEntity(entity)`.
  - `update` runs once after `initial` and on Compose state changes read inside `update`.
  - Entities are NOT automatically destroyed on dispose; call `entity.destroy(recursively = true)` in `DisposableEffect.onDispose` when tearing down.
- **Floating 2D Spatial Panels Mounted in 3D**:
  - Method A (`SpatialView(attachments = { AttachmentPanel(id = "hud") { ... } })`): retrieve via `attachments.entity("hud")` and mount with `parentEntity.addChild(panelEntity)`.
  - Method B (`attachmentPanelComponent(size = panelSize(w.dp, h.dp)) { ... }`): attach via `entity.components.set(panelComp)` and optionally add `LookAtComponent` for billboarding.
  - Do NOT nest a `SpatialView` inside an `AttachmentPanel` or another `SpatialView`.

---

## 3. ECS Entities, Transforms, Model Loading (`.glb` / `.usdz`), and Materials

- **Core Imports**:
  ```kotlin
  import com.pico.spatial.core.ecs.*
  import com.pico.spatial.core.ecs.resource.*
  import com.pico.spatial.core.math.*
  ```
- **Loading `.glb` Models from `app/src/main/assets/`**:
  - Supported formats via `ModelFormat`: `USD`, `GLTF` (`.glb`, `.gltf`), `OBJ`, `STL`, `PLY`, `SPZ`, `FBX`.
  - Verified load paths (always run off main thread via `withContext(Dispatchers.IO)` or `loadSuspend`):
    ```kotlin
    // Option 1: URI string from assets
    val entity = Entity.loadSuspend("asset://models/christmas_tree.glb")
    // Option 2: AssetFileDescriptor / InputStream with explicit ModelFormat.GLTF
    val entity = context.assets.open("models/christmas_tree.glb").use { stream ->
        Entity.loadSuspend(stream, ModelFormat.GLTF)
    }
    ```
  - Cloning an already-loaded prototype entity for repeated ornaments/gifts/snowballs:
    `val instance = prototypeEntity.clone()` (much faster than re-parsing `.glb`).
- **Hierarchy & Transform**:
  - `entity.setName("ornament_slot_0")`, `parent.addChild(child)`, `parent.findEntity("...")`
  - `entity.enabled = true/false`, `entity.destroy(recursively = true)`
  - `TransformComponent` is built-in on every `Entity`:
    ```kotlin
    entity.components.get<TransformComponent>()?.apply {
        position = Vector3(x, y, z)      // or setPosition(Vector3(...))
        eulerAngles = EulerAngles(p, y, r) // degrees, or setQuaternion(Quat(...))
        scale = Vector3(s, s, s)         // or scaleBy(s)
    }
    ```
- **Procedural Primitive Meshes (fallback / snowballs / light beads)**:
  - `MeshResource.generateSphere(...)` / `MeshResource.generateBox(...)` + `PhysicallyBasedMaterial` / `UnlitMaterial` + `ModelEntity(mesh, material)` (or `ModelComponent`).
- **Custom ECS `System` for Smooth 72/90Hz Per-Frame Animation**:
  ```kotlin
  class WonderlandAnimationSystem : System() {
      override fun update(context: SceneUpdateContext) {
          val dt = context.deltaTime // seconds
          val entities = context.scene.queryEntity(
              EntityQueryCondition.hasComponent(MyCustomComponent::class.java)
          )
          // update transforms
      }
  }
  ```
  - Register in `@Composable` via `DisposableEffect(Unit) { registerSystem<WonderlandAnimationSystem>(); onDispose { unregisterSystem<WonderlandAnimationSystem>() } }`.

---

## 4. 3D Interaction & Spatial Gestures (Hand Tracking + Controller Ray + Gaze-Pinch)

Every interactive 3D `Entity` MUST have **both**:
1. **`CollisionComponent`**:
   ```kotlin
   val bounds = entity.getVisualBounds(entity, recursive = true, enabledOnly = true)
   entity.components.set(
       CollisionComponent(
           collisionShape = listOf(ShapeResource.createBox(bounds.size)), // or createSphere(radius)
           physicsMaterial = PhysicsMaterialResource(),
       )
   )
   ```
   *(Or `entity.createCollisionShapes(recursive = true)` for quick automatic colliders.)*
2. **`InteractableComponent`** (and optional `HoverEffectComponent()` for visual hover glow):
   ```kotlin
   entity.components.set(InteractableComponent())
   entity.components.set(HoverEffectComponent())
   ```

- **Capturing Spatial Gestures on `SpatialView`**:
  - Imports: `com.pico.spatial.ui.foundation.gesture.*`, `androidx.compose.ui.input.pointer.pointerInput`
  - **CRITICAL RULE**: `detectSpatialTapGesture`, `detectSpatialDragGesture`, `detectSpatialRotateGesture`, and `detectSpatialScaleGesture` are **mutually exclusive inside one `pointerInput` block**. Chain SEPARATE `.pointerInput(Unit) { ... }` modifiers for each gesture type!
  ```kotlin
  val context = LocalContext.current
  val converter = LocalPhysicalLengthConverter.current
  val density = LocalDensity.current

  SpatialView(
      modifier = Modifier
          .fillMaxSize()
          .pointerInput(Unit) {
              detectSpatialTapGesture(context, TargetEntity.any()) { tap: SpatialTapValue ->
                  val hit: Entity? = tap.targetEntity
                  // tap.position (Offset3D in px), tap.interactionKind
              }
          }
          .pointerInput(Unit) {
              detectSpatialDragGesture(context, TargetEntity.any { it.getName().startsWith("drag_") }) { drag: SpatialDragValue ->
                  // drag.dragAmount (Offset3D in px -> convertPxToMeter(..., density, converter))
                  // drag.inputDevicePose, drag.targetEntity
              }
          }
  ) { content, attachments -> ... }
  ```
- **Direct Hand / Controller Tracking (Optional advanced mode)**:
  - `com.pico.spatial.tracking.hand.HandTrackingProvider` (`HandPose`, `HandPinch`, `PinchPose`, `AimPose`)
  - `com.pico.spatial.tracking.controller.ControllerTrackingProvider` (`ControllerPose`, `ControllerAction`)
  - `com.pico.spatial.sense.plane.PlaneTrackingManager` (`PlaneAnchor`, `PlaneOrientation`)

---

## 5. Spatial Audio (`ObjectAudioComponent` & `ChannelAudioComponent`)

- **Rules**:
  - Attach ONE audio component (`ObjectAudioComponent`, `AmbientAudioComponent`, or `ChannelAudioComponent`) BEFORE calling `entity.prepareAudio(...)` or `entity.playAudio(...)`. Never attach two audio components to the same `Entity`.
  - **`ObjectAudioComponent`**: Full 3D HRTF point-source audio with distance attenuation (`DistanceAttenuationMode.INVERSE_SQUARED` or `FIXED`). **Requires MONO `.wav` files** (multichannel is downmixed).
  - **`ChannelAudioComponent`** (or **`AmbientAudioComponent`**): Use for stereo BGM (`bgm_musicbox.wav`).
  - **Instance Limit**: Max **40** active `AudioPlayerController` instances for Object/Ambient audio per app — reuse controllers per entity/pool and release when unused!
- **Verified Snippet**:
  ```kotlin
  val sfx = AudioResource.load(
      name = "sfx_bell_1",
      path = "asset://audio/sfx_bell_1.wav",
      loadType = LoadType.FROM_ASSETS,
  )
  entity.components.set(
      ObjectAudioComponent(
          volume = 1.0f,
          directivity = Directivity(pattern = 0.0f, sharpness = 0.0f), // omnidirectional
          distanceAttenuationMode = DistanceAttenuationMode.INVERSE_SQUARED,
          reverbVolume = 0.4f,
      )
  )
  val controller: AudioPlayerController = entity.prepareAudio(sfx)
  controller.play() // also pause(), stop(), setLoop(true), setVolume(0.8f)
  ```

---

## 6. Lighting & GPU Particles

- **Point Light (`PointLightComponent`)** — ideal for warm Christmas tree glow & lantern accents:
  ```kotlin
  val lightEntity = Entity().apply {
      components.get<TransformComponent>()?.position = Vector3(0f, 0.35f, 0f)
      components.set(
          PointLightComponent(
              color = Color4(1f, 0.85f, 0.55f, 1f),
              intensity = 1200f,       // lumens
              attenuationRadius = 2.5f // meters
          )
      )
  }
  ```
- **GPU Particles (`ParticleComponent`)** — native snowfall & firework bursts:
  - Configure `particleComponent.mainSimulation` (and `subSimulation` for firework burst `SubparticleSpawnMode.ON_DEATH`).
  - Do NOT instantiate `ParticleSimulation` or `ParticleMaterial` directly; mutate `mainSimulation.apply { ... }` in place.
  - Set `isEmitting = true`, `isLoop = true/false`, `emitterShape = ParticleEmitterShape(...)`, `birthRateFull = ParticleFloatVaryingProperty(...)`, `mainSimulation.material.blendingMode = ParticleBlendingMode.ADDITIVE`.

---

## 7. Jetpack Compose Spatial UI (`com.pico.spatial.ui.design` & `foundation`)

- Theme wrapper: `PicoTheme { ... }`
- Frosted glass panels: `Modifier.clip(RoundedCornerShape(24.dp)).backgroundMaterial(Material.Regular)` (`com.pico.spatial.ui.foundation.material.backgroundMaterial`, `com.pico.spatial.ui.platform.Material`).
- Verified PICO Design System components (`com.pico.spatial.ui.design.*`):
  - `Text`, `Button`, `IconButton`, `ToggleButton`, `Chip`, `Switch`, `Slider`, `SegmentControl`, `CircularProgressIndicator`, `LinearProgressIndicator`, `TitleBar`.
- Spatial UI modifiers: `Modifier.zOffset { ... }`, `Modifier.rotate3D { ... }`, `Modifier.hoverEffect(...)`.
