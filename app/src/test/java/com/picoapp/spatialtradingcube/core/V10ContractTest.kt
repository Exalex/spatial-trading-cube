package com.picoapp.spatialtradingcube.core

import com.picoapp.spatialtradingcube.contract.COMPLIANCE_DISCLAIMER_ZH
import com.picoapp.spatialtradingcube.contract.KlineSeriesData
import com.picoapp.spatialtradingcube.contract.KlineTimeframe
import com.picoapp.spatialtradingcube.contract.LiveFeedSource
import com.picoapp.spatialtradingcube.contract.RealKlineBar
import com.picoapp.spatialtradingcube.contract.SpatialContainerIds
import com.picoapp.spatialtradingcube.contract.TradingAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V10 TDD Contract Tests locking Shared Space Multi-Window state transitions,
 * max-4 LRU Volumetric window cap, overhead row preset, multi-timeframe live URLs,
 * quick ±1% breakout price alerts, and real technical signal attribution invariants.
 */
class V10ContractTest {

    @Test
    fun openVolumetricWindow_enforcesMaxFourLruCapAndDeduplicates() {
        val store = TradingStore()
        // Default opens BTC-USDT
        assertEquals(listOf("BTC-USDT"), store.state.value.openVolumetricSymbols)

        store.dispatch(TradingAction.OpenVolumetricWindow("NVDA"))
        store.dispatch(TradingAction.OpenVolumetricWindow("TSLA"))
        store.dispatch(TradingAction.OpenVolumetricWindow("00700.HK"))
        assertEquals(
            listOf("BTC-USDT", "NVDA", "TSLA", "00700.HK"),
            store.state.value.openVolumetricSymbols,
        )

        // Opening a 5th evicts oldest (BTC-USDT) so cap stays <= 4
        store.dispatch(TradingAction.OpenVolumetricWindow("600519.SH"))
        assertEquals(SpatialContainerIds.MAX_VOLUMETRIC_WINDOWS, store.state.value.openVolumetricSymbols.size)
        assertEquals(
            listOf("NVDA", "TSLA", "00700.HK", "600519.SH"),
            store.state.value.openVolumetricSymbols,
        )

        // Re-opening existing symbol does not duplicate
        store.dispatch(TradingAction.OpenVolumetricWindow("NVDA"))
        assertEquals(4, store.state.value.openVolumetricSymbols.size)
        assertTrue("NVDA" in store.state.value.openVolumetricSymbols)

        // Closing removes it cleanly
        store.dispatch(TradingAction.CloseVolumetricWindow("TSLA"))
        assertFalse("TSLA" in store.state.value.openVolumetricSymbols)
    }

    @Test
    fun overheadRowPreset_opensThreeFlagshipSymbolsCleanly() {
        val store = TradingStore()
        store.dispatch(TradingAction.SetOverheadRowPreset())
        assertEquals(
            SpatialContainerIds.OVERHEAD_ROW_PRESET_SYMBOLS,
            store.state.value.openVolumetricSymbols,
        )
    }

    @Test
    fun timeframeSwitch_updatesSelectedTimeframeAndClientUrls() {
        val store = TradingStore()
        assertEquals(KlineTimeframe.M15, store.state.value.selectedTimeframe)
        store.dispatch(TradingAction.SetKlineTimeframe(KlineTimeframe.H4))
        assertEquals(KlineTimeframe.H4, store.state.value.selectedTimeframe)

        val okxH4 = LiveMarketFeedClient.okxCandlesUrl("BTC-USDT", KlineTimeframe.H4.okxBar)
        val gateH1 = LiveMarketFeedClient.gateCandlesUrl("BTC-USDT", KlineTimeframe.H1.gateInterval)
        val tencentH4 = LiveMarketFeedClient.tencentKlineUrl("NVDA")
        assertTrue("Expected bar=4H in $okxH4", okxH4.contains("bar=4H"))
        assertTrue("Expected interval=1h in $gateH1", gateH1.contains("interval=1h"))
        assertNotNull(tencentH4)
    }

    @Test
    fun quickPriceAlertAndBreakoutDemo_triggersPulseBriefAndAudioCue() {
        val store = TradingStore()
        val beforeCount = store.state.value.alertRules.size
        store.dispatch(TradingAction.AddQuickPriceAlert("NVDA", pctOffset = 0.01))
        assertEquals(beforeCount + 1, store.state.value.alertRules.size)
        val added = store.state.value.alertRules.last()
        assertEquals("NVDA", added.symbol)

        val prevPulse = store.state.value.alertPulseSeq
        store.dispatch(TradingAction.TriggerSymbolBreakoutDemo("NVDA"))
        val after = store.state.value
        assertTrue("alertPulseSeq should increment", after.alertPulseSeq > prevPulse)
        assertEquals("NVDA", after.lastAlertSymbol)
        assertNotNull("activeBrief should be populated on breakout demo", after.activeBrief)
        assertEquals("NVDA", after.activeBrief?.symbol)
    }

    @Test
    fun technicalSignalAnalyzer_computesValidRsiSupportResistanceAndThreeBullets() {
        val bars = (0 until 40).map { i ->
            val base = 100.0 + i * 0.8 + (if (i % 3 == 0) 0.6 else -0.2)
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
        assertEquals("NVDA", report.symbol)
        assertTrue("RSI should be in (50, 100] on steady uptrend, got ${report.rsi14}", report.rsi14 in 50.0..100.0)
        assertTrue("Support must be < resistance", report.supportPrice < report.resistancePrice)
        assertTrue("Volume spike ratio should detect 4.2x surge, got ${report.volumeSpikeRatio}", report.volumeSpikeRatio > 2.5)
        assertEquals(3, report.summaryBullets.size)
        assertEquals(COMPLIANCE_DISCLAIMER_ZH, report.disclaimer)
    }

    @Test
    fun intelAndImmersiveHallFlags_toggleCleanly() {
        val store = TradingStore()
        store.dispatch(TradingAction.SetIntelWindowOpen(true))
        assertTrue(store.state.value.intelWindowOpen)
        store.dispatch(TradingAction.SetImmersiveHallActive(true))
        assertTrue(store.state.value.immersiveHallActive)
        store.dispatch(TradingAction.SetImmersiveHallActive(false))
        assertFalse(store.state.value.immersiveHallActive)
    }
}
