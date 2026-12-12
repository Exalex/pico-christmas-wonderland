package com.picoapp.christmaswonderland.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.HorizontalDivider
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Slider
import com.pico.spatial.ui.design.SliderDefaults
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.material.backgroundMaterial
import com.pico.spatial.ui.platform.Material
import com.picoapp.christmaswonderland.contract.EnvironmentMode
import com.picoapp.christmaswonderland.contract.PlacementSurface
import com.picoapp.christmaswonderland.contract.SpatialConstants
import com.picoapp.christmaswonderland.contract.WeatherTheme
import com.picoapp.christmaswonderland.contract.WonderlandAction
import com.picoapp.christmaswonderland.contract.WonderlandState

/**
 * V2 Nordic Architectural Glass spatial control dock for 《冬日魔盒》.
 *
 * Mounted inside `SpatialView` as `AttachmentPanel(id = SpatialUiLayout.CONTROL_DOCK_ATTACHMENT_ID)`.
 *
 * Structure (calm, gallery-grade minimalism; zero loud solid colors, zero emojis):
 * - **Header**: `冬日魔盒` + live surface & ornament inventory subtitle + minimalist `收起` / `展开看板` pill
 * - **Section 1 — 环境与摆放**:
 *   * 2-tab glass switcher: `现实透视` ｜ `雪夜幻境` (`SetEnvironmentMode`)
 *   * Quick surface presets: `桌面尺寸` ｜ `落地摆放` (`MoveTree`)
 *   * Toggle chips: `平面磁吸` (`SetPlaneSnapEnabled`) ｜ `眼动缩放` (`SetEyeGazeScaleEnabled`)
 *   * Continuous Scale Slider (`0.45× ~ 2.60×`, `SetTreeScale`)
 * - **Section 2 — 氛围光影**: `暖冬微光` ｜ `北欧极光` ｜ `静谧星夜` (`SetWeatherTheme`)
 * - **Section 3 — 互动与挑战**:
 *   * Frosted champagne hero button: `开始雪球挑战` (`StartTutorial`) / `结束挑战` (`EndMiniGame`)
 *   * Quiet utility row: `点亮树灯` (`TriggerLightingCeremony`) ｜ `飘雪微风` (`onShakeGlobe`) ｜ `音效开 / 静音`
 */
