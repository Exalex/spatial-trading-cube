package com.picoapp.spatialtradingcube.core

import com.picoapp.spatialtradingcube.contract.KlineSeriesData
import com.picoapp.spatialtradingcube.contract.LiveFeedSource
import com.picoapp.spatialtradingcube.contract.OrderBookSnapshot3D
import com.picoapp.spatialtradingcube.contract.RealKlineBar
import com.picoapp.spatialtradingcube.contract.TradingConstants
import com.picoapp.spatialtradingcube.contract.VpvrBin
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round

/**
 * Pure-JVM Technical Indicator & Volume Profile (VPVR 筹码分布) Calculator.
 * Computes exact MA5/MA10/MA20 moving averages and 12-bin horizontal VPVR volume profiles
 * from real 60-candle OHLCV series to drive Layer-1 K-line Canvas + Layer-2 3D translucent crystal VPVR fins.
 */
object KlineIndicatorCalculator {
    private val DAY_LABEL_FMT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("MM-dd").withZone(ZoneOffset.UTC)
    private val TIME_LABEL_FMT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneOffset.UTC)

    /**
     * Compute Simple Moving Average (SMA) over `bars.close` in O(N).
     * Indices `< period - 1` return `null`.
     */
    fun computeSma(bars: List<RealKlineBar>, period: Int): List<Double?> {
        if (bars.isEmpty()) return emptyList()
        require(period > 0) { "SMA period must be positive, got $period" }

        val result = ArrayList<Double?>(bars.size)
        var rollingSum = 0.0
        for (i in bars.indices) {
            rollingSum += bars[i].close
            if (i >= period) {
                rollingSum -= bars[i - period].close
            }
            if (i < period - 1) {
                result.add(null)
            } else {
                result.add(rollingSum / period.toDouble())
            }
        }
        return result
    }

    /**
     * Compute horizontal Volume-by-Price (VPVR 筹码分布峰) across `binCount` price buckets
     * ordered from lowest price (index 0) to highest price (index `binCount - 1`).
     *
     * Each bar's real volume is distributed proportionally across every price bucket overlapping
     * `[bar.low, bar.high]`. The peak volume bucket is flagged `isPoc = true` (Point of Control).
     */
    fun computeVpvr(
        bars: List<RealKlineBar>,
        binCount: Int = TradingConstants.MONOLITH_VPVR_BIN_COUNT,
    ): List<VpvrBin> {
        if (bars.isEmpty() || binCount <= 0) return emptyList()

        var minLow = Double.POSITIVE_INFINITY
        var maxHigh = Double.NEGATIVE_INFINITY
        for (bar in bars) {
            if (bar.low.isFinite() && bar.low < minLow) minLow = bar.low
            if (bar.high.isFinite() && bar.high > maxHigh) maxHigh = bar.high
        }

        val currentPrice = bars.last().close
        if (!minLow.isFinite() || !maxHigh.isFinite()) return emptyList()
        if (maxHigh <= minLow) {
            val pad = max(abs(currentPrice) * 0.005, 0.01)
            minLow -= pad
            maxHigh += pad
        }

        val range = maxHigh - minLow
        val step = range / binCount.toDouble()
        val bucketVolumes = DoubleArray(binCount)

        for (bar in bars) {
            val vol = if (bar.volume.isFinite() && bar.volume > 0.0) bar.volume else 1.0
            val lo = min(bar.low, bar.high).coerceIn(minLow, maxHigh)
            val hi = max(bar.low, bar.high).coerceIn(minLow, maxHigh)

            val startIdx = (((lo - minLow) / step).toInt()).coerceIn(0, binCount - 1)
            val endIdx = (((hi - minLow) / step).toInt()).coerceIn(startIdx, binCount - 1)

            if (startIdx == endIdx || hi - lo <= 1e-12) {
                bucketVolumes[startIdx] += vol
            } else {
                val barSpan = hi - lo
                for (b in startIdx..endIdx) {
                    val binLo = minLow + b * step
                    val binHi = binLo + step
                    val overlap = (min(hi, binHi) - max(lo, binLo)).coerceAtLeast(0.0)
                    val weight = (overlap / barSpan).coerceIn(0.0, 1.0)
                    bucketVolumes[b] += vol * weight
                }
            }
        }

        var maxVol = 0.0
        var pocIndex = 0
        for (i in 0 until binCount) {
            if (bucketVolumes[i] > maxVol) {
                maxVol = bucketVolumes[i]
                pocIndex = i
            }
        }

        val out = ArrayList<VpvrBin>(binCount)
        for (i in 0 until binCount) {
            val centerPrice = minLow + (i + 0.5) * step
            val normalized = if (maxVol > 0.0) {
                (bucketVolumes[i] / maxVol).toFloat().coerceIn(0f, 1f)
            } else {
                0f
            }
            out.add(
                VpvrBin(
                    priceLevel = centerPrice,
                    normalizedVolume = normalized,
                    isAboveCurrentPrice = centerPrice > currentPrice,
                    isPoc = (i == pocIndex && maxVol > 0.0),
                )
            )
        }
        return out
    }

    /** Assemble complete `KlineSeriesData` (bars + MA5/MA10/MA20 + 12-bin VPVR). */
    fun buildSeries(
        symbol: String,
        timeframe: String,
        bars: List<RealKlineBar>,
        source: LiveFeedSource,
        vpvrBinCount: Int = TradingConstants.MONOLITH_VPVR_BIN_COUNT,
    ): KlineSeriesData {
        val sorted = bars.sortedBy { it.timestampMs }
        return KlineSeriesData(
            symbol = symbol,
            timeframe = timeframe,
            bars = sorted,
            ma5 = computeSma(sorted, 5),
            ma10 = computeSma(sorted, 10),
            ma20 = computeSma(sorted, 20),
            vpvrBins = computeVpvr(sorted, vpvrBinCount),
            liveSource = source,
        )
    }

    /**
     * Synthesize a clean 60-bar fallback series from a simulator `OrderBookSnapshot3D`
     * for instant Frame-0 rendering before live OKX / Tencent HTTP fetches complete.
     */
    fun buildFallbackSeries(
        snapshot: OrderBookSnapshot3D,
        targetBars: Int = 60,
    ): KlineSeriesData {
        val spec = MarketSimulatorEngine.symbolSpec(snapshot.symbol)
            val isCrypto = spec.category == "crypto"
            val timeframe = if (isCrypto) "15m" else "60D"
        val intervalMs = if (isCrypto) 15L * 60_000L else 86_400_000L
        val fmt = if (isCrypto) TIME_LABEL_FMT else DAY_LABEL_FMT

        val existing = snapshot.candles
        val bars = ArrayList<RealKlineBar>(targetBars)

        if (existing.size >= targetBars) {
            val tail = existing.takeLast(targetBars)
            for (c in tail) {
                bars.add(
                    RealKlineBar(
                        timestampMs = c.timestampMs,
                        open = c.open,
                        high = c.high,
                        low = c.low,
                        close = c.close,
                        volume = c.volume,
                        label = fmt.format(Instant.ofEpochMilli(c.timestampMs)),
                    )
                )
            }
        } else {
            val neededPrefix = targetBars - existing.size
            val firstAnchor = existing.firstOrNull()
            val firstTs = firstAnchor?.timestampMs ?: snapshot.timestampMs
            var cursorClose = firstAnchor?.open ?: snapshot.lastPrice
            val prefixReversed = ArrayList<RealKlineBar>(neededPrefix)
            val volScale = (spec.volatilityBps / 10_000.0).coerceAtLeast(0.001)
            val decFactor = 10.0.pow(spec.priceDecimals.toDouble())

            for (i in 1..neededPrefix) {
                val ts = firstTs - i * intervalMs
                val wave = kotlin.math.sin(i * 0.42 + spec.symbol.hashCode() * 0.01) * volScale * 1.4
                val close = round(cursorClose * decFactor) / decFactor
                val open = round((close / (1.0 + wave)).coerceAtLeast(spec.tickSize) * decFactor) / decFactor
                val wick = volScale * (0.45 + 0.35 * abs(kotlin.math.cos(i * 0.77)))
                val high = round(max(open, close) * (1.0 + wick) * decFactor) / decFactor
                val low = round((min(open, close) * (1.0 - wick)).coerceAtLeast(spec.tickSize) * decFactor) / decFactor
                val vol = spec.baseVolume1mUsd * (0.6 + 0.7 * abs(kotlin.math.sin(i * 0.63)))
                prefixReversed.add(
                    RealKlineBar(
                        timestampMs = ts,
                        open = open,
                        high = high,
                        low = low,
                        close = close,
                        volume = vol,
                        label = fmt.format(Instant.ofEpochMilli(ts)),
                    )
                )
                cursorClose = open
            }

            bars.addAll(prefixReversed.asReversed())
            for (c in existing) {
                bars.add(
                    RealKlineBar(
                        timestampMs = c.timestampMs,
                        open = c.open,
                        high = c.high,
                        low = c.low,
                        close = c.close,
                        volume = c.volume,
                        label = fmt.format(Instant.ofEpochMilli(c.timestampMs)),
                    )
                )
            }
        }

        return buildSeries(
            symbol = snapshot.symbol,
            timeframe = timeframe,
            bars = bars,
            source = LiveFeedSource.SIMULATED,
        )
    }
}
