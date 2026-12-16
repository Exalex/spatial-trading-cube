package com.picoapp.spatialtradingcube.core

import com.picoapp.spatialtradingcube.contract.COMPLIANCE_DISCLAIMER_ZH
import com.picoapp.spatialtradingcube.contract.KlineSeriesData
import com.picoapp.spatialtradingcube.contract.KlineTimeframe
import com.picoapp.spatialtradingcube.contract.RealKlineBar
import com.picoapp.spatialtradingcube.contract.TechnicalSignalReport
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-JVM real-time technical structure & anomaly attribution analyzer.
 * Computes RSI(14), MA5/MA20 crossover status, 20-bar support/resistance, VPVR POC,
 * volume spike ratio, and 3 concise factual attribution bullets from real OHLCV K-lines.
 *
 * Strictly read-only & non-advisory: bullets only describe measured structure and never
 * issue buy/sell instructions. Every path (empty series, flat prices, partial bars) is
 * defensive and always returns exactly 3 bullets with `COMPLIANCE_DISCLAIMER_ZH`.
 */
object TechnicalSignalAnalyzer {
    private const val RSI_PERIOD: Int = 14
    private const val RANGE_LOOKBACK: Int = 20
    private const val VOLUME_LOOKBACK: Int = 20

    fun analyze(
        symbol: String,
        timeframe: KlineTimeframe,
        series: KlineSeriesData?,
        livePrice: Double,
        change24hPct: Double,
    ): TechnicalSignalReport {
        val bars: List<RealKlineBar> = series?.bars.orEmpty()
            .filter { it.close.isFinite() && it.close > 0.0 }
        val closes = bars.map { it.close }
        val lastClose = closes.lastOrNull() ?: 0.0
        val price = when {
            livePrice.isFinite() && livePrice > 0.0 -> livePrice
            lastClose > 0.0 -> lastClose
            else -> 0.0
        }
        val changePct = if (change24hPct.isFinite()) change24hPct else 0.0

        val rsi = computeRsi(closes)
        val ma5 = movingAverage(closes, 5)
        val ma20 = movingAverage(closes, 20)

        val maCrossSignal = when {
            ma5 == null || ma20 == null -> "均线数据不足"
            ma5 > ma20 -> "MA5 位于 MA20 上方"
            ma5 < ma20 -> "MA5 位于 MA20 下方"
            else -> "均线粘合观察"
        }
        val trendBadge = when {
            ma5 != null && ma20 != null && ma5 > ma20 && changePct >= 0.0 -> "多头结构"
            ma5 != null && ma20 != null && ma5 < ma20 && changePct < 0.0 -> "偏弱震荡"
            changePct >= 0.0 -> "多头结构"
            else -> "偏弱震荡"
        }

        val recentBars = if (bars.size > RANGE_LOOKBACK) bars.takeLast(RANGE_LOOKBACK) else bars
        var support = recentBars.minOfOrNull { it.low }?.takeIf { it.isFinite() } ?: price
        var resistance = recentBars.maxOfOrNull { it.high }?.takeIf { it.isFinite() } ?: price
        if (price > 0.0) {
            support = min(support, price)
            resistance = max(resistance, price)
        }
        if (resistance <= support) {
            val pad = max(abs(price) * 0.005, 0.01)
            support = max(0.0, support - pad)
            resistance += pad
        }

        val pocPrice = series?.vpvrBins?.firstOrNull { it.isPoc }?.priceLevel
            ?.takeIf { it.isFinite() && it > 0.0 }
            ?: if (bars.isNotEmpty()) {
                KlineIndicatorCalculator.computeVpvr(bars)
                    .firstOrNull { it.isPoc }
                    ?.priceLevel
                    ?.takeIf { it.isFinite() && it > 0.0 }
            } else {
                null
            }
            ?: price

        val volumeSpikeRatio = computeVolumeSpikeRatio(bars)

        val summaryBullets = if (bars.isEmpty()) {
            listOf(
                "当前无有效 K 线样本，RSI(14) 记为中性 50.0。",
                "参考价格 ${formatPrice(price)}，支撑与压力区间等待行情样本补齐。",
                "成交量与筹码分布暂无可统计样本，量比记为 1.0。",
            )
        } else {
            val signedChange = "${if (changePct >= 0.0) "+" else ""}${formatDecimal(changePct, 2)}%"
            listOf(
                "RSI(14) 读数 ${formatDecimal(rsi, 1)}，$maCrossSignal，结构判定为$trendBadge。",
                "近 ${recentBars.size} 根 K 线支撑位 ${formatPrice(support)}、压力位 ${formatPrice(resistance)}，" +
                    "VPVR 筹码峰 ${formatPrice(pocPrice)}。",
                "最新成交量较近 ${VOLUME_LOOKBACK} 根均量放大 ${formatDecimal(volumeSpikeRatio, 1)} 倍，" +
                    "区间涨跌幅 $signedChange，现价 ${formatPrice(price)}。",
            )
        }

        return TechnicalSignalReport(
            symbol = symbol,
            timeframe = timeframe,
            trendBadgeZh = trendBadge,
            rsi14 = rsi.coerceIn(0.0, 100.0),
            maCrossSignalZh = maCrossSignal,
            supportPrice = support,
            resistancePrice = resistance,
            pocPrice = pocPrice,
            volumeSpikeRatio = volumeSpikeRatio,
            summaryBullets = summaryBullets,
            disclaimer = COMPLIANCE_DISCLAIMER_ZH,
        )
    }

