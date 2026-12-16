package com.picoapp.spatialtradingcube.core

import com.picoapp.spatialtradingcube.contract.LiveFeedSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class LiveMarketFeedClientTest {

    private fun buildTencentLine(
        code: String,
        name: String,
        price: String,
        prevClose: String,
        changePct: String,
        turnover: String,
    ): String {
        val fields = MutableList(40) { "" }
        fields[0] = "200"
        fields[1] = name
        fields[2] = code
        fields[3] = price
        fields[4] = prevClose
        fields[6] = "120000"
        fields[32] = changePct
        fields[36] = "98000"
        fields[37] = turnover
        return """v_$code="${fields.joinToString("~")}";"""
    }

    @Test
    fun parsesTencentFinanceQuotesWithGbkChineseNamesAndMetrics() {
        val sample = listOf(
            buildTencentLine("usNVDA", "英伟达", "138.65", "135.10", "2.63", "41250000"),
            buildTencentLine("hk00700", "腾讯控股", "418.40", "412.00", "1.55", "19850000"),
            buildTencentLine("sh600519", "贵州茅台", "1528.00", "1510.50", "1.16", "6240000"),
            buildTencentLine("sh000001", "上证指数", "3368.42", "3352.10", "0.49", "458000000"),
        ).joinToString("\n")

        // Verify GBK round-trip matches real qt.gtimg.cn byte encoding
        val gbkBytes = sample.toByteArray(LiveMarketFeedClient.GBK_CHARSET)
        val decoded = String(gbkBytes, LiveMarketFeedClient.GBK_CHARSET)

        val quotes = LiveMarketFeedClient.parseTencentQuoteResponse(decoded)
        assertEquals(4, quotes.size)

        val nvda = quotes["NVDA"]
        assertNotNull(nvda)
        assertEquals("英伟达", nvda!!.displayName)
        assertEquals(138.65, nvda.price, 1e-4)
        assertEquals(135.10, nvda.prevClose, 1e-4)
        assertEquals(2.63, nvda.changePct, 1e-4)
        assertEquals(41250000.0, nvda.volume, 1e-2)
        assertEquals(LiveFeedSource.LIVE_TENCENT, nvda.source)

        val tencent = quotes["00700.HK"]
        assertNotNull(tencent)
        assertEquals("腾讯控股", tencent!!.displayName)
        assertEquals(418.40, tencent.price, 1e-4)

        val moutai = quotes["600519.SH"]
        assertNotNull(moutai)
        assertEquals("贵州茅台", moutai!!.displayName)
        assertEquals(1528.00, moutai.price, 1e-4)

        val sse = quotes["000001.SH"]
        assertNotNull(sse)
        assertEquals("上证指数", sse!!.displayName)
        assertEquals(3368.42, sse.price, 1e-4)
    }

    @Test
    fun parsesBinance24hTickersAndL2DepthJsonCleanly() {
        val tickersJson = """
            [
              {"symbol":"BTCUSDT","lastPrice":"95120.50","prevClosePrice":"93800.00","priceChangePercent":"1.41","quoteVolume":"1825000000.00"},
              {"symbol":"ETHUSDT","lastPrice":"3420.15","openPrice":"3350.00","priceChangePercent":"2.09","quoteVolume":"945000000.00"},
              {"symbol":"SOLUSDT","lastPrice":"218.75","prevClosePrice":"212.00","priceChangePercent":"3.18","quoteVolume":"510000000.00"},
              {"symbol":"BNBUSDT","lastPrice":"702.40","prevClosePrice":"695.00","priceChangePercent":"1.06","quoteVolume":"220000000.00"}
            ]
        """.trimIndent()

        val quotes = LiveMarketFeedClient.parseBinanceTickersJson(tickersJson)
        assertEquals(4, quotes.size)
        val btc = quotes["BTC-USDT"]!!
        assertEquals(95120.50, btc.price, 1e-4)
        assertEquals(1.41, btc.changePct, 1e-4)
        assertEquals(LiveFeedSource.LIVE_BINANCE, btc.source)
        assertEquals(3420.15, quotes["ETH-USDT"]!!.price, 1e-4)
        assertEquals(218.75, quotes["SOL-USDT"]!!.price, 1e-4)
        assertEquals(702.40, quotes["BNB-USDT"]!!.price, 1e-4)

        val depthJson = """
            {
              "lastUpdateId": 987654321,
              "bids": [["95110.00","2.50"],["95119.50","4.10"],["-1.0","1.0"]],
              "asks": [["95125.00","3.20"],["95121.00","1.80"]]
            }
        """.trimIndent()

        val (bids, asks) = LiveMarketFeedClient.parseBinanceDepthJson(depthJson)
        assertEquals(2, bids.size)
        assertEquals(2, asks.size)
        // Bids sorted descending (best bid first), asks sorted ascending (best ask first)
        assertEquals(95119.50, bids[0].price, 1e-4)
        assertEquals(95110.00, bids[1].price, 1e-4)
        assertEquals(95121.00, asks[0].price, 1e-4)
        assertEquals(95125.00, asks[1].price, 1e-4)
    }

    @Test
    fun mergesFeedsAttachesBtcDepthAndDegradesGracefullyWhenOffline() {
        val tencentPayload = buildTencentLine("usNVDA", "英伟达", "140.20", "136.00", "3.09", "50000000")
        val binanceTicker = """[{"symbol":"BTCUSDT","lastPrice":"96000.00","prevClosePrice":"94000.00","priceChangePercent":"2.13","quoteVolume":"2000000000"}]"""
        val binanceDepth = """{"bids":[["95999.0","5.5"]],"asks":[["96001.0","4.2"]]}"""

        val client = LiveMarketFeedClient(
            httpGet = { url, _ ->
                when {
                    url.contains("qt.gtimg.cn") -> tencentPayload
                    url.contains("ticker/24hr") -> binanceTicker
                    url.contains("/depth") -> binanceDepth
                    else -> null
                }
            },
        )
        val all = client.fetchAll()
        assertEquals(2, all.size)
        assertEquals(140.20, all["NVDA"]!!.price, 1e-4)
        assertEquals(1, all["BTC-USDT"]!!.bids.size)
        assertEquals(1, all["BTC-USDT"]!!.asks.size)

        // Partial outage (Binance throws IOException -> Tencent still returned cleanly)
        val partialClient = LiveMarketFeedClient(
            httpGet = { url, _ ->
                if (url.contains("binance")) throw IOException("network unreachable")
                tencentPayload
            },
        )
        val partial = partialClient.fetchAll()
        assertEquals(1, partial.size)
        assertTrue(partial.containsKey("NVDA"))

        // Complete offline outage -> emptyMap, never throws
        val offlineClient = LiveMarketFeedClient(
            httpGet = { _, _ -> throw IOException("offline") },
        )
        assertTrue(offlineClient.fetchAll().isEmpty())
    }

    @Test
    fun enforcesStrictReadOnlyPublicEndpointsOnly() {
        LiveMarketFeedClient.assertReadOnlyEndpoint(LiveMarketFeedClient.TENCENT_QUOTES_URL)
        LiveMarketFeedClient.assertReadOnlyEndpoint(LiveMarketFeedClient.BINANCE_TICKERS_URL)
        LiveMarketFeedClient.assertReadOnlyEndpoint(LiveMarketFeedClient.BINANCE_BTC_DEPTH_URL)
        LiveMarketFeedClient.assertReadOnlyEndpoint(LiveMarketFeedClient.okxCandlesUrl("BTC-USDT"))
        LiveMarketFeedClient.assertReadOnlyEndpoint(LiveMarketFeedClient.gateCandlesUrl("BTC-USDT"))
        LiveMarketFeedClient.assertReadOnlyEndpoint(LiveMarketFeedClient.tencentKlineUrl("NVDA")!!)

        val forbidden = listOf(
            "https://api.binance.com/api/v3/order",
            "https://exchange.example/trade?symbol=BTC",
            "https://api.example.com/quote?apiKey=secret123",
            "https://wallet.example/sign?privateKey=deadbeef",
        )
        for (url in forbidden) {
            try {
                LiveMarketFeedClient.assertReadOnlyEndpoint(url)
                fail("Expected read-only compliance rejection for $url")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }
    }

    @Test
    fun parsesOkxCandlesChronologicallyAndOrderBookSorted() {
        // OKX returns newest-first: [tsMs, open, high, low, close, vol, volCcy, volCcyQuote, confirm]
        val okxCandlesJson = """
            {
              "code":"0",
              "msg":"",
              "data":[
                ["1734001800000","95100.0","95450.5","94980.0","95320.25","412.5","39200000","39200000","0"],
                ["1734000900000","94800.0","95200.0","94750.0","95100.0","318.2","30200000","30200000","1"],
                ["1734000000000","94500.0","94900.0","94420.0","94800.0","250.0","23700000","23700000","1"]
              ]
            }
        """.trimIndent()

        val bars = LiveMarketFeedClient.parseOkxCandlesJson(okxCandlesJson)
        assertEquals(3, bars.size)
        // Must be reversed into chronological oldest -> newest order
        assertEquals(1734000000000L, bars[0].timestampMs)
        assertEquals(1734000900000L, bars[1].timestampMs)
        assertEquals(1734001800000L, bars[2].timestampMs)

        assertEquals(94500.0, bars[0].open, 1e-4)
        assertEquals(94900.0, bars[0].high, 1e-4)
        assertEquals(94420.0, bars[0].low, 1e-4)
        assertEquals(94800.0, bars[0].close, 1e-4)
        assertEquals(250.0, bars[0].volume, 1e-4)
        assertEquals(95320.25, bars[2].close, 1e-4)

        val okxBookJson = """
            {
              "code":"0",
              "data":[{
                "bids":[["95310.0","3.5","0","2"],["95319.5","7.2","0","5"]],
                "asks":[["95328.0","4.1","0","3"],["95321.0","2.4","0","1"]]
              }]
            }
        """.trimIndent()
        val (bids, asks) = LiveMarketFeedClient.parseOkxOrderBookJson(okxBookJson)
        assertEquals(2, bids.size)
        assertEquals(2, asks.size)
        assertEquals(95319.5, bids[0].price, 1e-4)
        assertEquals(95321.0, asks[0].price, 1e-4)
    }

    @Test
    fun parsesGateIoBackupCandlesticksWithExactTupleOrder() {
        // Gate.io tuple order: [tsSec, quoteVol, close, high, low, open, baseVol, closed]
        val gateJson = """
            [
              ["1734000000","18900000.0","94850.0","95020.0","94400.0","94510.0","200.5","true"],
              ["1734000900","24200000.0","95125.5","95210.0","94790.0","94850.0","254.8","true"]
            ]
        """.trimIndent()

        val bars = LiveMarketFeedClient.parseGateCandlesJson(gateJson)
        assertEquals(2, bars.size)
        assertEquals(1734000000_000L, bars[0].timestampMs)
        assertEquals(94510.0, bars[0].open, 1e-4)
        assertEquals(95020.0, bars[0].high, 1e-4)
        assertEquals(94400.0, bars[0].low, 1e-4)
        assertEquals(94850.0, bars[0].close, 1e-4)
        assertEquals(200.5, bars[0].volume, 1e-4)
        assertEquals(95125.5, bars[1].close, 1e-4)
    }

    @Test
    fun parsesTencentKlineJsonWithExactDateOpenCloseHighLowVolumeOrder() {
        // Tencent US qfqday order: [date, open, close, high, low, volume]
        val usQfqJson = """
            {
              "code":0,
              "data":{
                "usNVDA.OQ":{
                  "qfqday":[
                    ["2026-12-10","148.20","152.60","154.10","147.05","48200000"],
                    ["2026-12-11","152.90","150.40","155.00","149.30","51900000"]
                  ]
                }
              }
            }
        """.trimIndent()

        val nvdaBars = LiveMarketFeedClient.parseTencentKlineJson(usQfqJson)
        assertEquals(2, nvdaBars.size)
        assertEquals("12-10", nvdaBars[0].label)
        assertEquals(148.20, nvdaBars[0].open, 1e-4)
        assertEquals(152.60, nvdaBars[0].close, 1e-4)
        assertEquals(154.10, nvdaBars[0].high, 1e-4)
        assertEquals(147.05, nvdaBars[0].low, 1e-4)
        assertEquals(48200000.0, nvdaBars[0].volume, 1e-2)

        assertEquals(152.90, nvdaBars[1].open, 1e-4)
        assertEquals(150.40, nvdaBars[1].close, 1e-4)
        assertEquals(155.00, nvdaBars[1].high, 1e-4)
        assertEquals(149.30, nvdaBars[1].low, 1e-4)

        // Tencent HK fallback using "day" key when "qfqday" is absent
        val hkDayJson = """
            {
              "code":0,
              "data":{
                "hk00700":{
                  "day":[
                    ["2026-12-11","412.00","419.60","422.40","410.20","19500000"]
                  ]
                }
              }
            }
        """.trimIndent()

        val hkBars = LiveMarketFeedClient.parseTencentKlineJson(hkDayJson)
        assertEquals(1, hkBars.size)
        assertEquals(412.00, hkBars[0].open, 1e-4)
        assertEquals(419.60, hkBars[0].close, 1e-4)
        assertEquals(422.40, hkBars[0].high, 1e-4)
        assertEquals(410.20, hkBars[0].low, 1e-4)
    }

    @Test
    fun fetchesLiveKlineBatchAcrossOkxGateBackupAndTencentWithIntradayOverlay() {
        val tencentQuotes = listOf(
            buildTencentLine("usNVDA", "英伟达", "156.80", "152.60", "2.75", "61000000"),
            buildTencentLine("hk00700", "腾讯控股", "425.20", "419.60", "1.33", "21000000"),
        ).joinToString("\n")
        val okxBtc = """
            {"code":"0","data":[
              ["1734000900000","95100","95400","95000","95350","410"],
              ["1734000000000","94800","95200","94700","95100","320"]
            ]}
        """.trimIndent()
        val gateEth = """
            [["1734000000","9000000","3410","3435","3380","3390","2640","true"],
             ["1734000900","9500000","3445","3460","3405","3410","2755","true"]]
        """.trimIndent()
        val tencentNvda = """
            {"code":0,"data":{"usNVDA.OQ":{"qfqday":[
              ["2026-12-10","148.20","152.60","154.10","147.05","48200000"]
            ]}}}
        """.trimIndent()

        val client = LiveMarketFeedClient(
            httpGet = { url, _ ->
                when {
                    url.contains("qt.gtimg.cn") -> tencentQuotes
                    url.contains("okx.com") && url.contains("BTC-USDT") -> okxBtc
                    url.contains("okx.com") && url.contains("ETH-USDT") -> null // force Gate.io backup
                    url.contains("gateio.ws") && url.contains("ETH_USDT") -> gateEth
                    url.contains("usfqkline") && url.contains("usNVDA") -> tencentNvda
                    else -> null
                }
            },
        )

        val batch = client.fetchAllLiveKlinesAndQuotes(listOf("BTC-USDT", "ETH-USDT", "NVDA"))
        assertEquals(LiveFeedSource.LIVE_OKX, batch.klineSeries["BTC-USDT"]?.liveSource)
        assertEquals(LiveFeedSource.LIVE_GATE, batch.klineSeries["ETH-USDT"]?.liveSource)
        assertEquals(LiveFeedSource.LIVE_TENCENT, batch.klineSeries["NVDA"]?.liveSource)
        // Intraday live quote price ($156.80) overlaid cleanly onto NVDA latest bar close/high
        assertEquals(156.80, batch.klineSeries["NVDA"]!!.bars.last().close, 1e-4)
        assertEquals(156.80, batch.klineSeries["NVDA"]!!.bars.last().high, 1e-4)
    }
}
