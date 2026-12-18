package com.picoapp.spatialtradingcube.core

import com.picoapp.spatialtradingcube.contract.HighTechMode
import com.picoapp.spatialtradingcube.contract.KlineTimeframe
import com.picoapp.spatialtradingcube.contract.LiveFeedSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.Locale

/**
 * V11 tests for:
 * - 18-slot global catalog (US megacaps, US indices SPX/IXIC/DJI, Hang Seng HSI, HK 00700.HK, A-share indices)
 * - Multi-redundant public feed URLs (Tencent usfqkline / kline/kline + Sina + EastMoney + Binance klines)
 * - Parsers for Tencent US/HK/CN index quotes, Sina fallback quotes, EastMoney/Sina CN/Binance K-lines
 * - Retro 1990s Wall Street exchange hall modes and legacy key mapping
 */
class V11RetroAndFeedTest {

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
    fun catalogContainsUsMegacapsUsIndicesHsiAndAShareIndices() {
        assertEquals(18, MarketSimulatorEngine.SYMBOL_CATALOG.size)
        val symbols = MarketSimulatorEngine.PRO_WATCHLIST
        val expectedRequired = listOf(
            "BTC-USDT", "ETH-USDT",
            "NVDA", "AAPL", "MSFT", "TSLA", "META", "AMZN", "GOOGL", "AVGO",
            "SPX", "IXIC", "DJI",
            "HSI", "00700.HK",
            "000001.SH", "399001.SZ", "000300.SH",
        )
        for (sym in expectedRequired) {
            assertTrue("Missing required V11 symbol $sym", sym in symbols)
        }
        assertEquals("HSI", MarketSimulatorEngine.symbolSpec("HSI").marketTag, "HK")
        assertEquals("SPX", MarketSimulatorEngine.symbolSpec("SPX").marketTag, "US")
        assertEquals("000300.SH", MarketSimulatorEngine.symbolSpec("000300.SH").marketTag, "CN")
    }

    @Test
    fun tencentKlineUrlsCoverUsIndicesHkAndAShareIndices() {
        val spxUrl = LiveMarketFeedClient.tencentKlineUrl("SPX")
        val ixicUrl = LiveMarketFeedClient.tencentKlineUrl("IXIC")
        val djiUrl = LiveMarketFeedClient.tencentKlineUrl("DJI")
        val hsiUrl = LiveMarketFeedClient.tencentKlineUrl("HSI")
        val szUrl = LiveMarketFeedClient.tencentKlineUrl("399001.SZ")
        val csiUrl = LiveMarketFeedClient.tencentKlineUrl("000300.SH")
        val nvdaUrl = LiveMarketFeedClient.tencentKlineUrl("NVDA")

        assertNotNull(spxUrl); assertTrue(spxUrl!!.contains("param=usINX,day,,,60,qfq"))
        assertNotNull(ixicUrl); assertTrue(ixicUrl!!.contains("param=usIXIC"))
        assertNotNull(djiUrl); assertTrue(djiUrl!!.contains("param=usDJI"))
        assertNotNull(hsiUrl); assertTrue(hsiUrl!!.contains("kline/kline?param=hkHSI,day,,,60"))
        assertNotNull(szUrl); assertTrue(szUrl!!.contains("param=sz399001"))
        assertNotNull(csiUrl); assertTrue(csiUrl!!.contains("param=sh000300"))
        assertNotNull(nvdaUrl); assertTrue(nvdaUrl!!.contains("usfqkline/get?param=usNVDA.OQ"))
    }

    @Test
    fun parsesTencentQuotesForUsIndicesHsiAndAShareIndices() {
        val payload = listOf(
            buildTencentLine("usINX", "标普500", "7167.28", "6974.08", "2.77", "1351051008"),
            buildTencentLine("usIXIC", "纳斯达克", "24294.18", "23448.50", "3.61", "3872205447"),
            buildTencentLine("usDJI", "道琼斯", "48850.11", "47916.42", "1.95", "314539693"),
            buildTencentLine("hkHSI", "恒生指数", "21872.67", "21956.81", "-0.38", "15042609"),
            buildTencentLine("sz399001", "深证成指", "10813.23", "10806.19", "0.07", "483184339"),
            buildTencentLine("sh000300", "沪深300", "3992.54", "3995.20", "-0.07", "141736854"),
        ).joinToString("\n")
        val quotes = LiveMarketFeedClient.parseTencentQuoteResponse(payload)
        assertEquals(6, quotes.size)
        assertEquals(7167.28, quotes["SPX"]!!.price, 1e-4)
        assertEquals(2.77, quotes["SPX"]!!.changePct, 1e-4)
        assertEquals(24294.18, quotes["IXIC"]!!.price, 1e-4)
        assertEquals(48850.11, quotes["DJI"]!!.price, 1e-4)
        assertEquals(21872.67, quotes["HSI"]!!.price, 1e-4)
        assertEquals(-0.38, quotes["HSI"]!!.changePct, 1e-4)
        assertEquals(10813.23, quotes["399001.SZ"]!!.price, 1e-4)
        assertEquals(3992.54, quotes["000300.SH"]!!.price, 1e-4)
    }

