package com.picoapp.spatialtradingcube.core

import com.picoapp.spatialtradingcube.contract.AlertTriggerType
import com.picoapp.spatialtradingcube.contract.AnomalyKind
import com.picoapp.spatialtradingcube.contract.AssetManifest
import com.picoapp.spatialtradingcube.contract.COMPLIANCE_DISCLAIMER_EN
import com.picoapp.spatialtradingcube.contract.CubeFaceId
import com.picoapp.spatialtradingcube.contract.CubeSpatialState
import com.picoapp.spatialtradingcube.contract.GazeInspectCell
import com.picoapp.spatialtradingcube.contract.GazeLodMode
import com.picoapp.spatialtradingcube.contract.HighTechMode
import com.picoapp.spatialtradingcube.contract.SculptureMode
import com.picoapp.spatialtradingcube.contract.SpatialArtTheme
import com.picoapp.spatialtradingcube.contract.SubscriptionTier
import com.picoapp.spatialtradingcube.contract.TradingAction
import com.picoapp.spatialtradingcube.contract.WingSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TradingStoreTest {

    private fun createStore(tier: SubscriptionTier = SubscriptionTier.PRO): TradingStore =
        TradingStore(
            simulator = MarketSimulatorEngine(seed = 20261212L, warmupFrames = 6),
            alertEngine = AlertRuleEngine(),
            aiService = DoubaoAnomalyService(),
            initialTier = tier,
        )

    @Test
    fun initializesDualWingLeftBtcAndRightNvdaWithLiveSnapshots() {
        val store = createStore()
        val s = store.state.value

        assertEquals("BTC-USDT", s.leftCube.symbol)
        assertEquals("NVDA", s.rightCube.symbol)
        assertEquals(CubeFaceId.CANDLES_3D, s.leftCube.activeFace)
        assertEquals(CubeFaceId.CAPITAL_FLOW, s.rightCube.activeFace)
        assertEquals(WingSlot.LEFT, s.focusedWing)
        assertEquals(GazeLodMode.FOCUSED_90HZ, s.leftCube.lodMode)
        assertEquals(GazeLodMode.PERIPHERAL_30HZ, s.rightCube.lodMode)
        assertNotNull(s.leftCube.snapshot)
        assertNotNull(s.rightCube.snapshot)
        // V5 upgrades frame-0 K-line / price history warmup from 32 bars to 60 bars
        assertEquals(60, TradingStore().getPriceHistory("BTC-USDT").size)
        assertEquals(60, s.klineSeries["BTC-USDT"]?.bars?.size)
        assertEquals(12, s.klineSeries["BTC-USDT"]?.vpvrBins?.size)
        assertTrue(s.ringBufferWrites > 0L)
        assertEquals(4, s.alertRules.size)
        assertFalse(s.expandedArc)
        assertFalse(s.privacyMask)
    }

    @Test
    fun handlesFocusWingGazeLodFaceRotationAndSymbolSwitching() {
        val store = createStore()

        store.dispatch(TradingAction.FocusWing(WingSlot.RIGHT))
        assertEquals(WingSlot.RIGHT, store.state.value.focusedWing)
        assertEquals(GazeLodMode.FOCUSED_90HZ, store.state.value.rightCube.lodMode)
        assertEquals(GazeLodMode.PERIPHERAL_30HZ, store.state.value.leftCube.lodMode)

        // Gaze dwell on left cube >= 200ms elevates left cube back to 90Hz
        store.dispatch(TradingAction.SetGazeState(WingSlot.LEFT, isGazing = true, nowMs = 1_000L))
        store.dispatch(TradingAction.SetGazeState(WingSlot.LEFT, isGazing = true, nowMs = 1_250L))
        assertEquals(GazeLodMode.FOCUSED_90HZ, store.state.value.leftCube.lodMode)
        assertEquals(WingSlot.LEFT, store.state.value.focusedWing)

        // Rotate cube face 90 deg (V2 LEFT boots on CANDLES_3D -> next is CAPITAL_FLOW)
        store.dispatch(TradingAction.RotateCubeFace(WingSlot.LEFT, forward = true))
        assertEquals(CubeFaceId.CAPITAL_FLOW, store.state.value.leftCube.activeFace)
        assertEquals(AssetManifest.Audio.SFX_CUBE_RATCHET, store.state.value.lastAudioCue?.assetPath)

        // Direct face select
        store.dispatch(TradingAction.SelectCubeFace(WingSlot.LEFT, CubeFaceId.LIQUIDATION_RADAR))
        assertEquals(CubeFaceId.LIQUIDATION_RADAR, store.state.value.leftCube.activeFace)

        // Select symbol
        store.dispatch(TradingAction.SelectSymbol(WingSlot.RIGHT, "ETH-USDT"))
        assertEquals("ETH-USDT", store.state.value.rightCube.symbol)
        assertEquals(AssetManifest.Audio.SFX_CRYSTAL_SEAT, store.state.value.lastAudioCue?.assetPath)
    }

    @Test
    fun handlesLaserAlertCrudDemoAnomalyBriefVoiceQaAndDismiss() {
        val store = createStore()
        val initialRuleCount = store.state.value.alertRules.size

        // Add laser alert
        store.dispatch(
            TradingAction.AddLaserAlert(
                symbol = "BTC-USDT",
                targetPrice = 96_000.0,
                triggerType = AlertTriggerType.PRICE_CROSS_UP,
                label = "QA Test Laser",
            ),
        )
        assertEquals(initialRuleCount + 1, store.state.value.alertRules.size)
        assertEquals(AssetManifest.Audio.SFX_LASER_LOCK, store.state.value.lastAudioCue?.assetPath)
        val addedId = store.state.value.alertRules.last().ruleId

        // Toggle & remove laser alert
        store.dispatch(TradingAction.ToggleLaserAlert(addedId))
        assertFalse(store.state.value.alertRules.first { it.ruleId == addedId }.enabled)
        store.dispatch(TradingAction.RemoveLaserAlert(addedId))
        assertEquals(initialRuleCount, store.state.value.alertRules.size)

        // Trigger demo anomaly -> Amber Alert Pulse + SFX_AMBER_ALERT + Doubao AI 3-bullet Brief
        val prevPulse = store.state.value.alertPulseSeq
        store.dispatch(TradingAction.TriggerDemoAnomaly(WingSlot.LEFT, AnomalyKind.BREAKOUT_SPIKE))
        val alerted = store.state.value
        assertEquals(prevPulse + 1L, alerted.alertPulseSeq)
        assertEquals(WingSlot.LEFT, alerted.alertPulseWing)
        assertNotNull(alerted.activeBrief)
        assertEquals(3, alerted.activeBrief!!.bullets.size)
        assertEquals(COMPLIANCE_DISCLAIMER_EN, alerted.activeBrief!!.disclaimer)
        assertEquals(CubeSpatialState.AI_BRIEF_OVERLAY, alerted.leftCube.spatialState)
        assertEquals(AssetManifest.Audio.SFX_AMBER_ALERT, alerted.lastAudioCue?.assetPath)

        // Voice Q&A follow-up
        store.dispatch(TradingAction.AskVoiceQuestion("这次拉升是现货买盘主导还是空头连环爆仓？"))
        assertEquals(1, store.state.value.voiceQaHistory.size)
        assertEquals(2, store.state.value.voiceQaHistory.first().answerLines.size)

        // Dismiss AI Brief returns cleanly to GAZE_INSPECT
        store.dispatch(TradingAction.DismissAiBrief)
        assertNull(store.state.value.activeBrief)
        assertEquals(CubeSpatialState.GAZE_INSPECT, store.state.value.leftCube.spatialState)
    }

    @Test
    fun handlesExpandedArcMorphPrivacyMaskAudioMuteTierClampAndStepTick() {
        val store = createStore()

        // Expand 22cm Dual-Wing -> 90cm War-Room Arc & collapse back
        store.dispatch(TradingAction.ToggleExpandedArc)
        assertTrue(store.state.value.expandedArc)
        assertEquals(AssetManifest.Audio.SFX_ARC_MORPH, store.state.value.lastAudioCue?.assetPath)
        store.dispatch(TradingAction.ToggleExpandedArc)
        assertFalse(store.state.value.expandedArc)

        // Inspect cell & clear
        val cell = GazeInspectCell(WingSlot.LEFT, "BTC-USDT", CubeFaceId.ORDERBOOK_TERRAIN, 94_200.0, "bid", 12.0, 1_130_400.0)
        store.dispatch(TradingAction.InspectCell(cell))
        assertEquals(cell, store.state.value.leftCube.inspectCell)
        store.dispatch(TradingAction.InspectCell(null))
        assertNull(store.state.value.leftCube.inspectCell)

        // Privacy mask & audio mute toggles
        store.dispatch(TradingAction.TogglePrivacyMask)
        assertTrue(store.state.value.privacyMask)
        store.dispatch(TradingAction.ToggleAudioMute)
        assertFalse(store.state.value.sfxEnabled)
        assertFalse(store.state.value.bgmEnabled)

        // Switch symbol to META in Pro, then downgrade to Free -> clamps to Free 3-symbol watchlist
        store.dispatch(TradingAction.SelectSymbol(WingSlot.RIGHT, "META"))
        assertEquals("META", store.state.value.rightCube.symbol)
        store.dispatch(TradingAction.SetTier(SubscriptionTier.FREE))
        assertEquals(SubscriptionTier.FREE, store.state.value.tier)
        assertTrue(store.state.value.rightCube.symbol in MarketSimulatorEngine.FREE_WATCHLIST)

        // Deterministic stepTick increments ringBufferWrites across consecutive ticks
        store.stepTick(1_765_001_000_000L)
        val writesBefore = store.state.value.ringBufferWrites
        store.stepTick(1_765_001_000_100L)
        assertTrue(store.state.value.ringBufferWrites > writesBefore)
    }

    @Test
    fun handlesSetArtThemeAcrossAll4SpatialThemesAndDemoKeyLookup() {
        val store = createStore()
        assertEquals(SpatialArtTheme.TITANIUM_VAULT, store.state.value.artTheme)

        for (theme in listOf(
            SpatialArtTheme.FRAMELESS_STRATA,
            SpatialArtTheme.CRYSTAL_STRATUM,
            SpatialArtTheme.MARKET_ASTROLABE,
            SpatialArtTheme.TITANIUM_VAULT,
        )) {
            store.dispatch(TradingAction.SetArtTheme(theme))
            assertEquals(theme, store.state.value.artTheme)
            assertEquals(AssetManifest.Audio.SFX_UI_CLICK, store.state.value.lastAudioCue?.assetPath)
        }

        assertEquals(SpatialArtTheme.TITANIUM_VAULT, SpatialArtTheme.fromDemoKey("titanium"))
        assertEquals(SpatialArtTheme.FRAMELESS_STRATA, SpatialArtTheme.fromDemoKey("strata"))
        assertEquals(SpatialArtTheme.CRYSTAL_STRATUM, SpatialArtTheme.fromDemoKey("stratum"))
        assertEquals(SpatialArtTheme.MARKET_ASTROLABE, SpatialArtTheme.fromDemoKey("astrolabe"))
        assertNull(SpatialArtTheme.fromDemoKey("unknown"))
    }

    @Test
    fun handlesSetSculptureModeAcrossCanyonAndHelixAndDemoKeyLookup() {
        val store = createStore()
        assertEquals(SculptureMode.CANYON_RIVER, store.state.value.sculptureMode)

        store.dispatch(TradingAction.SetSculptureMode(SculptureMode.HELICAL_TOWER))
        assertEquals(SculptureMode.HELICAL_TOWER, store.state.value.sculptureMode)
        assertEquals(AssetManifest.Audio.SFX_UI_CLICK, store.state.value.lastAudioCue?.assetPath)

        store.dispatch(TradingAction.SetSculptureMode(SculptureMode.CANYON_RIVER))
        assertEquals(SculptureMode.CANYON_RIVER, store.state.value.sculptureMode)
        assertEquals(AssetManifest.Audio.SFX_UI_CLICK, store.state.value.lastAudioCue?.assetPath)

        assertEquals(SculptureMode.CANYON_RIVER, SculptureMode.fromDemoKey("canyon"))
        assertEquals(SculptureMode.HELICAL_TOWER, SculptureMode.fromDemoKey("helix"))
        assertNull(SculptureMode.fromDemoKey("invalid"))
    }

    @Test
    fun handlesSetHighTechModeAcrossAll3ModesAndDemoKeyLookup() {
        val store = createStore()
        assertEquals(HighTechMode.NYSE_1994_HALL, store.state.value.highTechMode)

        for (mode in listOf(
            HighTechMode.TICKER_DESK,
            HighTechMode.BIG_BOARD_GALLERY,
            HighTechMode.NYSE_1994_HALL,
        )) {
            store.dispatch(TradingAction.SetHighTechMode(mode))
            assertEquals(mode, store.state.value.highTechMode)
            assertEquals(AssetManifest.Audio.SFX_UI_CLICK, store.state.value.lastAudioCue?.assetPath)
        }

        assertEquals(HighTechMode.NYSE_1994_HALL, HighTechMode.fromDemoKey("skyline"))
        assertEquals(HighTechMode.NYSE_1994_HALL, HighTechMode.fromDemoKey("hall"))
        assertEquals(HighTechMode.TICKER_DESK, HighTechMode.fromDemoKey("console"))
        assertEquals(HighTechMode.TICKER_DESK, HighTechMode.fromDemoKey("desk"))
        assertEquals(HighTechMode.BIG_BOARD_GALLERY, HighTechMode.fromDemoKey("observatory"))
        assertEquals(HighTechMode.BIG_BOARD_GALLERY, HighTechMode.fromDemoKey("gallery"))
        assertNull(HighTechMode.fromDemoKey("invalid"))
    }
}
