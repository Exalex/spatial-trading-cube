package com.picoapp.spatialtradingcube.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.picoapp.spatialtradingcube.contract.KlineSeriesData
import com.picoapp.spatialtradingcube.contract.LiveFeedSource
import com.picoapp.spatialtradingcube.contract.OrderBookSnapshot3D
import com.picoapp.spatialtradingcube.contract.RealKlineBar
import com.picoapp.spatialtradingcube.contract.SpatialArtTheme
import com.picoapp.spatialtradingcube.contract.VaultSlabState
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * V7 4-Theme Institutional 60-Candle AGSL Optical Liquid-Glass K-Line Monolith (`540.dp × 340.dp`).
 *
 * Adapts its AGSL optical glass mode (`themeMode = artTheme.ordinal`) seamlessly across all 4 themes:
 * - `0 (TITANIUM_VAULT)`: Preserved V6 smoked sapphire-obsidian optical glass inside CNC titanium frame.
 * - `1 (FRAMELESS_STRATA)`: Ultra-clear frameless architectural glass (`alpha ~0.36–0.48`) with ice-platinum rim.
 * - `2 (CRYSTAL_STRATUM)`: Ultra-translucent glacial crystal face (`alpha ~0.24–0.38`) revealing the 8cm deep
 *   3D interior geological ridges & champagne-gold POC mineral vein right behind the 60 OHLC candles!
 * - `3 (MARKET_ASTROLABE)`: Warm smoked dark-platinum astronomical glass with champagne-gold horology corner arcs.
 */
