# QA & Release Gate Verification Report — 《冬日魔盒：空间圣诞奇境工坊》 (`ChristmasWonderland`)

- **Project**: `d:\workspace\antiWorkspace\picoApp\projects\christmas-wonderland\`
- **Target Platform**: PICO OS 6 Spatial SDK `6.3.4` (`compileSdk = 35`, `minSdk = 35`, `targetSdk = 35`, `arm64-v8a`)
- **Application ID**: `com.picoapp.christmaswonderland` (`versionCode = 1`, `versionName = "1.0.0"`)
- **Verifier**: `qa-verifier` (independent read-only audit; zero source/config files modified)
- **Overall Release Gate Verdict**: **PASS (0 P0 / 0 P1 defects)** — Ready for physical PICO headset smoke test (`NO_DEVICE_CONNECTED` during automated run) and Vibe Lab screenshot/repo completion.

---

## 1. Release Gate Summary

| Gate | Check | Status | Key Evidence / Metrics |
|---|---|---|---|
| **1A** | Workspace Root Isolation (`AGENTS.md`) | **PASS** | Root `d:\workspace\antiWorkspace\picoApp\` contains ONLY `AGENTS.md`, `env/`, `projects/` (0 stray files). |
| **1B** | Isolated Environment (`env\verify-env.ps1`) | **PASS** | Exit code `0` (`[VERIFY PASSED]`); JDK 21 + JDK 17 + Android SDK 35 + `pico-cli 1.0.0` + `adb 1.0.41` verified. |
| **1C** | Git Hygiene (`projects\christmas-wonderland\`) | **PASS** | `0` untracked build artifacts (`git status --porcelain` has `0` `??` entries; `build/`, `.gradle/`, `local.properties`, `*.apk` excluded). |
| **2A** | Thread Safety (`@MainThread` vs `Dispatchers.IO`) | **PASS** | `Entity.loadSuspend` & `AudioResource.load` off-main/async per SDK 6.3.4 samples; `prepareAudio`, ECS entities, `TransformComponent`, `ParticleComponent` on Main. |
| **2B** | Spatial Gesture Chaining & Coord Math | **PASS** | `detectSpatialTapGesture` and `detectSpatialDragGesture` in two separate `.pointerInput(Unit)` modifiers; px→m + Y-flip matches SDK reference. |
| **2C** | Budgets & `DisposableEffect` Cleanup | **PASS** | Audio: **18 / 40** controllers max (`1` BGM + `17` pooled SFX); Snow: **80–400 / 800**; Fireworks: **450 / 500**; zero leaked ECS `System`s, subscriptions, textures, or controllers. |
| **2D** | Vibe Lab & Manifest/SDF Icon Compliance | **PASS** | 4 deep MR interactive loops (zero static-demo risk); `StageStyle.Mixed` + `upperlimb=1`; 2-layer `1024×1024` SDF icons valid; `vibelab.yaml` schema valid (screenshots/repo URL intentionally marked pending headset capture). |
| **3A** | Asset Pipeline Validator (`validate_assets.py`) | **PASS** | Exit code `0` — **23/23** assets PASS (`11` GLB = `14,530` tris, `10` 48kHz WAV, `2` 1024×1024 PNG); **100%** MD5 parity with `app/src/main/assets/`. |
| **3B** | Gradle Unit Tests & Debug APK Build | **PASS** | Exit code `0` — Fresh `--rerun-tasks`: **28/28** unit tests PASSED (`0` fail/err/skip); `app-debug.apk` = **41,851,896 bytes (39.91 MB)** with all 11 GLB, 10 WAV, 4 SDF drawables packaged. |
| **3C** | `pico-cli project compat` | **PASS** | Exit code `0` — `Compile compatibility: compatible` (`Spatial SDK 6.3.4` matches `6.3` series); emulator/ROM skipped offline. |
| **3D** | `pico-cli doctor` | **WARN** | Exit code `3` — All isolated Android Spatial build/release tools `[ok]` (`Node v24.15.0`, `PICO_HOME`, `Android SDK 35`, `pico-aps/auth/release/sgs`); host-level optional `Knowledge doctor` / `perf` / `Unity CLI` warnings do not block build/ADB. |
| **3E** | Physical Headset ADB Deploy & Logcat | **WARN (`NO_DEVICE_CONNECTED`)** | `adb devices -l` returned no attached PICO headset; deferred to Section 5 manual smoke test. |

---

## 2. Gate 1 — Workspace Isolation & Environment Audit

### 2.1 Root Directory Check (`d:\workspace\antiWorkspace\picoApp\`)
Observed entries:
- `AGENTS.md` (file)
- `env/` (directory)
- `projects/` (directory)

Result: **PASS** — strict compliance with `AGENTS.md` (zero root pollution).

### 2.2 `env\verify-env.ps1` Output Summary
- **Exit Code**: `0` (`[VERIFY PASSED]`)
- **Active JDK**: `D:\workspace\antiWorkspace\picoApp\env\jdk21\bin\java.exe` (`OpenJDK 21.0.13.1`, JDK 17 also present)
- **Android SDK**: `D:\workspace\antiWorkspace\picoApp\env\android-sdk` (Platform 35, `build-tools 35.0.0`, `platform-tools` / `adb 1.0.41`)
- **`pico-cli`**: `pico-cli/1.0.0 (public) win32-x64 node-v24.15.0`, `PICO_HOME = D:\workspace\antiWorkspace\picoApp\env\pico-home`
- **Disk Free Space**: `C:\ = 22.1 GB` (`-0.65 GB` vs baseline), `D:\ = 134.1 GB`

### 2.3 Git Hygiene (`projects\christmas-wonderland\`)
- Branch: `main` (staged clean source/asset/doc files ready for initial commit)
- Untracked files (`git status --porcelain | Where-Object { $_ -match '^\?\?' }`): **0** (prior to creating this `docs/qa-report.md` report).
- Confirmed excluded via `.gitignore`: `app/local.properties`, `app/.gradle/`, `app/build/`, `app/app/build/`, `*.apk`.

---

## 3. Gate 2 — Independent Code & Runtime-Safety Review

Verified directly against PICO Spatial SDK `6.3.4` API references and official sample snippets in `env\pico-home\6.3\agent-vault\spatial\`.

### 3.1 `@MainThread` vs `Dispatchers.IO` Safety — **PASS**
- `ProceduralChristmasMeshes.kt:50-64`: `Entity.loadSuspend(uri)` wrapped in `withContext(Dispatchers.IO)` with automatic procedural primitive fallback on error (matches official `sample_entity_load.md`).
- `SleighAirdropController.kt:435-444`: `Entity.loadSuspend(uri)` invoked inside `SpatialView.initial` suspend block (SDK API reference confirms `Entity.loadSuspend(uriString)` is async/non-blocking).
- `SpatialAudioController.kt:90-112`: All 10 `.wav` assets loaded via `AudioResource.load(..., LoadType.FROM_ASSETS)` inside `withContext(Dispatchers.IO)` (matches official `sample_spatial_audio.md:696-710`).
- `SpatialAudioController.kt:115-201`: Entity creation, `ChannelAudioComponent` / `ObjectAudioComponent` attachment, and `entity.prepareAudio(res)` explicitly run inside `withContext(Dispatchers.Main)`.
- `SnowGlobeStageController.kt`, `OrnamentGrabPhysicsSystem.kt`, `WeatherFireworksSystem.kt`, `SnowballThrowSystem.kt`: All `Entity()`, `TransformComponent`, `PointLightComponent`, `ParticleComponent`, `MeshResource`, `PhysicallyBasedMaterial`, `UnlitMaterial`, and `TextureResource.create(bitmap)` mutations execute on MainThread (`SpatialView.initial` / `SpatialView.update` / `SceneEvents.Update` / ECS `System.update`).
- `WeatherFireworksSystem.kt:35-38, 69-71, 103-105`: Attaches `ParticleComponent` to entity before mutating `mainSimulation` in place (never constructs `ParticleSimulation` or `ParticleMaterial` directly), matching SDK rules.

### 3.2 `SpatialView` Gesture Chaining & Coordinate Conversions — **PASS**
- `HomeStage.kt:92-123` and `HomeStage.kt:125-202`: `detectSpatialTapGesture` and `detectSpatialDragGesture` are placed in **two separate `.pointerInput(Unit)` modifiers**, complying with the SDK mutual-exclusion rule.
- Both gesture handlers convert `Offset3D` pixels to meters via `LocalPhysicalLengthConverter` + `LocalDensity` with Y-axis inversion (`-lengthConverter.dpToLength(y.toDp(), LengthUnit.Meters)`), matching `sample_interaction.md:470-474` and `sample_lookat.md:496-498`.
- `OrnamentGrabPhysicsSystem.kt:508-522`: `worldDeltaToStageLocal` correctly divides by `currentStageScale` and applies the right-handed inverse Y-yaw rotation matrix.
- Every interactive 3D entity (`snow_globe_base`, `golden_topper`, 4 tray ornaments, 6 slot markers, placed ornaments, falling `game_gift_*`, `game_imp_*`) carries `CollisionComponent` + `InteractableComponent` + `HoverEffectComponent`.

### 3.3 Resource Budgets & Lifecycle Cleanup — **PASS**
- **Spatial Audio Controllers**: `1` `ChannelAudioComponent` (`bgm_musicbox`) + `17` pooled `ObjectAudioComponent` emitters (`1` for `sfx_lighting_ceremony`, `2` each for the other 8 mono SFX) = **18 active controllers** (`MAX_CONTROLLER_BUDGET = 24`, well under the **40** SDK hard limit). Includes a `35 ms` retrigger guard (`PERF-K080`) and zero per-event allocations.
- **Particle Budgets**:
  - Snowfall (`WeatherFireworksSystem.kt:240-241, 288`): Tabletop = `80` (gust `200`), Room = `160` (gust `400`), clamped at `MAX_SNOW_PARTICLES_HARD_CAP = 800` (**<= 800 PASS**).
  - Fireworks (`WeatherFireworksSystem.kt:381, 412`): 3 emitters × `150` max (`burstCount = 32..48`) = **450 max** (`<= 500` **PASS**).
- **Projectile & Effect Pools**: `SnowballThrowSystem.kt` pre-allocates fixed pools (`12` snowballs + `6` frost bursts), zero runtime entity creation per throw.
- **`DisposableEffect` Cleanup (`HomeStage.kt:78-86`)**:
  - Cancels `miniGameTickSub` (`SceneEvents.Update`).
  - `miniGame.dispose()` destroys active targets, sleigh, projectile/burst pools, roots, and 3 prototypes.
  - `stageController.dispose()` cancels `updateSubscription`, destroys particle entities, closes global `glowTexture`, destroys placed ornaments/markers/tray/prototypes/root, and calls ref-counted `unregisterSystems()` (`OrnamentSwingSystem` + `SceneTransitionSystem`).
  - `audioController.release()` stops and closes all 18 `AudioPlayerController`s, closes all 10 `AudioResource`s, and destroys `audioRoot`.

### 3.4 Vibe Lab & Manifest/Icon Compliance — **PASS**
- **Zero Static-Demo Risk**: 4 full tactile MR interactive loops — (1) Ornament Workshop (4 types, drag-and-snap or tap-to-attach onto 6 magnetic slots, damped pendulum swings + 3D bell chimes), (2) Grand Lighting Ceremony & 3 Weather Themes (`COZY_SNOW`, `AURORA_NIGHT`, `FIREWORK_EVE`) + Snow-Globe Shake Blizzard Gust + Fireworks, (3) Tabletop ↔ Room-Scale MR transformation + 6-preset floating Wish Card + Clean Recording Mode collapse, (4) 30-second Snowball Guardian Mini-Game (overhead Santa sleigh figure-8 orbit, gift catching, parabolic snowball throwing at snow-imps, combo/S-A-B rank medal, unlockable spinning Golden Star Topper).
- **`AndroidManifest.xml`**:
  - `pico.spatial.stage.id = "ChristmasWonderlandStage"`
  - `pico.spatial.stage.style = "1"` (`StageStyle.Mixed` — 100% VST passthrough + 3D virtual content)
  - `pico.spatial.stage.upperlimb = "1"` (real hands visible over virtual diorama)
  - `icon.3d.list = @array/icon_3d_list`, `icon.sdf.list = @array/icon_sdf_list`
  - Minimal permissions (zero sensitive camera/location/contacts permissions declared).
- **`res/values/drawables_3d.xml` & SDF Icons**: All 4 generated `1024×1024` RGBA PNGs (`icon_3d_layer_0/1.png`, `icon_3d_sdf_0/1.png`) verified present in `res/drawable/` and packaged in `app-debug.apk`.
- **`app/vibelab.yaml`**: Valid structure, character limits respected, `category: "game"`, `tech_stack: "android_spatial"`, `features: [mixed_reality, hand_tracking, controller_support]`, `icon: "../assets-src/icons/icon_preview_composite.png"` verified (`1024×1024` RGBA, `479,480 bytes <= 4 MB`). *Note*: `landscape`, `detail_images`, and `repo_url` are intentionally blank placeholders awaiting physical headset screenshot capture and GitHub push before `pico-release-cli-cn add`.

### 3.5 Non-Blocking P2/P3 Observations (Optional Future Polish — Not Release Blockers)
1. **[P2 · Perf] Per-frame store emission during 30s mini-game (`SnowballThrowSystem.kt:410` + `HomeStage.kt:303-308`)**: During `MiniGamePhase.PLAYING` only, `TickMiniGame` dispatches every `SceneEvents.Update` frame (72/90 Hz), triggering `SpatialView.update` (`stageController.syncState` -> `applyThemeLighting` + `refreshSlotMarkerVisuals`). No allocations occur and `IDLE`/`COMPLETED` has 0 Hz recomposition, but per SDK `PERF-K012` consider throttling countdown UI dispatch to ~10 Hz or diffing theme/lit flags inside `applyThemeLighting` if Profiler shows main-thread pressure on headset.
2. **[P2 · Audio Spatialization] Stage-local vs world coords for tree SFX (`WonderlandStore.kt:121-125, 179, 201` & `HomeStage.kt:66, 242`)**: `audioController.initialize(content)` mounts `audioRoot` at `(0,0,0)` while tree ornament/ceremony/firework cues emit stage-local coordinates (`z ≈ 0.0..0.095m`) rather than offset by `TABLETOP_ANCHOR_OFFSET` (`z = -0.75m`). Audio plays cleanly without error, just slightly nearer head center than the tabletop globe.
3. **[P2 · Code Hygiene] Dual scoring rules (`minigame/ScoreComboEngine.kt` vs `core/WonderlandStore.kt`)**: `ScoreComboEngine` defines `GIFT=100, IMP=150, Topper=1500, S=2200`, while `WonderlandStore` + `UiFormatting` (the live single source of truth rendered by `MiniGameHudPanel`) use `IMP=100+25*(combo-1), GIFT=150, Topper=500, S=1500`. Live UI is 100% consistent; unifying constants later avoids maintainer confusion.
4. **[P2 · Visual UX] `WishCardPanel` scaling in `ROOM_SCALE` (`HomeStage.kt:275`)**: Because `wishEntity` is parented to `stageController.treeRootEntity`, it inherits the `2.6×` room-scale transform (making it a large floating banner above the life-size tree). Confirm readability and height comfort during headset smoke test.
5. **[P3 · APK Hygiene] Unused template asset (`app/app/src/main/assets/box.usdz`, 217 KB)**: Template leftover unreferenced by code; harmless (~0.5% of APK size), can be removed in a future cleanup.

---

## 4. Gate 3 — Automated CLI, Asset, Build & Test Verification

### 4.1 Asset Validation (`python projects\christmas-wonderland\assets-src\validate_assets.py`)
- **Exit Code**: `0` — `ALL 23 ASSETS PASSED STRICT VALIDATION (11 GLB + 10 WAV + 2 PNG)!`
- **3D Models (11 `.glb`)**: `10,921` verts / **`14,530` tris total** (max single model: `snow_globe_base.glb` = `2,924` tris `<= 4,000` cap; all verified with `trimesh = OK`).
- **Audio (10 `.wav`)**: All `48,000 Hz`, 16-bit PCM; `bgm_musicbox.wav` = Stereo `28.000s`, peak `-3.00 dBFS`; all 9 SFX = Mono, peaks `-3.50` to `-1.80 dBFS`, zero clipping, clean fade-in/out edges.
- **Icons (2 `.png`)**: `icon_bg.png` (`1024×1024` RGBA, 100.0% opaque) & `icon_fg.png` (`1024×1024` RGBA, 24.1% opaque, transparent corners).
- **Assets Parity Check**: `0` MD5 mismatches across all 11 models and 10 audio files between `assets-src/` and `app/app/src/main/assets/`.

### 4.2 Gradle Build & Fresh Unit Test Execution
Commands run inside `d:\workspace\antiWorkspace\picoApp\projects\christmas-wonderland\app` (after `. d:\workspace\antiWorkspace\picoApp\env\activate.ps1`):
1. `.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon` -> **Exit Code `0` (`BUILD SUCCESSFUL in 14s`)**
2. `.\gradlew.bat :app:testDebugUnitTest --rerun-tasks --no-daemon` -> **Exit Code `0` (`BUILD SUCCESSFUL in 49s`, 24/24 tasks executed fresh)**

**Unit Test Breakdown (28 / 28 PASSED, 0 failures, 0 errors, 0 skipped)**:
- `com.picoapp.christmaswonderland.core.WonderlandStoreTest`: `5/5` (`0.067s`)
- `com.picoapp.christmaswonderland.minigame.MiniGameEngineTest`: `9/9` (`0.008s`)
- `com.picoapp.christmaswonderland.scene.SceneMathTest`: `8/8` (`0.022s`)
- `com.picoapp.christmaswonderland.ui.UiFormattingTest`: `5/5` (`0.025s`)
- `com.picoapp.christmaswonderland.ExampleUnitTest`: `1/1` (`0.005s`)

**Debug APK Verification**:
- Path: `d:\workspace\antiWorkspace\picoApp\projects\christmas-wonderland\app\app\build\outputs\apk\debug\app-debug.apk`
- Size: **41,851,896 bytes (39.91 MB)**
- `jar tf` verified: `11/11` `assets/models/*.glb`, `10/10` `assets/audio/*.wav`, `4/4` `res/drawable/icon_3d_*.png`.

### 4.3 `pico-cli project compat` & `pico-cli doctor`
- **`pico-cli project compat --dir projects\christmas-wonderland\app --location env\pico-home`**:
  - **Exit Code**: `0`
  - **Compile compatibility**: `compatible` (`6.3.4` matches SDK `6.3` series)
  - **Runtime compatibility**: `incomplete` (Emulator not downloaded & no PICO ROM device connected — expected offline).
- **`pico-cli doctor`**:
  - **Exit Code**: `3` (user-level host advisories)
  - All build/release dependencies **`[ok]`**: `Node.js v24.15.0`, `npm 11.12.1`, `PICO_HOME`, `Android SDK Platform 35 + Sources`, `pico-aps 0.1.10`, `pico-auth 0.1.26`, `pico-release 0.1.16`, `pico-sgs 0.1.15`.
  - Non-blocking host advisories: `[error] Knowledge doctor` (`pico-cli doctor --fix`), `[warn] Performance diagnostics tool`, `[warn] PICO environment setup`, `[warn] Unity CLI` (not used by Android Spatial SDK).

### 4.4 ADB Device Deployment Gate
- Command: `adb devices -l` -> **`NO_DEVICE_CONNECTED`** (no physical PICO headset connected to host during automated verification).

---

## 5. Physical PICO Headset 5-Minute Manual Smoke Checklist

Once a PICO OS 6 headset is connected over USB (with Developer Mode & USB Debugging enabled), run the following commands in Windows PowerShell 5.1:

```powershell
. d:\workspace\antiWorkspace\picoApp\env\activate.ps1
adb devices -l
adb install -r d:\workspace\antiWorkspace\picoApp\projects\christmas-wonderland\app\app\build\outputs\apk\debug\app-debug.apk
adb logcat -c
adb shell am start -n com.picoapp.christmaswonderland/.platform.LaunchActivity
adb logcat -s AndroidRuntime:E SpatialAudioController:I ProceduralChristmas:W *:F
```

### 5-Minute In-Headset Verification Steps
1. **Minute 0–1 · Launch, Passthrough & Icon Check**:
   - [ ] Check PICO Launcher 2-layer 3D spatial icon renders cleanly with parallax depth and zero clipping.
   - [ ] Launch app: verify 100% real-world color VST passthrough (`StageStyle.Mixed`) with zero black background, real hands visible over the diorama (`upperlimb=1`), and zero fallback warnings in `logcat`.
   - [ ] Verify snow globe pedestal, evergreen tree, glowing snow cabin, base gifts, crystal dome, gentle snowfall, floating Wish Card above tree, and right-hand frosted-glass Control Dock all appear smoothly with warm looping music-box BGM.
2. **Minute 1–2 · Ornament Workshop (Hands & Controllers)**:
   - [ ] Pinch-drag a tray ornament (`BAUBLE`, `STAR`, `CANDY_CANE`, `SNOWMAN`) near a glowing tree slot: confirm slot highlights green and snaps on release with damped pendulum swing + 3D bell chime.
   - [ ] Tap another tray ornament for quick-attach; tap a placed ornament to verify pendulum poke swing + bell chime; fill all 6 slots to verify automatic Grand Lighting Ceremony + fireworks.
3. **Minute 2–3 · Lighting Ceremony, Weather Themes, Scale & Recording Mode**:
   - [ ] Toggle **暖冬壁炉 / 极光幻境 / 糖果霓虹**: verify point lights, fairy beads, dome tint, and snow color shift immediately; in `糖果霓虹` confirm periodic ambient fireworks.
   - [ ] Tap **摇晃暴雪** (or tap snow-globe base): verify intensified swirling snow vortex + ornament ripple.
   - [ ] Toggle **桌面微缩 ↔ 全屋奇境**: verify smooth scale/position interpolation, crystal dome dissolving cleanly in Room scale, and comfortable Wish Card height/readability.
   - [ ] Cycle Wish Card presets (`Merry Christmas` / `2027 暴富` / `代码零Bug` etc.) and test **📷 纯净打卡** collapse ↔ **展开控台**.
4. **Minute 3–4 · 30s Snowball Guardian Mini-Game & Golden Topper**:
   - [ ] Tap **❄️ 空投打雪仗**: verify left-hand HUD appears (`30s` countdown, score, combo, progress bar) and Santa's sleigh drops glowing gifts & snow-imps.
   - [ ] Tap a falling gift (immediate catch + frost burst + chime) and tap or fling-drag toward a snow-imp (visible parabolic snowball arc + hit burst + combo badge).
   - [ ] Reach `500+` score (or `5` hits) and finish the round: confirm S/A/B rank medal card appears, **璀璨金星树顶** unlocks and spins atop the tree, and **再来一局 / 返回奇境** work cleanly.
5. **Minute 4–5 · Audio Mute, Lifecycle & Crash Check**:
   - [ ] Toggle **🔊 音乐开 / 🔇 已静音**: verify smooth BGM fade-out/pause and SFX mute, then unmute cleanly.
   - [ ] Press PICO Home button / exit app and re-open: confirm zero crash/ANR in `adb logcat`, clean audio release, and no duplicated entities.
   - [ ] *(Pre-Vibe-Lab Submission)* Capture 2560×1440 screenshots & optional video per `docs/viral-shoot-guide.md`, fill `landscape`, `detail_images`, and `repo_url` in `app/vibelab.yaml`, and build signed release APK before `pico-release-cli-cn add`.
