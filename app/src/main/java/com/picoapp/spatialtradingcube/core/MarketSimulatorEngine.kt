package com.picoapp.spatialtradingcube.core

import com.picoapp.spatialtradingcube.contract.AnomalyKind
import com.picoapp.spatialtradingcube.contract.Candle3D
import com.picoapp.spatialtradingcube.contract.LiquidationNode3D
import com.picoapp.spatialtradingcube.contract.LiveQuoteData
import com.picoapp.spatialtradingcube.contract.OrderBookLevel
import com.picoapp.spatialtradingcube.contract.OrderBookSnapshot3D
import com.picoapp.spatialtradingcube.contract.SectorBubble3D
import com.picoapp.spatialtradingcube.contract.SubscriptionTier
import com.picoapp.spatialtradingcube.contract.TradingConstants
import com.picoapp.spatialtradingcube.contract.WhaleWallInfo
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.random.Random

/** Metadata specification for a supported financial instrument in the 12-Slot Obsidian Vault */
data class SymbolSpec(
    val symbol: String,
    val displayName: String,
    val zhName: String,
    val category: String, // "crypto" | "equity" | "index" | "commodity" | "etf"
    val exchange: String,
    val basePrice: Double,
    val tickSize: Double,
    val priceDecimals: Int,
    val baseVolume1mUsd: Double,
    val volatilityBps: Double,
    val marketTag: String = "CRYPTO", // "CRYPTO" | "US" | "HK" | "CN"
)

/**
 * Deterministic seeded 100ms multi-asset financial market simulator (pure JVM Kotlin).
 * Supports all 12 global slots (4 Binance Crypto + 4 US Equities + 2 HK + 2 CN) with
 * real-time live quote anchoring (`applyLiveQuote`), 40-level bid/ask order books,
 * dynamic whale walls, 3D OHLCV candlesticks, capital flow bubbles, liquidation clusters,
 * and on-demand anomaly injections.
 */
