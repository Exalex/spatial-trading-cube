package com.picoapp.spatialtradingcube.core

import com.picoapp.spatialtradingcube.contract.AIAnomalyBrief
import com.picoapp.spatialtradingcube.contract.AlertTriggerEvent
import com.picoapp.spatialtradingcube.contract.AlertTriggerType
import com.picoapp.spatialtradingcube.contract.COMPLIANCE_DISCLAIMER_EN
import com.picoapp.spatialtradingcube.contract.LiquidationNode3D
import com.picoapp.spatialtradingcube.contract.OrderBookSnapshot3D
import com.picoapp.spatialtradingcube.contract.SectorBubble3D
import com.picoapp.spatialtradingcube.contract.SubscriptionTier
import com.picoapp.spatialtradingcube.contract.VoiceQAResponse
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Daily quota tracking snapshot for Doubao AI Attribution */
data class AIQuotaStatus(
    val tier: SubscriptionTier,
    val dateKey: String,
    val usedToday: Int,
    val limit: Int,
    val remaining: Int,
    val isUnlimited: Boolean,
    val exhausted: Boolean,
)

/**
 * Doubao AI 10-Second Anomaly Attribution & Voice Follow-Up Q&A Service (pure JVM Kotlin).
 *
 * - Produces strictly structured `AIAnomalyBrief`:
 *   - `headline` <= 18 Chinese characters
 *   - `bullets` with EXACTLY 3 factual bullets (Orderflow/L2, Capital Flow, Derivatives/Liquidations)
 *   - `sentimentScore` clamped strictly to [-1.0f, +1.0f]
 *   - `sources` non-empty
 *   - immutable `disclaimer = COMPLIANCE_DISCLAIMER_EN`
 * - Enforces Free-tier daily quota (3/day Free vs unlimited Pro/Elite).
 * - Strictly read-only: `assertReadOnlyPayload` rejects any exchange private keys or trade commands.
 */
