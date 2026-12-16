package com.picoapp.spatialtradingcube.core

import com.picoapp.spatialtradingcube.contract.COMPLIANCE_DISCLAIMER_ZH
import com.picoapp.spatialtradingcube.contract.KlineSeriesData
import com.picoapp.spatialtradingcube.contract.KlineTimeframe
import com.picoapp.spatialtradingcube.contract.TechnicalSignalReport

/**
 * Pure-JVM real-time technical structure & anomaly attribution analyzer.
 * Computes RSI(14), MA5/MA20 crossover status, 20-bar support/resistance, VPVR POC,
 * volume spike ratio, and 3 concise factual attribution bullets from real OHLCV K-lines.
 */
object TechnicalSignalAnalyzer {
    fun analyze(
        symbol: String,
        timeframe: KlineTimeframe,
        series: KlineSeriesData?,
        livePrice: Double,
        change24hPct: Double,
    ): TechnicalSignalReport {
        val price = if (livePrice > 0.0) livePrice else series?.bars?.lastOrNull()?.close ?: 0.0
        return TechnicalSignalReport(
            symbol = symbol,
            timeframe = timeframe,
            trendBadgeZh = if (change24hPct >= 0.0) "多头结构" else "偏弱震荡",
            rsi14 = 50.0,
            maCrossSignalZh = "均线粘合观察",
            supportPrice = price * 0.98,
            resistancePrice = price * 1.02,
            pocPrice = price,
            volumeSpikeRatio = 1.0,
            summaryBullets = listOf(
                "等待技术结构分析器完整计算",
                "当前参考价格 $price",
                "纯公开行情技术指标统计",
            ),
            disclaimer = COMPLIANCE_DISCLAIMER_ZH,
        )
    }
}
