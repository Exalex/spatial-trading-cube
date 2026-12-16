package com.picoapp.spatialtradingcube.core

import com.picoapp.spatialtradingcube.contract.KlineTimeframe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V10 timeframe-aware live feed coverage: OKX/Gate URLs + honest series labels,
 * Tencent daily-K fallback label, and backwards-compatible fetch signatures.
 */
class LiveMarketFeedClientTimeframeTest {

    private val okxBtcJson = """
        {"code":"0","data":[
          ["1734000900000","95100","95400","95000","95350","410"],
          ["1734000000000","94800","95200","94700","95100","320"]
        ]}
    """.trimIndent()

    private val gateEthJson = """
        [["1734000000","9000000","3410","3435","3380","3390","2640","true"],
         ["1734000900","9500000","3445","3460","3405","3410","2755","true"]]
    """.trimIndent()

    private val tencentNvdaJson = """
        {"code":0,"data":{"usNVDA.OQ":{"qfqday":[
          ["2026-12-10","148.20","152.60","154.10","147.05","48200000"]
        ]}}}
    """.trimIndent()

    @Test
    fun fetchCryptoKlineAndQuoteUsesTimeframeBarsForOkx() {
        val urls = ArrayList<String>()
        val client = LiveMarketFeedClient(
            httpGet = { url, _ ->
                urls.add(url)
                if (url.contains("okx.com") && url.contains("candles")) okxBtcJson else null
            },
        )
        val pair = client.fetchCryptoKlineAndQuote("BTC-USDT", KlineTimeframe.H4)
        assertNotNull(pair)
        assertEquals("4H", pair!!.first.timeframe)
        assertEquals(2, pair.first.bars.size)
        assertTrue("Expected OKX H4 bar URL, got $urls", urls.any { it.contains("bar=4H") })
    }

    @Test
    fun fetchCryptoKlineAndQuoteFallsBackToGateForTimeframeInterval() {
        val urls = ArrayList<String>()
        val client = LiveMarketFeedClient(
            httpGet = { url, _ ->
                urls.add(url)
                when {
                    url.contains("okx.com") -> null
                    url.contains("gateio.ws") -> gateEthJson
                    else -> null
                }
            },
        )
        val pair = client.fetchCryptoKlineAndQuote("ETH-USDT", KlineTimeframe.H1)
        assertNotNull(pair)
        assertEquals("1H", pair!!.first.timeframe)
        assertTrue("Expected Gate 1h interval URL, got $urls", urls.any { it.contains("interval=1h") })
    }

    @Test
    fun tencentKlineKeepsHonest60DLabelForIntradayRequests() {
        val client = LiveMarketFeedClient(
            httpGet = { url, _ ->
                if (url.contains("usfqkline") && url.contains("usNVDA")) tencentNvdaJson else null
            },
        )
        val series = client.fetchTencentKline("NVDA", timeframe = KlineTimeframe.M15)
        assertNotNull(series)
        assertEquals("60D", series!!.timeframe)
        assertEquals(1, series.bars.size)
    }

    @Test
    fun legacyCryptoOverloadRemainsCallableWithNamedIncludeOrderBook() {
        val client = LiveMarketFeedClient(
            httpGet = { url, _ ->
                if (url.contains("okx.com") && url.contains("candles")) okxBtcJson else null
            },
        )
        val pair = client.fetchCryptoKlineAndQuote("ETH-USDT", includeOrderBook = false)
        assertNotNull(pair)
        assertEquals("ETH-USDT", pair!!.second.symbol)
    }
}
