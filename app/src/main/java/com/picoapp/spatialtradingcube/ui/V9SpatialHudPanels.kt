package com.picoapp.spatialtradingcube.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.picoapp.spatialtradingcube.contract.HighTechMode
import com.picoapp.spatialtradingcube.contract.KlineSeriesData
import com.picoapp.spatialtradingcube.contract.LiveFeedSource
import com.picoapp.spatialtradingcube.contract.V9StageLayout
import com.picoapp.spatialtradingcube.contract.VaultSlabState
import java.util.Locale

private val V9TextPrimary = Color(0xFFF8FAFC)
private val V9TextSilver = Color(0xFFE2E8F0)
private val V9TextMuted = Color(0xFF94A3B8)
private val V9Emerald = Color(0xFF2EE59D)
private val V9EmeraldBg = Color(0x3800D084)
private val V9Ruby = Color(0xFFFF6B81)
private val V9RubyBg = Color(0x38F43F5E)
private val V9Gold = Color(0xFFF5B041)
private val V9Cyan = Color(0xFF38BDF8)
private val V9ObsidianFill = Color(0xE6090D14)
private val V9ObsidianKey = Color(0xEC0B0F17)
private val V9HeaderScrim = Color(0xC8090D14)
private val V9TickScrim = Color(0x8C090D14)
private val V9SilverBevel = Color(0x3AE2E8F0)
private val V9GunmetalDivider = Color(0x4A475569)

/** Converts full feed ticker into crisp institutional deck code (`BTC-USDT` -> `BTC`, `00700.HK` -> `00700`). */
fun shortTickerLabel(symbol: String): String =
    symbol
        .removeSuffix("-USDT")
        .removeSuffix(".HK")
        .removeSuffix(".SH")
        .removeSuffix(".SZ")

private fun formatCompactPct(changePct: Double, decimals: Int = 1): String =
    String.format(Locale.US, "%s%.${decimals}f%%", if (changePct >= 0.0) "+" else "", changePct)

/**
 * V9 Frameless Top Live Telemetry Header (`500.dp × 56.dp`, `Material.None`).
 *
 * Floats cleanly centered above the open-air 3D K-line stage (`layout.headerPos`):
 * `NVDA · 英伟达  $142.84  +2.14%  ● LIVE 腾讯财经` — crisp `#F8FAFC` tabular typography
 * inside a whisper-dark tight optical pill (`Color(0x78090D14)`), ZERO bulky window box.
 */