class DoubaoAnomalyService(
    private val defaultLocale: String = "zh",
) {
    private var quotaDateKey: String = ""
    private var quotaUsedToday: Int = 0
    private var briefSeq: Long = 0L
    private var qaSeq: Long = 0L

    fun getQuotaStatus(
        tier: SubscriptionTier = SubscriptionTier.FREE,
        nowMs: Long = System.currentTimeMillis(),
    ): AIQuotaStatus {
        val dateKey = utcDateKey(nowMs)
        syncDateRollover(dateKey)

        val unlimited = tier != SubscriptionTier.FREE
        val limit = if (unlimited) Int.MAX_VALUE else DEFAULT_FREE_DAILY_AI_QUOTA
        val remaining = if (unlimited) Int.MAX_VALUE else (DEFAULT_FREE_DAILY_AI_QUOTA - quotaUsedToday).coerceAtLeast(0)

        return AIQuotaStatus(
            tier = tier,
            dateKey = dateKey,
            usedToday = quotaUsedToday,
            limit = limit,
            remaining = remaining,
            isUnlimited = unlimited,
            exhausted = !unlimited && remaining <= 0,
        )
    }

    fun resetQuota(nowMs: Long = System.currentTimeMillis()) {
        quotaDateKey = utcDateKey(nowMs)
        quotaUsedToday = 0
    }

    /**
     * Generate a 10-second structured 3-bullet AI Anomaly Brief grounded in the live snapshot.
     * Enforces Free-tier daily quota (throws IllegalStateException when exhausted) and read-only payload compliance.
     */
    fun generateAnomalyBrief(
        snapshot: OrderBookSnapshot3D,
        alertEvent: AlertTriggerEvent? = null,
        triggerType: AlertTriggerType? = alertEvent?.rule?.triggerType,
        tier: SubscriptionTier = SubscriptionTier.PRO,
        locale: String = defaultLocale,
        nowMs: Long = snapshot.timestampMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
        extraMetadata: Map<String, Any?> = emptyMap(),
    ): AIAnomalyBrief {
        assertReadOnlyPayload(extraMetadata)

        val quota = getQuotaStatus(tier, nowMs)
        if (quota.exhausted) {
            throw IllegalStateException(
                "Free-tier daily AI attribution quota exhausted ($DEFAULT_FREE_DAILY_AI_QUOTA/$DEFAULT_FREE_DAILY_AI_QUOTA). Upgrade to Pro for unlimited Doubao AI briefs."
            )
        }

        val spec = MarketSimulatorEngine.symbolSpec(snapshot.symbol)
        val ticker = snapshot.symbol.substringBefore("-")
        val imbalance = snapshot.bidAskImbalance
        val imbalancePct = (imbalance * 100f).roundToInt()
        val vol1m = snapshot.volume1mUsd.takeIf { it > 0.0 } ?: spec.baseVolume1mUsd
        val avg1m = snapshot.avgVolume1mUsd.coerceAtLeast(1.0)
        val volRatio = vol1m / avg1m

        val liqSummary = summarizeLiquidations(snapshot)
        val flowSummary = summarizeCapitalFlows(snapshot)

        val totalLiq = liqSummary.shortUsd + liqSummary.longUsd
        val liqSkew = if (totalLiq > 0.0) ((liqSummary.shortUsd - liqSummary.longUsd) / totalLiq).toFloat() else 0f
        val priceSignal = (snapshot.change24hPct / 6.0).coerceIn(-1.0, 1.0).toFloat()
        val triggerBias = when (triggerType) {
            AlertTriggerType.PRICE_CROSS_UP -> 0.25f
            AlertTriggerType.PRICE_CROSS_DOWN, AlertTriggerType.WHALE_PULL -> -0.25f
            else -> 0f
        }
        val sentiment = ((imbalance * 0.45f + priceSignal * 0.30f + liqSkew * 0.20f + triggerBias)
            .coerceIn(-1.0f, 1.0f) * 100f).roundToInt() / 100f

        val headline = buildHeadline(ticker, triggerType, volRatio, sentiment, locale)

        val wall = snapshot.whaleWallDetected
        val wallNoteZh = if (wall != null) {
            "现存${if (wall.side == "bid") "买" else "卖"}盘巨鲸墙 $${formatPrice(wall.price)} (${formatUsdCompact(wall.usdValue)})"
        } else {
            "近端大额挂单墙暂时撤离，局部深度变薄"
        }
        val wallNoteEn = if (wall != null) {
            "Active ${wall.side} whale wall at $${formatPrice(wall.price)} (${formatUsdCompact(wall.usdValue)})"
        } else {
            "Near-book whale wall withdrawn, thinning immediate depth"
        }

        val flowDirZh = if (flowSummary.netFlowUsd >= 0.0) "净流入" else "净流出"
        val flowDirEn = if (flowSummary.netFlowUsd >= 0.0) "net inflow" else "net outflow"
        val topVenue = flowSummary.topBubble?.label ?: spec.exchange
        val signedChange = "${if (snapshot.change24hPct >= 0.0) "+" else ""}${"%.2f".format(Locale.US, snapshot.change24hPct)}%"
        val signedImb = "${if (imbalancePct >= 0) "+" else ""}$imbalancePct%"

        val bullets = if (locale.equals("en", ignoreCase = true)) {
            listOf(
                "[Orderflow] Price $${formatPrice(snapshot.lastPrice)} ($signedChange 24h), L2 bid/ask imbalance $signedImb; $wallNoteEn.",
                "[Capital Flow] 1m turnover hit ${formatUsdCompact(vol1m)} (${"%.1f".format(Locale.US, volRatio)}x avg); cross-venue $flowDirEn ${formatUsdCompact(abs(flowSummary.netFlowUsd))} led by $topVenue.",
                "[Derivatives] Liquidation radar tracks ${formatUsdCompact(liqSummary.shortUsd)} short vs ${formatUsdCompact(liqSummary.longUsd)} long clusters.",
            )
        } else {
            val bandSuffix = if (liqSummary.topLong != null && liqSummary.topShort != null) {
                "（密集带 $${formatPrice(liqSummary.topLong.price)}–$${formatPrice(liqSummary.topShort.price)}）"
            } else {
                ""
            }
            listOf(
                "【盘口/链上】现价 $${formatPrice(snapshot.lastPrice)}（24h $signedChange），买卖盘失衡 $signedImb；$wallNoteZh。",
                "【资金/催化】1 分钟成交额达 ${formatUsdCompact(vol1m)}（均值 ${"%.1f".format(Locale.US, volRatio)}x）；跨平台资金呈$flowDirZh ${formatUsdCompact(abs(flowSummary.netFlowUsd))}，$topVenue 异动最显著。",
                "【合约/清算】衍生品雷达显示上方空头清算簇 ${formatUsdCompact(liqSummary.shortUsd)}、下方多头清算簇 ${formatUsdCompact(liqSummary.longUsd)}$bandSuffix。",
            )
        }

        val sources = mutableListOf(
            "${spec.exchange} L2 Orderbook",
            if (spec.category == "crypto") "On-Chain Whale Monitor" else "Cross-Venue Flow Tape",
            if (spec.category == "crypto") "Derivatives Liquidation Feed" else "Options Gamma & Macro Wire",
        )
        if (alertEvent != null) {
            sources.add("3D Laser Rule (${alertEvent.rule.triggerType.name})")
        }

        consumeQuota(nowMs)
        briefSeq += 1L

        return AIAnomalyBrief(
            briefId = "brief-${snapshot.symbol}-$nowMs-$briefSeq",
            symbol = snapshot.symbol,
            triggeredAtMs = nowMs,
            headline = headline,
            bullets = bullets,
            sentimentScore = sentiment,
            sources = sources,
            disclaimer = COMPLIANCE_DISCLAIMER_EN,
            provider = "local_offline",
            triggerType = triggerType,
        )
    }

    /**
     * Context-aware voice follow-up Q&A responder grounded in live OrderBookSnapshot3D metrics.
     */
    fun askVoiceFollowUp(
        question: String,
        snapshot: OrderBookSnapshot3D,
        brief: AIAnomalyBrief? = null,
        nowMs: Long = System.currentTimeMillis(),
        extraMetadata: Map<String, Any?> = emptyMap(),
    ): VoiceQAResponse {
        assertReadOnlyPayload(extraMetadata)

        val q = question.lowercase(Locale.US)
        val imbalance = snapshot.bidAskImbalance
        val imbalancePct = (imbalance * 100f).roundToInt()
        val signedImb = "${if (imbalancePct >= 0) "+" else ""}$imbalancePct%"
        val volRatio = snapshot.volume1mUsd / snapshot.avgVolume1mUsd.coerceAtLeast(1.0)
        val liq = summarizeLiquidations(snapshot)
        val flow = summarizeCapitalFlows(snapshot)

        val isEnglish = question.trim().isNotEmpty() &&
            question.trim().all { it.code < 128 }

        val cited = mutableListOf(
            "Price: $${formatPrice(snapshot.lastPrice)}",
            "Bid/Ask Imbalance: $signedImb",
            "1m Vol Ratio: ${"%.1f".format(Locale.US, volRatio)}x",
        )

        val asksSpotVsLiq = listOf("现货", "爆仓", "主导", "spot", "short", "liquidation", "squeeze").any { q.contains(it) }
        val asksWhale = listOf("巨鲸", "买墙", "撤单", "支撑", "whale", "wall", "support", "spoof").any { q.contains(it) }
        val asksFlow = listOf("资金", "流入", "流出", "板块", "flow", "exchange").any { q.contains(it) }

        val answerLines: List<String> = when {
            asksSpotVsLiq -> {
                val spotDominant = abs(imbalance) >= 0.22f && liq.shortUsd <= liq.longUsd * 1.6
                cited.add("Short Liq: ${formatUsdCompact(liq.shortUsd)}")
                cited.add("Long Liq: ${formatUsdCompact(liq.longUsd)}")
                val nearShortPrice = formatPrice(liq.topShort?.price ?: snapshot.lastPrice)
                val nearShortBand = liq.topShort?.leverageBand ?: "50x"
                if (isEnglish) {
                    listOf(
                        if (spotDominant) {
                            "Orderflow indicates spot-led momentum: L2 bid/ask imbalance is $signedImb with ${"%.1f".format(Locale.US, volRatio)}x 1m turnover."
                        } else {
                            "Derivatives squeeze is amplifying the move: short liquidation clusters total ${formatUsdCompact(liq.shortUsd)} vs ${formatUsdCompact(liq.longUsd)} long clusters."
                        },
                        "Nearest high-leverage trigger sits at $$nearShortPrice ($nearShortBand) while cross-venue net flow is ${formatUsdCompact(flow.netFlowUsd)}.",
                    )
                } else {
                    listOf(
                        if (spotDominant) {
                            "资金结构偏向现货主动买盘推动：L2 盘口买卖失衡达 $signedImb，1 分钟成交放量 ${"%.1f".format(Locale.US, volRatio)} 倍。"
                        } else {
                            "本轮异动伴随显著合约空头挤压：上方空头清算簇 ${formatUsdCompact(liq.shortUsd)} 高于下方多头清算簇 ${formatUsdCompact(liq.longUsd)}，触发链式回补。"
                        },
                        "近端高杠杆清算集中于 $$nearShortPrice（$nearShortBand），跨交易所资金呈${if (flow.netFlowUsd >= 0.0) "净流入" else "净流出"} ${formatUsdCompact(abs(flow.netFlowUsd))}。",
                    )
                }
            }

            asksWhale -> {
                val wall = snapshot.whaleWallDetected
                if (wall != null) {
                    cited.add("Whale Wall: ${wall.side.uppercase(Locale.US)} $${formatPrice(wall.price)} (${formatUsdCompact(wall.usdValue)})")
                } else {
                    cited.add("Whale Wall: None (Liquidity Vacuum)")
                }
                if (isEnglish) {
                    listOf(
                        if (wall != null) {
                            "A ${wall.side.uppercase(Locale.US)} whale wall remains visible at $${formatPrice(wall.price)} with ${formatUsdCompact(wall.usdValue)} resting liquidity."
                        } else {
                            "No active near-book whale wall is detected right now; rapid cancellation left a visible liquidity gap on Face 1."
                        },
                        "Current spread is ${"%.2f".format(Locale.US, snapshot.spreadBps)} bps with $signedImb bid/ask skew.",
                    )
                } else {
                    listOf(
                        if (wall != null) {
                            "当前盘口仍监测到显著${if (wall.side == "bid") "买盘" else "卖盘"}巨鲸挂单墙，位于 $${formatPrice(wall.price)}，挂单规模约 ${formatUsdCompact(wall.usdValue)}。"
                        } else {
                            "近端暂未监测到巨鲸大单托底，此前挂单墙撤离导致 3D 订单簿地形出现局部流动性真空带。"
                        },
                        "当前点差 ${"%.2f".format(Locale.US, snapshot.spreadBps)} bps、买卖失衡 $signedImb，可在第 1 面观察 Z 轴撤单痕迹。",
                    )
                }
            }

            asksFlow -> {
                cited.add("Cross-Venue Net Flow: ${formatUsdCompact(flow.netFlowUsd)}")
                val venueLabel = flow.topBubble?.label ?: "Spot Venues"
                val venueFlow = formatUsdCompact(flow.topBubble?.netFlowUsd ?: flow.netFlowUsd)
                if (isEnglish) {
                    listOf(
                        "Aggregated cross-exchange capital flow reads ${if (flow.netFlowUsd >= 0.0) "net inflow" else "net outflow"} of ${formatUsdCompact(abs(flow.netFlowUsd))}.",
                        "Primary venue driver is $venueLabel ($venueFlow) aligned with ${"%.1f".format(Locale.US, volRatio)}x 1m volume.",
                    )
                } else {
                    listOf(
                        "跨交易所与关联板块聚合资金流当前呈${if (flow.netFlowUsd >= 0.0) "净流入" else "净流出"} ${formatUsdCompact(abs(flow.netFlowUsd))}。",
                        "主力波动来自 $venueLabel（$venueFlow），配合 ${"%.1f".format(Locale.US, volRatio)}x 短时量能变化。",
                    )
                }
            }

            else -> {
                cited.add("Short Liq: ${formatUsdCompact(liq.shortUsd)}")
                cited.add("Long Liq: ${formatUsdCompact(liq.longUsd)}")
                val longPrice = formatPrice(liq.topLong?.price ?: snapshot.lastPrice)
                val shortPrice = formatPrice(liq.topShort?.price ?: snapshot.lastPrice)
                if (isEnglish) {
                    listOf(
                        "${snapshot.symbol} trades at $${formatPrice(snapshot.lastPrice)} with $signedImb L2 depth imbalance and ${"%.1f".format(Locale.US, volRatio)}x volume.",
                        "Key liquidation zones sit near $$longPrice (longs) and $$shortPrice (shorts).",
                    )
                } else {
                    listOf(
                        "${snapshot.symbol} 现价 $${formatPrice(snapshot.lastPrice)}，盘口买卖失衡 $signedImb，短时量能 ${"%.1f".format(Locale.US, volRatio)}x。",
                        "关键清算密集带位于下方 $$longPrice（多头）与上方 $$shortPrice（空头），可旋转魔方至清算雷达面核验。",
                    )
                }
            }
        }

        qaSeq += 1L
        return VoiceQAResponse(
            qaId = "qa-${snapshot.symbol}-$nowMs-$qaSeq",
            briefId = brief?.briefId,
            symbol = snapshot.symbol,
            question = question,
            answerLines = answerLines,
            citedMetrics = cited,
            answeredAtMs = nowMs,
            disclaimer = COMPLIANCE_DISCLAIMER_EN,
        )
    }

    private fun buildHeadline(
        ticker: String,
        triggerType: AlertTriggerType?,
        volRatio: Double,
        sentiment: Float,
        locale: String,
    ): String {
        if (locale.equals("en", ignoreCase = true)) {
            return when (triggerType) {
                AlertTriggerType.WHALE_PULL -> "$ticker Bid Whale Wall Pulled"
                AlertTriggerType.VOL_SPIKE -> "$ticker ${"%.1f".format(Locale.US, volRatio)}x Volume Surge"
                AlertTriggerType.PRICE_CROSS_DOWN -> "$ticker Broke Laser Support"
                AlertTriggerType.PRICE_CROSS_UP -> "$ticker Broke Laser Plane"
                null -> if (sentiment >= 0f) "$ticker Orderflow Breakout" else "$ticker Liquidity Flush"
            }
        }
        val rawZh = when (triggerType) {
            AlertTriggerType.WHALE_PULL -> "${ticker}巨鲸买墙突撤，盘口现真空"
            AlertTriggerType.VOL_SPIKE -> "${ticker}短时${"%.1f".format(Locale.US, volRatio)}倍放量异动"
            AlertTriggerType.PRICE_CROSS_DOWN -> "${ticker}跌破激光预警，卖压走强"
            AlertTriggerType.PRICE_CROSS_UP -> "${ticker}上穿激光突破，买盘占优"
            null -> when {
                sentiment >= 0.2f -> "${ticker}买盘冲高，多头动能放大"
                sentiment <= -0.2f -> "${ticker}卖压倾泻，支撑承压回落"
                else -> "${ticker}多空剧烈博弈，波动走阔"
            }
        }
        return if (rawZh.length <= MAX_HEADLINE_ZH_CHARS) rawZh else rawZh.substring(0, MAX_HEADLINE_ZH_CHARS)
    }

    private data class LiqSummary(
        val shortUsd: Double,
        val longUsd: Double,
        val topShort: LiquidationNode3D?,
        val topLong: LiquidationNode3D?,
    )

    private fun summarizeLiquidations(snapshot: OrderBookSnapshot3D): LiqSummary {
        var shortUsd = 0.0
        var longUsd = 0.0
        var topShort: LiquidationNode3D? = null
        var topLong: LiquidationNode3D? = null
        for (node in snapshot.liquidations) {
            if (node.side == "short") {
                shortUsd += node.usdVolume
                if (topShort == null || node.usdVolume > topShort.usdVolume) topShort = node
            } else {
                longUsd += node.usdVolume
                if (topLong == null || node.usdVolume > topLong.usdVolume) topLong = node
            }
        }
        return LiqSummary(shortUsd, longUsd, topShort, topLong)
    }

    private data class FlowSummary(
        val netFlowUsd: Double,
        val topBubble: SectorBubble3D?,
    )

    private fun summarizeCapitalFlows(snapshot: OrderBookSnapshot3D): FlowSummary {
        var netFlow = 0.0
        var top: SectorBubble3D? = null
        for (b in snapshot.sectorBubbles) {
            netFlow += b.netFlowUsd
            if (top == null || abs(b.netFlowUsd) > abs(top.netFlowUsd)) top = b
        }
        return FlowSummary(netFlow, top)
    }

    private fun utcDateKey(nowMs: Long): String =
        Instant.ofEpochMilli(nowMs).atOffset(ZoneOffset.UTC).toLocalDate().toString()

    private fun syncDateRollover(dateKey: String) {
        if (quotaDateKey != dateKey) {
            quotaDateKey = dateKey
            quotaUsedToday = 0
        }
    }

    private fun consumeQuota(nowMs: Long) {
        val dateKey = utcDateKey(nowMs)
        syncDateRollover(dateKey)
        quotaUsedToday += 1
    }

    private fun formatPrice(price: Double): String =
        if (price >= 1000.0) String.format(Locale.US, "%,.0f", price)
        else String.format(Locale.US, "%.2f", price)

    private fun formatUsdCompact(usd: Double): String {
        val a = abs(usd)
        val sign = if (usd < 0.0) "-" else ""
        return when {
            a >= 1_000_000_000.0 -> "${sign}$${"%.2f".format(Locale.US, a / 1_000_000_000.0)}B"
            a >= 1_000_000.0 -> "${sign}$${"%.2f".format(Locale.US, a / 1_000_000.0)}M"
            a >= 1_000.0 -> "${sign}$${"%.1f".format(Locale.US, a / 1_000.0)}K"
            else -> "${sign}$${"%.0f".format(Locale.US, a)}"
        }
    }

    companion object {
        const val DEFAULT_FREE_DAILY_AI_QUOTA: Int = 3
        const val MAX_HEADLINE_ZH_CHARS: Int = 18

        private val FORBIDDEN_SECURITY_KEYS = listOf(
            "apikey",
            "api_key",
            "apisecret",
            "api_secret",
            "privatekey",
            "private_key",
            "passphrase",
            "secretkey",
            "secret_key",
            "orderside",
            "executeorder",
            "placeorder",
            "tradecommand",
            "withdraw",
        )

        /**
         * Strictly enforces read-only compliance by recursively rejecting any map containing
         * exchange private keys, API secrets, or order execution commands.
         */
        fun assertReadOnlyPayload(payload: Map<String, Any?>) {
            fun scanMap(map: Map<*, *>) {
                for ((rawKey, value) in map) {
                    val key = rawKey?.toString() ?: continue
                    val normalized = key.lowercase(Locale.US).replace(Regex("[^a-z0-9_]"), "")
                    if (FORBIDDEN_SECURITY_KEYS.any { bad -> normalized == bad || normalized.contains(bad) }) {
                        throw IllegalArgumentException(
                            "Compliance violation: HoloDesk 3D is strictly read-only and refuses key \"$key\"."
                        )
                    }
                    when (value) {
                        is Map<*, *> -> scanMap(value)
                        is Iterable<*> -> value.forEach { elem ->
                            if (elem is Map<*, *>) scanMap(elem)
                        }
                    }
                }
            }
            scanMap(payload)
        }
    }
}