@Composable
fun ControlDockPanel(
    state: WonderlandState,
    onAction: (WonderlandAction) -> Unit,
    modifier: Modifier = Modifier,
    isCollapsed: Boolean? = null,
    onCollapsedChange: ((Boolean) -> Unit)? = null,
    onShakeGlobe: () -> Unit = {
        onAction(WonderlandAction.TriggerFireworks(System.currentTimeMillis()))
    },
) {
    var internalCollapsed by remember { mutableStateOf(false) }
    val collapsed = isCollapsed ?: internalCollapsed
    val setCollapsed: (Boolean) -> Unit = { next ->
        internalCollapsed = next
        onCollapsedChange?.invoke(next)
    }

    val palette = rememberNordicGlassPalette(state.weatherTheme)

    if (collapsed) {
        CollapsedDockPill(
            palette = palette,
            onExpand = { setCollapsed(false) },
            modifier = modifier,
        )
        return
    }

    val panelShape = RoundedCornerShape(24.dp)
    val isAudioEnabled = state.bgmEnabled || state.sfxEnabled
    val sessionActive = state.isMiniGameSessionActive

    Column(
        modifier = modifier
            .widthIn(min = 400.dp, max = SpatialUiLayout.CONTROL_DOCK_WIDTH_DP.dp)
            .clip(panelShape)
            .backgroundMaterial(true, Material.Regular)
            .background(palette.surfaceBrush)
            .border(width = 0.5.dp, color = palette.hairlineBorder, shape = panelShape)
            .padding(horizontal = 22.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // --- Header ---
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "冬日魔盒",
                    style = PicoTheme.typography.titleLarge,
                    fontWeight = FontWeight.Medium,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = UiFormatting.formatSurfaceAndInventorySubtitle(state),
                    style = PicoTheme.typography.bodySmall,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(modifier = Modifier.width(10.dp))

            HairlinePillButton(
                label = "收起",
                palette = palette,
                active = false,
                onClick = { setCollapsed(true) },
            )
        }

        HorizontalDivider(color = palette.dividerColor, thickness = 0.5.dp)

        // --- Section 1: 环境与摆放 ---
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionHeading(text = "环境与摆放", color = palette.textSecondary)

            // 2-tab glass switcher: 现实透视 ｜ 雪夜幻境
            SegmentedGlassRow(palette = palette) {
                EnvironmentMode.entries.forEach { mode ->
                    val selected = state.environmentMode == mode
                    SegmentedGlassTab(
                        label = UiFormatting.environmentModeLabel(mode),
                        selected = selected,
                        palette = palette,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (!selected) {
                                onAction(WonderlandAction.SetEnvironmentMode(mode))
                            }
                        },
                    )
                }
            }

            // Quick surface buttons: 桌面尺寸 ｜ 落地摆放
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GlassActionChip(
                    label = "桌面尺寸",
                    active = state.placementSurface == PlacementSurface.TABLE_SNAP,
                    palette = palette,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        onAction(UiFormatting.buildTabletopPlacementAction(state.environmentMode))
                    },
                )
                GlassActionChip(
                    label = "落地摆放",
                    active = state.placementSurface == PlacementSurface.FLOOR_SNAP,
                    palette = palette,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        onAction(UiFormatting.buildFloorPlacementAction(state.environmentMode))
                    },
                )
            }

            // Toggle chips: 平面磁吸 ｜ 眼动缩放
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GlassToggleChip(
                    label = "平面磁吸",
                    checked = state.planeSnapEnabled,
                    palette = palette,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        onAction(WonderlandAction.SetPlaneSnapEnabled(!state.planeSnapEnabled))
                    },
                )
                GlassToggleChip(
                    label = "眼动缩放",
                    checked = state.eyeGazeScaleEnabled,
                    palette = palette,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        onAction(WonderlandAction.SetEyeGazeScaleEnabled(!state.eyeGazeScaleEnabled))
                    },
                )
            }

            // Continuous Scale Slider (0.45× ~ 2.60×)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.inactiveFill)
                    .border(0.5.dp, palette.inactiveBorder, RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = UiFormatting.formatScaleMultiplier(state.treeScale),
                        style = PicoTheme.typography.labelMedium,
                        color = palette.textPrimary,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "0.45× — 2.60×",
                        style = PicoTheme.typography.labelSmall,
                        color = palette.textTertiary,
                    )
                }
                Slider(
                    value = state.treeScale.coerceIn(
                        SpatialConstants.TREE_SCALE_MIN,
                        SpatialConstants.TREE_SCALE_MAX,
                    ),
                    onValueChange = { nextScale ->
                        onAction(WonderlandAction.SetTreeScale(nextScale))
                    },
                    valueRange = SpatialConstants.TREE_SCALE_MIN..SpatialConstants.TREE_SCALE_MAX,
                    modifier = Modifier.fillMaxWidth(),
                    colors = SliderDefaults.sliderColors(
                        trackColor = palette.progressTrack,
                        progressColor = palette.accentSoftGlow,
                        progressHighColor = palette.accentChampagne,
                        thumbColor = palette.textPrimary,
                        thumbHighColor = palette.accentChampagne,
                    ),
                )
            }
        }

        HorizontalDivider(color = palette.dividerColor, thickness = 0.5.dp)

        // --- Section 2: 氛围光影 ---
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeading(text = "氛围光影", color = palette.textSecondary)

            SegmentedGlassRow(palette = palette) {
                WeatherTheme.entries.forEach { theme ->
                    val selected = state.weatherTheme == theme
                    SegmentedGlassTab(
                        label = UiFormatting.weatherThemeLabel(theme),
                        selected = selected,
                        palette = palette,
                        modifier = Modifier.weight(1f),
                        onClick = { onAction(WonderlandAction.SetWeatherTheme(theme)) },
                    )
                }
            }
        }

        HorizontalDivider(color = palette.dividerColor, thickness = 0.5.dp)

        // --- Section 3: 互动与挑战 ---
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionHeading(text = "互动与挑战", color = palette.textSecondary)

            // Frosted champagne hero button
            val heroShape = RoundedCornerShape(16.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(heroShape)
                    .background(if (sessionActive) Color(0x28D49B85) else palette.heroFill)
                    .border(
                        width = 0.75.dp,
                        color = if (sessionActive) Color(0x66E09F87) else palette.heroBorder,
                        shape = heroShape,
                    )
                    .clickable {
                        if (sessionActive) {
                            onAction(WonderlandAction.EndMiniGame)
                        } else {
                            onAction(WonderlandAction.StartTutorial)
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 13.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = if (sessionActive) "结束挑战" else "开始雪球挑战",
                    style = PicoTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    maxLines = 1,
                )
                Text(
                    text = if (sessionActive) "结束当前回合并返回圣诞工坊" else "赢取礼物装扮圣诞树",
                    style = PicoTheme.typography.labelSmall,
                    color = palette.accentChampagne.copy(alpha = 0.85f),
                    maxLines = 1,
                )
            }

            // Quiet bottom utility row: 点亮树灯 ｜ 飘雪微风 ｜ 音效开 / 静音
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GlassActionChip(
                    label = "点亮树灯",
                    active = state.isTreeLit,
                    palette = palette,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        onAction(WonderlandAction.TriggerLightingCeremony(System.currentTimeMillis()))
                    },
                )
                GlassActionChip(
                    label = "飘雪微风",
                    active = false,
                    palette = palette,
                    modifier = Modifier.weight(1f),
                    onClick = onShakeGlobe,
                )
                GlassActionChip(
                    label = if (isAudioEnabled) "音效开" else "静音",
                    active = isAudioEnabled,
                    palette = palette,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val nextEnabled = !isAudioEnabled
                        onAction(WonderlandAction.SetBgmEnabled(nextEnabled))
                        onAction(WonderlandAction.SetSfxEnabled(nextEnabled))
                    },
                )
            }
        }
    }
}

