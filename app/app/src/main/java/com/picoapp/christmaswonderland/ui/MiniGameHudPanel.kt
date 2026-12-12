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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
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
import com.pico.spatial.ui.design.LinearProgressDefaults
import com.pico.spatial.ui.design.LinearProgressIndicator
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.material.backgroundMaterial
import com.pico.spatial.ui.platform.Material
import com.picoapp.christmaswonderland.contract.MiniGamePhase
import com.picoapp.christmaswonderland.contract.MiniGameState
import com.picoapp.christmaswonderland.contract.SpatialConstants
import com.picoapp.christmaswonderland.contract.TutorialStep
import com.picoapp.christmaswonderland.contract.WeatherTheme
import com.picoapp.christmaswonderland.contract.WonderlandAction

/**
 * V2 Nordic Architectural Glass floating spatial HUD composable designed for `SpatialView`
 * `AttachmentPanel(id = SpatialUiLayout.MINIGAME_HUD_ATTACHMENT_ID)`.
 *
 * Handles all 5 `MiniGamePhase` states:
 * - `IDLE`: invisible `1.dp` placeholder (zero scene clutter).
 * - `TUTORIAL`: guided 2-step onboarding (`PACK_SNOWBALL` with frosted charge bar -> `THROW_SNOWBALL`) + quiet `跳过教学`.
 * - `COUNTDOWN`: calm centered monumental numeral (`3 -> 2 -> 1`) + `准备开始 · 收集礼物装扮圣诞树`.
 * - `PLAYING`: sleek floating telemetry strip (remaining time, score, combo `xN`, `已获礼饰 N`, 1-line control cue).
 * - `COMPLETED`: restrained **「本次收获」** gift harvest card with rank (`S`/`A`/`B`), score, earned ornaments breakdown,
 *   **`带回装扮圣诞树`** (`ClaimEarnedGiftsToTree` + `DismissMiniGameResult`), and **`再来一局`** (`StartMiniGame`).
 */
@Composable
fun MiniGameHudPanel(
    miniGame: MiniGameState,
    weatherTheme: WeatherTheme,
    goldenTopperUnlocked: Boolean,
    onAction: (WonderlandAction) -> Unit,
    modifier: Modifier = Modifier,
    topperTargetScore: Int = SpatialConstants.TOPPER_UNLOCK_SCORE,
    onReturnToWonderland: (() -> Unit)? = null,
) {
    val palette = rememberNordicGlassPalette(weatherTheme)

    when (miniGame.phase) {
        MiniGamePhase.IDLE -> {
            Box(modifier = modifier.size(1.dp))
        }

        MiniGamePhase.TUTORIAL -> {
            TutorialHudCard(
                miniGame = miniGame,
                palette = palette,
                onSkip = { onAction(WonderlandAction.SkipTutorialToCountdown) },
                modifier = modifier,
            )
        }

        MiniGamePhase.COUNTDOWN -> {
            CountdownHudCard(
                countdownSeconds = miniGame.countdownSeconds,
                palette = palette,
                modifier = modifier,
            )
        }

        MiniGamePhase.PLAYING -> {
            PlayingHudCard(
                miniGame = miniGame,
                palette = palette,
                topperTargetScore = topperTargetScore,
                modifier = modifier,
            )
        }

        MiniGamePhase.COMPLETED -> {
            HarvestResultCard(
                miniGame = miniGame,
                palette = palette,
                goldenTopperUnlocked = goldenTopperUnlocked,
                onClaimToTree = {
                    onAction(WonderlandAction.ClaimEarnedGiftsToTree(System.currentTimeMillis()))
                    onAction(WonderlandAction.DismissMiniGameResult)
                    onReturnToWonderland?.invoke()
                },
                onPlayAgain = {
                    onAction(WonderlandAction.StartMiniGame)
                },
                modifier = modifier,
            )
        }
    }
}

