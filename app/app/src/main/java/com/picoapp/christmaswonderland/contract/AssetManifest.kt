package com.picoapp.christmaswonderland.contract

/**
 * Frozen V2 typed asset manifest matching `projects/christmas-wonderland/assets-src/`
 * (packaged into `app/src/main/assets/models/` and `app/src/main/assets/audio/`).
 */
object AssetManifest {
    const val ASSET_URI_PREFIX: String = "asset://"

    object Models {
        const val CHRISTMAS_TREE: String = "models/christmas_tree.glb"
        const val SNOW_GLOBE_BASE: String = "models/snow_globe_base.glb"
        const val SNOW_CABIN: String = "models/snow_cabin.glb"
        const val ORNAMENT_BAUBLE: String = "models/ornament_bauble.glb"
        const val ORNAMENT_STAR: String = "models/ornament_star.glb"
        const val ORNAMENT_CANDY_CANE: String = "models/ornament_candy_cane.glb"
        const val ORNAMENT_SNOWMAN: String = "models/ornament_snowman.glb"
        const val GIFT_BOX: String = "models/gift_box.glb"
        const val SNOW_IMP: String = "models/snow_imp.glb"
        const val SANTA_SLEIGH: String = "models/santa_sleigh.glb"
        const val GOLDEN_TOPPER: String = "models/golden_topper.glb"
        const val SNOW_MOUND: String = "models/snow_mound.glb"
        const val VIRTUAL_SANCTUARY_DOME: String = "models/virtual_sanctuary_dome.glb"

        val ALL: List<String> = listOf(
            CHRISTMAS_TREE,
            SNOW_GLOBE_BASE,
            SNOW_CABIN,
            ORNAMENT_BAUBLE,
            ORNAMENT_STAR,
            ORNAMENT_CANDY_CANE,
            ORNAMENT_SNOWMAN,
            GIFT_BOX,
            SNOW_IMP,
            SANTA_SLEIGH,
            GOLDEN_TOPPER,
            SNOW_MOUND,
            VIRTUAL_SANCTUARY_DOME,
        )
    }

    object Audio {
        const val BGM_MUSICBOX: String = "audio/bgm_musicbox.wav"
        const val SFX_BELL_1: String = "audio/sfx_bell_1.wav"
        const val SFX_BELL_2: String = "audio/sfx_bell_2.wav"
        const val SFX_BELL_3: String = "audio/sfx_bell_3.wav"
        const val SFX_LIGHTING_CEREMONY: String = "audio/sfx_lighting_ceremony.wav"
        const val SFX_SNOWBALL_THROW: String = "audio/sfx_snowball_throw.wav"
        const val SFX_SNOW_IMP_HIT: String = "audio/sfx_snow_imp_hit.wav"
        const val SFX_GIFT_CATCH: String = "audio/sfx_gift_catch.wav"
        const val SFX_FIREWORK_BURST: String = "audio/sfx_firework_burst.wav"
        const val SFX_UI_CLICK: String = "audio/sfx_ui_click.wav"
        const val SFX_SNOW_PACK: String = "audio/sfx_snow_pack.wav"

        val BELL_CHIMES: List<String> = listOf(SFX_BELL_1, SFX_BELL_2, SFX_BELL_3)

        val ALL: List<String> = listOf(
            BGM_MUSICBOX,
            SFX_BELL_1,
            SFX_BELL_2,
            SFX_BELL_3,
            SFX_LIGHTING_CEREMONY,
            SFX_SNOWBALL_THROW,
            SFX_SNOW_IMP_HIT,
            SFX_GIFT_CATCH,
            SFX_FIREWORK_BURST,
            SFX_UI_CLICK,
            SFX_SNOW_PACK,
        )
    }

    fun toAssetUri(relativePath: String): String =
        if (relativePath.startsWith(ASSET_URI_PREFIX)) relativePath else "$ASSET_URI_PREFIX$relativePath"

    fun modelPathForOrnament(type: OrnamentType): String = when (type) {
        OrnamentType.BAUBLE -> Models.ORNAMENT_BAUBLE
        OrnamentType.STAR -> Models.ORNAMENT_STAR
        OrnamentType.CANDY_CANE -> Models.ORNAMENT_CANDY_CANE
        OrnamentType.SNOWMAN -> Models.ORNAMENT_SNOWMAN
    }

    fun bellSfxForSlot(slotIndex: Int): String {
        val safeIndex = ((slotIndex % Audio.BELL_CHIMES.size) + Audio.BELL_CHIMES.size) % Audio.BELL_CHIMES.size
        return Audio.BELL_CHIMES[safeIndex]
    }
}
