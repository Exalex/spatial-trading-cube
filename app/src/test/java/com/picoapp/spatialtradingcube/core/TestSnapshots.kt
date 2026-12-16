package com.picoapp.spatialtradingcube.core

import com.picoapp.spatialtradingcube.contract.LiquidationNode3D
import com.picoapp.spatialtradingcube.contract.OrderBookLevel
import com.picoapp.spatialtradingcube.contract.OrderBookSnapshot3D
import com.picoapp.spatialtradingcube.contract.SectorBubble3D
import com.picoapp.spatialtradingcube.contract.WhaleWallInfo

/** QA-owned deterministic snapshot builders for pure-JVM unit tests. */
object TestSnapshots {

    fun levels(
        startPrice: Double,
        step: Double,
        size: Double,
        count: Int = 10,
    ): List<OrderBookLevel> =
        List(count) { i -> OrderBookLevel(price = startPrice + step * i, size = size) }

    fun snapshot(
        symbol: String = "BTC-USDT",
        timestampMs: Long = 1_000L,
        lastPrice: Double = 94_250.0,
        bidSize: Double = 2.0,
        askSize: Double = 2.0,
        whaleWall: WhaleWallInfo? = null,
        volume1mUsd: Double = 18_000_000.0,
        avgVolume1mUsd: Double = 18_000_000.0,
        imbalance: Float = 0.12f,
    ): OrderBookSnapshot3D = OrderBookSnapshot3D(
        symbol = symbol,
        timestampMs = timestampMs,
        lastPrice = lastPrice,
        change24hPct = 1.4,
        bids = levels(lastPrice - 1.0, -1.0, bidSize),
        asks = levels(lastPrice + 1.0, 1.0, askSize),
        historyDepthSlices = FloatArray(4800),
        whaleWallDetected = whaleWall,
        volume24hUsd = avgVolume1mUsd * 1440.0,
        volume1mUsd = volume1mUsd,
        avgVolume1mUsd = avgVolume1mUsd,
        spreadBps = 0.2,
        bidAskImbalance = imbalance,
        candles = emptyList(),
        sectorBubbles = listOf(
            SectorBubble3D("b1", "Binance Spot", "Binance", 4_200_000.0, 1.2, 0.3f),
            SectorBubble3D("b2", "OKX Perps", "OKX", -1_100_000.0, -0.4, 0.2f),
        ),
        liquidations = listOf(
            LiquidationNode3D(price = lastPrice * 1.01, side = "short", usdVolume = 6_500_000.0, leverageBand = "50x", intensity = 0.8f),
            LiquidationNode3D(price = lastPrice * 0.99, side = "long", usdVolume = 3_100_000.0, leverageBand = "25x", intensity = 0.5f),
        ),
    )
}