@Composable
private fun TutorialHudCard(
    miniGame: MiniGameState,
    palette: NordicGlassPalette,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cardShape = RoundedCornerShape(24.dp)
    val step = miniGame.tutorialStep

    Column(
        modifier = modifier
            .widthIn(min = 340.dp, max = SpatialUiLayout.MINIGAME_HUD_WIDTH_DP.dp)
            .clip(cardShape)
            .backgroundMaterial(true, Material.Regular)
            .background(palette.surfaceBrush)
            .border(0.5.dp, palette.hairlineBorder, cardShape)
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header row: step badge + quiet skip button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(palette.activeFill)
                    .border(0.5.dp, palette.activeBorder, RoundedCornerShape(50))
                    .padding(horizontal = 11.dp, vertical = 4.dp),
            ) {
                Text(
                    text = UiFormatting.tutorialStepBadge(step),
                    style = PicoTheme.typography.labelSmall,
                    color = palette.accentChampagne,
                    fontWeight = FontWeight.Medium,
                )
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(palette.inactiveFill)
                    .border(0.5.dp, palette.hairlineBorder, RoundedCornerShape(50))
                    .clickable(onClick = onSkip)
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            ) {
                Text(
                    text = "跳过教学",
                    style = PicoTheme.typography.labelSmall,
                    color = palette.textSecondary,
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = UiFormatting.tutorialStepHeadline(step),
                style = PicoTheme.typography.titleLarge,
                fontWeight = FontWeight.Medium,
                color = palette.textPrimary,
            )
            Text(
                text = UiFormatting.tutorialStepDescription(step),
                style = PicoTheme.typography.bodySmall,
                color = palette.textSecondary,
                lineHeight = 19.sp,
            )
        }

        // Charge progress bar during PACK_SNOWBALL
        if (step == TutorialStep.PACK_SNOWBALL) {
            val charge = miniGame.snowballCharge.coerceIn(0f, 1f)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.inactiveFill)
                    .border(0.5.dp, palette.inactiveBorder, RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (miniGame.isSnowballReady) "雪球已成型" else "揉雪蓄力",
                        style = PicoTheme.typography.labelSmall,
                        color = if (miniGame.isSnowballReady) palette.accentChampagne else palette.textSecondary,
                    )
                    Text(
                        text = UiFormatting.formatChargePercent(charge),
                        style = PicoTheme.typography.labelMedium,
                        color = palette.textPrimary,
                        fontWeight = FontWeight.Medium,
                    )
                }
                LinearProgressIndicator(
                    progress = { charge },
                    modifier = Modifier.fillMaxWidth(),
                    colors = LinearProgressDefaults.linearProgressColors(
                        indicatorColor = palette.accentChampagne,
                        backgroundColor = palette.progressTrack,
                    ),
                )
            }
        }
    }
}