    @Test
    fun parsesSinaFallbackQuotesForUsHkAndCnIndices() {
        val raw = """
            var hq_str_gb_nvda="英伟达,135.8950,10.23,2026-12-18 01:33:33,12.6150,130.4050,136.6400,130.3500,243.1200,119.1100,202887549";
            var hq_str_rt_hkHSI="HSI,恒生指数,21842.300,21956.811,21928.180,21757.250,21872.670,-84.140,-0.380,0.000,0.000,150426093.494";
            var hq_str_s_sh000001="上证指数,3616.0424,-6.0966,-0.17,3903670,62427087";
        """.trimIndent()
        val quotes = LiveMarketFeedClient.parseSinaQuoteResponse(raw)
        assertEquals(3, quotes.size)
        val nvda = quotes["NVDA"]!!
        assertEquals(135.895, nvda.price, 1e-3)
        assertEquals(10.23, nvda.changePct, 1e-2)
        assertEquals(LiveFeedSource.LIVE_SINA, nvda.source)

        val hsi = quotes["HSI"]!!
        assertEquals(21872.67, hsi.price, 1e-2)
        assertEquals(-0.38, hsi.changePct, 1e-2)

        val sse = quotes["000001.SH"]!!
        assertEquals(3616.0424, sse.price, 1e-3)
        assertEquals(-0.17, sse.changePct, 1e-2)
    }

    @Test
    fun parsesEastMoneyKlineAndSinaCnKlineAndBinanceKlines() {
        val emJson = """
            {"rc":0,"data":{"code":"HSI","name":"恒生指数","klines":[
              "2026-12-16,21500.50,21780.20,21810.00,21480.00,12000000000",
              "2026-12-17,21800.00,21900.10,21950.00,21700.00,15000000000"
            ]}}
        """.trimIndent()
        val emBars = LiveMarketFeedClient.parseEastMoneyKlineJson(emJson)
        assertEquals(2, emBars.size)
        assertEquals(21800.00, emBars[1].open, 1e-4)
        assertEquals(21900.10, emBars[1].close, 1e-4)
        assertEquals(21950.00, emBars[1].high, 1e-4)
        assertEquals(21700.00, emBars[1].low, 1e-4)

        val sinaJson = """
            [{"day":"2026-12-16","open":"3900.0","high":"3920.0","low":"3890.0","close":"3910.0","volume":"123456"},
             {"day":"2026-12-17","open":"3910.0","high":"3935.0","low":"3905.0","close":"3930.0","volume":"150000"}]
        """.trimIndent()
        val sinaBars = LiveMarketFeedClient.parseSinaCnKlineJson(sinaJson)
        assertEquals(2, sinaBars.size)
        assertEquals(3930.0, sinaBars[1].close, 1e-4)

        val binanceKlineJson = """
            [[1797522300000,"45537.92","45660.37","45432.56","45536.40","220.73",1797523199999,"10047505.73","120","100" ],
             [1797523200000,"45536.40","45800.00","45500.00","45750.50","330.10",1797524099999,"15000000.00","150","100"]]
        """.trimIndent()
        val bnBars = LiveMarketFeedClient.parseBinanceKlinesJson(binanceKlineJson)
        assertEquals(2, bnBars.size)
        assertEquals(45536.40, bnBars[1].open, 1e-4)
        assertEquals(45750.50, bnBars[1].close, 1e-4)
        assertEquals(220.73, bnBars[0].volume, 1e-4)
    }

    @Test
    fun cryptoKlineFallsBackToBinanceWhenOkxAndGateFail() {
        val binanceJson = """[[1797522300000,"45537.92","45660.37","45432.56","45536.40","220.73"]]"""
        val client = LiveMarketFeedClient(
            httpGet = { url, _ ->
                when {
                    url.contains("okx.com") -> throw IOException("okx unreachable")
                    url.contains("gateio.ws") -> null
                    url.contains("api.binance.com") && url.contains("/klines") -> binanceJson
                    else -> null
                }
            },
        )
        val pair = client.fetchCryptoKlineAndQuote("BTC-USDT", KlineTimeframe.M15, includeOrderBook = false)
        assertNotNull(pair)
        assertEquals(LiveFeedSource.LIVE_BINANCE, pair!!.first.liveSource)
        assertEquals(45536.40, pair.first.bars.last().close, 1e-4)
    }

    @Test
    fun retroModesAndLegacyKeysMapCleanly() {
        assertEquals(HighTechMode.NYSE_1994_HALL, HighTechMode.fromDemoKey("skyline"))
        assertEquals(HighTechMode.TICKER_DESK, HighTechMode.fromDemoKey("console"))
        assertEquals(HighTechMode.BIG_BOARD_GALLERY, HighTechMode.fromDemoKey("observatory"))
        assertTrue(Locale.US.language == "en")
        assertFalse(HighTechMode.entries.size != 3)
    }
}
