package com.picoapp.spatialtradingcube.core

import com.picoapp.spatialtradingcube.contract.AnomalyKind
import com.picoapp.spatialtradingcube.contract.SubscriptionTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketSimulatorEngineTest {

    private fun engine(seed: Long = 12345L, symbols: List<String> = listOf("BTC-USDT", "NVDA"), warmup: Int = 10) =
        MarketSimulatorEngine(seed = seed, symbols = symbols, warmupFrames = warmup, initialTimestampMs = 1_765_000_000_000L)

    @Test
    fun producesFortyLevelBooksWithSixtyByEightyDepthSlicesAndAuxiliaryFaces() {
        val snap = engine().getSnapshot("BTC-USDT")
        assertNotNull(snap)
        snap!!
        assertEquals(40, snap.bids.size)
        assertEquals(40, snap.asks.size)
        assertEquals(4800, snap.historyDepthSlices.size)
        assertTrue(snap.candles.isNotEmpty() && snap.candles.size <= MarketSimulatorEngine.DEFAULT_CANDLE_COUNT)
        assertTrue(snap.sectorBubbles.isNotEmpty())
        assertTrue(snap.liquidations.isNotEmpty())
        assertTrue("seeded whale wall present at cold start", snap.whaleWallDetected != null)
    }

    @Test
    fun orderBookIsWellFormedAndFiniteAcrossAllEighteenSymbols() {
        val sim = MarketSimulatorEngine(seed = 99L, symbols = MarketSimulatorEngine.PRO_WATCHLIST, warmupFrames = 6)
        assertEquals(18, sim.getAllSymbols().size)
        repeat(5) { sim.tickAll() }
        for (sym in sim.getAllSymbols()) {
            val s = sim.getSnapshot(sym)!!
            assertTrue("$sym price finite & positive", s.lastPrice.isFinite() && s.lastPrice > 0.0)
            assertTrue("$sym best bid below best ask", s.bids.first().price < s.asks.first().price)
            for (i in 1 until s.bids.size) assertTrue("$sym bids descend", s.bids[i].price <= s.bids[i - 1].price)
            for (i in 1 until s.asks.size) assertTrue("$sym asks ascend", s.asks[i].price >= s.asks[i - 1].price)
            for (lvl in s.bids + s.asks) {
                assertTrue(lvl.price.isFinite() && lvl.size.isFinite() && lvl.size > 0.0)
            }
            assertTrue("$sym imbalance in [-1,1]", s.bidAskImbalance in -1f..1f)
            for (f in s.historyDepthSlices) assertTrue(f.isFinite() && f >= 0f)
            // tolerance covers tick-size rounding (2-4 decimals)
            for (c in s.candles) assertTrue("$sym candle OHLC consistent", c.high >= c.low - 0.01 && c.high >= maxOf(c.open, c.close) - 0.01 && c.low <= minOf(c.open, c.close) + 0.01)
        }
    }

    @Test
    fun isDeterministicForTheSameSeed() {
        val a = engine(seed = 777L)
        val b = engine(seed = 777L)
        repeat(20) {
            a.tickAll()
            b.tickAll()
        }
        assertEquals(a.getSnapshot("BTC-USDT")!!.lastPrice, b.getSnapshot("BTC-USDT")!!.lastPrice, 0.0)
        assertEquals(a.getSnapshot("NVDA")!!.lastPrice, b.getSnapshot("NVDA")!!.lastPrice, 0.0)
        assertTrue(
            a.getSnapshot("BTC-USDT")!!.historyDepthSlices.contentEquals(b.getSnapshot("BTC-USDT")!!.historyDepthSlices),
        )

        val c = engine(seed = 778L)
        repeat(20) { c.tickAll() }
        assertTrue(
            "different seed must diverge",
            a.getSnapshot("BTC-USDT")!!.lastPrice != c.getSnapshot("BTC-USDT")!!.lastPrice,
        )
    }

    @Test
    fun ringBufferWritesGrowByOnePerTick() {
        val sim = engine(warmup = 5)
        assertEquals(5L, sim.getRingBufferMetrics("BTC-USDT")!!.writes)
        sim.tickSymbol("BTC-USDT")
        sim.tickSymbol("BTC-USDT")
        assertEquals(7L, sim.getRingBufferMetrics("BTC-USDT")!!.writes)
        assertEquals(5L + 2L + 5L, sim.getAggregateWrites(listOf("BTC-USDT", "NVDA")))
    }

    @Test
    fun breakoutSpikeLiftsPriceAboutTwoPointFourPercent() {
        val sim = engine()
        val before = sim.getSnapshot("BTC-USDT")!!.lastPrice
        val after = sim.injectAnomaly("BTC-USDT", AnomalyKind.BREAKOUT_SPIKE)
        assertTrue("expected >= +2% but was ${after.lastPrice / before}", after.lastPrice >= before * 1.02)
        assertTrue((after.volume1mUsd / after.avgVolume1mUsd) >= 3.5)
        assertNotNull("breakout seeds a fresh bid whale wall", after.whaleWallDetected)
        assertEquals("bid", after.whaleWallDetected!!.side)
    }

    @Test
    fun flashCrashDropsPriceAndSeedsAskWall() {
        val sim = engine()
        val before = sim.getSnapshot("BTC-USDT")!!.lastPrice
        val after = sim.injectAnomaly("BTC-USDT", AnomalyKind.FLASH_CRASH)
        assertTrue(after.lastPrice <= before * 0.98)
        assertEquals("ask", after.whaleWallDetected!!.side)
    }

    @Test
    fun whalePullRemovesTheWallAndThinsBidDepth() {
        val sim = engine()
        val before = sim.getSnapshot("BTC-USDT")!!
        assertNotNull(before.whaleWallDetected)
        val after = sim.injectAnomaly("BTC-USDT", AnomalyKind.WHALE_PULL)
        assertNull(after.whaleWallDetected)
        val bidDepthBefore = before.bids.take(10).sumOf { it.price * it.size }
        val bidDepthAfter = after.bids.take(10).sumOf { it.price * it.size }
        assertTrue("bid depth must collapse (before=$bidDepthBefore after=$bidDepthAfter)", bidDepthAfter < bidDepthBefore * 0.7)
    }

    @Test
    fun volumeSurgeExceedsFourTimesBaseline() {
        val sim = engine()
        val after = sim.injectAnomaly("NVDA", AnomalyKind.VOLUME_SURGE)
        assertTrue(after.volume1mUsd / after.avgVolume1mUsd >= 4.0)
    }

    @Test
    fun tierWatchlistsMatchFreeThreeSymbolOneSecondVsProEighteenSymbolHundredMs() {
        assertEquals(3, MarketSimulatorEngine.FREE_WATCHLIST.size)
        assertEquals(listOf("BTC-USDT", "ETH-USDT", "NVDA"), MarketSimulatorEngine.FREE_WATCHLIST)
        assertEquals(18, MarketSimulatorEngine.PRO_WATCHLIST.size)
        assertEquals(18, MarketSimulatorEngine.PRO_WATCHLIST.distinct().size)
        assertEquals(MarketSimulatorEngine.FREE_WATCHLIST, MarketSimulatorEngine.watchlistForTier(SubscriptionTier.FREE))
        assertEquals(MarketSimulatorEngine.PRO_WATCHLIST, MarketSimulatorEngine.watchlistForTier(SubscriptionTier.PRO))
        assertEquals(MarketSimulatorEngine.PRO_WATCHLIST, MarketSimulatorEngine.watchlistForTier(SubscriptionTier.ELITE))
        assertTrue("SPX & HSI & 000001.SH indices must be in Pro catalog", listOf("SPX", "IXIC", "DJI", "HSI", "000001.SH", "399001.SZ", "000300.SH").all { it in MarketSimulatorEngine.PRO_WATCHLIST })
        assertTrue("US megacaps must be present", listOf("NVDA", "AAPL", "MSFT", "TSLA", "META", "AMZN", "GOOGL", "AVGO").all { it in MarketSimulatorEngine.PRO_WATCHLIST })

        assertEquals(3, MarketSimulatorEngine.clampSymbolsForTier(MarketSimulatorEngine.PRO_WATCHLIST, SubscriptionTier.FREE).size)
        assertEquals(18, MarketSimulatorEngine.clampSymbolsForTier(MarketSimulatorEngine.PRO_WATCHLIST, SubscriptionTier.PRO).size)
        assertEquals(2, MarketSimulatorEngine.clampSymbolsForTier(listOf("BTC-USDT", "BTC-USDT", "NVDA"), SubscriptionTier.FREE).size)

        assertEquals(1000L, SubscriptionTier.FREE.refreshIntervalMs)
        assertEquals(3, SubscriptionTier.FREE.maxSymbols)
        assertEquals(100L, SubscriptionTier.PRO.refreshIntervalMs)
        assertEquals(18, SubscriptionTier.PRO.maxSymbols)
        assertEquals(100L, SubscriptionTier.ELITE.refreshIntervalMs)
        assertEquals(3, SubscriptionTier.FREE.dailyAiQuota)
    }

    @Test
    fun unknownSymbolsFallBackToGenericSpecInsteadOfCrashing() {
        val spec = MarketSimulatorEngine.symbolSpec("DOGE-USDT")
        assertEquals("DOGE-USDT", spec.symbol)
        assertTrue(spec.basePrice > 0.0)
        val sim = MarketSimulatorEngine(seed = 1L, symbols = listOf("DOGE-USDT"), warmupFrames = 3)
        assertNotNull(sim.getSnapshot("DOGE-USDT"))
    }

    @Test
    fun resetRestoresTheSameColdStartSnapshot() {
        val sim = MarketSimulatorEngine(seed = 4242L, symbols = listOf("BTC-USDT", "NVDA"))
        val first = sim.getSnapshot("BTC-USDT")!!.lastPrice
        repeat(15) { sim.tickAll() }
        sim.reset(4242L)
        assertEquals(first, sim.getSnapshot("BTC-USDT")!!.lastPrice, 0.0)
    }
}
