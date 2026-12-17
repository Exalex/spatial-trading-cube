package com.picoapp.spatialtradingcube.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.picoapp.spatialtradingcube.contract.HighTechMode
import com.picoapp.spatialtradingcube.contract.LiveFeedSource
import com.picoapp.spatialtradingcube.contract.TradingAction
import com.picoapp.spatialtradingcube.contract.TradingUiState

/**
 * V9 Sleek 5-Pill Native PICO OS 6 `Material.Regular` Foreground Bar
 * (`616.dp × 100.dp`, `cornerRadius = 38.dp`).
 *
 * Single crisp `eye_hand` row (`64.dp` button height, `10.dp` spacing, `spatialHoverEffect()`):
 * - `[天际线]` (`SetHighTechMode(OBSIDIAN_SKYLINE)`)
 * - `[全息台]` (`SetHighTechMode(VOLUMETRIC_CONSOLE)`)
 * - `[观测台]` (`SetHighTechMode(HOLOGRAPHIC_OBSERVATORY)`)
 * - `[切标的]` (`CycleActiveSlot(1)`)
 * - `[归位]` (`ResetAllPoses`)
 * Plus clean single-line live provenance & mandatory compliance caption underneath.
 */
@Composable
fun TradingControlPanel(
    state: TradingUiState,
    onAction: (TradingAction) -> Unit,
    onExitToSharedSpace: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val hasLiveFeed = state.vaultSlots.any { it.liveSource != LiveFeedSource.SIMULATED } ||
        state.klineSeries.values.any { it.liveSource != LiveFeedSource.SIMULATED }

    val captionText = if (hasLiveFeed) {
        "LIVE 腾讯财经 · Gate 真实 60 根 K 线 · 12 标的实时全览 · 纯行情可视化非投资建议"
    } else {
        "SIM 仿真 60 根 K 线 · 12 标的实时全览 · 纯行情可视化非投资建议"
    }

    Box(
        modifier = modifier
            .width(if (onExitToSharedSpace != null) 700.dp else 616.dp)
            .height(100.dp)
            .background(Color.Transparent)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(5.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Single sleek 5-pill eye_hand row (64.dp height, 10.dp spacing)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                VaultOrnamentPill(
                    label = "天际线",
                    active = state.highTechMode == HighTechMode.OBSIDIAN_SKYLINE,
                    accentSurface = TradingColors.ActiveCtaSurface,
                    height = 64.dp,
                    fontSize = 15.5.sp,
                    horizontalPadding = 10.dp,
                    modifier = Modifier.weight(1.05f),
                    onClick = {
                        onAction(TradingAction.SetHighTechMode(HighTechMode.OBSIDIAN_SKYLINE))
                    },
                )

                VaultOrnamentPill(
                    label = "全息台",
                    active = state.highTechMode == HighTechMode.VOLUMETRIC_CONSOLE,
                    accentSurface = TradingColors.ActiveCtaSurface,
                    height = 64.dp,
                    fontSize = 15.5.sp,
                    horizontalPadding = 10.dp,
                    modifier = Modifier.weight(1.05f),
                    onClick = {
                        onAction(TradingAction.SetHighTechMode(HighTechMode.VOLUMETRIC_CONSOLE))
                    },
                )

                VaultOrnamentPill(
                    label = "观测台",
                    active = state.highTechMode == HighTechMode.HOLOGRAPHIC_OBSERVATORY,
                    accentSurface = TradingColors.ActiveCtaSurface,
                    height = 64.dp,
                    fontSize = 15.5.sp,
                    horizontalPadding = 10.dp,
                    modifier = Modifier.weight(1.05f),
                    onClick = {
                        onAction(TradingAction.SetHighTechMode(HighTechMode.HOLOGRAPHIC_OBSERVATORY))
                    },
                )

                VaultOrnamentPill(
                    label = "切标的",
                    active = false,
                    accentSurface = TradingColors.ActiveCtaSurface,
                    height = 64.dp,
                    fontSize = 15.5.sp,
                    horizontalPadding = 10.dp,
                    modifier = Modifier.weight(1.05f),
                    onClick = {
                        onAction(TradingAction.CycleActiveSlot(1))
                    },
                )

                VaultOrnamentPill(
                    label = "归位",
                    active = false,
                    accentSurface = TradingColors.ActiveCtaSurface,
                    height = 64.dp,
                    fontSize = 15.5.sp,
                    horizontalPadding = 10.dp,
                    modifier = Modifier.weight(0.80f),
                    onClick = {
                        onAction(TradingAction.ResetAllPoses)
                    },
                )

                if (onExitToSharedSpace != null) {
                    VaultOrnamentPill(
                        label = "多窗口",
                        active = true,
                        accentSurface = TradingColors.DeepSapphire,
                        height = 64.dp,
                        fontSize = 15.sp,
                        horizontalPadding = 10.dp,
                        modifier = Modifier.weight(0.95f),
                        onClick = onExitToSharedSpace,
                    )
                }
            }

            // Clean bottom live feed provenance + compliance caption
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            if (hasLiveFeed) TradingColors.DeepEmerald else TradingColors.DeepAmber,
                        ),
                )
                Text(
                    text = captionText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = TradingColors.InkSecondary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
