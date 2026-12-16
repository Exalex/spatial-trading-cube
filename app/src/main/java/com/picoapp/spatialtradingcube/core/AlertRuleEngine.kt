package com.picoapp.spatialtradingcube.core

import com.picoapp.spatialtradingcube.contract.AlertTriggerEvent
import com.picoapp.spatialtradingcube.contract.AlertTriggerType
import com.picoapp.spatialtradingcube.contract.OrderBookLevel
import com.picoapp.spatialtradingcube.contract.OrderBookSnapshot3D
import com.picoapp.spatialtradingcube.contract.SpatialAlertRule
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Local 3D Laser Alert Rule Engine (pure JVM Kotlin).
 * Evaluates SpatialAlertRules (`PRICE_CROSS_UP`, `PRICE_CROSS_DOWN`, `VOL_SPIKE`, `WHALE_PULL`)
 * against incoming OrderBookSnapshot3D streams with deterministic timestamp cooldown deduplication.
 */
class AlertRuleEngine(
    initialRules: List<SpatialAlertRule> = createDefaultAlertRules(),
    private val defaultCooldownMs: Long = DEFAULT_COOLDOWN_MS,
) {
    private val rules = LinkedHashMap<String, SpatialAlertRule>()
    private val lastTriggeredMs = HashMap<String, Long>()
    private val lastSnapshots = HashMap<String, OrderBookSnapshot3D>()
    private val history = ArrayList<AlertTriggerEvent>()
    private var eventSeq: Long = 0L
    private var ruleSeq: Long = 0L

    init {
        for (rule in initialRules) {
            addRule(rule)
        }
    }

    fun getRules(symbol: String? = null): List<SpatialAlertRule> {
        val all = rules.values.toList()
        return if (symbol == null) all else all.filter { it.symbol == symbol }
    }

    fun getRule(ruleId: String): SpatialAlertRule? = rules[ruleId]

    fun addRule(rule: SpatialAlertRule): SpatialAlertRule {
        val normalized = rule.copy(
            cooldownMs = if (rule.cooldownMs >= 0L) rule.cooldownMs else defaultCooldownMs,
        )
        rules[normalized.ruleId] = normalized
        return normalized
    }

    fun createPriceLaserRule(
        symbol: String,
        targetPrice: Double,
        currentPrice: Double,
        triggerType: AlertTriggerType? = null,
        laserPlaneColorHex: String? = null,
        label: String = "",
        nowMs: Long = System.currentTimeMillis(),
    ): SpatialAlertRule {
        ruleSeq += 1L
        val resolvedType = triggerType ?: if (targetPrice >= currentPrice) {
            AlertTriggerType.PRICE_CROSS_UP
        } else {
            AlertTriggerType.PRICE_CROSS_DOWN
        }
        val color = laserPlaneColorHex ?: if (resolvedType == AlertTriggerType.PRICE_CROSS_UP) "#F59E0B" else "#F43F5E"
        val resolvedLabel = label.ifBlank {
            "$symbol ${if (resolvedType == AlertTriggerType.PRICE_CROSS_UP) "↑" else "↓"} ${formatPrice(targetPrice)}"
        }
        val rule = SpatialAlertRule(
            ruleId = "laser-${symbol.lowercase(Locale.US)}-$nowMs-$ruleSeq",
            symbol = symbol,
            triggerType = resolvedType,
            targetValue = targetPrice,
            laserPlaneColorHex = color,
            enableSpatialAudio = true,
            autoInvokeDoubaoAI = true,
            enabled = true,
            cooldownMs = defaultCooldownMs,
            label = resolvedLabel,
            createdAtMs = nowMs,
        )
        return addRule(rule)
    }

    fun updateRule(
        ruleId: String,
        transform: (SpatialAlertRule) -> SpatialAlertRule,
    ): SpatialAlertRule? {
        val existing = rules[ruleId] ?: return null
        val updated = transform(existing).copy(ruleId = existing.ruleId)
        rules[ruleId] = updated
        return updated
    }

    fun toggleRule(ruleId: String, enabled: Boolean? = null): SpatialAlertRule? {
        val existing = rules[ruleId] ?: return null
        val nextEnabled = enabled ?: !existing.enabled
        return updateRule(ruleId) { it.copy(enabled = nextEnabled) }
    }

    fun removeRule(ruleId: String): Boolean {
        lastTriggeredMs.remove(ruleId)
        return rules.remove(ruleId) != null
    }

    fun clearCooldowns(ruleId: String? = null) {
        if (ruleId != null) {
            lastTriggeredMs.remove(ruleId)
        } else {
            lastTriggeredMs.clear()
        }
    }

    fun getHistory(limit: Int = 20): List<AlertTriggerEvent> =
        if (limit <= 0) emptyList() else history.takeLast(limit)

    fun reset() {
        lastTriggeredMs.clear()
        lastSnapshots.clear()
        history.clear()
    }

    /**
     * Evaluate all enabled rules for `snapshot.symbol` against the incoming snapshot
     * and optional explicit previous price / previous snapshot overrides.
     */
    fun evaluate(
        snapshot: OrderBookSnapshot3D,
        previousPriceOverride: Double? = null,
        previousSnapshotOverride: OrderBookSnapshot3D? = null,
    ): List<AlertTriggerEvent> {
        val prevSnapshot = previousSnapshotOverride ?: lastSnapshots[snapshot.symbol]
        val previousPrice = previousPriceOverride ?: prevSnapshot?.lastPrice ?: snapshot.lastPrice
        val nowMs = snapshot.timestampMs

        val triggered = ArrayList<AlertTriggerEvent>()

        for (rule in rules.values) {
            if (rule.symbol != snapshot.symbol || !rule.enabled) continue

            val prevTrigger = lastTriggeredMs[rule.ruleId]
            if (prevTrigger != null && (nowMs - prevTrigger) < rule.cooldownMs) {
                continue
            }

            val match = checkCondition(rule, snapshot, previousPrice, prevSnapshot) ?: continue
            lastTriggeredMs[rule.ruleId] = nowMs
            eventSeq += 1L

            val event = AlertTriggerEvent(
                eventId = "alert-${snapshot.symbol}-$nowMs-$eventSeq",
                rule = rule,
                symbol = snapshot.symbol,
                triggeredAtMs = nowMs,
                currentPrice = snapshot.lastPrice,
                previousPrice = previousPrice,
                triggerReason = match.first,
                severity = match.second,
            )
            triggered.add(event)
            history.add(event)
            if (history.size > MAX_HISTORY) {
                history.removeAt(0)
            }
        }

        lastSnapshots[snapshot.symbol] = snapshot
        return triggered
    }

    private fun checkCondition(
        rule: SpatialAlertRule,
        snapshot: OrderBookSnapshot3D,
        previousPrice: Double,
        prevSnapshot: OrderBookSnapshot3D?,
    ): Pair<String, String>? {
        return when (rule.triggerType) {
            AlertTriggerType.PRICE_CROSS_UP -> {
                if (previousPrice < rule.targetValue && snapshot.lastPrice >= rule.targetValue) {
                    "${snapshot.symbol} crossed above 3D laser plane $${formatPrice(rule.targetValue)} (now $${formatPrice(snapshot.lastPrice)})" to "critical"
                } else {
                    null
                }
            }

            AlertTriggerType.PRICE_CROSS_DOWN -> {
                if (previousPrice > rule.targetValue && snapshot.lastPrice <= rule.targetValue) {
                    "${snapshot.symbol} broke below 3D laser plane $${formatPrice(rule.targetValue)} (now $${formatPrice(snapshot.lastPrice)})" to "critical"
                } else {
                    null
                }
            }

            AlertTriggerType.VOL_SPIKE -> {
                if (snapshot.avgVolume1mUsd <= 0.0 || snapshot.volume1mUsd <= 0.0) {
                    null
                } else {
                    val ratio = snapshot.volume1mUsd / snapshot.avgVolume1mUsd
                    val threshold = if (rule.targetValue > 0.0) rule.targetValue else 3.0
                    if (ratio >= threshold) {
                        val severity = if (ratio >= threshold * 1.4) "critical" else "warning"
                        "${snapshot.symbol} 1m volume surged ${"%.1f".format(Locale.US, ratio)}x above baseline (threshold ${"%.1f".format(Locale.US, threshold)}x)" to severity
                    } else {
                        null
                    }
                }
            }

            AlertTriggerType.WHALE_PULL -> {
                val minWallUsd = rule.targetValue.coerceAtLeast(0.0)
                val prevWall = prevSnapshot?.whaleWallDetected
                val currWall = snapshot.whaleWallDetected

                if (prevWall != null && prevWall.usdValue >= minWallUsd) {
                    val vanished = currWall == null
                    val shrank = currWall != null &&
                        currWall.side == prevWall.side &&
                        currWall.usdValue <= prevWall.usdValue * 0.45
                    if (vanished || shrank) {
                        val pulledUsd = if (vanished) prevWall.usdValue else (prevWall.usdValue - (currWall?.usdValue ?: 0.0))
                        return "${snapshot.symbol} ${prevWall.side.uppercase(Locale.US)} whale wall pulled near $${formatPrice(prevWall.price)} (~$${"%.2f".format(Locale.US, pulledUsd / 1_000_000.0)}M withdrawn)" to "critical"
                    }
                }

                if (prevSnapshot != null) {
                    val prevBidUsd = topLevelsUsd(prevSnapshot.bids, 10)
                    val currBidUsd = topLevelsUsd(snapshot.bids, 10)
                    val dropUsd = prevBidUsd - currBidUsd
                    if (prevBidUsd > 0.0 && dropUsd >= minWallUsd && (currBidUsd / prevBidUsd) <= 0.55) {
                        val pct = ((dropUsd / prevBidUsd) * 100.0).roundToInt()
                        return "${snapshot.symbol} top-10 bid depth collapsed $pct% (-$${"%.2f".format(Locale.US, dropUsd / 1_000_000.0)}M liquidity vacuum)" to "warning"
                    }
                }
                null
            }
        }
    }

    private fun topLevelsUsd(levels: List<OrderBookLevel>, count: Int): Double {
        var sum = 0.0
        val limit = minOf(count, levels.size)
        for (i in 0 until limit) {
            sum += levels[i].price * levels[i].size
        }
        return sum
    }

    private fun formatPrice(price: Double): String =
        if (price >= 1000.0) String.format(Locale.US, "%,.0f", price)
        else String.format(Locale.US, "%.2f", price)

    companion object {
        const val DEFAULT_COOLDOWN_MS: Long = 15_000L
        const val MAX_HISTORY: Int = 100

        fun createDefaultAlertRules(nowMs: Long = 0L): List<SpatialAlertRule> = listOf(
            SpatialAlertRule(
                ruleId = "laser-btc-breakout",
                symbol = "BTC-USDT",
                triggerType = AlertTriggerType.PRICE_CROSS_UP,
                targetValue = 95_400.0,
                laserPlaneColorHex = "#F59E0B",
                enableSpatialAudio = true,
                autoInvokeDoubaoAI = true,
                enabled = true,
                cooldownMs = DEFAULT_COOLDOWN_MS,
                label = "BTC 上沿突破激光面",
                createdAtMs = nowMs,
            ),
            SpatialAlertRule(
                ruleId = "laser-btc-whale-pull",
                symbol = "BTC-USDT",
                triggerType = AlertTriggerType.WHALE_PULL,
                targetValue = 2_000_000.0,
                laserPlaneColorHex = "#F43F5E",
                enableSpatialAudio = true,
                autoInvokeDoubaoAI = true,
                enabled = true,
                cooldownMs = DEFAULT_COOLDOWN_MS,
                label = "BTC 巨鲸买墙撤单雷达",
                createdAtMs = nowMs,
            ),
            SpatialAlertRule(
                ruleId = "laser-eth-vol-spike",
                symbol = "ETH-USDT",
                triggerType = AlertTriggerType.VOL_SPIKE,
                targetValue = 4.0,
                laserPlaneColorHex = "#00F0FF",
                enableSpatialAudio = true,
                autoInvokeDoubaoAI = true,
                enabled = true,
                cooldownMs = DEFAULT_COOLDOWN_MS,
                label = "ETH 4x 突发放量警报",
                createdAtMs = nowMs,
            ),
            SpatialAlertRule(
                ruleId = "laser-nvda-support",
                symbol = "NVDA",
                triggerType = AlertTriggerType.PRICE_CROSS_DOWN,
                targetValue = 136.0,
                laserPlaneColorHex = "#F59E0B",
                enableSpatialAudio = true,
                autoInvokeDoubaoAI = true,
                enabled = true,
                cooldownMs = DEFAULT_COOLDOWN_MS,
                label = "NVDA 支撑位激光预警线",
                createdAtMs = nowMs,
            ),
        )
    }
}
