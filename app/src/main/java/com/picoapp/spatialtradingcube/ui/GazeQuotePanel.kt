package com.picoapp.spatialtradingcube.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.picoapp.spatialtradingcube.contract.AnomalyKind
import com.picoapp.spatialtradingcube.contract.LiveFeedSource
import com.picoapp.spatialtradingcube.contract.TradingAction
import com.picoapp.spatialtradingcube.contract.VaultSlabState
import com.picoapp.spatialtradingcube.contract.WingSlot
import java.util.Locale

/**
 * V4 Whisper-Thin Pulled-Out Crystal Slab Telemetry Badge (`324.dp × 112.dp`).
 *
 * Floats cleanly above the currently active pulled-out crystal slab on native `Material.Regular`
 * frosted glass with crisp daytime charcoal typography (`#141824`), live Tencent/Binance source
 * badge, tabular price & 24h delta, plus compact `eye_hand` actions (`收回归槽` / `⚡ 预警`).
 */
@Composable
fun GazeQuotePanel(
    slot: VaultSlabState?,
    onAction: (TradingAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeSlot = slot ?: VaultSlabState(
        slotIndex = 0,
        symbol = "BTC-USDT",
        displayName = "比特币",
        marketTag = "CRYPTO",
        price = 94250.0,
        change24hPct = 1.42,
        liveSource = LiveFeedSource.SIMULATED,
        isPulledOut = true,
    )

    val isUp = activeSlot.change24hPct >= 0.0
    val deltaColor = if (isUp) TradingColors.DeepEmerald else TradingColors.DeepCrimson
    val deltaBg = if (isUp) TradingColors.DeepEmeraldBg else TradingColors.DeepCrimsonBg

    val sourceColor = when (activeSlot.liveSource) {
        LiveFeedSource.LIVE_TENCENT,
        LiveFeedSource.LIVE_EASTMONEY,
        LiveFeedSource.LIVE_SINA,
        -> TradingColors.DeepSapphire
        LiveFeedSource.LIVE_OKX,
        LiveFeedSource.LIVE_GATE,
        LiveFeedSource.LIVE_BINANCE,
        -> TradingColors.DeepEmerald
        LiveFeedSource.SIMULATED -> TradingColors.DeepAmber
    }
    val sourceBg = when (activeSlot.liveSource) {
        LiveFeedSource.LIVE_TENCENT,
        LiveFeedSource.LIVE_EASTMONEY,
        LiveFeedSource.LIVE_SINA,
        -> TradingColors.DeepSapphireBg
        LiveFeedSource.LIVE_OKX,
        LiveFeedSource.LIVE_GATE,
        LiveFeedSource.LIVE_BINANCE,
        -> TradingColors.DeepEmeraldBg
        LiveFeedSource.SIMULATED -> TradingColors.DeepAmberBg
    }

    Box(
        modifier = modifier
            .width(408.dp)
            .height(120.dp)
            .background(Color.Transparent)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            // Row 1: Symbol + Chinese Name + Live Provenance Badge (zero right-edge clipping)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${activeSlot.symbol} · ${activeSlot.displayName}",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = TradingColors.InkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(sourceBg)
                        .border(1.2.dp, sourceColor.copy(alpha = 0.72f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = activeSlot.liveSource.badgeZh,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = SpatialMonoFamily,
                        color = sourceColor,
                        maxLines = 1,
                    )
                }
            }

            // Row 2: Crisp Tabular Price + Deep Jewel 24h % Badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = formatMarketPrice(activeSlot.price, activeSlot.marketTag),
                    fontSize = 23.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = SpatialMonoFamily,
                    color = TradingColors.InkPrimary,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(deltaBg)
                        .border(1.2.dp, deltaColor.copy(alpha = 0.78f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = String.format(
                            Locale.US,
                            "%s%.2f%%",
                            if (isUp) "+" else "",
                            activeSlot.change24hPct,
                        ),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = SpatialMonoFamily,
                        color = deltaColor,
                        maxLines = 1,
                    )
                }
            }

            // Row 3: Compact Interactive Slab Actions (equal weight, zero clipping)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CompactGlassChip(
                    label = if (activeSlot.isPulledOut) "↓ 收回归槽" else "↑ 抽出晶块",
                    primaryDark = false,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (activeSlot.isPulledOut) {
                            onAction(TradingAction.DockSlab(activeSlot.slotIndex))
                        } else {
                            onAction(TradingAction.PullOutSlab(activeSlot.slotIndex))
                        }
                    },
                )

                CompactGlassChip(
                    label = "⚡ 异动归因",
                    primaryDark = true,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        onAction(
                            TradingAction.TriggerDemoAnomaly(
                                wing = if (activeSlot.slotIndex % 2 == 0) WingSlot.LEFT else WingSlot.RIGHT,
                                kind = AnomalyKind.BREAKOUT_SPIKE,
                            ),
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun CompactGlassChip(
    label: String,
    primaryDark: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(999.dp)
    val bg = if (primaryDark) TradingColors.ActiveCtaSurface else TradingColors.SubtleChipFill
    val fg = if (primaryDark) TradingColors.OnDarkSurface else TradingColors.InkPrimary
    val border = if (primaryDark) TradingColors.ActiveCtaSurface else TradingColors.SubtleChipBorder

    Box(
        modifier = modifier
            .height(30.dp)
            .clip(shape)
            .background(bg)
            .border(1.dp, border, shape)
            .spatialHoverEffect()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = fg,
            maxLines = 1,
        )
    }
}