@Composable
fun V9TopLiveHeader(
    slot: VaultSlabState,
    livePrice: Double,
    liveSource: LiveFeedSource,
    modifier: Modifier = Modifier,
) {
    val isUp = slot.change24hPct >= 0.0
    val signalColor = if (isUp) V9Emerald else V9Ruby
    val signalBg = if (isUp) V9EmeraldBg else V9RubyBg
    val isLive = liveSource != LiveFeedSource.SIMULATED
    val liveDotColor = if (isLive) V9Emerald else V9Gold
    val liveLabel = when (liveSource) {
        LiveFeedSource.LIVE_TENCENT -> "LIVE 腾讯财经"
        LiveFeedSource.LIVE_OKX -> "LIVE OKX"
        LiveFeedSource.LIVE_GATE -> "LIVE Gate"
        LiveFeedSource.LIVE_BINANCE -> "LIVE Binance"
        LiveFeedSource.SIMULATED -> "SIM 仿真"
    }
    val priceText = if (livePrice > 0.0) formatMarketPrice(livePrice, slot.marketTag) else "--"
    val pillShape = RoundedCornerShape(12.dp)

    Box(
        modifier = modifier
            .width(500.dp)
            .height(56.dp)
            .background(Color.Transparent),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .clip(pillShape)
                .background(V9HeaderScrim)
                .border(0.7.dp, V9SilverBevel, pillShape)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${shortTickerLabel(slot.symbol)} · ${slot.displayName}",
                fontSize = 15.5.sp,
                fontWeight = FontWeight.ExtraBold,
                color = V9TextPrimary,
                maxLines = 1,
                softWrap = false,
            )

            Text(
                text = priceText,
                fontSize = 17.5.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = SpatialMonoFamily,
                color = V9TextPrimary,
                maxLines = 1,
                softWrap = false,
            )

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(signalBg)
                    .border(0.8.dp, signalColor.copy(alpha = 0.72f), RoundedCornerShape(7.dp))
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            ) {
                Text(
                    text = formatCompactPct(slot.change24hPct, decimals = 2),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = SpatialMonoFamily,
                    color = signalColor,
                    maxLines = 1,
                    softWrap = false,
                )
            }

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0x520B111C))
                    .border(0.7.dp, liveDotColor.copy(alpha = 0.65f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(liveDotColor),
                )
                Text(
                    text = liveLabel,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = SpatialMonoFamily,
                    color = V9TextSilver,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/**
 * V9 Frameless Right-Edge 4-Level Price Axis + Dynamic Live Price Pill (`122.dp × 270.dp`, `Material.None`).
 *
 * Aligns cleanly along the right edge of the open-air 44-candle 3D stage (`layout.priceAxisPos`):
 * - 4 razor-sharp aligned tabular price levels (`highPrice`, `midHighPrice`, `midLowPrice`, `lowPrice`)
 * - Glowing live current-price pill dynamically positioned at `layout.livePriceNormY` (`#38BDF8` glacier cyan
 *   in `HOLOGRAPHIC_OBSERVATORY` meeting the horizontal cyan laser beam; `#00D084` / `#F43F5E` in Skyline/Console).
 */
@Composable
fun V9RightPriceAxis(
    layout: V9StageLayout,
    marketTag: String,
    isUp: Boolean,
    mode: HighTechMode,
    modifier: Modifier = Modifier,
) {
    val totalHeightDp = 270f
    val pillHeightDp = 26f
    val liveAccent = when {
        mode == HighTechMode.HOLOGRAPHIC_OBSERVATORY -> V9Cyan
        isUp -> V9Emerald
        else -> V9Ruby
    }
    val livePillBg = when {
        mode == HighTechMode.HOLOGRAPHIC_OBSERVATORY -> Color(0xD80A2538)
        isUp -> Color(0xD8062B1E)
        else -> Color(0xD8350B16)
    }
    val clampedNormY = layout.livePriceNormY.coerceIn(0.05f, 0.95f)
    val liveOffsetYDp = ((1f - clampedNormY) * (totalHeightDp - pillHeightDp)).dp

    val ticks = listOf(
        layout.highPrice,
        layout.midHighPrice,
        layout.midLowPrice,
        layout.lowPrice,
    )

    Box(
        modifier = modifier
            .width(122.dp)
            .height(270.dp)
            .background(Color.Transparent),
    ) {
        // 4 aligned tabular reference ticks
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(vertical = 4.dp, horizontal = 2.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.Start,
        ) {
            ticks.forEach { price ->
                val tickShape = RoundedCornerShape(6.dp)
                Box(
                    modifier = Modifier
                        .clip(tickShape)
                        .background(V9TickScrim)
                        .border(0.5.dp, Color(0x2AE2E8F0), tickShape)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = if (price > 0.0) formatMarketPrice(price, marketTag) else "--",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = SpatialMonoFamily,
                        color = V9TextSilver,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }

        // Dynamic glowing live current-price pill positioned at exact normalized candle height
        if (layout.livePrice > 0.0) {
            val liveShape = RoundedCornerShape(7.dp)
            Row(
                modifier = Modifier
                    .offset(x = 0.dp, y = liveOffsetYDp)
                    .height(26.dp)
                    .clip(liveShape)
                    .background(livePillBg)
                    .border(1.2.dp, liveAccent, liveShape)
                    .padding(horizontal = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(liveAccent),
                )
                Text(
                    text = formatMarketPrice(layout.livePrice, marketTag),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = SpatialMonoFamily,
                    color = V9TextPrimary,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/**
 * V9 Mode 1 (`OBSIDIAN_SKYLINE`) Interactive 6-Tower Wing Label Strip (`212.dp × 104.dp`, `Material.None`).
 *
 * Mounted directly along the front rim of the Left 6 (`0..5`) and Right 6 (`6..11`) obsidian skyscraper
 * prisms on the curved titanium bridge so every single one of the 12 towers is immediately identifiable
 * and tappable (`spatialHoverEffect()`) to switch the center open-air 3D K-line stage.
 */
@Composable
fun V9SkylineTowerLabels(
    slots: List<VaultSlabState>,
    activeSlotIndex: Int,
    onSelectSlot: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val topRow = slots.take(3)
    val bottomRow = slots.drop(3).take(3)

    Column(
        modifier = modifier
            .width(212.dp)
            .height(86.dp)
            .background(Color.Transparent)
            .padding(horizontal = 2.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        listOf(topRow, bottomRow).forEach { rowSlots ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                rowSlots.forEach { slot ->
                    val isSelected = slot.slotIndex == activeSlotIndex
                    val isUp = slot.change24hPct >= 0.0
                    val signalColor = if (isUp) V9Emerald else V9Ruby
                    val shape = RoundedCornerShape(7.dp)
                    val borderColor = when {
                        isSelected -> V9Gold
                        else -> Color(0x44CBD5E1)
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(shape)
                            .background(if (isSelected) Color(0xF0151C28) else V9ObsidianFill)
                            .border(if (isSelected) 1.3.dp else 0.7.dp, borderColor, shape)
                            .spatialHoverEffect()
                            .clickable(role = Role.Button) { onSelectSlot(slot.slotIndex) },
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                text = shortTickerLabel(slot.symbol),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (isSelected) V9Gold else V9TextPrimary,
                                maxLines = 1,
                                softWrap = false,
                            )
                            Text(
                                text = formatCompactPct(slot.change24hPct, decimals = 1),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = SpatialMonoFamily,
                                color = signalColor,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }

                        // Bottom emerald / ruby laser edge accent
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(2.dp)
                                .background(if (isSelected) V9Gold else signalColor.copy(alpha = 0.85f)),
                        )
                    }
                }
            }
        }
    }
}

/**
 * V9 Mode 2 (`VOLUMETRIC_CONSOLE`) 35° Front Bezel 12-Tile Anodized Ticker Strip
 * (`680.dp × 58.dp`, `Material.None`).
 *
 * Flush-mounted along the angled brushed-titanium front chamfer of `console_obsidian_body.glb`.
 * Renders all 12 assets as adjacent matte carbon-obsidian keys with luminous emerald/ruby bottom LED
 * hairlines; active key illuminates with a crisp gold/ice border; tap ANY key to switch!
 */
@Composable
fun V9ConsoleBezelTickerBar(
    slots: List<VaultSlabState>,
    activeSlotIndex: Int,
    onSelectSlot: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val barShape = RoundedCornerShape(6.dp)
    Row(
        modifier = modifier
            .width(680.dp)
            .height(58.dp)
            .clip(barShape)
            .background(Color(0xF0070A10))
            .border(1.dp, V9GunmetalDivider, barShape)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        slots.take(12).forEach { slot ->
            val isSelected = slot.slotIndex == activeSlotIndex
            val isUp = slot.change24hPct >= 0.0
            val signalColor = if (isUp) V9Emerald else V9Ruby
            val tileShape = RoundedCornerShape(4.dp)

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(tileShape)
                    .background(if (isSelected) Color(0xFF172030) else V9ObsidianKey)
                    .border(
                        width = if (isSelected) 1.3.dp else 0.6.dp,
                        color = if (isSelected) V9Gold else Color(0x36475569),
                        shape = tileShape,
                    )
                    .spatialHoverEffect()
                    .clickable(role = Role.Button) { onSelectSlot(slot.slotIndex) },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 2.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = shortTickerLabel(slot.symbol),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (isSelected) V9TextPrimary else V9TextSilver,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Text(
                        text = formatCompactPct(slot.change24hPct, decimals = 1),
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = SpatialMonoFamily,
                        color = signalColor,
                        maxLines = 1,
                        softWrap = false,
                    )
                }

                // Bottom LED hairline strip
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(2.5.dp)
                        .background(if (isSelected) V9Gold else signalColor),
                )
            }
        }
    }
}

/**
 * V9 Mode 3 (`HOLOGRAPHIC_OBSERVATORY`) Tilted 3×4 Smoked-Sapphire Crystal Deck Matrix
 * (`580.dp × 252.dp`, `Material.None`).
 *
 * Flush-mounted atop `observatory_deck_frame.glb` (tilted `+16°`). Every cell renders a chamfered
 * dark-smoked sapphire tile with crisp ticker, live `%`, and an 8-column Compose `Canvas` rising
 * emerald/ruby micro-energy bar. Active tile glows electric glacier-cyan (`#38BDF8`) matching the
 * twin vertical cyan optical beams projecting into the open-air 3D K-line corridor above!
 */
@Composable
fun V9ObservatoryDeckMatrix(
    slots: List<VaultSlabState>,
    klineSeries: Map<String, KlineSeriesData>,
    activeSlotIndex: Int,
    onSelectSlot: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .width(580.dp)
            .height(252.dp)
            .background(Color.Transparent)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (rowIdx in 0 until 3) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (colIdx in 0 until 4) {
                    val idx = rowIdx * 4 + colIdx
                    val slot = slots.getOrNull(idx)
                    if (slot != null) {
                        ObservatoryDeckTile(
                            slot = slot,
                            series = klineSeries[slot.symbol],
                            isSelected = slot.slotIndex == activeSlotIndex,
                            onClick = { onSelectSlot(slot.slotIndex) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ObservatoryDeckTile(
    slot: VaultSlabState,
    series: KlineSeriesData?,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isUp = slot.change24hPct >= 0.0
    val signalColor = if (isUp) V9Emerald else V9Ruby
    val tileShape = RoundedCornerShape(9.dp)
    val bgColor = if (isSelected) Color(0xE8102336) else Color(0xDC0A101A)
    val borderColor = if (isSelected) V9Cyan else Color(0x4664748B)
    val barHeights = extractMiniEnergyBars(series, isUp)

    Box(
        modifier = modifier
            .clip(tileShape)
            .background(bgColor)
            .border(width = if (isSelected) 2.dp else 0.9.dp, color = borderColor, shape = tileShape)
            .spatialHoverEffect()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(3.dp),
                horizontalAlignment = Alignment.Start,
            ) {
                Text(
                    text = shortTickerLabel(slot.symbol),
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (isSelected) V9TextPrimary else V9TextSilver,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    text = formatCompactPct(slot.change24hPct, decimals = 2),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = SpatialMonoFamily,
                    color = if (isSelected) V9Cyan else signalColor,
                    maxLines = 1,
                    softWrap = false,
                )
            }

            // 8-column miniature luminous energy sparkbars matching approved Observatory still
            Canvas(
                modifier = Modifier
                    .width(50.dp)
                    .height(34.dp),
            ) {
                val count = barHeights.size
                val gap = 2.dp.toPx()
                val barW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2f)
                val barColor = if (isSelected) V9Cyan else signalColor
                val dimColor = barColor.copy(alpha = 0.25f)

                for (i in 0 until count) {
                    val norm = barHeights[i].coerceIn(0.18f, 1.0f)
                    val x = i * (barW + gap)
                    val h = size.height * norm
                    val topY = if (isUp) size.height - h else 0f

                    drawRoundRect(
                        color = dimColor,
                        topLeft = Offset(x, 0f),
                        size = Size(barW, size.height),
                        cornerRadius = CornerRadius(1.5f, 1.5f),
                    )
                    drawRoundRect(
                        color = barColor.copy(alpha = 0.55f + 0.45f * (i / (count - 1f).coerceAtLeast(1f))),
                        topLeft = Offset(x, topY),
                        size = Size(barW, h),
                        cornerRadius = CornerRadius(1.5f, 1.5f),
                    )
                }
            }
        }
    }
}

/** Extracts 8 clean normalized heights (`0.22..1.0`) from real recent bars for each Observatory tile. */
private fun extractMiniEnergyBars(series: KlineSeriesData?, isUp: Boolean): FloatArray {
    val bars = series?.bars?.takeLast(8).orEmpty()
    if (bars.size >= 4) {
        val minC = bars.minOf { it.close }
        val maxC = bars.maxOf { it.close }
        val span = (maxC - minC).coerceAtLeast(1e-6)
        return FloatArray(8) { idx ->
            val srcIdx = ((idx / 7f) * (bars.lastIndex)).toInt().coerceIn(0, bars.lastIndex)
            val norm = ((bars[srcIdx].close - minC) / span).toFloat()
            0.26f + norm * 0.72f
        }
    }
    return if (isUp) {
        floatArrayOf(0.28f, 0.36f, 0.42f, 0.50f, 0.62f, 0.72f, 0.85f, 0.96f)
    } else {
        floatArrayOf(0.90f, 0.78f, 0.72f, 0.60f, 0.54f, 0.42f, 0.34f, 0.28f)
    }
}