    /** Wilder-style RSI over the most recent `period` close-to-close changes. */
    private fun computeRsi(closes: List<Double>): Double {
        if (closes.size < 2) return 50.0
        val changes = ArrayList<Double>(closes.size - 1)
        for (i in 1 until closes.size) {
            changes.add(closes[i] - closes[i - 1])
        }
        val sample = changes.takeLast(RSI_PERIOD.coerceAtMost(changes.size))
        var gains = 0.0
        var losses = 0.0
        for (change in sample) {
            if (change > 0.0) gains += change else losses += -change
        }
        if (gains <= 0.0 && losses <= 0.0) return 50.0
        if (losses <= 0.0) return 100.0
        if (gains <= 0.0) return 0.0
        val rs = gains / losses
        val rsi = 100.0 - (100.0 / (1.0 + rs))
        return if (rsi.isFinite()) rsi else 50.0
    }

    private fun movingAverage(closes: List<Double>, period: Int): Double? {
        if (closes.size < period) return null
        var sum = 0.0
        for (i in closes.size - period until closes.size) {
            sum += closes[i]
        }
        val avg = sum / period.toDouble()
        return if (avg.isFinite()) avg else null
    }

    private fun computeVolumeSpikeRatio(bars: List<RealKlineBar>): Double {
        if (bars.isEmpty()) return 1.0
        val volumes = bars.map { it.volume }.filter { it.isFinite() && it >= 0.0 }
        val latest = volumes.lastOrNull() ?: return 1.0
        val baselineSamples = volumes.dropLast(1).takeLast(VOLUME_LOOKBACK).filter { it > 0.0 }
        if (latest <= 0.0 || baselineSamples.isEmpty()) return 1.0
        val baseline = baselineSamples.sum() / baselineSamples.size
        if (baseline <= 0.0) return 1.0
        val ratio = latest / baseline
        return if (ratio.isFinite()) ratio.coerceAtLeast(0.0) else 1.0
    }

    private fun formatDecimal(value: Double, digits: Int): String =
        String.format(Locale.US, "%.${digits}f", value)

    private fun formatPrice(price: Double): String = when {
        !price.isFinite() -> "0.00"
        price >= 1000.0 -> String.format(Locale.US, "%,.2f", price)
        else -> String.format(Locale.US, "%.2f", price)
    }
}