class MarketSimulatorEngine(
    private val seed: Long = 20261212L,
    symbols: List<String> = PRO_WATCHLIST,
    warmupFrames: Int = DEFAULT_WARMUP_FRAMES,
    initialTimestampMs: Long = 1_765_000_000_000L,
    private val ringCapacityFrames: Int = TradingConstants.RING_CAPACITY_FRAMES,
) {
    private var rng = Random(seed)
    private var currentTimestampMs: Long = initialTimestampMs
    private val states = LinkedHashMap<String, SymbolSimState>()

    private data class ActiveWhaleWall(
        val side: String, // "bid" | "ask"
        val levelIndex: Int,
        val sizeMultiplier: Double,
        var ttlTicks: Int,
    )

    private class SymbolSimState(
        val spec: SymbolSpec,
        var lastPrice: Double,
        var open24hPrice: Double,
        var momentum: Double,
        var phase: Double,
        var volume1mUsd: Double,
        val avgVolume1mUsd: Double,
        var volume24hUsd: Double,
        var volumeBoostDecay: Double,
        var bidVacuumTicks: Int,
        var whaleWall: ActiveWhaleWall?,
        val ringBuffer: OrderBookRingBuffer,
        val candles: MutableList<Candle3D>,
        val sectorBubbles: MutableList<SectorBubble3D>,
        var liquidations: List<LiquidationNode3D>,
        var latestSnapshot: OrderBookSnapshot3D? = null,
        var tickCount: Int = 0,
        var liveAnchoredPrice: Double? = null,
    )

    init {
        for (sym in symbols) {
            ensureSymbol(sym, warmupFrames)
        }
    }

    fun ensureSymbol(symbol: String, warmupFrames: Int = DEFAULT_WARMUP_FRAMES) {
        if (states.containsKey(symbol)) return
        val spec = symbolSpec(symbol)
        val startPrice = spec.basePrice
        val open24h = roundDecimals(
            startPrice * (1.0 + (rng.nextDouble() - 0.5) * 0.03),
            spec.priceDecimals,
        )

        val ring = OrderBookRingBuffer(
            capacityFrames = ringCapacityFrames,
            levelsPerFrame = TradingConstants.RING_LEVELS_PER_FRAME,
        )

        val state = SymbolSimState(
            spec = spec,
            lastPrice = startPrice,
            open24hPrice = open24h,
            momentum = (rng.nextDouble() - 0.5) * 0.0005,
            phase = rng.nextDouble() * Math.PI * 2.0,
            volume1mUsd = spec.baseVolume1mUsd,
            avgVolume1mUsd = spec.baseVolume1mUsd,
            volume24hUsd = spec.baseVolume1mUsd * 1440.0,
            volumeBoostDecay = 1.0,
            bidVacuumTicks = 0,
            whaleWall = ActiveWhaleWall(
                side = "bid",
                levelIndex = 5 + rng.nextInt(5),
                sizeMultiplier = 7.5 + rng.nextDouble() * 3.5,
                ttlTicks = 240,
            ),
            ringBuffer = ring,
            candles = createInitialCandles(spec, startPrice, currentTimestampMs),
            sectorBubbles = createInitialSectorBubbles(spec),
            liquidations = createLiquidationClusters(spec, startPrice, 0f, null),
        )
        states[symbol] = state

        val warmupCount = warmupFrames.coerceAtLeast(1)
        val startMs = currentTimestampMs - warmupCount * 100L
        for (i in 1..warmupCount) {
            stepSymbolState(state, startMs + i * 100L, null)
        }
    }

    fun getAllSymbols(): List<String> = states.keys.toList()

    fun getSnapshot(symbol: String): OrderBookSnapshot3D? = states[symbol]?.latestSnapshot

    fun getRingBufferMetrics(symbol: String): RingBufferMetrics? = states[symbol]?.ringBuffer?.getMetrics()

    /** Return chronological price history (oldest -> newest) from the symbol's RingBuffer. */
    fun getPriceHistory(symbol: String): List<Float> {
        val ring = states[symbol]?.ringBuffer ?: return emptyList()
        val filled = ring.getFilledFrames()
        if (filled <= 0) return emptyList()
        val buf = FloatArray(filled)
        val written = ring.copyPriceHistory(buf)
        return buf.take(written)
    }

    fun getAggregateWrites(symbols: Collection<String> = states.keys): Long {
        var total = 0L
        for (sym in symbols) {
            total += states[sym]?.ringBuffer?.getMetrics()?.writes ?: 0L
        }
        return total
    }

    fun tickSymbol(symbol: String, nowMs: Long? = null): OrderBookSnapshot3D {
        ensureSymbol(symbol, 1)
        val state = states.getValue(symbol)
        val ts = nowMs ?: run {
            currentTimestampMs += 100L
            currentTimestampMs
        }
        if (nowMs != null && nowMs > currentTimestampMs) {
            currentTimestampMs = nowMs
        }
        return stepSymbolState(state, ts, null)
    }

    fun tickAll(
        symbols: List<String> = getAllSymbols(),
        nowMs: Long? = null,
    ): Map<String, OrderBookSnapshot3D> {
        val ts = nowMs ?: run {
            currentTimestampMs += 100L
            currentTimestampMs
        }
        if (nowMs != null && nowMs > currentTimestampMs) {
            currentTimestampMs = nowMs
        }
        val out = LinkedHashMap<String, OrderBookSnapshot3D>(symbols.size)
        for (sym in symbols) {
            ensureSymbol(sym, 1)
            out[sym] = stepSymbolState(states.getValue(sym), ts, null)
        }
        return out
    }

    /**
     * Anchor a symbol's simulator state, RingBuffer, 3D candles, and orderbook cliffs
     * to a real live quote received from Tencent Finance or Binance Public API.
     */
    fun applyLiveQuote(
        quote: LiveQuoteData,
        nowMs: Long = System.currentTimeMillis(),
    ): OrderBookSnapshot3D {
        ensureSymbol(quote.symbol, DEFAULT_WARMUP_FRAMES)
        val state = states.getValue(quote.symbol)
        if (nowMs > currentTimestampMs) {
            currentTimestampMs = nowMs
        }

        val spec = state.spec
        val validPrice = if (quote.price.isFinite() && quote.price > 0.0) {
            roundDecimals(quote.price, spec.priceDecimals)
        } else {
            state.lastPrice
        }

        state.lastPrice = validPrice
        state.liveAnchoredPrice = validPrice
        if (quote.prevClose.isFinite() && quote.prevClose > 0.0) {
            state.open24hPrice = roundDecimals(quote.prevClose, spec.priceDecimals)
        }
        if (quote.volume.isFinite() && quote.volume > 0.0) {
            state.volume24hUsd = quote.volume
        }
        state.momentum = (quote.changePct / 100.0 * 0.05).coerceIn(-0.0025, 0.0025)

        val hasLiveBook = quote.bids.isNotEmpty() && quote.asks.isNotEmpty()
        return if (hasLiveBook) {
            stepWithLiveOrderBook(state, quote, nowMs)
        } else {
            stepSymbolState(
                state = state,
                nowMs = nowMs,
                forcedAnomaly = null,
                keepCurrentPrice = true,
                overrideChangePct = quote.changePct,
            )
        }
    }

    /**
     * Deterministically inject an anomaly on demand so simulator users and QA tests
     * can trigger breakout laser planes, whale pull vacuums, and Doubao AI briefs immediately.
     */
    fun injectAnomaly(
        symbol: String,
        kind: AnomalyKind,
        nowMs: Long? = null,
    ): OrderBookSnapshot3D {
        ensureSymbol(symbol, DEFAULT_WARMUP_FRAMES)
        val state = states.getValue(symbol)
        val ts = nowMs ?: run {
            currentTimestampMs += 100L
            currentTimestampMs
        }
        if (nowMs != null && nowMs > currentTimestampMs) {
            currentTimestampMs = nowMs
        }

        when (kind) {
            AnomalyKind.BREAKOUT_SPIKE -> {
                state.lastPrice = roundDecimals(state.lastPrice * 1.024, state.spec.priceDecimals)
                state.momentum = 0.0028
                state.volumeBoostDecay = 4.6
                state.bidVacuumTicks = 0
                state.whaleWall = ActiveWhaleWall("bid", 3, 11.5, 90)
                shiftSectorFlows(state, 1.8)
            }
            AnomalyKind.FLASH_CRASH -> {
                state.lastPrice = roundDecimals(state.lastPrice * 0.975, state.spec.priceDecimals)
                state.momentum = -0.0030
                state.volumeBoostDecay = 4.8
                state.bidVacuumTicks = 12
                state.whaleWall = ActiveWhaleWall("ask", 3, 11.0, 90)
                shiftSectorFlows(state, -1.9)
            }
            AnomalyKind.WHALE_PULL -> {
                state.whaleWall = null
                state.bidVacuumTicks = 25
                state.momentum = -0.0014
                state.lastPrice = roundDecimals(state.lastPrice * 0.9965, state.spec.priceDecimals)
                state.volumeBoostDecay = 2.4
                shiftSectorFlows(state, -0.9)
            }
            AnomalyKind.VOLUME_SURGE -> {
                val dir = if (state.momentum >= 0.0) 1.0 else -1.0
                state.lastPrice = roundDecimals(
                    state.lastPrice * (1.0 + dir * 0.0095),
                    state.spec.priceDecimals,
                )
                state.momentum = dir * 0.0018
                state.volumeBoostDecay = 5.6
                shiftSectorFlows(state, dir * 1.4)
            }
        }

        return stepSymbolState(state, ts, kind)
    }

    fun reset(newSeed: Long = seed) {
        rng = Random(newSeed)
        val tracked = getAllSymbols()
        states.clear()
        for (sym in tracked) {
            ensureSymbol(sym, DEFAULT_WARMUP_FRAMES)
        }
    }

    private fun stepWithLiveOrderBook(
        state: SymbolSimState,
        quote: LiveQuoteData,
        nowMs: Long,
    ): OrderBookSnapshot3D {
        state.tickCount += 1
        val spec = state.spec
        val levelsPerSide = TradingConstants.DEPTH_LEVELS_PER_SIDE

        val bids = normalizeBookSide(quote.bids, state.lastPrice, spec.tickSize, spec.priceDecimals, isBid = true, targetCount = levelsPerSide)
        val asks = normalizeBookSide(quote.asks, state.lastPrice, spec.tickSize, spec.priceDecimals, isBid = false, targetCount = levelsPerSide)

        state.ringBuffer.push(bids, asks, state.lastPrice, nowMs)
        val historySlices = FloatArray(state.ringBuffer.totalDepthFloats)
        state.ringBuffer.copyChronological(historySlices)

        var totalBidUsd = 0.0
        var totalAskUsd = 0.0
        var topBidWall: OrderBookLevel? = null
        var topAskWall: OrderBookLevel? = null
        for (lvl in bids) {
            val usd = lvl.price * lvl.size
            totalBidUsd += usd
            if (topBidWall == null || usd > topBidWall.price * topBidWall.size) topBidWall = lvl
        }
        for (lvl in asks) {
            val usd = lvl.price * lvl.size
            totalAskUsd += usd
            if (topAskWall == null || usd > topAskWall.price * topAskWall.size) topAskWall = lvl
        }
        val totalUsd = totalBidUsd + totalAskUsd
        val imbalance = if (totalUsd > 0.0) ((totalBidUsd - totalAskUsd) / totalUsd).coerceIn(-1.0, 1.0).toFloat() else 0f

        val bestBid = bids.firstOrNull()?.price ?: state.lastPrice
        val bestAsk = asks.firstOrNull()?.price ?: state.lastPrice
        val spreadBps = roundDecimals(((bestAsk - bestBid) / state.lastPrice.coerceAtLeast(1e-9)) * 10_000.0, 2)

        val bidPeakUsd = topBidWall?.let { it.price * it.size } ?: 0.0
        val askPeakUsd = topAskWall?.let { it.price * it.size } ?: 0.0
        val whaleInfo = when {
            bidPeakUsd >= askPeakUsd && topBidWall != null && bidPeakUsd >= 150_000.0 ->
                WhaleWallInfo("bid", topBidWall.price, round(bidPeakUsd))
            topAskWall != null && askPeakUsd >= 150_000.0 ->
                WhaleWallInfo("ask", topAskWall.price, round(askPeakUsd))
            else -> null
        }

        updateCandles(state, state.lastPrice, state.volume1mUsd / 600.0, nowMs)
        evolveSectorBubbles(state, state.momentum)
        state.liquidations = createLiquidationClusters(spec, state.lastPrice, imbalance, null)

        val changePct = if (quote.changePct.isFinite()) {
            roundDecimals(quote.changePct, 2)
        } else {
            roundDecimals(((state.lastPrice - state.open24hPrice) / state.open24hPrice.coerceAtLeast(1e-9)) * 100.0, 2)
        }

        val snap = OrderBookSnapshot3D(
            symbol = spec.symbol,
            timestampMs = nowMs,
            lastPrice = state.lastPrice,
            change24hPct = changePct,
            bids = bids,
            asks = asks,
            historyDepthSlices = historySlices,
            whaleWallDetected = whaleInfo,
            volume24hUsd = round(state.volume24hUsd),
            volume1mUsd = round(state.volume1mUsd),
            avgVolume1mUsd = round(state.avgVolume1mUsd),
            spreadBps = spreadBps,
            bidAskImbalance = imbalance,
            candles = state.candles.toList(),
            sectorBubbles = state.sectorBubbles.toList(),
            liquidations = state.liquidations,
        )
        state.latestSnapshot = snap
        return snap
    }

    private fun normalizeBookSide(
        raw: List<OrderBookLevel>,
        anchorPrice: Double,
        tickSize: Double,
        decimals: Int,
        isBid: Boolean,
        targetCount: Int,
    ): List<OrderBookLevel> {
        val sorted = if (isBid) raw.sortedByDescending { it.price } else raw.sortedBy { it.price }
        val out = ArrayList<OrderBookLevel>(targetCount)
        for (lvl in sorted) {
            if (out.size >= targetCount) break
            if (lvl.price.isFinite() && lvl.price > 0.0 && lvl.size.isFinite() && lvl.size > 0.0) {
                out.add(OrderBookLevel(roundDecimals(lvl.price, decimals), roundDecimals(lvl.size, 4)))
            }
        }
        val step = maxOf(tickSize, anchorPrice * 0.00022)
        while (out.size < targetCount) {
            val prevPrice = out.lastOrNull()?.price ?: anchorPrice
            val nextPrice = if (isBid) (prevPrice - step).coerceAtLeast(tickSize) else prevPrice + step
            val nextSize = (out.lastOrNull()?.size ?: 0.5) * 0.94
            out.add(OrderBookLevel(roundDecimals(nextPrice, decimals), roundDecimals(nextSize.coerceAtLeast(0.01), 4)))
        }
        return out
    }

    private fun stepSymbolState(
        state: SymbolSimState,
        nowMs: Long,
        forcedAnomaly: AnomalyKind?,
        keepCurrentPrice: Boolean = false,
        overrideChangePct: Double? = null,
    ): OrderBookSnapshot3D {
        state.tickCount += 1
        state.phase += 0.14
        val spec = state.spec

        if (forcedAnomaly == null && !keepCurrentPrice) {
            val anchor = state.liveAnchoredPrice ?: spec.basePrice
            val volScale = spec.volatilityBps / 10_000.0
            val noise = (rng.nextDouble() - 0.5) * 2.0 * volScale * (if (state.liveAnchoredPrice != null) 0.08 else 0.22)
            val meanRev = ((anchor - state.lastPrice) / anchor.coerceAtLeast(1e-9)) * (if (state.liveAnchoredPrice != null) 0.08 else 0.002)
            state.momentum = (state.momentum * 0.92 + noise * 0.35 + meanRev).coerceIn(-0.004, 0.004)
            val nextPrice = (state.lastPrice * (1.0 + state.momentum + noise)).coerceAtLeast(spec.tickSize * 10.0)
            state.lastPrice = roundDecimals(nextPrice, spec.priceDecimals)

            state.volumeBoostDecay = (state.volumeBoostDecay * 0.93).coerceAtLeast(1.0)
            if (state.bidVacuumTicks > 0) state.bidVacuumTicks -= 1
            evolveWhaleWall(state)
        }

        val jitter = 0.85 + rng.nextDouble() * 0.30
        state.volume1mUsd = state.avgVolume1mUsd * state.volumeBoostDecay * jitter
        state.volume24hUsd += state.volume1mUsd / 600.0

        val levelsPerSide = TradingConstants.DEPTH_LEVELS_PER_SIDE
        val bids = ArrayList<OrderBookLevel>(levelsPerSide)
        val asks = ArrayList<OrderBookLevel>(levelsPerSide)

        val baseUnitQty = (spec.baseVolume1mUsd * 0.0045) / state.lastPrice.coerceAtLeast(1.0)
        val halfSpread = maxOf(spec.tickSize, state.lastPrice * 0.00012)
        val stepPrice = maxOf(spec.tickSize, state.lastPrice * 0.00022)

        val bidMult = if (state.bidVacuumTicks > 0) 0.28 else 1.0 + maxOf(0.0, state.momentum * 90.0)
        val askMult = 1.0 + maxOf(0.0, -state.momentum * 90.0)

        for (i in 0 until levelsPerSide) {
            val ridge1 = exp(-((i - 8).toDouble().pow(2.0)) / 38.0)
            val ridge2 = 0.65 * exp(-((i - 23).toDouble().pow(2.0)) / 72.0)
            val wave = 0.18 * sin(state.phase + i * 0.35)

            var bidSize = baseUnitQty * (0.45 + ridge1 * 1.9 + ridge2 * 1.4 + wave + rng.nextDouble() * 0.35) * bidMult
            var askSize = baseUnitQty * (0.45 + ridge1 * 1.85 + ridge2 * 1.35 - wave + rng.nextDouble() * 0.35) * askMult

            val wall = state.whaleWall
            if (wall != null && wall.side == "bid" && wall.levelIndex == i) {
                bidSize *= wall.sizeMultiplier
            }
            if (wall != null && wall.side == "ask" && wall.levelIndex == i) {
                askSize *= wall.sizeMultiplier
            }

            val bidPrice = roundDecimals(
                (state.lastPrice - halfSpread - i * stepPrice).coerceAtLeast(spec.tickSize),
                spec.priceDecimals,
            )
            val askPrice = roundDecimals(
                state.lastPrice + halfSpread + i * stepPrice,
                spec.priceDecimals,
            )
            bids.add(OrderBookLevel(bidPrice, roundDecimals(bidSize.coerceAtLeast(0.01), 4)))
            asks.add(OrderBookLevel(askPrice, roundDecimals(askSize.coerceAtLeast(0.01), 4)))
        }

        state.ringBuffer.push(bids, asks, state.lastPrice, nowMs)
        val historySlices = FloatArray(state.ringBuffer.totalDepthFloats)
        state.ringBuffer.copyChronological(historySlices)

        var totalBidUsd = 0.0
        var totalAskUsd = 0.0
        for (lvl in bids) totalBidUsd += lvl.price * lvl.size
        for (lvl in asks) totalAskUsd += lvl.price * lvl.size
        val totalUsd = totalBidUsd + totalAskUsd
        val imbalance = if (totalUsd > 0.0) {
            ((totalBidUsd - totalAskUsd) / totalUsd).coerceIn(-1.0, 1.0).toFloat()
        } else {
            0f
        }
        val bestBid = bids.firstOrNull()?.price ?: state.lastPrice
        val bestAsk = asks.firstOrNull()?.price ?: state.lastPrice
        val spreadBps = roundDecimals(((bestAsk - bestBid) / state.lastPrice.coerceAtLeast(1e-9)) * 10_000.0, 2)

        val whaleInfo = state.whaleWall?.let { wall ->
            val level = if (wall.side == "bid") bids.getOrNull(wall.levelIndex) else asks.getOrNull(wall.levelIndex)
            level?.let {
                WhaleWallInfo(
                    side = wall.side,
                    price = it.price,
                    usdValue = round(it.price * it.size),
                )
            }
        }

        updateCandles(state, state.lastPrice, state.volume1mUsd / 600.0, nowMs)
        evolveSectorBubbles(state, state.momentum)
        state.liquidations = createLiquidationClusters(spec, state.lastPrice, imbalance, forcedAnomaly)

        val change24hPct = if (overrideChangePct != null && overrideChangePct.isFinite()) {
            roundDecimals(overrideChangePct, 2)
        } else {
            roundDecimals(
                ((state.lastPrice - state.open24hPrice) / state.open24hPrice.coerceAtLeast(1e-9)) * 100.0,
                2,
            )
        }

        val snap = OrderBookSnapshot3D(
            symbol = spec.symbol,
            timestampMs = nowMs,
            lastPrice = state.lastPrice,
            change24hPct = change24hPct,
            bids = bids,
            asks = asks,
            historyDepthSlices = historySlices,
            whaleWallDetected = whaleInfo,
            volume24hUsd = round(state.volume24hUsd),
            volume1mUsd = round(state.volume1mUsd),
            avgVolume1mUsd = round(state.avgVolume1mUsd),
            spreadBps = spreadBps,
            bidAskImbalance = imbalance,
            candles = state.candles.toList(),
            sectorBubbles = state.sectorBubbles.toList(),
            liquidations = state.liquidations,
        )
        state.latestSnapshot = snap
        return snap
    }

    private fun evolveWhaleWall(state: SymbolSimState) {
        val current = state.whaleWall
        if (current != null) {
            current.ttlTicks -= 1
            if (current.ttlTicks <= 0) {
                state.whaleWall = null
            }
            return
        }
        if (state.bidVacuumTicks == 0 && rng.nextDouble() < 0.03) {
            state.whaleWall = ActiveWhaleWall(
                side = if (rng.nextDouble() < 0.55) "bid" else "ask",
                levelIndex = 3 + rng.nextInt(11),
                sizeMultiplier = 7.0 + rng.nextDouble() * 4.5,
                ttlTicks = 80 + rng.nextInt(140),
            )
        }
    }

    private fun createInitialCandles(
        spec: SymbolSpec,
        currentPrice: Double,
        nowMs: Long,
    ): MutableList<Candle3D> {
        val list = ArrayList<Candle3D>(DEFAULT_CANDLE_COUNT)
        var cursor = currentPrice * (1.0 - (rng.nextDouble() - 0.45) * 0.015)
        for (i in DEFAULT_CANDLE_COUNT - 1 downTo 0) {
            val open = roundDecimals(cursor, spec.priceDecimals)
            val drift = (rng.nextDouble() - 0.48) * (spec.volatilityBps / 10_000.0) * 1.8
            val close = if (i == 0) {
                currentPrice
            } else {
                roundDecimals((open * (1.0 + drift)).coerceAtLeast(spec.tickSize * 5.0), spec.priceDecimals)
            }
            val wickUp = abs(rng.nextDouble() * (spec.volatilityBps / 10_000.0) * 1.1)
            val wickDown = abs(rng.nextDouble() * (spec.volatilityBps / 10_000.0) * 1.1)
            val high = roundDecimals(maxOf(open, close) * (1.0 + wickUp), spec.priceDecimals)
            val low = roundDecimals(
                (minOf(open, close) * (1.0 - wickDown)).coerceAtLeast(spec.tickSize),
                spec.priceDecimals,
            )
            val vol = round(spec.baseVolume1mUsd * (0.65 + rng.nextDouble() * 0.9))
            val buyRatio = if (close >= open) 0.54 + rng.nextDouble() * 0.22 else 0.26 + rng.nextDouble() * 0.20
            list.add(
                Candle3D(
                    timestampMs = nowMs - i * 60_000L,
                    open = open,
                    high = high,
                    low = low,
                    close = close,
                    volume = vol,
                    buyVolume = round(vol * buyRatio),
                    sellVolume = round(vol * (1.0 - buyRatio)),
                )
            )
            cursor = close
        }
        return list
    }

    private fun updateCandles(
        state: SymbolSimState,
        price: Double,
        deltaVolUsd: Double,
        nowMs: Long,
    ) {
        if (state.candles.isEmpty()) return
        val lastIdx = state.candles.lastIndex
        val last = state.candles[lastIdx]
        if (state.tickCount % 25 == 0) {
            val isUp = price >= last.close
            state.candles.add(
                Candle3D(
                    timestampMs = nowMs,
                    open = last.close,
                    high = maxOf(last.close, price),
                    low = minOf(last.close, price),
                    close = price,
                    volume = round(deltaVolUsd),
                    buyVolume = round(deltaVolUsd * if (isUp) 0.65 else 0.35),
                    sellVolume = round(deltaVolUsd * if (isUp) 0.35 else 0.65),
                )
            )
            if (state.candles.size > DEFAULT_CANDLE_COUNT) {
                state.candles.removeAt(0)
            }
            return
        }

        val isUp = price >= last.open
        state.candles[lastIdx] = last.copy(
            close = price,
            high = maxOf(last.high, price),
            low = minOf(last.low, price),
            volume = last.volume + round(deltaVolUsd),
            buyVolume = last.buyVolume + round(deltaVolUsd * if (isUp) 0.64 else 0.36),
            sellVolume = last.sellVolume + round(deltaVolUsd * if (isUp) 0.36 else 0.64),
        )
    }

    private fun createInitialSectorBubbles(spec: SymbolSpec): MutableList<SectorBubble3D> {
        val templates = if (spec.category == "crypto") CRYPTO_FLOW_VENUES else EQUITY_FLOW_VENUES
        return templates.map { (id, label, exchange) ->
            SectorBubble3D(
                id = "${spec.symbol}-$id",
                label = label,
                exchange = exchange,
                netFlowUsd = round((rng.nextDouble() - 0.45) * spec.baseVolume1mUsd * 4.2),
                changePct = roundDecimals((rng.nextDouble() - 0.48) * 4.5, 2),
                marketShare = (0.08 + rng.nextDouble() * 0.22).toFloat(),
            )
        }.toMutableList()
    }

    private fun evolveSectorBubbles(state: SymbolSimState, momentum: Double) {
        val scale = state.spec.baseVolume1mUsd * 0.12
        for (i in state.sectorBubbles.indices) {
            val b = state.sectorBubbles[i]
            val delta = (rng.nextDouble() - 0.5 + momentum * 80.0) * scale
            state.sectorBubbles[i] = b.copy(
                netFlowUsd = round((b.netFlowUsd * 0.96 + delta).coerceIn(-scale * 80.0, scale * 80.0)),
                changePct = roundDecimals(
                    (b.changePct * 0.94 + (rng.nextDouble() - 0.5) * 0.4 + momentum * 120.0).coerceIn(-12.0, 12.0),
                    2,
                ),
            )
        }
    }

    private fun shiftSectorFlows(state: SymbolSimState, directionFactor: Double) {
        val impulse = state.spec.baseVolume1mUsd * 1.6 * directionFactor
        for (i in state.sectorBubbles.indices) {
            val b = state.sectorBubbles[i]
            state.sectorBubbles[i] = b.copy(
                netFlowUsd = round(b.netFlowUsd + impulse * (0.5 + rng.nextDouble() * 0.8)),
                changePct = roundDecimals(
                    (b.changePct + directionFactor * (0.8 + rng.nextDouble() * 0.9)).coerceIn(-15.0, 15.0),
                    2,
                ),
            )
        }
    }

    private fun createLiquidationClusters(
        spec: SymbolSpec,
        lastPrice: Double,
        bidAskImbalance: Float,
        forcedAnomaly: AnomalyKind?,
    ): List<LiquidationNode3D> {
        val bands = listOf("10x", "25x", "50x", "100x")
        val nodes = ArrayList<LiquidationNode3D>(16)
        val baseLiqUsd = spec.baseVolume1mUsd * 0.45

        val shortBoost = when {
            forcedAnomaly == AnomalyKind.BREAKOUT_SPIKE -> 2.6
            bidAskImbalance > 0.25f -> 1.4
            else -> 1.0
        }
        val longBoost = when {
            forcedAnomaly == AnomalyKind.FLASH_CRASH || forcedAnomaly == AnomalyKind.WHALE_PULL -> 2.5
            bidAskImbalance < -0.25f -> 1.4
            else -> 1.0
        }

        for (i in 0 until 8) {
            val pctOffset = 0.004 + i * 0.0045
            val leverage = bands[((7 - i) / 2).coerceIn(0, 3)]

            val shortHeat = ((0.35 + (1.0 - i / 8.0) * 0.55) * if (shortBoost > 1.0) 1.15 else 0.9)
                .coerceIn(0.1, 1.0).toFloat()
            nodes.add(
                LiquidationNode3D(
                    price = roundDecimals(lastPrice * (1.0 + pctOffset), spec.priceDecimals),
                    side = "short",
                    usdVolume = round(baseLiqUsd * (0.4 + shortHeat * 1.4) * shortBoost),
                    leverageBand = leverage,
                    intensity = shortHeat,
                )
            )

            val longHeat = ((0.35 + (1.0 - i / 8.0) * 0.55) * if (longBoost > 1.0) 1.15 else 0.9)
                .coerceIn(0.1, 1.0).toFloat()
            nodes.add(
                LiquidationNode3D(
                    price = roundDecimals((lastPrice * (1.0 - pctOffset)).coerceAtLeast(spec.tickSize), spec.priceDecimals),
                    side = "long",
                    usdVolume = round(baseLiqUsd * (0.4 + longHeat * 1.4) * longBoost),
                    leverageBand = leverage,
                    intensity = longHeat,
                )
            )
        }
        return nodes
    }

    private fun roundDecimals(value: Double, decimals: Int): Double {
        val factor = 10.0.pow(decimals.toDouble())
        return round(value * factor) / factor
    }

    companion object {
        const val DEFAULT_CANDLE_COUNT: Int = 32
        const val DEFAULT_WARMUP_FRAMES: Int = 32

        /**
         * V11 18-Slot Global Exchange Catalog (2 Crypto + 8 US Megacaps + 3 US Indices + 2 HK + 3 A-Share Indices):
         * - Slots 0–1 : Crypto (BTC-USDT, ETH-USDT)
         * - Slots 2–9 : US Equities (NVDA, AAPL, MSFT, TSLA, META, AMZN, GOOGL, AVGO)
         * - Slots 10–12: US Indices (SPX 标普500, IXIC 纳斯达克, DJI 道琼斯)
         * - Slots 13–14: HK Stock & Index (HSI 恒生指数, 00700.HK 腾讯控股)
         * - Slots 15–17: A-Share Indices (000001.SH 上证指数, 399001.SZ 深证成指, 000300.SH 沪深300)
         */
        val SYMBOL_CATALOG: List<SymbolSpec> = listOf(
            SymbolSpec("BTC-USDT", "Bitcoin / USDT", "比特币", "crypto", "OKX/Gate · Public", 94250.0, 1.0, 2, 18_500_000.0, 14.0, "CRYPTO"),
            SymbolSpec("ETH-USDT", "Ethereum / USDT", "以太坊", "crypto", "OKX/Gate · Public", 3420.0, 0.1, 2, 9_600_000.0, 18.0, "CRYPTO"),
            SymbolSpec("NVDA", "NVIDIA Corp.", "英伟达", "equity", "NASDAQ · Tencent", 138.40, 0.02, 2, 24_000_000.0, 12.0, "US"),
            SymbolSpec("AAPL", "Apple Inc.", "苹果", "equity", "NASDAQ · Tencent", 229.60, 0.02, 2, 15_800_000.0, 8.0, "US"),
            SymbolSpec("MSFT", "Microsoft Corp.", "微软", "equity", "NASDAQ · Tencent", 432.80, 0.05, 2, 12_900_000.0, 7.0, "US"),
            SymbolSpec("TSLA", "Tesla Inc.", "特斯拉", "equity", "NASDAQ · Tencent", 346.20, 0.05, 2, 19_400_000.0, 20.0, "US"),
            SymbolSpec("META", "Meta Platforms", "Meta", "equity", "NASDAQ · Tencent", 704.00, 0.1, 2, 12_400_000.0, 11.0, "US"),
            SymbolSpec("AMZN", "Amazon.com Inc.", "亚马逊", "equity", "NASDAQ · Tencent", 258.80, 0.05, 2, 13_800_000.0, 9.0, "US"),
            SymbolSpec("GOOGL", "Alphabet Inc. Class A", "谷歌-A", "equity", "NASDAQ · Tencent", 277.90, 0.05, 2, 11_600_000.0, 8.0, "US"),
            SymbolSpec("AVGO", "Broadcom Inc.", "博通", "equity", "NASDAQ · Tencent", 380.50, 0.1, 2, 9_900_000.0, 13.0, "US"),
            SymbolSpec("SPX", "S&P 500 Index", "标普500", "index", "NYSE/CME · Tencent", 7160.0, 0.1, 2, 42_000_000.0, 5.0, "US"),
            SymbolSpec("IXIC", "NASDAQ Composite", "纳斯达克", "index", "NASDAQ · Tencent", 24294.0, 0.1, 2, 38_000_000.0, 6.0, "US"),
            SymbolSpec("DJI", "Dow Jones Industrial Average", "道琼斯", "index", "NYSE · Tencent", 48850.0, 0.1, 2, 26_000_000.0, 4.0, "US"),
            SymbolSpec("HSI", "Hang Seng Index", "恒生指数", "index", "HKEX · Tencent", 21872.0, 0.1, 2, 24_000_000.0, 8.0, "HK"),
            SymbolSpec("00700.HK", "Tencent Holdings", "腾讯控股", "equity", "HKEX · Tencent", 418.60, 0.2, 2, 14_200_000.0, 11.0, "HK"),
            SymbolSpec("000001.SH", "SSE Composite", "上证指数", "index", "SSE · Tencent", 3616.0, 0.1, 2, 32_000_000.0, 6.0, "CN"),
            SymbolSpec("399001.SZ", "SZSE Component", "深证成指", "index", "SZSE · Tencent", 10813.0, 0.1, 2, 28_000_000.0, 7.0, "CN"),
            SymbolSpec("000300.SH", "CSI 300 Index", "沪深300", "index", "CSI · Tencent", 3992.0, 0.1, 2, 30_000_000.0, 6.0, "CN"),
        )

        private val SYMBOL_INDEX: Map<String, SymbolSpec> = SYMBOL_CATALOG.associateBy { it.symbol }

        /** Free tier default 3 core symbols */
        val FREE_WATCHLIST: List<String> = listOf("BTC-USDT", "ETH-USDT", "NVDA")

        /** Pro / Elite tier 12-symbol watchlist */
        val PRO_WATCHLIST: List<String> = SYMBOL_CATALOG.map { it.symbol }

        fun watchlistForTier(tier: SubscriptionTier): List<String> =
            if (tier == SubscriptionTier.FREE) FREE_WATCHLIST else PRO_WATCHLIST

        fun clampSymbolsForTier(symbols: List<String>, tier: SubscriptionTier): List<String> =
            symbols.distinct().take(tier.maxSymbols)

        fun symbolSpec(symbol: String): SymbolSpec =
            SYMBOL_INDEX[symbol] ?: SymbolSpec(
                symbol = symbol,
                displayName = symbol,
                zhName = symbol,
                category = "crypto",
                exchange = "Public Feed",
                basePrice = 100.0,
                tickSize = 0.01,
                priceDecimals = 2,
                baseVolume1mUsd = 2_500_000.0,
                volatilityBps = 15.0,
                marketTag = "CRYPTO",
            )

        private val CRYPTO_FLOW_VENUES = listOf(
            Triple("binance-spot", "Binance Spot", "Binance"),
            Triple("coinbase-prime", "Coinbase Prime", "Coinbase"),
            Triple("okx-perp", "OKX Perps", "OKX"),
            Triple("bybit-perp", "Bybit Perps", "Bybit"),
            Triple("cme-futures", "CME Futures", "CME"),
            Triple("etf-inflow", "Spot ETF Flow", "NYSE/NASDAQ"),
            Triple("onchain-dex", "DEX Liquidity", "On-Chain"),
            Triple("stable-mint", "Stablecoin Treasury", "On-Chain"),
        )

        private val EQUITY_FLOW_VENUES = listOf(
            Triple("nasdaq-lit", "NASDAQ Lit", "NASDAQ"),
            Triple("nyse-arca", "NYSE Arca", "NYSE"),
            Triple("hkex-connect", "Southbound Flow", "HKEX"),
            Triple("sse-northbound", "Northbound Flow", "SSE"),
            Triple("dark-pool", "ATS Dark Pool", "Dark Pool"),
            Triple("options-gamma", "0DTE Options Flow", "CBOE"),
            Triple("quant-cta", "Quant CTA Flow", "Systematic"),
            Triple("etf-arb", "ETF Creation", "Primary"),
        )
    }
}
