package com.picoapp.christmaswonderland.core

import com.picoapp.christmaswonderland.contract.AssetManifest
import com.picoapp.christmaswonderland.contract.EnvironmentMode
import com.picoapp.christmaswonderland.contract.MiniGamePhase
import com.picoapp.christmaswonderland.contract.OrnamentType
import com.picoapp.christmaswonderland.contract.PlacementSurface
import com.picoapp.christmaswonderland.contract.SpaceMode
import com.picoapp.christmaswonderland.contract.SpatialConstants
import com.picoapp.christmaswonderland.contract.TutorialStep
import com.picoapp.christmaswonderland.contract.Vec3
import com.picoapp.christmaswonderland.contract.WeatherTheme
import com.picoapp.christmaswonderland.contract.WonderlandAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WonderlandStoreTest {

    @Test
    fun initialStateMatchesV2DesignDefaults() {
        val store = WonderlandStore()
        val s = store.state.value

        assertEquals(EnvironmentMode.PASSTHROUGH_MR, s.environmentMode)
        assertEquals(SpaceMode.TABLETOP, s.spaceMode)
        assertEquals(WeatherTheme.COZY_SNOW, s.weatherTheme)
        assertEquals(SpatialConstants.TABLETOP_ANCHOR_OFFSET, s.treePosition)
        assertEquals(SpatialConstants.TREE_SCALE_DEFAULT, s.treeScale, 0.001f)
        assertEquals(PlacementSurface.FREE_FLOAT, s.placementSurface)
        assertTrue(s.planeSnapEnabled)
        assertTrue(s.eyeGazeScaleEnabled)
        assertFalse(s.isGazingTree)
        assertEquals(2, s.totalInventoryCount)
        assertEquals(1, s.inventoryCount(OrnamentType.BAUBLE))
        assertEquals(1, s.inventoryCount(OrnamentType.STAR))
        assertEquals(0, s.placedOrnamentCount)
        assertFalse(s.isTreeLit)
        assertFalse(s.goldenTopperUnlocked)
        assertEquals(MiniGamePhase.IDLE, s.miniGame.phase)
    }

    @Test
    fun environmentModeFreeMoveScaleAndEyeGazeWorkCleanly() {
        val store = WonderlandStore()

        // Switch to pure virtual Nordic winter sanctuary without forcing passthrough
        store.dispatch(WonderlandAction.SetEnvironmentMode(EnvironmentMode.VIRTUAL_SANCTUARY))
        assertEquals(EnvironmentMode.VIRTUAL_SANCTUARY, store.state.value.environmentMode)
        assertEquals(SpatialConstants.SNOW_PARTICLES_ROOM, store.state.value.snowParticleBudget)

        // Snap to real/virtual table auto-adjusts scale to 0.85f
        store.dispatch(
            WonderlandAction.MoveTree(
                position = Vec3(0.2f, 0.78f, -1.1f),
                surface = PlacementSurface.TABLE_SNAP,
            ),
        )
        assertEquals(PlacementSurface.TABLE_SNAP, store.state.value.placementSurface)
        assertEquals(SpatialConstants.TREE_SCALE_TABLE_SNAP, store.state.value.treeScale, 0.001f)
        assertEquals("雪境木桌", store.state.value.snappedSurfaceLabel)

        // Snap to floor auto-adjusts scale to 2.0f and ROOM_SCALE
        store.dispatch(
            WonderlandAction.MoveTree(
                position = Vec3(0f, 0f, -1.8f),
                surface = PlacementSurface.FLOOR_SNAP,
            ),
        )
        assertEquals(SpaceMode.ROOM_SCALE, store.state.value.spaceMode)
        assertEquals(SpatialConstants.TREE_SCALE_FLOOR_SNAP, store.state.value.treeScale, 0.001f)
        assertEquals("虚拟雪地", store.state.value.snappedSurfaceLabel)

        // Continuous free scale clamps within [0.45f, 2.60f]
        store.dispatch(WonderlandAction.SetTreeScale(5.0f))
        assertEquals(SpatialConstants.TREE_SCALE_MAX, store.state.value.treeScale, 0.001f)
        store.dispatch(WonderlandAction.SetTreeScale(0.1f))
        assertEquals(SpatialConstants.TREE_SCALE_MIN, store.state.value.treeScale, 0.001f)

        // Eye gaze subtle detail zoom
        store.dispatch(WonderlandAction.SetTreeScale(1.0f))
        store.dispatch(WonderlandAction.SetGazingTree(true))
        assertTrue(store.state.value.isGazingTree)
        assertEquals(SpatialConstants.EYE_GAZE_ZOOM_MULTIPLIER, store.state.value.effectiveDisplayScale, 0.001f)

        store.dispatch(WonderlandAction.SetEyeGazeScaleEnabled(false))
        assertFalse(store.state.value.isGazingTree)
        assertEquals(1.0f, store.state.value.effectiveDisplayScale, 0.001f)
    }

    @Test
    fun ornamentInventoryEnforcedAndAllSixSlotsTriggerCeremony() {
        val store = WonderlandStore()

        // Starter inventory has 0 CANDY_CANE -> blocked when consumeInventory = true
        store.dispatch(WonderlandAction.PlaceOrnament(slotIndex = 0, type = OrnamentType.CANDY_CANE))
        assertEquals(0, store.state.value.placedOrnamentCount)

        // Starter BAUBLE consumes from inventory (1 -> 0)
        store.dispatch(WonderlandAction.PlaceOrnament(slotIndex = 0, type = OrnamentType.BAUBLE, timestampMs = 100L))
        assertEquals(1, store.state.value.placedOrnamentCount)
        assertEquals(0, store.state.value.inventoryCount(OrnamentType.BAUBLE))

        // Removing returns BAUBLE back to inventory (0 -> 1)
        store.dispatch(WonderlandAction.RemoveOrnament(0))
        assertEquals(0, store.state.value.placedOrnamentCount)
        assertEquals(1, store.state.value.inventoryCount(OrnamentType.BAUBLE))

        // Fill all 6 slots using consumeInventory = false (e.g. workshop free placement or after earning)
        val types = OrnamentType.entries
        for (slot in 0 until SpatialConstants.ORNAMENT_SLOT_COUNT - 1) {
            store.dispatch(
                WonderlandAction.PlaceOrnament(
                    slotIndex = slot,
                    type = types[slot % types.size],
                    timestampMs = 1000L + slot,
                    consumeInventory = false,
                ),
            )
            assertFalse(store.state.value.isTreeLit)
            assertEquals(AssetManifest.bellSfxForSlot(slot), store.state.value.lastAudioEvent?.assetPath)
        }

        store.dispatch(
            WonderlandAction.PlaceOrnament(
                slotIndex = 5,
                type = OrnamentType.SNOWMAN,
                timestampMs = 2000L,
                consumeInventory = false,
            ),
        )
        assertTrue(store.state.value.allSlotsFilled)
        assertTrue(store.state.value.isTreeLit)
        assertEquals(1, store.state.value.lightingCeremonyCount)
        assertEquals(AssetManifest.Audio.SFX_LIGHTING_CEREMONY, store.state.value.lastAudioEvent?.assetPath)

        // Clearing returns all 6 ornaments to inventory
        store.dispatch(WonderlandAction.ClearOrnaments)
        assertEquals(0, store.state.value.placedOrnamentCount)
        assertEquals(8, store.state.value.totalInventoryCount)
    }

    @Test
    fun guidedTutorialToCountdownToPlayingEarnsGiftsAndClaimsToTree() {
        val store = WonderlandStore()

        // 1. Start guided tutorial
        store.dispatch(WonderlandAction.StartTutorial)
        assertEquals(MiniGamePhase.TUTORIAL, store.state.value.miniGame.phase)
        assertEquals(TutorialStep.PACK_SNOWBALL, store.state.value.miniGame.tutorialStep)

        // 2. Pack snowball at snow mound -> emits SFX_SNOW_PACK and advances to THROW_SNOWBALL
        store.dispatch(WonderlandAction.UpdateSnowballCharge(0.25f))
        assertEquals(AssetManifest.Audio.SFX_SNOW_PACK, store.state.value.lastAudioEvent?.assetPath)
        store.dispatch(WonderlandAction.UpdateSnowballCharge(0.80f))
        assertEquals(TutorialStep.THROW_SNOWBALL, store.state.value.miniGame.tutorialStep)

        // 3. Throw tutorial snowball -> transitions into 3..2..1 COUNTDOWN
        store.dispatch(WonderlandAction.RecordSnowballThrown)
        assertEquals(MiniGamePhase.COUNTDOWN, store.state.value.miniGame.phase)
        assertEquals(3, store.state.value.miniGame.countdownSeconds)
        assertEquals(0f, store.state.value.miniGame.snowballCharge, 0.001f)

        // 4. Tick countdown 3 -> 2 -> 1 -> PLAYING
        store.dispatch(WonderlandAction.TickCountdown(1.0f))
        assertEquals(2, store.state.value.miniGame.countdownSeconds)
        store.dispatch(WonderlandAction.TickCountdown(1.0f))
        assertEquals(1, store.state.value.miniGame.countdownSeconds)
        store.dispatch(WonderlandAction.TickCountdown(1.1f))
        assertEquals(MiniGamePhase.PLAYING, store.state.value.miniGame.phase)

        // 5. Score hits & catch gifts -> earns collectible ornaments into earnedGifts + inventory
        store.dispatch(WonderlandAction.RecordSnowImpHit(Vec3(0.4f, 1.1f, -0.8f))) // +100, +1 CANDY_CANE
        store.dispatch(WonderlandAction.RecordSnowImpHit()) // +125 (combo 2), +1 SNOWMAN
        store.dispatch(WonderlandAction.RecordSnowballMiss) // combo -> 0
        store.dispatch(WonderlandAction.RecordGiftCaught()) // +150, +1 BAUBLE
        store.dispatch(WonderlandAction.RecordSnowImpHit()) // +100, +1 STAR
        store.dispatch(WonderlandAction.RecordSnowImpHit()) // +125 -> 600 (>= 500 threshold!)

        assertEquals(600, store.state.value.miniGame.score)
        assertEquals(5, store.state.value.miniGame.earnedGifts.size)
        assertEquals(7, store.state.value.totalInventoryCount) // 2 starter + 5 earned

        // 6. Expire 30s timer -> COMPLETED + Golden Topper unlocked
        store.dispatch(WonderlandAction.TickMiniGame(31f))
        val done = store.state.value
        assertEquals(MiniGamePhase.COMPLETED, done.miniGame.phase)
        assertTrue(done.goldenTopperUnlocked)
        assertTrue(done.goldenTopperMounted)

        // 7. Claim earned gifts onto tree fills all 6 slots and triggers lighting ceremony!
        store.dispatch(WonderlandAction.ClaimEarnedGiftsToTree(timestampMs = 9000L))
        assertEquals(6, store.state.value.placedOrnamentCount)
        assertTrue(store.state.value.allSlotsFilled)
        assertEquals(1, store.state.value.totalInventoryCount) // 7 - 6 = 1 left in inventory

        // Dismiss result panel returns to IDLE
        store.dispatch(WonderlandAction.DismissMiniGameResult)
        assertEquals(MiniGamePhase.IDLE, store.state.value.miniGame.phase)
    }

    @Test
    fun v2AssetManifestAndSfxMuteConsistency() {
        val store = WonderlandStore()
        store.dispatch(WonderlandAction.SetSfxEnabled(false))
        store.dispatch(WonderlandAction.TriggerFireworks(timestampMs = 5000L))
        assertNull(store.state.value.lastAudioEvent)

        store.dispatch(WonderlandAction.SetSfxEnabled(true))
        store.dispatch(WonderlandAction.TriggerFireworks(timestampMs = 6000L))
        assertNotNull(store.state.value.lastAudioEvent)

        // Verify V2 manifest counts (13 GLB models + 11 WAV audio files)
        assertEquals(13, AssetManifest.Models.ALL.size)
        assertEquals(11, AssetManifest.Audio.ALL.size)
        assertEquals("asset://models/snow_mound.glb", AssetManifest.toAssetUri(AssetManifest.Models.SNOW_MOUND))
        assertEquals(
            "asset://models/virtual_sanctuary_dome.glb",
            AssetManifest.toAssetUri(AssetManifest.Models.VIRTUAL_SANCTUARY_DOME),
        )
        assertEquals("asset://audio/sfx_snow_pack.wav", AssetManifest.toAssetUri(AssetManifest.Audio.SFX_SNOW_PACK))
    }
}