@Composable
private fun CollapsedDockPill(
    palette: NordicGlassPalette,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pillShape = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .clip(pillShape)
            .backgroundMaterial(true, Material.Regular)
            .background(Color(0xA612161E))
            .border(width = 0.5.dp, color = palette.hairlineBorder, shape = pillShape)
            .clickable(onClick = onExpand)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "◈",
            fontSize = 11.sp,
            color = palette.accentSoftGlow,
        )
        Text(
            text = "展开看板",
            style = PicoTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = palette.textPrimary,
            maxLines = 1,
        )
    }
}

@Composable
private fun SectionHeading(
    text: String,
    color: Color,
) {
    Text(
        text = text,
        style = PicoTheme.typography.labelSmall,
        color = color,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.8.sp,
    )
}

@Composable
private fun HairlinePillButton(
    label: String,
    palette: NordicGlassPalette,
    active: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (active) palette.activeFill else palette.inactiveFill)
            .border(
                width = 0.5.dp,
                color = if (active) palette.activeBorder else palette.hairlineBorder,
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = PicoTheme.typography.labelSmall,
            color = if (active) palette.textPrimary else palette.textSecondary,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun SegmentedGlassRow(
    palette: NordicGlassPalette,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    val containerShape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(containerShape)
            .background(Color(0x0EFFFFFF))
            .border(0.5.dp, palette.inactiveBorder, containerShape)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        content = content,
    )
}

@Composable
private fun SegmentedGlassTab(
    label: String,
    selected: Boolean,
    palette: NordicGlassPalette,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val tabShape = RoundedCornerShape(11.dp)
    Box(
        modifier = modifier
            .clip(tabShape)
            .background(if (selected) palette.activeFill else Color.Transparent)
            .border(
                width = if (selected) 0.5.dp else 0.dp,
                color = if (selected) palette.activeBorder else Color.Transparent,
                shape = tabShape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = PicoTheme.typography.labelMedium,
            color = if (selected) palette.textPrimary else palette.textSecondary,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun GlassActionChip(
    label: String,
    active: Boolean,
    palette: NordicGlassPalette,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (active) palette.activeFill else palette.inactiveFill)
            .border(
                width = 0.5.dp,
                color = if (active) palette.activeBorder else palette.inactiveBorder,
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = PicoTheme.typography.labelMedium,
            color = if (active) palette.textPrimary else palette.textSecondary,
            fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun GlassToggleChip(
    label: String,
    checked: Boolean,
    palette: NordicGlassPalette,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(if (checked) palette.activeFill else palette.inactiveFill)
            .border(
                width = 0.5.dp,
                color = if (checked) palette.activeBorder else palette.inactiveBorder,
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            text = if (checked) "◈" else "○",
            fontSize = 10.sp,
            color = if (checked) palette.accentSoftGlow else palette.textTertiary,
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = PicoTheme.typography.labelMedium,
            color = if (checked) palette.textPrimary else palette.textSecondary,
            fontWeight = if (checked) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