@Composable
private fun CountdownHudCard(
    countdownSeconds: Int,
    palette: NordicGlassPalette,
    modifier: Modifier = Modifier,
) {
    val cardShape = RoundedCornerShape(24.dp)
    val displayNumber = countdownSeconds.coerceAtLeast(1).toString()

    Column(
        modifier = modifier
            .widthIn(min = 310.dp, max = SpatialUiLayout.MINIGAME_HUD_WIDTH_DP.dp)
            .clip(cardShape)
            .backgroundMaterial(true, Material.Regular)
            .background(palette.surfaceBrush)
            .border(0.5.dp, palette.hairlineBorder, cardShape)
            .padding(horizontal = 24.dp, vertical = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(104.dp)
                .clip(CircleShape)
                .background(palette.activeFill)
                .border(0.75.dp, palette.activeBorder, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = displayNumber,
                fontSize = 56.sp,
                fontWeight = FontWeight.Light,
                color = palette.textPrimary,
            )
        }

        Text(
            text = "准备开始 · 收集礼物装扮圣诞树",
            style = PicoTheme.typography.bodyMedium,
            color = palette.textSecondary,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun PlayingHudCard(
    miniGame: MiniGameState,
    palette: NordicGlassPalette,
    topperTargetScore: Int,
    modifier: Modifier = Modifier,
) {
    val cardShape = RoundedCornerShape(24.dp)
    val urgent = UiFormatting.isCountdownUrgent(miniGame.timeRemainingSec)
    val countdownText = UiFormatting.formatCountdownSeconds(miniGame.timeRemainingSec)
    val comboBadge = UiFormatting.formatComboBadge(miniGame.combo)
    val progress = UiFormatting.computeTopperProgress(miniGame.score, topperTargetScore)
    val unlocked = miniGame.meetsTopperUnlockThreshold || miniGame.score >= topperTargetScore

    Column(
        modifier = modifier
            .widthIn(min = 340.dp, max = SpatialUiLayout.MINIGAME_HUD_WIDTH_DP.dp)
            .clip(cardShape)
            .backgroundMaterial(true, Material.Regular)
            .background(palette.surfaceBrush)
            .border(
                width = 0.5.dp,
                color = if (urgent) palette.urgentAccent.copy(alpha = 0.65f) else palette.hairlineBorder,
                shape = cardShape,
            )
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header: title + combo badge
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "雪球挑战",
                style = PicoTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                color = palette.textPrimary,
            )
            if (comboBadge != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(palette.activeFill)
                        .border(0.5.dp, palette.activeBorder, RoundedCornerShape(50))
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = "连击 $comboBadge",
                        style = PicoTheme.typography.labelSmall,
                        color = palette.accentChampagne,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            } else {
                Text(
                    text = "已获礼饰 ${miniGame.earnedGifts.size}",
                    style = PicoTheme.typography.labelSmall,
                    color = palette.accentSoftGlow,
                )
            }
        }

        // Minimalist 3-column telemetry strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HudMetricTile(
                label = "剩余时间",
                value = countdownText,
                valueColor = if (urgent) palette.urgentAccent else palette.textPrimary,
                palette = palette,
                modifier = Modifier.weight(1f),
            )
            HudMetricTile(
                label = "得分",
                value = UiFormatting.formatScore(miniGame.score),
                valueColor = palette.accentChampagne,
                palette = palette,
                modifier = Modifier.weight(1.15f),
            )
            HudMetricTile(
                label = "已获礼饰",
                value = "${miniGame.earnedGifts.size}",
                valueColor = palette.accentSoftGlow,
                palette = palette,
                modifier = Modifier.weight(1f),
            )
        }

        // Subtle topper unlock progress bar
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                text = UiFormatting.formatTopperProgressLabel(
                    score = miniGame.score,
                    targetScore = topperTargetScore,
                    unlocked = unlocked,
                ),
                style = PicoTheme.typography.labelSmall,
                color = if (unlocked) palette.accentChampagne else palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth(),
                colors = LinearProgressDefaults.linearProgressColors(
                    indicatorColor = if (unlocked) palette.accentChampagne else palette.accentSoftGlow,
                    backgroundColor = palette.progressTrack,
                ),
            )
        }

        HorizontalDivider(color = palette.dividerColor, thickness = 0.5.dp)

        // Subtle 1-line operational cue
        Text(
            text = "捏雪堆搓球 · 轻甩或点击雪怪掷出",
            style = PicoTheme.typography.labelSmall,
            color = palette.textTertiary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HarvestResultCard(
    miniGame: MiniGameState,
    palette: NordicGlassPalette,
    goldenTopperUnlocked: Boolean,
    onClaimToTree: () -> Unit,
    onPlayAgain: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val rank = UiFormatting.computeRank(miniGame.score)
    val cardShape = RoundedCornerShape(24.dp)

    Column(
        modifier = modifier
            .widthIn(min = 350.dp, max = SpatialUiLayout.MINIGAME_HUD_WIDTH_DP.dp)
            .clip(cardShape)
            .backgroundMaterial(true, Material.Regular)
            .background(palette.surfaceBrush)
            .border(0.5.dp, palette.activeBorder, cardShape)
            .padding(horizontal = 22.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = "本次收获",
            style = PicoTheme.typography.labelMedium,
            color = palette.textSecondary,
            letterSpacing = 1.2.sp,
        )

        // Minimalist rank medal + score summary
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(palette.activeFill)
                    .border(0.75.dp, palette.activeBorder, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = rank.code,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.accentChampagne,
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = UiFormatting.formatRankHeadline(rank),
                    style = PicoTheme.typography.titleLarge,
                    fontWeight = FontWeight.Medium,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "本局得分 ${UiFormatting.formatScore(miniGame.score)} · 最高 ${UiFormatting.formatScore(miniGame.bestScore)}",
                    style = PicoTheme.typography.bodySmall,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Earned gifts harvest panel
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(palette.inactiveFill)
                .border(0.5.dp, palette.inactiveBorder, RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "获得圣诞挂饰",
                    style = PicoTheme.typography.labelSmall,
                    color = palette.textSecondary,
                )
                Text(
                    text = "共 ${miniGame.earnedGifts.size} 件",
                    style = PicoTheme.typography.labelMedium,
                    color = palette.accentChampagne,
                    fontWeight = FontWeight.Medium,
                )
            }
            Text(
                text = UiFormatting.formatEarnedGiftsSummary(miniGame.earnedGifts),
                style = PicoTheme.typography.bodySmall,
                color = palette.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (miniGame.unlockedTopperThisRound || goldenTopperUnlocked) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = if (miniGame.unlockedTopperThisRound) {
                        "◈ 已解锁限定「金星树顶」，回到工坊自动点亮"
                    } else {
                        "◈ 限定「金星树顶」已收录至工坊"
                    },
                    style = PicoTheme.typography.labelSmall,
                    color = palette.accentSoftGlow,
                )
            }
        }

        HorizontalDivider(color = palette.dividerColor, thickness = 0.5.dp)

        // Two restrained action buttons: 带回装扮圣诞树 & 再来一局
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val primaryShape = RoundedCornerShape(14.dp)
            Box(
                modifier = Modifier
                    .weight(1.35f)
                    .clip(primaryShape)
                    .background(palette.heroFill)
                    .border(0.75.dp, palette.heroBorder, primaryShape)
                    .clickable(onClick = onClaimToTree)
                    .padding(horizontal = 12.dp, vertical = 11.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "带回装扮圣诞树",
                    style = PicoTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    maxLines = 1,
                )
            }

            Box(
                modifier = Modifier
                    .weight(0.95f)
                    .clip(primaryShape)
                    .background(palette.inactiveFill)
                    .border(0.5.dp, palette.hairlineBorder, primaryShape)
                    .clickable(onClick = onPlayAgain)
                    .padding(horizontal = 12.dp, vertical = 11.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "再来一局",
                    style = PicoTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = palette.textSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun HudMetricTile(
    label: String,
    value: String,
    valueColor: Color,
    palette: NordicGlassPalette,
    modifier: Modifier = Modifier,
) {
    val tileShape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .clip(tileShape)
            .background(palette.inactiveFill)
            .border(0.5.dp, palette.inactiveBorder, tileShape)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = PicoTheme.typography.labelSmall,
            color = palette.textTertiary,
            maxLines = 1,
        )
        Text(
            text = value,
            fontSize = 22.sp,
            fontWeight = FontWeight.Medium,
            color = valueColor,
            maxLines = 1,
        )
    }
}