@Composable
fun SpatialKlineMonolithPanel(
    slot: VaultSlabState,
    series: KlineSeriesData?,
    fallbackSnapshot: OrderBookSnapshot3D?,
    artTheme: SpatialArtTheme = SpatialArtTheme.TITANIUM_VAULT,
    modifier: Modifier = Modifier,
) {
    val glassClock = rememberOpticalGlassClock()

    val bars: List<RealKlineBar> = when {
        series != null && series.bars.isNotEmpty() -> series.bars.takeLast(60)
        fallbackSnapshot != null && fallbackSnapshot.candles.isNotEmpty() ->
            fallbackSnapshot.candles.takeLast(60).map { c ->
                RealKlineBar(
                    timestampMs = c.timestampMs,
                    open = c.open,
                    high = c.high,
                    low = c.low,
                    close = c.close,
                    volume = c.volume,
                )
            }
        else -> emptyList()
    }

    val ma5List = series?.ma5?.takeLast(bars.size) ?: computeSimpleMa(bars, 5)
    val ma10List = series?.ma10?.takeLast(bars.size) ?: computeSimpleMa(bars, 10)
    val ma20List = series?.ma20?.takeLast(bars.size) ?: computeSimpleMa(bars, 20)

    val liveSource = series?.liveSource ?: slot.liveSource
    val timeframe = series?.timeframe ?: if (slot.marketTag == "CRYPTO") "15m" else "60D"

    val latestBar = bars.lastOrNull()
    val livePrice = if (slot.price > 0.0) slot.price else (latestBar?.close ?: 0.0)
    val changePct = slot.change24hPct
    val isUp = changePct >= 0.0
    val signalColor = if (isUp) TradingColors.TealBull else TradingColors.CoralBear
    val signalBg = if (isUp) TradingColors.TealBullBg else TradingColors.CoralBearBg

    val isLive = liveSource != LiveFeedSource.SIMULATED
    val liveBadgeText = when (liveSource) {
        LiveFeedSource.LIVE_TENCENT -> "LIVE 腾讯财经"
        LiveFeedSource.LIVE_OKX -> "LIVE OKX"
        LiveFeedSource.LIVE_GATE -> "LIVE Gate"
        LiveFeedSource.LIVE_BINANCE -> "LIVE Binance"
        LiveFeedSource.LIVE_EASTMONEY -> "LIVE 东方财富"
        LiveFeedSource.LIVE_SINA -> "LIVE 新浪财经"
        LiveFeedSource.SIMULATED -> "SIM 仿真"
    }
    val liveDotColor = if (isLive) TradingColors.TealBull else TradingColors.Ma5Gold

    // Compute exact price range for both Canvas rendering and 5-level right-side price axis
    val rawMax = bars.maxOfOrNull { it.high } ?: (livePrice * 1.02)
    val rawMin = bars.minOfOrNull { it.low } ?: (livePrice * 0.98)
    val rawSpan = (rawMax - rawMin).coerceAtLeast(livePrice * 0.002).coerceAtLeast(1e-4)
    val chartHigh = rawMax + rawSpan * 0.08
    val chartLow = rawMin - rawSpan * 0.08
    val chartSpan = (chartHigh - chartLow).coerceAtLeast(1e-4)

    val latestMa5 = ma5List.lastOrNull()
    val latestMa10 = ma10List.lastOrNull()
    val latestMa20 = ma20List.lastOrNull()

    // In ultra-translucent themes (Strata / Crystal Stratum), give tiny dark optical pill scrims
    // behind floating text ticks so numbers remain effortlessly readable over sunlit rooms & 3D crystal ridges
    val isUltraClear = artTheme == SpatialArtTheme.CRYSTAL_STRATUM || artTheme == SpatialArtTheme.FRAMELESS_STRATA
    val microScrimBg = if (isUltraClear) Color(0x70070D17) else Color.Transparent

    val shape = RoundedCornerShape(18.dp)

    Box(
        modifier = modifier
            .width(540.dp)
            .height(340.dp)
            .clip(shape)
            .background(Color.Transparent)
            .opticalLiquidGlassBackground(
                timeSec = glassClock.value,
                isPositive = isUp,
                cornerRadius = 18.dp,
                themeMode = artTheme.ordinal,
            )
            .padding(start = 16.dp, end = 10.dp, top = 11.dp, bottom = 10.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // 1. Top Institutional Telemetry Header (48.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Ticker + Name + Live Price + Muted % Pill
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${slot.symbol} · ${slot.displayName}",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = TradingColors.MonolithTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = formatMarketPrice(livePrice, slot.marketTag),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = SpatialMonoFamily,
                            color = TradingColors.MonolithTextPrimary,
                            maxLines = 1,
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(signalBg)
                                .border(1.dp, signalColor.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = String.format(Locale.US, "%s%.2f%%", if (isUp) "+" else "", changePct),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = SpatialMonoFamily,
                                color = signalColor,
                            )
                        }
                    }

                    // Live Provenance Dot Badge + Timeframe Pill
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color(0x3008101C))
                                .border(1.dp, liveDotColor.copy(alpha = 0.65f), RoundedCornerShape(999.dp))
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
                                text = liveBadgeText,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = SpatialMonoFamily,
                                color = if (isLive) TradingColors.TealBull else TradingColors.Ma5Gold,
                            )
                        }

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0x2808101C))
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = timeframe,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = SpatialMonoFamily,
                                color = TradingColors.MonolithTextSilver,
                            )
                        }
                    }
                }

                // Compact Single-Line OHLCV Sub-Row (zero MA collision / zero wrapping!)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Start,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val ohlcText = if (latestBar != null) {
                        "O ${formatSpatialPrice(latestBar.open)}   " +
                            "H ${formatSpatialPrice(latestBar.high)}   " +
                            "L ${formatSpatialPrice(latestBar.low)}   " +
                            "C ${formatSpatialPrice(latestBar.close)}   " +
                            "VOL ${formatCompactVolume(latestBar.volume)}"
                    } else {
                        "O --   H --   L --   C --   VOL --"
                    }
                    Text(
                        text = ohlcText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        fontFamily = SpatialMonoFamily,
                        color = TradingColors.MonolithTextSilver,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Thin horizontal etched glass divider
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color(0x24E2E8F0)),
            )

            // 2. Main 60-Candle OHLCV + MA5/MA10/MA20 + Volume Canvas + Right Price Axis
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // Chart Plot Area
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
                    KlineOhlcvCanvas(
                        bars = bars,
                        ma5 = ma5List,
                        ma10 = ma10List,
                        ma20 = ma20List,
                        chartHigh = chartHigh,
                        chartLow = chartLow,
                        livePrice = livePrice,
                        liveIsUp = isUp,
                        modifier = Modifier.fillMaxSize(),
                    )

                    // Authentic TradingView Pro Top-Left MA5 / MA10 / MA20 Legend + Peak High Callout
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(start = 4.dp, top = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(microScrimBg)
                                .padding(horizontal = if (isUltraClear) 5.dp else 0.dp, vertical = 1.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "MA5 ${formatSpatialPrice(latestMa5)}",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = SpatialMonoFamily,
                                color = TradingColors.Ma5Gold,
                                maxLines = 1,
                                softWrap = false,
                            )
                            Text(
                                text = "MA10 ${formatSpatialPrice(latestMa10)}",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = SpatialMonoFamily,
                                color = TradingColors.Ma10Silver,
                                maxLines = 1,
                                softWrap = false,
                            )
                            Text(
                                text = "MA20 ${formatSpatialPrice(latestMa20)}",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = SpatialMonoFamily,
                                color = TradingColors.Ma20Lavender,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        if (bars.isNotEmpty()) {
                            Text(
                                text = "H ${formatSpatialPrice(rawMax)}",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = SpatialMonoFamily,
                                color = TradingColors.TealBull.copy(alpha = 0.92f),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }

                    if (bars.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(start = 4.dp, bottom = 44.dp),
                        ) {
                            Text(
                                text = "L ${formatSpatialPrice(rawMin)}",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = SpatialMonoFamily,
                                color = TradingColors.CoralBear.copy(alpha = 0.92f),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }

                // Right-Side 5-Level Tabular Price Axis + Highlighted Live Price Tag (78.dp, zero digit clip)
                Column(
                    modifier = Modifier
                        .width(78.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (isUltraClear) Color(0x52070D17) else Color.Transparent)
                        .padding(horizontal = 2.dp, vertical = 2.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End,
                ) {
                    for (tickIdx in 0..4) {
                        val tickPrice = chartHigh - chartSpan * (tickIdx / 4.0)
                        if (tickIdx == 2) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(signalColor.copy(alpha = 0.34f))
                                    .border(1.dp, signalColor, RoundedCornerShape(4.dp))
                                    .padding(horizontal = 3.dp, vertical = 1.dp),
                            ) {
                                Text(
                                    text = formatSpatialPrice(livePrice),
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = SpatialMonoFamily,
                                    color = TradingColors.MonolithTextPrimary,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        } else {
                            Text(
                                text = formatSpatialPrice(tickPrice),
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Medium,
                                fontFamily = SpatialMonoFamily,
                                color = if (isUltraClear) TradingColors.MonolithTextPrimary else TradingColors.MonolithTextSilver,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                    // Bottom label adapting cleanly per spatial art theme
                    val axisTag = when (artTheme) {
                        SpatialArtTheme.TITANIUM_VAULT -> "VPVR 3D▸"
                        SpatialArtTheme.FRAMELESS_STRATA -> "STRATA ▸"
                        SpatialArtTheme.CRYSTAL_STRATUM -> "8CM 3D ▸"
                        SpatialArtTheme.MARKET_ASTROLABE -> "ARC 3D ▸"
                    }
                    Text(
                        text = axisTag,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = SpatialMonoFamily,
                        color = TradingColors.Ma5Gold.copy(alpha = 0.92f),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

/**
 * Swiss-Instrument OHLCV Compose Canvas:
 * - Micro-etched 0.5dp horizontal/vertical coordinate grid
 * - 48–60 real OHLC candlesticks (razor-thin 1dp wicks + crisp `#26A69A`/`#EF5350` bodies)
 * - Subtle 8% alpha Champagne-Gold gradient fill beneath the MA5 curve
 * - Smooth MA5 (`#E5C07B`), MA10 (`#94A3B8`), MA20 (`#A78BFA`) polylines
 * - 24% alpha translucent Volume Histogram in bottom 18% band
 * - Horizontal dashed Current-Price laser hairline + luminous crosshair highlight dot on latest close
 */
@Composable
private fun KlineOhlcvCanvas(
    bars: List<RealKlineBar>,
    ma5: List<Double?>,
    ma10: List<Double?>,
    ma20: List<Double?>,
    chartHigh: Double,
    chartLow: Double,
    livePrice: Double,
    liveIsUp: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 8f || h <= 8f) return@Canvas

        val priceBandTop = 4f
        val volBandH = h * 0.18f
        val gapBetween = 6f
        val priceBandBottom = (h - volBandH - gapBetween).coerceAtLeast(priceBandTop + 20f)
        val priceBandH = priceBandBottom - priceBandTop
        val span = (chartHigh - chartLow).coerceAtLeast(1e-5)

        fun priceToY(p: Double): Float {
            val norm = ((chartHigh - p) / span).toFloat().coerceIn(0f, 1f)
            return priceBandTop + norm * priceBandH
        }

        // 1. Micro-etched 0.5dp coordinate grid
        val gridStroke = 0.6.dp.toPx()
        for (r in 0..4) {
            val y = priceBandTop + priceBandH * (r / 4f)
            drawLine(TradingColors.MonolithGridHairline, Offset(0f, y), Offset(w, y), gridStroke)
        }
        for (c in 1..5) {
            val x = w * (c / 6f)
            drawLine(TradingColors.MonolithGridHairline, Offset(x, priceBandTop), Offset(x, h), gridStroke)
        }
        drawLine(
            color = Color(0x22FFFFFF),
            start = Offset(0f, priceBandBottom + gapBetween * 0.5f),
            end = Offset(w, priceBandBottom + gapBetween * 0.5f),
            strokeWidth = gridStroke,
        )

        if (bars.isEmpty()) return@Canvas

        val count = bars.size
        val stepX = w / count.toFloat()
        val bodyW = (stepX * 0.62f).coerceIn(2.0f, 9.0f)
        val wickStroke = 1.0.dp.toPx()
        val maxVol = (bars.maxOfOrNull { it.volume } ?: 1.0).coerceAtLeast(1e-6)

        // 2. Bottom 18% Translucent Volume Histogram (24% alpha teal/coral)
        bars.forEachIndexed { idx, bar ->
            val bull = bar.close >= bar.open
            val cx = idx * stepX + stepX * 0.5f
            val vh = ((bar.volume / maxVol).toFloat().coerceIn(0.06f, 1.0f)) * volBandH
            drawRect(
                color = if (bull) TradingColors.VolTeal else TradingColors.VolCoral,
                topLeft = Offset(cx - bodyW * 0.5f, h - vh),
                size = Size(bodyW, vh),
            )
        }

        // 3. Subtle Champagne-Gold glowing gradient fill under MA5 curve
        val ma5AreaPath = Path()
        var firstMa5X = -1f
        var lastMa5X = -1f
        val ma5Limit = min(ma5.size, count)
        for (i in 0 until ma5Limit) {
            val v = ma5[i] ?: continue
            val x = i * stepX + stepX * 0.5f
            val y = priceToY(v)
            if (firstMa5X < 0f) {
                firstMa5X = x
                ma5AreaPath.moveTo(x, priceBandBottom)
                ma5AreaPath.lineTo(x, y)
            } else {
                ma5AreaPath.lineTo(x, y)
            }
            lastMa5X = x
        }
        if (firstMa5X >= 0f && lastMa5X > firstMa5X) {
            ma5AreaPath.lineTo(lastMa5X, priceBandBottom)
            ma5AreaPath.close()
            drawPath(
                path = ma5AreaPath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        TradingColors.Ma5Gold.copy(alpha = 0.08f),
                        Color.Transparent,
                    ),
                    startY = priceBandTop,
                    endY = priceBandBottom,
                ),
            )
        }

        // 4. 48–60 Real OHLC Candlesticks (wicks + bodies)
        bars.forEachIndexed { idx, bar ->
            val bull = bar.close >= bar.open
            val col = if (bull) TradingColors.TealBull else TradingColors.CoralBear
            val cx = idx * stepX + stepX * 0.5f
            val yHigh = priceToY(bar.high)
            val yLow = priceToY(bar.low)
            val yOpen = priceToY(bar.open)
            val yClose = priceToY(bar.close)

            drawLine(
                color = col,
                start = Offset(cx, yHigh),
                end = Offset(cx, yLow),
                strokeWidth = wickStroke,
                cap = StrokeCap.Round,
            )

            val topY = min(yOpen, yClose)
            val bodyH = max(1.6f, kotlin.math.abs(yClose - yOpen))
            drawRect(
                color = col,
                topLeft = Offset(cx - bodyW * 0.5f, topY),
                size = Size(bodyW, bodyH),
            )
        }

        // 5. Silky Moving Average Curves (MA20 -> MA10 -> MA5)
        fun drawMaCurve(values: List<Double?>, color: Color, strokeDp: Float) {
            val path = Path()
            var started = false
            val limit = min(values.size, count)
            for (i in 0 until limit) {
                val v = values[i] ?: continue
                val x = i * stepX + stepX * 0.5f
                val y = priceToY(v)
                if (!started) {
                    path.moveTo(x, y)
                    started = true
                } else {
                    path.lineTo(x, y)
                }
            }
            if (started) {
                drawPath(
                    path = path,
                    color = color,
                    style = Stroke(
                        width = strokeDp.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
            }
        }

        drawMaCurve(ma20, TradingColors.Ma20Lavender, 1.1f)
        drawMaCurve(ma10, TradingColors.Ma10Silver, 1.1f)
        drawMaCurve(ma5, TradingColors.Ma5Gold, 1.25f)

        // 6. Horizontal Dashed Current-Price Laser Hairline + Luminous Crosshair Highlight Dot
        val liveY = priceToY(livePrice)
        val liveLineColor = if (liveIsUp) TradingColors.TealBull else TradingColors.CoralBear
        drawLine(
            color = liveLineColor.copy(alpha = 0.80f),
            start = Offset(0f, liveY),
            end = Offset(w, liveY),
            strokeWidth = 1.0.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f)),
        )

        val lastCx = (count - 1) * stepX + stepX * 0.5f
        val lastCloseY = priceToY(bars.last().close)
        val dotCenter = Offset(lastCx, lastCloseY)
        drawLine(
            color = liveLineColor.copy(alpha = 0.35f),
            start = Offset(lastCx, priceBandTop),
            end = Offset(lastCx, priceBandBottom),
            strokeWidth = 0.8.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f)),
        )
        drawCircle(color = liveLineColor.copy(alpha = 0.28f), radius = 7.5f, center = dotCenter)
        drawCircle(color = liveLineColor, radius = 3.8f, center = dotCenter)
        drawCircle(color = TradingColors.MonolithTextPrimary, radius = 1.8f, center = dotCenter)
    }
}

private fun computeSimpleMa(bars: List<RealKlineBar>, period: Int): List<Double?> {
    if (bars.isEmpty() || period <= 0) return emptyList()
    val result = ArrayList<Double?>(bars.size)
    var sum = 0.0
    for (i in bars.indices) {
        sum += bars[i].close
        if (i >= period) sum -= bars[i - period].close
        result += if (i + 1 >= period) sum / period else null
    }
    return result
}
