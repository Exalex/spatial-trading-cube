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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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

// V12.1 Authentic ~2006 Chinese Securities Brokerage LED Big Board Palette (STRICT Red-Up / Green-Down)
private val LedVoidBg = Color(0xFF020304)
private val LedBoardBg = Color(0xFE040607)
private val LedStripBg = Color(0xFF0B0E11)
private val LedRowAltBg = Color(0xFF080B0E)
private val LedSelectedBg = Color(0xFF2B100C)
private val LedRedBright = Color(0xFFFF3B30)
private val LedRedCellBg = Color(0x3C4A0C0A)
private val LedGreenBright = Color(0xFF1EE86C)
private val LedGreenCellBg = Color(0x36073B1C)
private val LedYellow = Color(0xFFFFD43B)
private val LedYellowDim = Color(0xFFC9A83E)
private val LedAmber = Color(0xFFF2A83B)
private val LedCream = Color(0xFFF7F0E0)
private val LedMuted = Color(0xFF8C949E)
private val LedCrimsonRule = Color(0xFF8A201B)
private val LedSubtleRule = Color(0xFF242A30)
private val LedScrim = Color(0xEB06080A)
private val LedTickScrim = Color(0xD8070A0C)

/** Converts full feed ticker into crisp institutional deck code (`BTC-USDT` -> `BTC`, `00700.HK` -> `00700`, `399001.SZ` -> `399001`). */
fun shortTickerLabel(symbol: String): String =
    symbol
        .removeSuffix("-USDT")
        .removeSuffix(".HK")
        .removeSuffix(".SH")
        .removeSuffix(".SZ")

private fun formatCompactPct(changePct: Double, decimals: Int = 2): String =
    String.format(Locale.US, "%s%.${decimals}f%%", if (changePct >= 0.0) "+" else "", changePct)

private fun formatLedBoardPrice(price: Double, marketTag: String): String {
    if (price <= 0.0) return "--"
    return when {
        price >= 10000.0 -> String.format(Locale.US, "%.2f", price)
        price >= 1000.0 -> String.format(Locale.US, "%.2f", price)
        else -> String.format(Locale.US, "%.2f", price)
    }
}

private fun formatLedSourceZh(liveSource: LiveFeedSource): String = when (liveSource) {
    LiveFeedSource.LIVE_TENCENT -> "LIVE 腾讯财经"
    LiveFeedSource.LIVE_OKX -> "LIVE OKX"
    LiveFeedSource.LIVE_GATE -> "LIVE Gate"
    LiveFeedSource.LIVE_BINANCE -> "LIVE Binance"
    LiveFeedSource.LIVE_EASTMONEY -> "LIVE 东方财富"
    LiveFeedSource.LIVE_SINA -> "LIVE 新浪财经"
    LiveFeedSource.SIMULATED -> "SIM 仿真"
}

/**
 * V12.1 Giant Wall-Mounted ~2006 Chinese Securities Brokerage LED Dot-Matrix Big Board
 * (`1920.dp × 560.dp`, physical size `4.98m × 1.45m` inside the 5.20m brushed-aluminum front-wall housing).
 *
 * Layout follows real 2006 brokerage LED walls:
 * 1. Top 34.dp red LED electronic crawl/provenance ribbon
 * 2. Oversized 106.dp 4-index hero band (`上证指数 / 深证成指 / 恒生指数 / 标普500`) with big glowing digits
 * 3. 3-column × 6-row (=18 global symbols) crisp tabular LED quote board with subtle dot-matrix texture,
 *    yellow LED column labels, red-Up / green-Down glowing price & pct cells — every row eye-hover & pinch-clickable
 * 4. Bottom classic 28.dp brokerage LED terminal status strip
 */
