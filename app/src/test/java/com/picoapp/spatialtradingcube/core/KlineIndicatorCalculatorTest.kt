package com.picoapp.spatialtradingcube.core

import com.picoapp.spatialtradingcube.contract.LiveFeedSource
import com.picoapp.spatialtradingcube.contract.RealKlineBar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KlineIndicatorCalculatorTest {

    private fun linearBars(count: Int): List<RealKlineBar> = (1..count).map { i ->
        val close = 100.0 + i.toDouble()
        RealKlineBar(
            timestampMs = 1_734_000_000_000L + i * 900_000L,
            open = close - 0.5,
            high = close + 0.8,
            low = close - 0.9,
            close = close,
            volume = 100.0,
            label = "B$i",
        )
    }

    @Test
    fun computesExactMa5Ma10Ma20SlidingAverages() {
        val bars = linearBars(25) // closes = 101, 102, ..., 125
        val ma5 = KlineIndicatorCalculator.computeSma(bars, 5)
        val ma10 = KlineIndicatorCalculator.computeSma(bars, 10)
        val ma20 = KlineIndicatorCalculator.computeSma(bars, 20)

        assertEquals(25, ma5.size)
        assertEquals(25, ma10.size)
        assertEquals(25, ma20.size)

        // Indices < period - 1 must be null
        for (i in 0 until 4) assertNull(ma5[i])
        for (i in 0 until 9) assertNull(ma10[i])
        for (i in 0 until 19) assertNull(ma20[i])

        // Index 4: avg(101..105) = 103.0; index 24: avg(121..125) = 123.0
        assertEquals(103.0, ma5[4]!!, 1e-6)
        assertEquals(123.0, ma5[24]!!, 1e-6)

        // Index 9: avg(101..110) = 105.5; index 24: avg(116..125) = 120.5
        assertEquals(105.5, ma10[9]!!, 1e-6)
        assertEquals(120.5, ma10[24]!!, 1e-6)

        // Index 19: avg(101..120) = 110.5; index 24: avg(106..125) = 115.5
        assertEquals(110.5, ma20[19]!!, 1e-6)
        assertEquals(115.5, ma20[24]!!, 1e-6)
    }

    @Test
    fun computes12BinVpvrWithAccuratePocAndSupportResistanceSplit() {
        // Price range [100.0, 124.0] -> 12 bins of width 2.0:
        // bin 0: [100,102], bin 1: [102,104], ..., bin 3: [106,108], ..., bin 11: [122,124]
        // Put massive volume spike inside [106.2, 107.8] (bin 3) and close at 112.0 (middle)
        val bars = listOf(
            RealKlineBar(1000L, 100.5, 101.5, 100.0, 101.0, volume = 50.0),
            RealKlineBar(2000L, 106.5, 107.8, 106.2, 107.2, volume = 5000.0), // POC cluster (bin 3)
            RealKlineBar(3000L, 122.5, 124.0, 122.2, 123.0, volume = 80.0),
            RealKlineBar(4000L, 111.5, 112.5, 111.2, 112.0, volume = 120.0),  // latest close = 112.0
        )

        val bins = KlineIndicatorCalculator.computeVpvr(bars, binCount = 12)
        assertEquals(12, bins.size)

        // Bins strictly ordered lowest -> highest price
        for (i in 1 until bins.size) {
            assertTrue(bins[i].priceLevel > bins[i - 1].priceLevel)
        }

        // Exactly one POC bin at index 3 (center ~107.0) with normalizedVolume == 1.0f
        val pocBins = bins.filter { it.isPoc }
        assertEquals(1, pocBins.size)
        assertTrue(bins[3].isPoc)
        assertEquals(1.0f, bins[3].normalizedVolume, 1e-5f)
        assertEquals(107.0, bins[3].priceLevel, 1e-4)

        // Support (below 112.0) vs Resistance (above 112.0) classification
        assertFalse(bins[3].isAboveCurrentPrice)
        assertTrue(bins[11].isAboveCurrentPrice)
        for (bin in bins) {
            assertEquals(bin.priceLevel > 112.0, bin.isAboveCurrentPrice)
            assertTrue(bin.normalizedVolume in 0f..1f)
        }
    }

    @Test
    fun buildsCompleteSeriesAndHandlesFlatPriceAndFallback() {
        val flatBars = listOf(
            RealKlineBar(2000L, 50.0, 50.0, 50.0, 50.0, volume = 100.0),
            RealKlineBar(1000L, 50.0, 50.0, 50.0, 50.0, volume = 200.0),
        )
        val series = KlineIndicatorCalculator.buildSeries(
            symbol = "NVDA",
            timeframe = "60D",
            bars = flatBars,
            source = LiveFeedSource.LIVE_TENCENT,
        )
        assertEquals(LiveFeedSource.LIVE_TENCENT, series.liveSource)
        assertEquals(1000L, series.bars.first().timestampMs) // sorted chronologically
        assertEquals(12, series.vpvrBins.size)
        assertNotNull(series.vpvrBins.firstOrNull { it.isPoc })

        // Verify 60-bar fallback series integrity from simulator snapshot
        val sim = MarketSimulatorEngine(seed = 42L)
        val snap = sim.getSnapshot("BTC-USDT")!!
        val fallback = KlineIndicatorCalculator.buildFallbackSeries(snap, targetBars = 60)
        assertEquals(60, fallback.bars.size)
        assertEquals(60, fallback.ma5.size)
        assertEquals(60, fallback.ma10.size)
        assertEquals(60, fallback.ma20.size)
        assertEquals(12, fallback.vpvrBins.size)
        assertEquals(LiveFeedSource.SIMULATED, fallback.liveSource)
    }
}
