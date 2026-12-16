package com.picoapp.spatialtradingcube.core

import com.picoapp.spatialtradingcube.contract.AlertTriggerType
import com.picoapp.spatialtradingcube.contract.AnomalyKind
import com.picoapp.spatialtradingcube.contract.COMPLIANCE_DISCLAIMER_EN
import com.picoapp.spatialtradingcube.contract.SubscriptionTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class DoubaoAnomalyServiceTest {

    @Test
    fun generatesStructuredThreeBulletBriefWithinHeadlineAndSentimentBounds() {
        val service = DoubaoAnomalyService()
        val sim = MarketSimulatorEngine(seed = 777L, symbols = listOf("BTC-USDT"), warmupFrames = 6)
        val snap = sim.injectAnomaly("BTC-USDT", AnomalyKind.BREAKOUT_SPIKE)

        for (trigger in listOf(
            AlertTriggerType.PRICE_CROSS_UP,
            AlertTriggerType.PRICE_CROSS_DOWN,
            AlertTriggerType.VOL_SPIKE,
            AlertTriggerType.WHALE_PULL,
            null,
        )) {
            val briefZh = service.generateAnomalyBrief(
                snapshot = snap,
                triggerType = trigger,
                tier = SubscriptionTier.PRO,
                locale = "zh",
            )
            assertEquals("BTC-USDT", briefZh.symbol)
            assertTrue("ZH headline non-empty", briefZh.headline.isNotBlank())
            assertTrue(
                "ZH headline '${briefZh.headline}' must be <= ${DoubaoAnomalyService.MAX_HEADLINE_ZH_CHARS} chars",
                briefZh.headline.length <= DoubaoAnomalyService.MAX_HEADLINE_ZH_CHARS,
            )
            assertEquals("Must have exact 3 factual bullets", 3, briefZh.bullets.size)
            assertTrue(briefZh.bullets.all { it.length > 10 })
            assertTrue("Sentiment in [-1, 1]", briefZh.sentimentScore in -1.0f..1.0f)
            assertTrue(briefZh.sources.isNotEmpty())
            assertEquals(COMPLIANCE_DISCLAIMER_EN, briefZh.disclaimer)
        }

        val briefEn = service.generateAnomalyBrief(
            snapshot = snap,
            triggerType = AlertTriggerType.WHALE_PULL,
            tier = SubscriptionTier.PRO,
            locale = "en",
        )
        assertEquals(3, briefEn.bullets.size)
        assertEquals(COMPLIANCE_DISCLAIMER_EN, briefEn.disclaimer)
    }

    @Test
    fun answersVoiceFollowUpsGroundedInLiveSnapshotMetrics() {
        val service = DoubaoAnomalyService()
        val sim = MarketSimulatorEngine(seed = 888L, symbols = listOf("BTC-USDT"), warmupFrames = 6)
        val snap = sim.injectAnomaly("BTC-USDT", AnomalyKind.BREAKOUT_SPIKE)

        val qaSpot = service.askVoiceFollowUp("这次拉升是现货买盘主导还是空头连环爆仓？", snap)
        assertEquals("BTC-USDT", qaSpot.symbol)
        assertEquals(2, qaSpot.answerLines.size)
        assertTrue(qaSpot.citedMetrics.size >= 3)
        assertEquals(COMPLIANCE_DISCLAIMER_EN, qaSpot.disclaimer)

        val qaWhale = service.askVoiceFollowUp("Is the bid whale wall still holding?", snap)
        assertEquals(2, qaWhale.answerLines.size)
        assertEquals(COMPLIANCE_DISCLAIMER_EN, qaWhale.disclaimer)

        val qaFlow = service.askVoiceFollowUp("跨交易所资金流向目前偏净流入还是净流出？", snap)
        assertEquals(2, qaFlow.answerLines.size)
        assertTrue(qaFlow.citedMetrics.any { it.contains("Net Flow") })
    }

    @Test
    fun enforcesFreeThreePerDayQuotaAndUtcRolloverWhileProRemainsUnlimited() {
        val service = DoubaoAnomalyService()
        val snap = TestSnapshots.snapshot()
        val day1 = Instant.parse("2026-12-12T10:00:00Z").toEpochMilli()

        val initial = service.getQuotaStatus(SubscriptionTier.FREE, day1)
        assertEquals(DoubaoAnomalyService.DEFAULT_FREE_DAILY_AI_QUOTA, initial.limit)
        assertEquals(3, initial.remaining)
        assertFalse(initial.exhausted)

        repeat(3) { i ->
            service.generateAnomalyBrief(snap, tier = SubscriptionTier.FREE, nowMs = day1 + i * 1000L)
        }

        val after3 = service.getQuotaStatus(SubscriptionTier.FREE, day1 + 5000L)
        assertTrue(after3.exhausted)
        assertEquals(0, after3.remaining)

        assertThrows(IllegalStateException::class.java) {
            service.generateAnomalyBrief(snap, tier = SubscriptionTier.FREE, nowMs = day1 + 6000L)
        }

        // Pro tier stays unlimited on the same day
        val proQuota = service.getQuotaStatus(SubscriptionTier.PRO, day1 + 6000L)
        assertTrue(proQuota.isUnlimited)
        assertFalse(proQuota.exhausted)
        val proBrief = service.generateAnomalyBrief(snap, tier = SubscriptionTier.PRO, nowMs = day1 + 7000L)
        assertEquals(3, proBrief.bullets.size)

        // Next UTC day rolls over Free quota automatically
        val day2 = Instant.parse("2026-12-13T01:00:00Z").toEpochMilli()
        assertEquals(3, service.getQuotaStatus(SubscriptionTier.FREE, day2).remaining)

        service.resetQuota(day1)
        assertEquals(3, service.getQuotaStatus(SubscriptionTier.FREE, day1).remaining)
    }

    @Test
    fun strictlyRejectsPrivateKeysApiSecretsAndTradeCommands() {
        DoubaoAnomalyService.assertReadOnlyPayload(mapOf("symbol" to "BTC-USDT", "readOnly" to true))

        for (badMap in listOf(
            mapOf("privateKey" to "0xdeadbeef"),
            mapOf("nested" to mapOf("api_secret" to "abc123")),
            mapOf("list" to listOf(mapOf("executeOrder" to "buy"))),
            mapOf("placeOrder" to true),
            mapOf("withdraw" to 100),
        )) {
            val ex = assertThrows(IllegalArgumentException::class.java) {
                DoubaoAnomalyService.assertReadOnlyPayload(badMap)
            }
            assertTrue(ex.message!!.contains("Compliance violation"))
        }

        val service = DoubaoAnomalyService()
        assertThrows(IllegalArgumentException::class.java) {
            service.generateAnomalyBrief(
                snapshot = TestSnapshots.snapshot(),
                extraMetadata = mapOf("apiKey" to "secret-key"),
            )
        }
    }
}