@Composable
fun V12Cn2006LedBigBoard(
    slots: List<VaultSlabState>,
    activeSlotIndex: Int,
    onSelectSlot: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val bySymbol = slots.associateBy { it.symbol }
    fun pick(symbols: List<String>, fallbackStart: Int): List<VaultSlabState> {
        val picked = symbols.mapNotNull { bySymbol[it] }
        return if (picked.size == 6) picked else slots.drop(fallbackStart).take(6)
    }

    val col1 = pick(listOf("000001.SH", "399001.SZ", "000300.SH", "HSI", "00700.HK", "BTC-USDT"), 0)
    val col2 = pick(listOf("NVDA", "AAPL", "MSFT", "TSLA", "META", "ETH-USDT"), 6)
    val col3 = pick(listOf("SPX", "IXIC", "DJI", "AMZN", "GOOGL", "AVGO"), 12)

    val topIndices = listOfNotNull(
        bySymbol["000001.SH"],
        bySymbol["399001.SZ"],
        bySymbol["HSI"],
        bySymbol["SPX"],
    ).ifEmpty { slots.take(4) }

    val liveCount = slots.count { it.liveSource != LiveFeedSource.SIMULATED }

    Box(
        modifier = modifier
            .width(1920.dp)
            .height(560.dp)
            .background(LedBoardBg)
            .border(2.dp, Color(0xFF1E2328)),
    ) {
        // Physical LED dot-matrix micro-grid (subtle horizontal + vertical scanlines)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val step = 8.dp.toPx()
            var y = 0f
            while (y < size.height) {
                drawLine(
                    color = Color(0x16FFFFFF),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 0.8f,
                )
                y += step
            }
            var x = 0f
            while (x < size.width) {
                drawLine(
                    color = Color(0x0CFFFFFF),
                    start = Offset(x, 0f),
                    end = Offset(x, size.height),
                    strokeWidth = 0.8f,
                )
                x += step
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // 1. TOP RED LED ELECTRONIC CRAWL / PROVENANCE STRIP (classic stock hall ticker line)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
                    .background(Color(0xFF180606))
                    .border(1.dp, LedCrimsonRule)
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "●  证券交易大厅 · 实时电子行情系统  |  18 标的全球核心指数与龙头个股实时联播",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = LedRedBright,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    text = "红涨绿跌  ·  公开行情只读展示  ·  非投资建议",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = LedYellowDim,
                    maxLines = 1,
                    softWrap = false,
                )
            }

            // 2. OVERSIZED 4-INDEX HERO LED BAND
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp)
                    .background(LedStripBg)
                    .border(1.2.dp, LedCrimsonRule),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                topIndices.forEachIndexed { idx, item ->
                    val isUp = item.change24hPct >= 0.0
                    val sig = if (isUp) LedRedBright else LedGreenBright
                    val isSelected = item.slotIndex == activeSlotIndex
                    val arrow = if (isUp) "▲" else "▼"

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .background(if (isSelected) LedSelectedBg else Color.Transparent)
                            .clickable(role = Role.Button) { onSelectSlot(item.slotIndex) }
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                            horizontalAlignment = Alignment.Start,
                        ) {
                            Text(
                                text = item.displayName,
                                fontSize = 34.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = LedYellow,
                                maxLines = 1,
                                softWrap = false,
                            )
                            Text(
                                text = "${shortTickerLabel(item.symbol)}  ${formatLedSourceZh(item.liveSource)}",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = SpatialMonoFamily,
                                color = LedMuted,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(1.dp),
                        ) {
                            Text(
                                text = formatLedBoardPrice(item.price, item.marketTag),
                                fontSize = 42.sp,
                                fontWeight = FontWeight.ExtraBold,
                                fontFamily = SpatialMonoFamily,
                                color = sig,
                                maxLines = 1,
                                softWrap = false,
                            )
                            Text(
                                text = "$arrow${formatCompactPct(item.change24hPct, 2)}",
                                fontSize = 24.sp,
                                fontWeight = FontWeight.ExtraBold,
                                fontFamily = SpatialMonoFamily,
                                color = sig,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                    if (idx < topIndices.lastIndex) {
                        Box(
                            modifier = Modifier
                                .width(2.dp)
                                .fillMaxHeight()
                                .padding(vertical = 12.dp)
                                .background(LedCrimsonRule),
                        )
                    }
                }
            }

            // 3. MAIN 3-COLUMN × 6-ROW (=18 GLOBAL SYMBOLS) CLASSIC LED MATRIX QUOTE TABLE
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                LedQuoteColumn(
                    rows = col1,
                    activeSlotIndex = activeSlotIndex,
                    onSelectSlot = onSelectSlot,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
                LedQuoteColumn(
                    rows = col2,
                    activeSlotIndex = activeSlotIndex,
                    onSelectSlot = onSelectSlot,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
                LedQuoteColumn(
                    rows = col3,
                    activeSlotIndex = activeSlotIndex,
                    onSelectSlot = onSelectSlot,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
            }

            // 4. BOTTOM STATUS STRIP
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .background(Color(0xFF06080A))
                    .border(1.dp, LedSubtleRule)
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "● 实时行情连通 $liveCount/18  ·  腾讯财经 / Gate.io 公开只读接口  ·  60 根真实 K 线计算",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = SpatialMonoFamily,
                    color = LedYellowDim,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    text = "眼控扫视任意行高亮 → 轻捏拉出前景 3D 立体 K 线沙盘  ·  纯公开行情可视化，不提供交易下单",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = LedMuted,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun LedQuoteColumn(
    rows: List<VaultSlabState>,
    activeSlotIndex: Int,
    onSelectSlot: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(Color(0xFF030405))
            .border(1.2.dp, LedCrimsonRule)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        // Yellow LED column header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .background(Color(0xFF14181C))
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "代码",
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                color = LedYellow,
                modifier = Modifier.weight(1.02f),
                maxLines = 1,
                softWrap = false,
            )
            Text(
                text = "名称",
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                color = LedYellow,
                modifier = Modifier.weight(1.28f),
                maxLines = 1,
                softWrap = false,
            )
            Text(
                text = "最新价",
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                color = LedYellow,
                modifier = Modifier.weight(1.18f),
                textAlign = TextAlign.End,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                text = "涨跌幅",
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                color = LedYellow,
                modifier = Modifier.weight(1.05f),
                textAlign = TextAlign.End,
                maxLines = 1,
                softWrap = false,
            )
        }

        // 6 clickable stock rows
        rows.forEachIndexed { idx, slot ->
            val isSelected = slot.slotIndex == activeSlotIndex
            val isUp = slot.change24hPct >= 0.0
            val sig = if (isUp) LedRedBright else LedGreenBright
            val cellGlow = if (isUp) LedRedCellBg else LedGreenCellBg
            val rowBg = when {
                isSelected -> LedSelectedBg
                idx % 2 == 1 -> LedRowAltBg
                else -> Color.Transparent
            }
            val rowShape = RoundedCornerShape(4.dp)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(rowShape)
                    .background(rowBg)
                    .border(
                        width = if (isSelected) 2.dp else 0.8.dp,
                        color = if (isSelected) LedYellow else LedSubtleRule,
                        shape = rowShape,
                    )
                    .spatialHoverEffect()
                    .clickable(role = Role.Button) { onSelectSlot(slot.slotIndex) }
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1.02f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isSelected) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(LedYellow),
                        )
                    }
                    Text(
                        text = shortTickerLabel(slot.symbol),
                        fontSize = 23.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = SpatialMonoFamily,
                        color = if (isSelected) LedYellow else LedCream,
                        maxLines = 1,
                        softWrap = false,
                    )
                }

                Text(
                    text = slot.displayName,
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isSelected) LedYellow else LedAmber,
                    modifier = Modifier.weight(1.28f),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )

                Box(
                    modifier = Modifier
                        .weight(1.18f)
                        .fillMaxHeight()
                        .padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(cellGlow)
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Text(
                        text = formatLedBoardPrice(slot.price, slot.marketTag),
                        fontSize = 26.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = SpatialMonoFamily,
                        color = sig,
                        maxLines = 1,
                        softWrap = false,
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1.05f)
                        .fillMaxHeight()
                        .padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(cellGlow)
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Text(
                        text = formatCompactPct(slot.change24hPct, decimals = 2),
                        fontSize = 24.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = SpatialMonoFamily,
                        color = sig,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

/**
 * V12 Frameless Top Live Telemetry Header (`580.dp × 54.dp`, `Material.None`).
 * Unified black-LED pill with strict Chinese Red-Up / Green-Down + amber ticker accent.
 */
@Composable
fun V9TopLiveHeader(
    slot: VaultSlabState,
    livePrice: Double,
    liveSource: LiveFeedSource,
    modifier: Modifier = Modifier,
) {
    val isUp = slot.change24hPct >= 0.0
    val signalColor = if (isUp) LedRedBright else LedGreenBright
    val signalBg = if (isUp) LedRedCellBg else LedGreenCellBg
    val isLive = liveSource != LiveFeedSource.SIMULATED
    val liveDotColor = if (isLive) LedRedBright else LedYellow
    val liveLabel = formatLedSourceZh(liveSource)
    val priceText = if (livePrice > 0.0) formatMarketPrice(livePrice, slot.marketTag) else "--"
    val pillShape = RoundedCornerShape(6.dp)

    Box(
        modifier = modifier
            .width(580.dp)
            .height(54.dp)
            .background(Color.Transparent),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .clip(pillShape)
                .background(LedScrim)
                .border(1.2.dp, LedCrimsonRule, pillShape)
                .padding(horizontal = 16.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${shortTickerLabel(slot.symbol)} · ${slot.displayName}",
                fontSize = 15.5.sp,
                fontWeight = FontWeight.ExtraBold,
                color = LedYellow,
                maxLines = 1,
                softWrap = false,
            )

            Text(
                text = priceText,
                fontSize = 17.5.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = SpatialMonoFamily,
                color = signalColor,
                maxLines = 1,
                softWrap = false,
            )

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(signalBg)
                    .border(0.9.dp, signalColor.copy(alpha = 0.85f), RoundedCornerShape(5.dp))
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
                    .background(Color(0x99111418))
                    .border(0.7.dp, LedYellowDim.copy(alpha = 0.65f), RoundedCornerShape(999.dp))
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
                    color = LedCream,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/**
 * V12 Frameless Right-Edge 4-Level Price Axis + Dynamic Live Price Pill (`122.dp × 270.dp`, `Material.None`).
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
    val liveAccent = if (isUp) LedRedBright else LedGreenBright
    val livePillBg = if (isUp) Color(0xEE3A0E0C) else Color(0xEE0B2E18)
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(vertical = 4.dp, horizontal = 2.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.Start,
        ) {
            ticks.forEach { price ->
                val tickShape = RoundedCornerShape(4.dp)
                Box(
                    modifier = Modifier
                        .clip(tickShape)
                        .background(LedTickScrim)
                        .border(0.7.dp, LedCrimsonRule, tickShape)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = if (price > 0.0) formatMarketPrice(price, marketTag) else "--",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = SpatialMonoFamily,
                        color = LedYellowDim,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }

        if (layout.livePrice > 0.0) {
            val liveShape = RoundedCornerShape(5.dp)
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
                    color = LedCream,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/** Legacy compatibility wrappers (retained for source safety) */
@Composable
fun V9RetroExchangePlacard(modifier: Modifier = Modifier) {
    Box(modifier = modifier.width(10.dp).height(10.dp))
}

@Composable
fun V9BigBoardTickerTape(
    slots: List<VaultSlabState>,
    activeSlotIndex: Int,
    onSelectSlot: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    V12Cn2006LedBigBoard(
        slots = slots,
        activeSlotIndex = activeSlotIndex,
        onSelectSlot = onSelectSlot,
        modifier = modifier,
    )
}

@Composable
fun V9SkylineTowerLabels(
    slots: List<VaultSlabState>,
    activeSlotIndex: Int,
    onSelectSlot: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.width(10.dp).height(10.dp))
}

@Composable
fun V9ConsoleBezelTickerBar(
    slots: List<VaultSlabState>,
    activeSlotIndex: Int,
    onSelectSlot: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.width(10.dp).height(10.dp))
}

@Composable
fun V9ObservatoryDeckMatrix(
    slots: List<VaultSlabState>,
    klineSeries: Map<String, KlineSeriesData>,
    activeSlotIndex: Int,
    onSelectSlot: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.width(10.dp).height(10.dp))
}
