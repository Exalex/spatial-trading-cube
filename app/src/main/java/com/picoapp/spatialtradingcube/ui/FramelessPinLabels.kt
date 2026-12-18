package com.picoapp.spatialtradingcube.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.picoapp.spatialtradingcube.contract.LiveFeedSource
import com.picoapp.spatialtradingcube.contract.VaultSlabState
import java.util.Locale

private val PinTextPrimary = Color(0xFFF8FAFC)
private val PinTextSilver = Color(0xFFE2E8F0)
private val PinLeaderColor = Color(0xE0CBD5E1)
private val PinLiveScrim = Color(0x740B1018)
private val PinPeakScrim = Color(0x6C0B1018)
private val PinHairlineBorder = Color(0x36E2E8F0)
private val PinSignalTeal = Color(0xFF4DD0C4)
private val PinSignalCoral = Color(0xFFFF8A80)

/**
 * V8 Zero-Screen Architectural Museum Live-Tip Pin Callout (`276.dp × 72.dp`, `Material.None`).
 *
 * Anchored directly beside the rightmost live 3D crystal candlestick with a razor-thin 45°
 * diagonal hairline leader line (`1.dp`, `#CBD5E1`) and a luminous `4.dp` anchor dot.
 * Uses only a whisper-light tight text scrim (`Color(0x520B1018)`) behind the glyphs —
 * ZERO bulky window card — maintaining crisp contrast over both sunlit rooms and night MR.
 */
@Composable
fun LiveTipPinLabel(
    slot: VaultSlabState,
    livePrice: Double,
    liveSource: LiveFeedSource,
    modifier: Modifier = Modifier,
) {
    val isUp = slot.change24hPct >= 0.0
    val signalColor = if (isUp) PinSignalTeal else PinSignalCoral
    val isLive = liveSource != LiveFeedSource.SIMULATED
    val liveDotColor = if (isLive) PinSignalTeal else TradingColors.Ma5Gold
    val liveSourceLabel = when (liveSource) {
        LiveFeedSource.LIVE_TENCENT -> "LIVE 腾讯财经"
        LiveFeedSource.LIVE_OKX -> "LIVE OKX"
        LiveFeedSource.LIVE_GATE -> "LIVE Gate"
        LiveFeedSource.LIVE_BINANCE -> "LIVE Binance"
        LiveFeedSource.LIVE_EASTMONEY -> "LIVE 东方财富"
        LiveFeedSource.LIVE_SINA -> "LIVE 新浪财经"
        LiveFeedSource.SIMULATED -> "SIM 仿真"
    }
    val formattedPrice = if (livePrice > 0.0) {
        formatMarketPrice(livePrice, slot.marketTag)
    } else {
        "--"
    }
    val formattedPct = String.format(
        Locale.US,
        "%s%.2f%%",
        if (isUp) "+" else "",
        slot.change24hPct,
    )

    Box(
        modifier = modifier
            .width(276.dp)
            .height(72.dp)
            .background(Color.Transparent),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            verticalAlignment = Alignment.Top,
        ) {
            // Left 45° architectural diagonal leader line + glowing anchor dot aiming at live candle tip
            Canvas(
                modifier = Modifier
                    .width(26.dp)
                    .fillMaxHeight(),
            ) {
                val strokePx = 1.dp.toPx()
                val dotCenter = Offset(5.dp.toPx(), size.height - 12.dp.toPx())
                val elbow = Offset(size.width - 4.dp.toPx(), 21.dp.toPx())
                val pillEdge = Offset(size.width, 21.dp.toPx())

                drawLine(
                    color = PinLeaderColor,
                    start = dotCenter,
                    end = elbow,
                    strokeWidth = strokePx,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = PinLeaderColor,
                    start = elbow,
                    end = pillEdge,
                    strokeWidth = strokePx,
                    cap = StrokeCap.Round,
                )
                drawCircle(
                    color = PinTextPrimary.copy(alpha = 0.24f),
                    radius = 5.dp.toPx(),
                    center = dotCenter,
                )
                drawCircle(
                    color = PinTextPrimary,
                    radius = 2.dp.toPx(),
                    center = dotCenter,
                )
            }

            // Tight frameless optical scrim pill strictly hugging typography
            val pillShape = RoundedCornerShape(10.dp)
            Column(
                modifier = Modifier
                    .padding(top = 4.dp)
                    .clip(pillShape)
                    .background(PinLiveScrim)
                    .border(0.6.dp, PinHairlineBorder, pillShape)
                    .padding(horizontal = 11.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = slot.symbol,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = PinTextPrimary,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Text(
                        text = formattedPrice,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = SpatialMonoFamily,
                        color = PinTextPrimary,
                        maxLines = 1,
                        softWrap = false,
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = formattedPct,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = SpatialMonoFamily,
                        color = signalColor,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(liveDotColor),
                    )
                    Text(
                        text = liveSourceLabel,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        fontFamily = SpatialMonoFamily,
                        color = PinTextSilver,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

/**
 * V8 Zero-Screen Frameless Architectural High / Low Peak Pin (`148.dp × 36.dp`, `Material.None`).
 *
 * Floats cleanly above the highest 3D crystal candle (`H $48,246`) and below the lowest
 * 3D crystal candle (`L $47,132`) with a whisper-light soft pill halo and micro pin stem.
 */
@Composable
fun PeakPinLabel(
    isHigh: Boolean,
    price: Double,
    marketTag: String,
    modifier: Modifier = Modifier,
) {
    val prefix = if (isHigh) "H" else "L"
    val prefixColor = if (isHigh) PinSignalTeal else PinSignalCoral
    val formattedPrice = if (price > 0.0 && price.isFinite()) {
        formatMarketPrice(price, marketTag)
    } else {
        "--"
    }
    val pillShape = RoundedCornerShape(8.dp)

    Column(
        modifier = modifier
            .width(156.dp)
            .height(38.dp)
            .background(Color.Transparent),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (!isHigh) {
            PinMicroStem(pointingUp = true)
        }

        Row(
            modifier = Modifier
                .clip(pillShape)
                .background(PinPeakScrim)
                .border(0.6.dp, PinHairlineBorder, pillShape)
                .padding(horizontal = 10.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = prefix,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = SpatialMonoFamily,
                color = prefixColor,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                text = formattedPrice,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = SpatialMonoFamily,
                color = PinTextPrimary,
                maxLines = 1,
                softWrap = false,
            )
        }

        if (isHigh) {
            PinMicroStem(pointingUp = false)
        }
    }
}

@Composable
private fun PinMicroStem(pointingUp: Boolean) {
    Canvas(
        modifier = Modifier
            .width(10.dp)
            .height(7.dp),
    ) {
        val cx = size.width * 0.5f
        val dotY = if (pointingUp) 2.dp.toPx() else size.height - 2.dp.toPx()
        val lineEndY = if (pointingUp) size.height else 0f
        drawLine(
            color = PinLeaderColor,
            start = Offset(cx, dotY),
            end = Offset(cx, lineEndY),
            strokeWidth = 0.9.dp.toPx(),
            cap = StrokeCap.Round,
        )
        drawCircle(
            color = PinTextPrimary.copy(alpha = 0.90f),
            radius = 1.6.dp.toPx(),
            center = Offset(cx, dotY),
        )
    }
}
