package com.picoapp.spatialtradingcube.core

import com.picoapp.spatialtradingcube.contract.COMPLIANCE_DISCLAIMER_ZH
import com.picoapp.spatialtradingcube.contract.KlineTimeframe
import com.picoapp.spatialtradingcube.contract.LiveFeedSource
import com.picoapp.spatialtradingcube.contract.RealKlineBar
import com.picoapp.spatialtradingcube.contract.TechnicalSignalReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Edge-case coverage for [TechnicalSignalAnalyzer]: empty/missing series, flat prices,
 * single-bar warmup, and strict non-advisory Chinese three-bullet output.
 */
class TechnicalSignalAnalyzerTest {

    private val adviceWords = listOf("买入", "卖出", "加仓", "减仓", "止损", "止盈", "建议")

    @Test
    fun handlesNullAndEmptySeriesWithoutCrashing() {
        val nullReport = TechnicalSignalAnalyzer.analyze(
            symbol = "NVDA",
            timeframe = KlineTimeframe.M15,
            series = null,
            livePrice = 0.0,
            change24hPct = 0.0,
        )
        assertReportInvariants(nullReport, "NVDA")
        assertEquals(50.0, nullReport.rsi14, 1e-9)
        assertEquals(1.0, nullReport.volumeSpikeRatio, 1e-9)

        val emptySeries = KlineIndicatorCalculator.buildSeries(
            symbol = "NVDA",
            timeframe = "15m",
            bars = emptyList(),
            source = LiveFeedSource.LIVE_TENCENT,
        )
        val emptyReport = TechnicalSignalAnalyzer.analyze(
            symbol = "NVDA",
            timeframe = KlineTimeframe.M15,
            series = emptySeries,
            livePrice = 0.0,
            change24hPct = 0.0,
        )
        assertReportInvariants(emptyReport, "NVDA")
        assertEquals(50.0, emptyReport.rsi14, 1e-9)
    }

    @Test
    fun handlesFlatPricesWithNeutralRsiAndFiniteBands() {
        val bars = (0 until 30).map { i ->
            RealKlineBar(
                timestampMs = 1_734_000_000_000L + i * 900_000L,
                open = 50.0,
                high = 50.0,
                low = 50.0,
                close = 50.0,
                volume = 100.0,
            )
        }
        val series = KlineIndicatorCalculator.buildSeries(
            symbol = "NVDA",
            timeframe = "15m",
            bars = bars,
            source = LiveFeedSource.LIVE_TENCENT,
        )
        val report = TechnicalSignalAnalyzer.analyze(
            symbol = "NVDA",
            timeframe = KlineTimeframe.M15,
            series = series,
            livePrice = 50.0,
            change24hPct = 0.0,
        )
        assertReportInvariants(report, "NVDA")
        assertEquals(50.0, report.rsi14, 1e-9)
        assertEquals(1.0, report.volumeSpikeRatio, 1e-9)
        assertEquals("均线粘合观察", report.maCrossSignalZh)
        assertTrue(report.supportPrice < report.resistancePrice)
        assertTrue(report.supportPrice <= 50.0)
        assertTrue(report.resistancePrice >= 50.0)
        assertTrue(report.pocPrice.isFinite())
    }

    @Test
    fun handlesSingleBarAndShortSeries() {
        val oneBar = listOf(
            RealKlineBar(
                timestampMs = 1000L,
                open = 100.0,
                high = 101.0,
                low = 99.0,
                close = 100.5,
                volume = 200.0,
            )
        )
        val series = KlineIndicatorCalculator.buildSeries(
            symbol = "NVDA",
            timeframe = "15m",
            bars = oneBar,
            source = LiveFeedSource.LIVE_TENCENT,
        )
        val report = TechnicalSignalAnalyzer.analyze(
            symbol = "NVDA",
            timeframe = KlineTimeframe.M15,
            series = series,
            livePrice = 100.5,
            change24hPct = 0.0,
        )
        assertReportInvariants(report, "NVDA")
        assertEquals(50.0, report.rsi14, 1e-9)
        assertTrue(report.supportPrice < report.resistancePrice)
    }

    @Test
    fun normalUptrendProducesThreeNonAdviceChineseBullets() {
        val bars = (0 until 40).map { i ->
            val base = 100.0 + i * 0.8
            RealKlineBar(
                timestampMs = i * 900_000L,
                open = base - 0.3,
                high = base + 1.2,
                low = base - 1.1,
                close = base + 0.4,
                volume = if (i == 39) 420.0 else 100.0,
            )
        }
        val series = KlineIndicatorCalculator.buildSeries(
            symbol = "NVDA",
            timeframe = "15m",
            bars = bars,
            source = LiveFeedSource.LIVE_TENCENT,
        )
        val report = TechnicalSignalAnalyzer.analyze(
            symbol = "NVDA",
            timeframe = KlineTimeframe.M15,
            series = series,
            livePrice = bars.last().close,
            change24hPct = 2.4,
        )
        assertReportInvariants(report, "NVDA")
        assertTrue(report.rsi14 in 50.0..100.0)
        assertEquals("MA5 位于 MA20 上方", report.maCrossSignalZh)
        assertTrue(report.volumeSpikeRatio > 2.5)
        assertTrue(report.summaryBullets.all { it.isNotBlank() })
    }

    private fun assertReportInvariants(report: TechnicalSignalReport, expectedSymbol: String) {
        assertEquals(expectedSymbol, report.symbol)
        assertEquals(COMPLIANCE_DISCLAIMER_ZH, report.disclaimer)
        assertEquals(3, report.summaryBullets.size)
        assertTrue("RSI must be in [0,100], got ${report.rsi14}", report.rsi14.isFinite() && report.rsi14 in 0.0..100.0)
        assertTrue(report.supportPrice.isFinite())
        assertTrue(report.resistancePrice.isFinite())
        assertTrue(report.pocPrice.isFinite())
        assertTrue(
            "Volume spike ratio must be finite and non-negative",
            report.volumeSpikeRatio.isFinite() && report.volumeSpikeRatio >= 0.0,
        )
        val joined = report.summaryBullets.joinToString(" ")
        for (word in adviceWords) {
            assertFalse("Bullet must not contain advisory wording '$word': $joined", joined.contains(word))
        }
    }
}
