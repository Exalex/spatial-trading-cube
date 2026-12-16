package com.picoapp.spatialtradingcube.core

import com.picoapp.spatialtradingcube.contract.AlertTriggerType
import com.picoapp.spatialtradingcube.contract.WhaleWallInfo
import com.picoapp.spatialtradingcube.contract.SpatialAlertRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertRuleEngineTest {

    private fun rule(
        id: String,
        type: AlertTriggerType,
        target: Double,
        symbol: String = "BTC-USDT",
        cooldownMs: Long = 10_000L,
    ) = SpatialAlertRule(
        ruleId = id,
        symbol = symbol,
        triggerType = type,
        targetValue = target,
        cooldownMs = cooldownMs,
    )

    @Test
    fun priceCrossUpAndDownFireOnTheExactCrossingTick() {
        val engine = AlertRuleEngine(
            listOf(
                rule("up", AlertTriggerType.PRICE_CROSS_UP, 95_000.0),
                rule("down", AlertTriggerType.PRICE_CROSS_DOWN, 93_000.0),
            ),
        )

        // Baseline tick: no previous price -> must not fire
        assertTrue(engine.evaluate(TestSnapshots.snapshot(lastPrice = 94_500.0, timestampMs = 1_000)).isEmpty())

        val up = engine.evaluate(TestSnapshots.snapshot(lastPrice = 95_120.0, timestampMs = 2_000))
        assertEquals(1, up.size)
        assertEquals("up", up[0].rule.ruleId)
        assertEquals(94_500.0, up[0].previousPrice, 0.0)
        assertEquals(95_120.0, up[0].currentPrice, 0.0)
        assertEquals("critical", up[0].severity)
        assertTrue(up[0].triggerReason.contains("crossed above"))

        // Staying above the plane must not re-trigger
        assertTrue(engine.evaluate(TestSnapshots.snapshot(lastPrice = 95_300.0, timestampMs = 3_000)).isEmpty())

        val down = engine.evaluate(TestSnapshots.snapshot(lastPrice = 92_800.0, timestampMs = 4_000))
        assertEquals(1, down.size)
        assertEquals("down", down[0].rule.ruleId)
        assertTrue(down[0].triggerReason.contains("broke below"))
    }

    @Test
    fun volSpikeFiresAtThresholdWithWarningThenCriticalSeverity() {
        val engine = AlertRuleEngine(listOf(rule("vol", AlertTriggerType.VOL_SPIKE, 4.0, cooldownMs = 0L)))

        val calm = TestSnapshots.snapshot(timestampMs = 1_000, volume1mUsd = 36_000_000.0, avgVolume1mUsd = 18_000_000.0) // 2x
        assertTrue(engine.evaluate(calm).isEmpty())

        val warn = engine.evaluate(TestSnapshots.snapshot(timestampMs = 2_000, volume1mUsd = 81_000_000.0, avgVolume1mUsd = 18_000_000.0)) // 4.5x
        assertEquals(1, warn.size)
        assertEquals("warning", warn[0].severity)

        val crit = engine.evaluate(TestSnapshots.snapshot(timestampMs = 3_000, volume1mUsd = 108_000_000.0, avgVolume1mUsd = 18_000_000.0)) // 6x >= 5.6x
        assertEquals(1, crit.size)
        assertEquals("critical", crit[0].severity)

        // Zero baseline is ignored safely
        assertTrue(engine.evaluate(TestSnapshots.snapshot(timestampMs = 4_000, volume1mUsd = 1.0, avgVolume1mUsd = 0.0)).isEmpty())
    }

    @Test
    fun whalePullFiresWhenWallVanishesOrShrinksAndNotWhenWallHolds() {
        val wall = WhaleWallInfo("bid", 94_000.0, 5_200_000.0)

        // Case 1: wall vanishes
        val e1 = AlertRuleEngine(listOf(rule("whale", AlertTriggerType.WHALE_PULL, 2_000_000.0, cooldownMs = 0L)))
        assertTrue(e1.evaluate(TestSnapshots.snapshot(timestampMs = 1_000, whaleWall = wall)).isEmpty())
        val vanished = e1.evaluate(TestSnapshots.snapshot(timestampMs = 2_000, whaleWall = null))
        assertEquals(1, vanished.size)
        assertEquals("critical", vanished[0].severity)
        assertTrue(vanished[0].triggerReason.contains("whale wall pulled"))

        // Case 2: wall shrinks to <= 45% of previous notional
        val e2 = AlertRuleEngine(listOf(rule("whale", AlertTriggerType.WHALE_PULL, 2_000_000.0, cooldownMs = 0L)))
        e2.evaluate(TestSnapshots.snapshot(timestampMs = 1_000, whaleWall = wall))
        val shrunk = e2.evaluate(TestSnapshots.snapshot(timestampMs = 2_000, whaleWall = wall.copy(usdValue = 2_000_000.0)))
        assertEquals(1, shrunk.size)

        // Case 3: wall holds -> no alert
        val e3 = AlertRuleEngine(listOf(rule("whale", AlertTriggerType.WHALE_PULL, 2_000_000.0, cooldownMs = 0L)))
        e3.evaluate(TestSnapshots.snapshot(timestampMs = 1_000, whaleWall = wall))
        assertTrue(e3.evaluate(TestSnapshots.snapshot(timestampMs = 2_000, whaleWall = wall.copy(usdValue = 4_900_000.0))).isEmpty())
    }

    @Test
    fun whalePullDetectsTopTenBidLiquidityVacuum() {
        val engine = AlertRuleEngine(listOf(rule("whale", AlertTriggerType.WHALE_PULL, 1_000_000.0, cooldownMs = 0L)))
        engine.evaluate(TestSnapshots.snapshot(timestampMs = 1_000, bidSize = 10.0)) // ~ $9.4M top-10 bid depth
        val events = engine.evaluate(TestSnapshots.snapshot(timestampMs = 2_000, bidSize = 2.0)) // 80% collapse
        assertEquals(1, events.size)
        assertEquals("warning", events[0].severity)
        assertTrue(events[0].triggerReason.contains("liquidity vacuum"))
    }

    @Test
    fun cooldownDeduplicatesRepeatedTriggersAndReleasesExactlyAtBoundary() {
        val engine = AlertRuleEngine(emptyList(), defaultCooldownMs = 15_000L)
        val created = engine.createPriceLaserRule("BTC-USDT", targetPrice = 95_000.0, currentPrice = 94_250.0, nowMs = 1L)
        assertEquals(AlertTriggerType.PRICE_CROSS_UP, created.triggerType)
        assertEquals(15_000L, created.cooldownMs)

        fun tick(price: Double, ts: Long) =
            engine.evaluate(TestSnapshots.snapshot(lastPrice = price, timestampMs = ts), previousPriceOverride = 94_800.0)

        assertEquals(1, tick(95_200.0, 10_000).size)
        assertEquals("inside cooldown", 0, tick(95_300.0, 20_000).size)
        assertEquals("one ms before release", 0, tick(95_300.0, 24_999).size)
        assertEquals("exactly 15s later", 1, tick(95_400.0, 25_000).size)

        engine.clearCooldowns(created.ruleId)
        assertEquals("cooldown cleared on demand", 1, tick(95_500.0, 25_001).size)
        assertEquals(3, engine.getHistory().size)
    }

    @Test
    fun crudHelpersWorkAndDisabledRulesNeverFire() {
        val engine = AlertRuleEngine(emptyList(), defaultCooldownMs = 0L)
        val up = engine.createPriceLaserRule("BTC-USDT", 95_000.0, 94_000.0, nowMs = 5L)
        val down = engine.createPriceLaserRule("BTC-USDT", 93_000.0, 94_000.0, nowMs = 5L)
        assertEquals(AlertTriggerType.PRICE_CROSS_UP, up.triggerType)
        assertEquals("#F59E0B", up.laserPlaneColorHex)
        assertEquals(AlertTriggerType.PRICE_CROSS_DOWN, down.triggerType)
        assertEquals("#F43F5E", down.laserPlaneColorHex)
        assertTrue(up.ruleId.startsWith("laser-btc-usdt-"))
        assertTrue("rule ids must be unique", up.ruleId != down.ruleId)
        assertEquals(2, engine.getRules("BTC-USDT").size)
        assertTrue(engine.getRules("ETH-USDT").isEmpty())

        assertEquals(false, engine.toggleRule(up.ruleId)!!.enabled)
        assertEquals(true, engine.toggleRule(up.ruleId, true)!!.enabled)
        assertEquals(false, engine.toggleRule(up.ruleId, false)!!.enabled)
        assertNull(engine.toggleRule("missing"))

        val fired = engine.evaluate(TestSnapshots.snapshot(lastPrice = 95_500.0, timestampMs = 1_000), previousPriceOverride = 94_000.0)
        assertTrue("disabled up-rule must not fire", fired.none { it.rule.ruleId == up.ruleId })

        val updated = engine.updateRule(down.ruleId) { it.copy(targetValue = 92_500.0, ruleId = "hijack") }
        assertNotNull(updated)
        assertEquals("ruleId is immutable", down.ruleId, updated!!.ruleId)
        assertEquals(92_500.0, engine.getRule(down.ruleId)!!.targetValue, 0.0)

        assertTrue(engine.removeRule(up.ruleId))
        assertFalse(engine.removeRule(up.ruleId))
        assertEquals(1, engine.getRules().size)
    }

    @Test
    fun rulesAreScopedToTheirSymbolAndDefaultsMatchBlueprint() {
        val defaults = AlertRuleEngine.createDefaultAlertRules()
        assertEquals(4, defaults.size)
        assertEquals(
            setOf(
                AlertTriggerType.PRICE_CROSS_UP,
                AlertTriggerType.WHALE_PULL,
                AlertTriggerType.VOL_SPIKE,
                AlertTriggerType.PRICE_CROSS_DOWN,
            ),
            defaults.map { it.triggerType }.toSet(),
        )
        assertTrue(defaults.all { it.enabled && it.enableSpatialAudio && it.autoInvokeDoubaoAI })

        val engine = AlertRuleEngine(listOf(rule("btc-up", AlertTriggerType.PRICE_CROSS_UP, 100.0, symbol = "BTC-USDT")))
        engine.evaluate(TestSnapshots.snapshot(symbol = "ETH-USDT", lastPrice = 99.0, timestampMs = 1_000))
        val other = engine.evaluate(TestSnapshots.snapshot(symbol = "ETH-USDT", lastPrice = 101.0, timestampMs = 2_000))
        assertTrue("an ETH tick must not trigger a BTC rule", other.isEmpty())

        engine.reset()
        assertTrue(engine.getHistory().isEmpty())
    }
}
