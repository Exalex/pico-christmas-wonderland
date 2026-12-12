package com.picoapp.christmaswonderland.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.picoapp.christmaswonderland.contract.WeatherTheme

/**
 * Restrained Nordic Architectural Glass palette tokens for PICO OS 6 Spatial UI.
 *
 * Design principles:
 * - Deep translucent obsidian / slate glass (`#B812161E`) over native `Material.Regular` blur
 * - Warm alabaster primary typography (`#F4F1EA`) and mist-silver secondary labels (`#98A4B3`)
 * - Hairline `0.5.dp` borders (`#24FFFFFF`)
 * - Soft translucent champagne-ivory active highlights (`#2AECE6D8` with `#55DFD5C3` border)
 * - Whisper-subtle atmospheric undertone per `WeatherTheme`, never loud or saturated
 */
@Immutable
data class NordicGlassPalette(
    val glassSurfaceStart: Color,
    val glassSurfaceEnd: Color,
    val hairlineBorder: Color = Color(0x24FFFFFF),
    val dividerColor: Color = Color(0x1AFFFFFF),
    val textPrimary: Color = Color(0xFFF4F1EA),
    val textSecondary: Color = Color(0xFF98A4B3),
    val textTertiary: Color = Color(0xFF6F7C8C),
    val activeFill: Color = Color(0x2AECE6D8),
    val activeBorder: Color = Color(0x55DFD5C3),
    val inactiveFill: Color = Color(0x12FFFFFF),
    val inactiveBorder: Color = Color(0x1EFFFFFF),
    val heroFill: Color = Color(0x33ECE6D8),
    val heroBorder: Color = Color(0x66DFD5C3),
    val accentChampagne: Color,
    val accentSoftGlow: Color,
    val progressTrack: Color = Color(0x24FFFFFF),
    val urgentAccent: Color = Color(0xFFE09F87),
) {
    val surfaceBrush: Brush
        get() = Brush.verticalGradient(listOf(glassSurfaceStart, glassSurfaceEnd))
}

@Composable
fun rememberNordicGlassPalette(theme: WeatherTheme): NordicGlassPalette =
    remember(theme) { nordicGlassPaletteFor(theme) }

fun nordicGlassPaletteFor(theme: WeatherTheme): NordicGlassPalette = when (theme) {
    // 暖冬微光: obsidian slate with whisper of warm smoked walnut & champagne ivory
    WeatherTheme.COZY_SNOW -> NordicGlassPalette(
        glassSurfaceStart = Color(0xBA14161D),
        glassSurfaceEnd = Color(0xB8111319),
        accentChampagne = Color(0xFFE8DFCE),
        accentSoftGlow = Color(0xFFD6C4A3),
    )

    // 北欧极光: obsidian slate with whisper of Nordic fjord pine-mist & cool silver-champagne
    WeatherTheme.AURORA_NIGHT -> NordicGlassPalette(
        glassSurfaceStart = Color(0xBA10181F),
        glassSurfaceEnd = Color(0xB811151E),
        accentChampagne = Color(0xFFDFECEA),
        accentSoftGlow = Color(0xFFA8C9C3),
    )

    // 静谧星夜: deep obsidian indigo with soft pearl-ivory highlights
    WeatherTheme.FIREWORK_EVE -> NordicGlassPalette(
        glassSurfaceStart = Color(0xBA131521),
        glassSurfaceEnd = Color(0xB810131C),
        accentChampagne = Color(0xFFEBE4D8),
        accentSoftGlow = Color(0xFFC8C2DA),
    )
}
