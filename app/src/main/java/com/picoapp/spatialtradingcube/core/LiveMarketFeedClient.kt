package com.picoapp.spatialtradingcube.core

import com.picoapp.spatialtradingcube.contract.KlineSeriesData
import com.picoapp.spatialtradingcube.contract.KlineTimeframe
import com.picoapp.spatialtradingcube.contract.LiveFeedSource
import com.picoapp.spatialtradingcube.contract.LiveQuoteData
import com.picoapp.spatialtradingcube.contract.OrderBookLevel
import com.picoapp.spatialtradingcube.contract.RealKlineBar
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

/** Combined result of concurrent real-time quotes + 60-candle OHLCV K-line fetches */
data class LiveMarketBatchResult(
    val quotes: Map<String, LiveQuoteData>,
    val klineSeries: Map<String, KlineSeriesData>,
    val fetchedAtMs: Long,
)

/**
 * Pure-JVM Read-Only Public Live Market Feed Client (ZERO API keys, ZERO private keys, ZERO trading).
 *
 * V11 Multi-Redundancy Live Public Sources (all China-accessible without VPN):
 * 1. **Tencent Finance Public API** (`qt.gtimg.cn` GBK + `web.ifzq.gtimg.cn`):
 *    - 60-candle real OHLCV K-lines + intraday quotes for US megacaps (`NVDA/AAPL/MSFT/TSLA/META/AMZN/GOOGL/AVGO`),
 *      US indices (`SPX/IXIC/DJI`), HK (`HSI`, `00700.HK`), and A-Share indices (`000001.SH`, `399001.SZ`, `000300.SH`).
 *    - Uses `usfqkline/get` for US, `fqkline/get` / `kline/kline` for HK/A-Share & indices.
 * 2. **Sina Finance Public API** (`hq.sinajs.cn` with finance.sina.com.cn Referer + `quotes.sina.cn` CN kline):
 *    - Secondary real-time quote fallback for US (`gb_*`), HK indices (`rt_hk*`), A-share indices (`s_*`).
 *    - Secondary 60-candle daily K-line fallback for CN indices (`CN_MarketData.getKLineData`).
 * 3. **EastMoney Public Push API** (`push2his.eastmoney.com`):
 *    - Third 60-candle K-line fallback for US indices/equities, HK indices, and CN indices.
 * 4. **OKX Public V5 → Gate.io Public V4 → Binance Public V3**:
 *    - Triple-Redundant 60-candle multi-timeframe crypto K-lines (`BTC-USDT`, `ETH-USDT`) + BTC L2 orderbook.
 * 5. **Binance Public API** (`ticker/24hr` + `depth` preserved for compatibility & unit tests).
 *
 * Gracefully degrades to partial results or simulator when offline/rate-limited without ever crashing.
 */
class LiveMarketFeedClient(
    private val connectTimeoutMs: Int = DEFAULT_TIMEOUT_MS,
    private val readTimeoutMs: Int = DEFAULT_TIMEOUT_MS,
    private val httpGet: ((url: String, charset: Charset) -> String?)? = null,
) {
    fun fetchTencentQuotes(): Map<String, LiveQuoteData> {
        val raw = runCatching {
            performGet(TENCENT_QUOTES_URL, GBK_CHARSET)
        }.getOrNull() ?: return emptyMap()
        return parseTencentQuoteResponse(raw)
    }

    /**
     * Fetch Tencent Finance OHLCV K-lines for US/HK/CN equities & indices.
     *
     * Tencent's intraday minute endpoint is not reliable enough to parse across all three
     * markets, so we keep well-defined daily K-line endpoints and label the series honestly as
     * `"60D"` regardless of the requested display timeframe. This avoids ever presenting daily
     * bars as if they were 15m/1H/4H candles.
     */
    fun fetchTencentKline(
        symbol: String,
        liveQuote: LiveQuoteData? = null,
        timeframe: KlineTimeframe = KlineTimeframe.M15,
    ): KlineSeriesData? {
        val primaryUrl = tencentKlineUrl(symbol) ?: return null
        var raw = runCatching { performGet(primaryUrl, StandardCharsets.UTF_8) }.getOrNull()
        var parsed = raw?.let { parseTencentKlineJson(it) }.orEmpty()

        if (parsed.isEmpty()) {
            val altUrl = tencentKlineFallbackUrl(symbol)
            if (altUrl != null && altUrl != primaryUrl) {
                raw = runCatching { performGet(altUrl, StandardCharsets.UTF_8) }.getOrNull()
                parsed = raw?.let { parseTencentKlineJson(it) }.orEmpty()
            }
        }

        if (parsed.isEmpty()) {
            // Secondary backup 1: EastMoney Push kline
            parsed = fetchEastMoneyKline(symbol).orEmpty()
        }
        if (parsed.isEmpty()) {
            // Secondary backup 2: Sina CN daily kline (A-share indices)
            parsed = fetchSinaCnKline(symbol).orEmpty()
        }
        if (parsed.isEmpty()) return null

        val merged = mergeLiveQuoteIntoLatestBar(parsed, liveQuote)
        return KlineIndicatorCalculator.buildSeries(
            symbol = symbol,
            timeframe = TENCENT_DAY_SERIES_TIMEFRAME,
            bars = merged,
            source = LiveFeedSource.LIVE_TENCENT,
        )
    }

    /** Secondary real-time quote fetch via Sina Finance (used only for symbols missing from Tencent batch). */
    fun fetchSinaQuotes(missingSymbols: Collection<String> = NON_CRYPTO_SYMBOLS): Map<String, LiveQuoteData> {
        val requested = missingSymbols.filter { it in SINA_CODE_TO_SYMBOL }
        if (requested.isEmpty()) return emptyMap()
        val codes = requested.joinToString(",") { SINA_SYMBOL_TO_CODE[it]!! }
        val url = "https://hq.sinajs.cn/list=$codes"
        val raw = runCatching { performGet(url, GBK_CHARSET) }.getOrNull() ?: return emptyMap()
        return parseSinaQuoteResponse(raw)
    }

    /**
     * Fetch 60 crypto K-lines for [timeframe] + derived live quote from triple-redundant sources:
     * OKX Public V5 (primary) → Gate.io Public V4 (backup) → Binance Public V3 klines (fallback).
     */
    fun fetchCryptoKlineAndQuote(
        symbol: String,
        timeframe: KlineTimeframe = KlineTimeframe.M15,
        includeOrderBook: Boolean = (symbol == "BTC-USDT"),
    ): Pair<KlineSeriesData, LiveQuoteData>? {
        // 1. Primary: OKX Public V5
        val okxRaw = runCatching {
            performGet(okxCandlesUrl(symbol, timeframe.okxBar), StandardCharsets.UTF_8)
        }.getOrNull()
        val okxBars = okxRaw?.let { parseOkxCandlesJson(it) }.orEmpty()
        if (okxBars.isNotEmpty()) {
            val (bids, asks) = if (includeOrderBook) {
                runCatching {
                    performGet(okxOrderBookUrl(symbol), StandardCharsets.UTF_8)
                        ?.let { parseOkxOrderBookJson(it) }
                }.getOrNull() ?: (emptyList<OrderBookLevel>() to emptyList())
            } else {
                emptyList<OrderBookLevel>() to emptyList()
            }
            val series = KlineIndicatorCalculator.buildSeries(
                symbol = symbol,
                timeframe = timeframe.code,
                bars = okxBars,
                source = LiveFeedSource.LIVE_OKX,
            )
            val quote = deriveQuoteFromBars(symbol, okxBars, LiveFeedSource.LIVE_OKX, bids, asks)
            return series to quote
        }

        // 2. Backup 1: Gate.io Public V4
        val gateRaw = runCatching {
            performGet(gateCandlesUrl(symbol, timeframe.gateInterval), StandardCharsets.UTF_8)
        }.getOrNull()
        val gateBars = gateRaw?.let { parseGateCandlesJson(it) }.orEmpty()
        if (gateBars.isNotEmpty()) {
            val series = KlineIndicatorCalculator.buildSeries(
                symbol = symbol,
                timeframe = timeframe.code,
                bars = gateBars,
                source = LiveFeedSource.LIVE_GATE,
            )
            val quote = deriveQuoteFromBars(symbol, gateBars, LiveFeedSource.LIVE_GATE)
            return series to quote
        }

        // 3. Backup 2: Binance Public V3 klines
        val binanceUrl = binanceKlinesUrl(symbol, timeframe.binanceInterval)
        if (binanceUrl != null) {
            val binanceRaw = runCatching {
                performGet(binanceUrl, StandardCharsets.UTF_8)
            }.getOrNull()
            val binanceBars = binanceRaw?.let { parseBinanceKlinesJson(it) }.orEmpty()
            if (binanceBars.isNotEmpty()) {
                val series = KlineIndicatorCalculator.buildSeries(
                    symbol = symbol,
                    timeframe = timeframe.code,
                    bars = binanceBars,
                    source = LiveFeedSource.LIVE_BINANCE,
                )
                val quote = deriveQuoteFromBars(symbol, binanceBars, LiveFeedSource.LIVE_BINANCE)
                return series to quote
            }
        }

        return null
    }

    /**
     * Backwards-compatible V5 overload: `fetchCryptoKlineAndQuote(symbol, includeOrderBook)`.
     * Prefer passing an explicit [KlineTimeframe].
     */
    fun fetchCryptoKlineAndQuote(
        symbol: String,
        includeOrderBook: Boolean,
    ): Pair<KlineSeriesData, LiveQuoteData>? =
        fetchCryptoKlineAndQuote(symbol, KlineTimeframe.M15, includeOrderBook)

    /**
     * Fast priority hero fetch on startup (~500ms): fetches 6 featured hero symbols
     * (`BTC-USDT`, `NVDA`, `HSI`, `ETH-USDT`, `SPX`, `00700.HK`) + Tencent/Sina real-time quotes concurrently
     * so the very first rendered frame shows 100% live K-lines!
     */
    fun fetchPriorityHeroBatch(
        timeframe: KlineTimeframe = KlineTimeframe.M15,
    ): LiveMarketBatchResult =
        fetchAllLiveKlinesAndQuotes(PRIORITY_HERO_SYMBOLS, timeframe)

    /**
     * Concurrently fetch real 60-bar K-lines & live quotes for all requested symbols (bounded 8-thread pool).
     * Never throws; cleanly returns partial results when individual endpoints time out or are offline.
     */
    fun fetchAllLiveKlinesAndQuotes(
        symbols: List<String> = MarketSimulatorEngine.PRO_WATCHLIST,
        timeframe: KlineTimeframe = KlineTimeframe.M15,
    ): LiveMarketBatchResult {
        val startedMs = System.currentTimeMillis()
        val quotes = LinkedHashMap<String, LiveQuoteData>(symbols.size)
        val seriesMap = LinkedHashMap<String, KlineSeriesData>(symbols.size)

        // Step 1: Fetch all 16 non-crypto relevant real-time quotes in a single fast request
        val nonCryptoSymbols = symbols.filter { it !in CRYPTO_SYMBOLS }
        val tencentQuotes = runCatching { fetchTencentQuotes() }.getOrDefault(emptyMap())
        quotes.putAll(tencentQuotes)

        // Step 2: If Tencent missed any requested equity/index quote, immediately fill gaps from Sina Finance
        val missingNonCrypto = nonCryptoSymbols.filter { it !in quotes }
        if (missingNonCrypto.isNotEmpty()) {
            val sinaQuotes = runCatching { fetchSinaQuotes(missingNonCrypto) }.getOrDefault(emptyMap())
            for ((sym, quote) in sinaQuotes) {
                if (sym !in quotes) quotes[sym] = quote
            }
        }

        // Step 3: Concurrently fetch 60-bar K-lines across crypto (OKX/Gate/Binance) & equities/indices (Tencent/EastMoney/Sina)
        val poolSize = min(8, max(1, symbols.size))
        val executor = Executors.newFixedThreadPool(poolSize)
        try {
            val futures = symbols.map { sym ->
                sym to executor.submit(
                    Callable<Pair<KlineSeriesData?, LiveQuoteData?>> {
                        runCatching {
                            if (sym in CRYPTO_SYMBOLS) {
                                fetchCryptoKlineAndQuote(
                                    symbol = sym,
                                    timeframe = timeframe,
                                    includeOrderBook = (sym == "BTC-USDT"),
                                )
                                    ?.let { (s, q) -> s to q }
                                    ?: (null to null)
                            } else {
                                val knownQuote = quotes[sym]
                                val s = fetchTencentKline(sym, knownQuote, timeframe)
                                val q = knownQuote ?: s?.let {
                                    deriveQuoteFromBars(sym, it.bars, LiveFeedSource.LIVE_TENCENT)
                                }
                                s to q
                            }
                        }.getOrDefault(null to null)
                    }
                )
            }

            for ((sym, future) in futures) {
                val pair = runCatching {
                    future.get(connectTimeoutMs.toLong() + readTimeoutMs.toLong() + 2_500L, TimeUnit.MILLISECONDS)
                }.getOrNull() ?: continue
                pair.first?.let { seriesMap[sym] = it }
                pair.second?.let { quotes[sym] = it }
            }
        } finally {
            executor.shutdownNow()
        }

        return LiveMarketBatchResult(
            quotes = quotes,
            klineSeries = seriesMap,
            fetchedAtMs = max(startedMs, System.currentTimeMillis()),
        )
    }

    /** Preserved Binance public quote fetcher for backwards compatibility & unit tests. */
    fun fetchBinanceQuotes(): Map<String, LiveQuoteData> {
        val tickerRaw = runCatching {
            performGet(BINANCE_TICKERS_URL, StandardCharsets.UTF_8)
        }.getOrNull() ?: return emptyMap()

        val quotes = parseBinanceTickersJson(tickerRaw).toMutableMap()
        if (quotes.containsKey("BTC-USDT")) {
            val depthRaw = runCatching {
                performGet(BINANCE_BTC_DEPTH_URL, StandardCharsets.UTF_8)
            }.getOrNull()
            if (depthRaw != null) {
                val (bids, asks) = parseBinanceDepthJson(depthRaw)
                if (bids.isNotEmpty() || asks.isNotEmpty()) {
                    val btc = quotes.getValue("BTC-USDT")
                    quotes["BTC-USDT"] = btc.copy(bids = bids, asks = asks)
                }
            }
        }
        return quotes
    }

    /**
     * Fetch live quotes across Tencent + Sina backup + OKX/Gate (falling back to Binance if configured/mocked).
     * Never throws; returns whatever live feeds succeeded (or emptyMap when completely offline).
     */
    fun fetchAll(): Map<String, LiveQuoteData> {
        val merged = LinkedHashMap<String, LiveQuoteData>(18)
        val tencent = runCatching { fetchTencentQuotes() }.getOrDefault(emptyMap())
        merged.putAll(tencent)
        val missing = NON_CRYPTO_SYMBOLS.filter { it !in merged }
        if (missing.isNotEmpty()) {
            merged.putAll(runCatching { fetchSinaQuotes(missing) }.getOrDefault(emptyMap()))
        }
        var cryptoLive = 0
        for (sym in CRYPTO_SYMBOLS) {
            val pair = runCatching {
                fetchCryptoKlineAndQuote(
                    symbol = sym,
                    timeframe = KlineTimeframe.M15,
                    includeOrderBook = (sym == "BTC-USDT"),
                )
            }.getOrNull()
            if (pair != null) {
                merged[sym] = pair.second
                cryptoLive += 1
            }
        }
        if (cryptoLive == 0) {
            runCatching { merged.putAll(fetchBinanceQuotes()) }
        }
        return merged
    }

    private fun fetchEastMoneyKline(symbol: String): List<RealKlineBar> {
        val secId = EASTMONEY_SECIDS[symbol] ?: return emptyList()
        val url = "https://push2his.eastmoney.com/api/qt/stock/kline/get?secid=$secId" +
            "&fields1=f1,f2,f3,f4,f5,f6&fields2=f51,f52,f53,f54,f55,f56&klt=101&fqt=1&lmt=60&end=20500101"
        val raw = runCatching { performGet(url, StandardCharsets.UTF_8) }.getOrNull() ?: return emptyList()
        return parseEastMoneyKlineJson(raw)
    }

    private fun fetchSinaCnKline(symbol: String): List<RealKlineBar> {
        val code = SINA_CN_KLINE_CODE[symbol] ?: return emptyList()
        val url = "https://quotes.sina.cn/cn/api/json_v2.php/CN_MarketData.getKLineData" +
            "?symbol=$code&scale=240&ma=no&datalen=60"
        val raw = runCatching { performGet(url, StandardCharsets.UTF_8) }.getOrNull() ?: return emptyList()
        return parseSinaCnKlineJson(raw)
    }

    private fun deriveQuoteFromBars(
        symbol: String,
        bars: List<RealKlineBar>,
        source: LiveFeedSource,
        bids: List<OrderBookLevel> = emptyList(),
        asks: List<OrderBookLevel> = emptyList(),
    ): LiveQuoteData {
        val latest = bars.last()
        val prev = if (bars.size >= 2) bars[bars.lastIndex - 1] else latest
        val first = bars.first()
        val refOpen = if (source == LiveFeedSource.LIVE_TENCENT) prev.close else first.open
        val changePct = if (refOpen > 0.0) ((latest.close - refOpen) / refOpen) * 100.0 else 0.0
        val totalVol = bars.sumOf { it.volume * it.close }
        val spec = MarketSimulatorEngine.symbolSpec(symbol)
        return LiveQuoteData(
            symbol = symbol,
            displayName = spec.zhName,
            price = latest.close,
            prevClose = refOpen,
            changePct = changePct,
            volume = totalVol,
            source = source,
            bids = bids,
            asks = asks,
        )
    }

    private fun mergeLiveQuoteIntoLatestBar(
        bars: List<RealKlineBar>,
        liveQuote: LiveQuoteData?,
    ): List<RealKlineBar> {
        if (bars.isEmpty() || liveQuote == null || !liveQuote.price.isFinite() || liveQuote.price <= 0.0) {
            return bars
        }
        val out = bars.toMutableList()
        val last = out.last()
        out[out.lastIndex] = last.copy(
            close = liveQuote.price,
            high = max(last.high, liveQuote.price),
            low = min(last.low, liveQuote.price),
        )
        return out
    }

    private fun performGet(urlStr: String, charset: Charset): String? {
        assertReadOnlyEndpoint(urlStr)
        httpGet?.let { custom -> return custom(urlStr, charset) }

        val conn = (URL(urlStr).openConnection() as? HttpURLConnection) ?: return null
        return try {
            conn.requestMethod = "GET"
            conn.connectTimeout = connectTimeoutMs
            conn.readTimeout = readTimeoutMs
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.setRequestProperty("Accept", "*/*")
            if (urlStr.contains("sinajs.cn") || urlStr.contains("sina.cn") || urlStr.contains("sina.com.cn")) {
                // Sina public quote & kline gateways require finance.sina.com.cn Referer
                conn.setRequestProperty("Referer", "https://finance.sina.com.cn/")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                null
            } else {
                conn.inputStream.use { input ->
                    val buffer = ByteArrayOutputStream()
                    val chunk = ByteArray(4096)
                    while (true) {
                        val read = input.read(chunk)
                        if (read <= 0) break
                        buffer.write(chunk, 0, read)
                    }
                    String(buffer.toByteArray(), charset)
                }
            }
        } finally {
            runCatching { conn.disconnect() }
        }
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS: Int = 4_000
        const val USER_AGENT: String = "HoloDesk3D-SpatialVault/11.0 (ReadOnlyMarketViz)"
        const val TENCENT_DAY_SERIES_TIMEFRAME: String = "60D"

        val GBK_CHARSET: Charset = runCatching { Charset.forName("GBK") }.getOrDefault(StandardCharsets.UTF_8)
        private val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneOffset.UTC)

        val CRYPTO_SYMBOLS: Set<String> = setOf("BTC-USDT", "ETH-USDT")

        val NON_CRYPTO_SYMBOLS: List<String> = listOf(
            "NVDA", "AAPL", "MSFT", "TSLA", "META", "AMZN", "GOOGL", "AVGO",
            "SPX", "IXIC", "DJI",
            "HSI", "00700.HK",
            "000001.SH", "399001.SZ", "000300.SH",
        )

        val PRIORITY_HERO_SYMBOLS: List<String> =
            listOf("BTC-USDT", "NVDA", "HSI", "ETH-USDT", "SPX", "00700.HK")

        const val TENCENT_QUOTES_URL: String =
            "https://qt.gtimg.cn/q=usNVDA,usAAPL,usMSFT,usTSLA,usMETA,usAMZN,usGOOGL,usAVGO," +
                "usINX,usIXIC,usDJI,hkHSI,hk00700,sh000001,sz399001,sh000300"

        const val BINANCE_TICKERS_URL: String =
            "https://api.binance.com/api/v3/ticker/24hr?symbols=%5B%22BTCUSDT%22,%22ETHUSDT%22,%22SOLUSDT%22,%22BNBUSDT%22%5D"

        const val BINANCE_BTC_DEPTH_URL: String =
            "https://api.binance.com/api/v3/depth?symbol=BTCUSDT&limit=20"

        /** Tencent `qt.gtimg.cn` code → canonical symbol (includes legacy symbols for backward compatibility). */
        val TENCENT_CODE_TO_SYMBOL: Map<String, String> = mapOf(
            "usNVDA" to "NVDA",
            "usAAPL" to "AAPL",
            "usMSFT" to "MSFT",
            "usTSLA" to "TSLA",
            "usMETA" to "META",
            "usAMZN" to "AMZN",
            "usGOOGL" to "GOOGL",
            "usAVGO" to "AVGO",
            "usINX" to "SPX",
            "usIXIC" to "IXIC",
            "usDJI" to "DJI",
            "hkHSI" to "HSI",
            "hk00700" to "00700.HK",
            "sh000001" to "000001.SH",
            "sz399001" to "399001.SZ",
            "sh000300" to "000300.SH",
            // Legacy / extended mappings preserved so custom quote payloads remain parseable
            "hk09988" to "09988.HK",
            "sh600519" to "600519.SH",
            "sz399006" to "399006.SZ",
        )

        /** US equities use `usfqkline/get` with exchange suffix (`.OQ` / `.N`). */
        val TENCENT_US_KLINE_CODES: Map<String, String> = mapOf(
            "NVDA" to "usNVDA.OQ",
            "AAPL" to "usAAPL.OQ",
            "MSFT" to "usMSFT.OQ",
            "TSLA" to "usTSLA.OQ",
            "META" to "usMETA.OQ",
            "AMZN" to "usAMZN.OQ",
            "GOOGL" to "usGOOGL.OQ",
            "AVGO" to "usAVGO.OQ",
            "JPM" to "usJPM.N",
            "NFLX" to "usNFLX.OQ",
            "AMD" to "usAMD.OQ",
        )

        /** US indices use `usfqkline/get` without exchange suffix (`usINX`, `usIXIC`, `usDJI`). */
        val TENCENT_US_INDEX_KLINE_CODES: Map<String, String> = mapOf(
            "SPX" to "usINX",
            "IXIC" to "usIXIC",
            "DJI" to "usDJI",
        )

        /** HK equities & HK/A-Share indices use `kline/kline` (or `fqkline/get` fallback). */
        val TENCENT_HK_CN_KLINE_CODES: Map<String, String> = mapOf(
            "HSI" to "hkHSI",
            "HSCEI" to "hkHSCEI",
            "00700.HK" to "hk00700",
            "09988.HK" to "hk09988",
            "000001.SH" to "sh000001",
            "399001.SZ" to "sz399001",
            "399006.SZ" to "sz399006",
            "000300.SH" to "sh000300",
            "600519.SH" to "sh600519",
        )

        val SINA_SYMBOL_TO_CODE: Map<String, String> = mapOf(
            "NVDA" to "gb_nvda",
            "AAPL" to "gb_aapl",
            "MSFT" to "gb_msft",
            "TSLA" to "gb_tsla",
            "META" to "gb_meta",
            "AMZN" to "gb_amzn",
            "GOOGL" to "gb_googl",
            "AVGO" to "gb_avgo",
            "HSI" to "rt_hkHSI",
            "000001.SH" to "s_sh000001",
            "399001.SZ" to "s_sz399001",
            "399006.SZ" to "s_sz399006",
            "000300.SH" to "s_sh000300",
        )

        /** Reverse mapping for parsing Sina `hq.sinajs.cn` variable names. */
        val SINA_CODE_TO_SYMBOL: Map<String, String> = mapOf(
            "gb_nvda" to "NVDA",
            "gb_aapl" to "AAPL",
            "gb_msft" to "MSFT",
            "gb_tsla" to "TSLA",
            "gb_meta" to "META",
            "gb_amzn" to "AMZN",
            "gb_googl" to "GOOGL",
            "gb_avgo" to "AVGO",
            "rt_hkhsi" to "HSI",
            "int_hangseng" to "HSI",
            "s_sh000001" to "000001.SH",
            "s_sz399001" to "399001.SZ",
            "s_sz399006" to "399006.SZ",
            "s_sh000300" to "000300.SH",
        )

        val EASTMONEY_SECIDS: Map<String, String> = mapOf(
            "HSI" to "100.HSI",
            "SPX" to "100.SPX",
            "DJI" to "100.DJIA",
            "NVDA" to "105.NVDA",
            "AAPL" to "105.AAPL",
            "MSFT" to "105.MSFT",
            "TSLA" to "105.TSLA",
            "META" to "105.META",
            "AMZN" to "105.AMZN",
            "GOOGL" to "105.GOOGL",
            "AVGO" to "105.AVGO",
            "000001.SH" to "1.000001",
            "399001.SZ" to "0.399001",
            "399006.SZ" to "0.399006",
            "000300.SH" to "1.000300",
        )

        val SINA_CN_KLINE_CODE: Map<String, String> = mapOf(
            "000001.SH" to "sh000001",
            "399001.SZ" to "sz399001",
            "399006.SZ" to "sz399006",
            "000300.SH" to "sh000300",
        )

        val BINANCE_PAIR_TO_SYMBOL: Map<String, String> = mapOf(
            "BTCUSDT" to "BTC-USDT",
            "ETHUSDT" to "ETH-USDT",
            "SOLUSDT" to "SOL-USDT",
            "BNBUSDT" to "BNB-USDT",
        )

        val BINANCE_SYMBOL_TO_PAIR: Map<String, String> = mapOf(
            "BTC-USDT" to "BTCUSDT",
            "ETH-USDT" to "ETHUSDT",
            "SOL-USDT" to "SOLUSDT",
            "BNB-USDT" to "BNBUSDT",
        )

        fun okxCandlesUrl(symbol: String, bar: String = "15m", limit: Int = 60): String =
            "https://www.okx.com/api/v5/market/candles?instId=$symbol&bar=$bar&limit=$limit"

        fun okxOrderBookUrl(symbol: String, sz: Int = 20): String =
            "https://www.okx.com/api/v5/market/books?instId=$symbol&sz=$sz"

        fun gateCandlesUrl(symbol: String, interval: String = "15m", limit: Int = 60): String {
            val pair = symbol.replace('-', '_')
            return "https://api.gateio.ws/api/v4/spot/candlesticks?currency_pair=$pair&interval=$interval&limit=$limit"
        }

        fun binanceKlinesUrl(symbol: String, interval: String = "15m", limit: Int = 60): String? {
            val pair = BINANCE_SYMBOL_TO_PAIR[symbol] ?: return null
            return "https://api.binance.com/api/v3/klines?symbol=$pair&interval=$interval&limit=$limit"
        }

        /** Primary Tencent 60-candle K-line URL for US equities, US indices, HK & CN equities/indices. */
        fun tencentKlineUrl(symbol: String, count: Int = 60): String? {
            TENCENT_US_KLINE_CODES[symbol]?.let { code ->
                return "https://web.ifzq.gtimg.cn/appstock/app/usfqkline/get?param=$code,day,,,$count,qfq"
            }
            TENCENT_US_INDEX_KLINE_CODES[symbol]?.let { code ->
                return "https://web.ifzq.gtimg.cn/appstock/app/usfqkline/get?param=$code,day,,,$count,qfq"
            }
            TENCENT_HK_CN_KLINE_CODES[symbol]?.let { code ->
                // `kline/kline` is the most reliable endpoint for HK/A-Share indices & stocks (no qfq required)
                return "https://web.ifzq.gtimg.cn/appstock/app/kline/kline?param=$code,day,,,$count"
            }
            return null
        }

        /** Alternate Tencent endpoint tried if the primary returns empty/error. */
        fun tencentKlineFallbackUrl(symbol: String, count: Int = 60): String? {
            TENCENT_US_KLINE_CODES[symbol]?.let { code ->
                val bare = code.substringBefore('.')
                return "https://web.ifzq.gtimg.cn/appstock/app/usfqkline/get?param=$bare,day,,,$count,qfq"
            }
            TENCENT_HK_CN_KLINE_CODES[symbol]?.let { code ->
                return "https://web.ifzq.gtimg.cn/appstock/app/fqkline/get?param=$code,day,,,$count,qfq"
            }
            return null
        }

        private val TENCENT_LINE_REGEX = Regex("""v_([A-Za-z0-9_.]+)\s*=\s*"([^"]*)"""")
        private val SINA_LINE_REGEX = Regex("""hq_str_([A-Za-z0-9_]+)\s*=\s*"([^"]*)"""")
        private val JSON_OBJECT_REGEX = Regex("""\{[^{}]*\}""")
        private val JSON_STRING_FIELD_REGEX = Regex(""""([A-Za-z0-9_]+)"\s*:\s*"([^"]*)"""")
        private val JSON_NUMBER_FIELD_REGEX = Regex(""""([A-Za-z0-9_]+)"\s*:\s*(-?\d+(?:\.\d+)?)""")
        private val DEPTH_LEVEL_REGEX = Regex("""\[\s*"(-?\d+(?:\.\d+)?)"\s*,\s*"(-?\d+(?:\.\d+)?)"(?:\s*,[^\]]*)?\]""")
        private val STRING_TOKEN_REGEX = Regex(""""([^"]*)"""")

        /** Strictly ensure only read-only public market endpoints are ever queried. */
        fun assertReadOnlyEndpoint(url: String) {
            val lower = url.lowercase()
            val forbidden = listOf("/order", "/trade", "/withdraw", "apikey", "apisecret", "privatekey")
            for (token in forbidden) {
                if (lower.contains(token)) {
                    throw IllegalArgumentException(
                        "Compliance violation: LiveMarketFeedClient only allows read-only public market feeds (rejected '$token')."
                    )
                }
            }
        }

        /**
         * Parse OKX Public V5 `/api/v5/market/candles` JSON response into chronological `RealKlineBar` list.
         * OKX returns newest-first `[tsMs, open, high, low, close, vol, ...]` -> reversed into oldest -> newest!
         */
        fun parseOkxCandlesJson(rawJson: String): List<RealKlineBar> {
            if (rawJson.isBlank()) return emptyList()
            val dataBlock = extractJsonArrayBlock(rawJson, "data")
            if (dataBlock.isBlank()) return emptyList()

            val rows = splitNestedArrays(dataBlock)
            val bars = ArrayList<RealKlineBar>(rows.size)
            for (row in rows) {
                val cols = STRING_TOKEN_REGEX.findAll(row).map { it.groupValues[1] }.toList()
                if (cols.size < 6) continue
                val tsMs = cols[0].toLongOrNull() ?: continue
                val open = cols[1].toDoubleOrNull() ?: continue
                val high = cols[2].toDoubleOrNull() ?: continue
                val low = cols[3].toDoubleOrNull() ?: continue
                val close = cols[4].toDoubleOrNull() ?: continue
                val vol = cols[5].toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
                if (!open.isFinite() || !high.isFinite() || !low.isFinite() || !close.isFinite() || close <= 0.0) {
                    continue
                }
                bars.add(
                    RealKlineBar(
                        timestampMs = tsMs,
                        open = open,
                        high = max(high, max(open, close)),
                        low = min(low, min(open, close)),
                        close = close,
                        volume = vol,
                        label = TIME_FMT.format(Instant.ofEpochMilli(tsMs)),
                    )
                )
            }
            // OKX returns newest-first; sort ascending for guaranteed chronological oldest -> newest
            return bars.sortedBy { it.timestampMs }
        }

        /**
         * Parse OKX Public V5 `/api/v5/market/books` JSON into sorted `(bids, asks)` lists.
         */
        fun parseOkxOrderBookJson(rawJson: String): Pair<List<OrderBookLevel>, List<OrderBookLevel>> {
            if (rawJson.isBlank()) return emptyList<OrderBookLevel>() to emptyList()
            val bidsSection = extractJsonArrayBlock(rawJson, "bids")
            val asksSection = extractJsonArrayBlock(rawJson, "asks")
            val bids = parseDepthLevels(bidsSection).sortedByDescending { it.price }
            val asks = parseDepthLevels(asksSection).sortedBy { it.price }
            return bids to asks
        }

        /**
         * Parse Gate.io Public V4 `/api/v4/spot/candlesticks` JSON array into chronological `RealKlineBar` list.
         * Gate.io tuple order: `[tsSec, quoteVol, close, high, low, open, baseVol, closed]`.
         */
        fun parseGateCandlesJson(rawJson: String): List<RealKlineBar> {
            val trimmed = rawJson.trim()
            if (!trimmed.startsWith("[")) return emptyList()

            val rows = splitNestedArrays(trimmed)
            val bars = ArrayList<RealKlineBar>(rows.size)
            for (row in rows) {
                val cols = STRING_TOKEN_REGEX.findAll(row).map { it.groupValues[1] }.toList()
                if (cols.size < 6) continue
                val tsSec = cols[0].toLongOrNull() ?: continue
                val tsMs = if (tsSec < 10_000_000_000L) tsSec * 1000L else tsSec
                val quoteVol = cols[1].toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
                val close = cols[2].toDoubleOrNull() ?: continue
                val high = cols[3].toDoubleOrNull() ?: continue
                val low = cols[4].toDoubleOrNull() ?: continue
                val open = cols[5].toDoubleOrNull() ?: continue
                val baseVol = cols.getOrNull(6)?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
                    ?: if (close > 0.0) quoteVol / close else 0.0
                if (!open.isFinite() || !high.isFinite() || !low.isFinite() || !close.isFinite() || close <= 0.0) {
                    continue
                }
                bars.add(
                    RealKlineBar(
                        timestampMs = tsMs,
                        open = open,
                        high = max(high, max(open, close)),
                        low = min(low, min(open, close)),
                        close = close,
                        volume = baseVol,
                        label = TIME_FMT.format(Instant.ofEpochMilli(tsMs)),
                    )
                )
            }
            return bars.sortedBy { it.timestampMs }
        }

        /**
         * Parse Binance Public V3 `/api/v3/klines` nested array JSON:
         * `[[openTimeMs, open, high, low, close, volume, closeTimeMs, ...], ...]` into chronological bars.
         */
        fun parseBinanceKlinesJson(rawJson: String): List<RealKlineBar> {
            val trimmed = rawJson.trim()
            if (!trimmed.startsWith("[")) return emptyList()
            val rows = splitNestedArrays(trimmed)
            val bars = ArrayList<RealKlineBar>(rows.size)
            for (row in rows) {
                val inner = row.trim().removePrefix("[").removeSuffix("]")
                val cols = inner.split(',').map { it.trim().trim('"') }
                if (cols.size < 6) continue
                val tsMs = cols[0].toDoubleOrNull()?.toLong() ?: cols[0].toLongOrNull() ?: continue
                val open = cols[1].toDoubleOrNull() ?: continue
                val high = cols[2].toDoubleOrNull() ?: continue
                val low = cols[3].toDoubleOrNull() ?: continue
                val close = cols[4].toDoubleOrNull() ?: continue
                val vol = cols[5].toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
                if (!open.isFinite() || !high.isFinite() || !low.isFinite() || !close.isFinite() || close <= 0.0) {
                    continue
                }
                bars.add(
                    RealKlineBar(
                        timestampMs = tsMs,
                        open = open,
                        high = max(high, max(open, close)),
                        low = min(low, min(open, close)),
                        close = close,
                        volume = vol,
                        label = TIME_FMT.format(Instant.ofEpochMilli(tsMs)),
                    )
                )
            }
            return bars.sortedBy { it.timestampMs }
        }

        /**
         * Parse Tencent Finance `usfqkline/get`, `fqkline/get`, or `kline/kline` JSON response (`qfqday` or `day` array)
         * into chronological `RealKlineBar` list.
         *
         * CRITICAL TENCENT FIELD ORDER: `[date, open, close, high, low, volume, ...]`
         * (index 1 = open, index 2 = close, index 3 = high, index 4 = low, index 5 = volume).
         */
        fun parseTencentKlineJson(rawJson: String): List<RealKlineBar> {
            if (rawJson.isBlank()) return emptyList()
            val arrayBlock = extractJsonArrayBlock(rawJson, "qfqday")
                .ifBlank { extractJsonArrayBlock(rawJson, "day") }
            if (arrayBlock.isBlank()) return emptyList()

            val rows = splitNestedArrays(arrayBlock)
            val bars = ArrayList<RealKlineBar>(rows.size)
            for (row in rows) {
                val cols = STRING_TOKEN_REGEX.findAll(row).map { it.groupValues[1] }.toList()
                if (cols.size < 6) continue
                val dateStr = cols[0].trim()
                val tsMs = runCatching {
                    LocalDate.parse(dateStr).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                }.getOrNull() ?: continue

                val open = cols[1].toDoubleOrNull() ?: continue
                val close = cols[2].toDoubleOrNull() ?: continue
                val high = cols[3].toDoubleOrNull() ?: continue
                val low = cols[4].toDoubleOrNull() ?: continue
                val volume = cols[5].toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
                if (!open.isFinite() || !close.isFinite() || !high.isFinite() || !low.isFinite() || close <= 0.0) {
                    continue
                }
                val shortLabel = if (dateStr.length >= 10) dateStr.substring(5) else dateStr
                bars.add(
                    RealKlineBar(
                        timestampMs = tsMs,
                        open = open,
                        high = max(high, max(open, close)),
                        low = min(low, min(open, close)),
                        close = close,
                        volume = volume,
                        label = shortLabel,
                    )
                )
            }
            return bars.sortedBy { it.timestampMs }
        }

        /**
         * Parse EastMoney Public Push `/api/qt/stock/kline/get` JSON response:
         * `"klines":["2026-12-04,open,close,high,low,volume", ...]` into chronological bars.
         */
        fun parseEastMoneyKlineJson(rawJson: String): List<RealKlineBar> {
            if (rawJson.isBlank()) return emptyList()
            val keyIndex = rawJson.indexOf("\"klines\"")
            if (keyIndex < 0) return emptyList()
            val startBracket = rawJson.indexOf('[', keyIndex)
            if (startBracket < 0) return emptyList()
            val endBracket = rawJson.indexOf(']', startBracket)
            if (endBracket < 0) return emptyList()
            val block = rawJson.substring(startBracket, endBracket + 1)
            val strings = STRING_TOKEN_REGEX.findAll(block).map { it.groupValues[1] }.toList()
            val bars = ArrayList<RealKlineBar>(strings.size)
            for (row in strings) {
                val cols = row.split(',')
                if (cols.size < 6) continue
                val dateStr = cols[0].trim()
                val tsMs = runCatching {
                    LocalDate.parse(dateStr).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                }.getOrNull() ?: continue
                val open = cols[1].toDoubleOrNull() ?: continue
                val close = cols[2].toDoubleOrNull() ?: continue
                val high = cols[3].toDoubleOrNull() ?: continue
                val low = cols[4].toDoubleOrNull() ?: continue
                val volume = cols[5].toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
                if (!open.isFinite() || !close.isFinite() || !high.isFinite() || !low.isFinite() || close <= 0.0) {
                    continue
                }
                bars.add(
                    RealKlineBar(
                        timestampMs = tsMs,
                        open = open,
                        high = max(high, max(open, close)),
                        low = min(low, min(open, close)),
                        close = close,
                        volume = volume,
                        label = if (dateStr.length >= 10) dateStr.substring(5) else dateStr,
                    )
                )
            }
            return bars.sortedBy { it.timestampMs }
        }

        /**
         * Parse Sina Finance CN daily kline JSON array (`[{day, open, high, low, close, volume}, ...]`).
         */
        fun parseSinaCnKlineJson(rawJson: String): List<RealKlineBar> {
            if (rawJson.isBlank() || !rawJson.trim().startsWith("[")) return emptyList()
            val objects = splitTopLevelObjects(rawJson)
            val bars = ArrayList<RealKlineBar>(objects.size)
            for (obj in objects) {
                val fields = HashMap<String, String>()
                for (m in JSON_STRING_FIELD_REGEX.findAll(obj)) {
                    fields[m.groupValues[1]] = m.groupValues[2]
                }
                for (m in JSON_NUMBER_FIELD_REGEX.findAll(obj)) {
                    fields.putIfAbsent(m.groupValues[1], m.groupValues[2])
                }
                val dateStr = fields["day"]?.trim()?.take(10) ?: continue
                val tsMs = runCatching {
                    LocalDate.parse(dateStr).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                }.getOrNull() ?: continue
                val open = fields["open"]?.toDoubleOrNull() ?: continue
                val high = fields["high"]?.toDoubleOrNull() ?: continue
                val low = fields["low"]?.toDoubleOrNull() ?: continue
                val close = fields["close"]?.toDoubleOrNull() ?: continue
                val vol = fields["volume"]?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
                if (!open.isFinite() || !high.isFinite() || !low.isFinite() || !close.isFinite() || close <= 0.0) {
                    continue
                }
                bars.add(
                    RealKlineBar(
                        timestampMs = tsMs,
                        open = open,
                        high = max(high, max(open, close)),
                        low = min(low, min(open, close)),
                        close = close,
                        volume = vol,
                        label = if (dateStr.length >= 10) dateStr.substring(5) else dateStr,
                    )
                )
            }
            return bars.sortedBy { it.timestampMs }
        }

        /**
         * Parse Tencent Finance `qt.gtimg.cn` semicolon-terminated `v_<code>="...~...";` response
         * into canonical `LiveQuoteData` entries (`LiveFeedSource.LIVE_TENCENT`).
         */
        fun parseTencentQuoteResponse(rawText: String): Map<String, LiveQuoteData> {
            if (rawText.isBlank()) return emptyMap()
            val result = LinkedHashMap<String, LiveQuoteData>()

            for (match in TENCENT_LINE_REGEX.findAll(rawText)) {
                val code = match.groupValues[1]
                val payload = match.groupValues[2]
                val symbol = TENCENT_CODE_TO_SYMBOL[code] ?: continue
                if (payload.isBlank()) continue

                val fields = payload.split('~')
                if (fields.size < 5) continue

                val price = fields.getOrNull(3)?.trim()?.toDoubleOrNull() ?: continue
                if (!price.isFinite() || price <= 0.0) continue

                val prevCloseRaw = fields.getOrNull(4)?.trim()?.toDoubleOrNull()
                val prevClose = if (prevCloseRaw != null && prevCloseRaw.isFinite() && prevCloseRaw > 0.0) {
                    prevCloseRaw
                } else {
                    price
                }

                val changePctRaw = fields.getOrNull(32)?.trim()?.toDoubleOrNull()
                val changePct = if (changePctRaw != null && changePctRaw.isFinite()) {
                    changePctRaw
                } else if (prevClose > 0.0) {
                    ((price - prevClose) / prevClose) * 100.0
                } else {
                    0.0
                }

                val volume = fields.getOrNull(37)?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
                    ?: fields.getOrNull(36)?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
                    ?: fields.getOrNull(6)?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
                    ?: 0.0

                val rawName = fields.getOrNull(1)?.trim().orEmpty()
                val displayName = rawName.ifBlank { MarketSimulatorEngine.symbolSpec(symbol).zhName }

                result[symbol] = LiveQuoteData(
                    symbol = symbol,
                    displayName = displayName,
                    price = price,
                    prevClose = prevClose,
                    changePct = changePct,
                    volume = volume,
                    source = LiveFeedSource.LIVE_TENCENT,
                )
            }
            return result
        }

        /**
         * Parse Sina Finance `hq.sinajs.cn` response supporting:
         * - US equities `gb_<ticker>`: name, price, changePct, time, change, open, high, low, ...
         * - HK indices `rt_hk<code>`: code, name, open, prevClose, high, low, price, change, changePct, ...
         * - CN indices `s_<code>`: name, price, change, changePct, volume, amount
         */
        fun parseSinaQuoteResponse(rawText: String): Map<String, LiveQuoteData> {
            if (rawText.isBlank()) return emptyMap()
            val out = LinkedHashMap<String, LiveQuoteData>()
            for (match in SINA_LINE_REGEX.findAll(rawText)) {
                val rawCode = match.groupValues[1]
                val payload = match.groupValues[2]
                if (payload.isBlank()) continue
                val canonical = SINA_CODE_TO_SYMBOL[rawCode.lowercase()] ?: continue
                val f = payload.split(',')
                if (f.size < 4) continue

                val parsed: Triple<String, Double, Double>? = when {
                    rawCode.startsWith("gb_") && f.size >= 4 -> {
                        val name = f[0].trim().ifBlank { MarketSimulatorEngine.symbolSpec(canonical).zhName }
                        val price = f[1].trim().toDoubleOrNull()
                        val pct = f[2].trim().toDoubleOrNull()
                        if (price != null && price > 0.0) Triple(name, price, pct ?: 0.0) else null
                    }
                    rawCode.startsWith("rt_hk", ignoreCase = true) && f.size >= 9 -> {
                        val name = f[1].trim().ifBlank { MarketSimulatorEngine.symbolSpec(canonical).zhName }
                        val price = f[6].trim().toDoubleOrNull()
                        val pct = f[8].trim().toDoubleOrNull()
                        if (price != null && price > 0.0) Triple(name, price, pct ?: 0.0) else null
                    }
                    rawCode.startsWith("int_") && f.size >= 4 -> {
                        val name = f[0].trim().ifBlank { MarketSimulatorEngine.symbolSpec(canonical).zhName }
                        val price = f[1].trim().toDoubleOrNull()
                        val pct = f[3].trim().toDoubleOrNull()
                        if (price != null && price > 0.0) Triple(name, price, pct ?: 0.0) else null
                    }
                    rawCode.startsWith("s_") && f.size >= 4 -> {
                        val name = f[0].trim().ifBlank { MarketSimulatorEngine.symbolSpec(canonical).zhName }
                        val price = f[1].trim().toDoubleOrNull()
                        val pct = f[3].trim().toDoubleOrNull()
                        if (price != null && price > 0.0) Triple(name, price, pct ?: 0.0) else null
                    }
                    else -> null
                }
                val (name, price, pct) = parsed ?: continue
                val prevClose = if (pct > -99.0) price / (1.0 + pct / 100.0) else price
                val vol = f.getOrNull(10)?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
                    ?: f.getOrNull(4)?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
                    ?: 0.0
                out[canonical] = LiveQuoteData(
                    symbol = canonical,
                    displayName = name,
                    price = price,
                    prevClose = prevClose,
                    changePct = pct,
                    volume = vol,
                    source = LiveFeedSource.LIVE_SINA,
                )
            }
            return out
        }

        /**
         * Parse Binance public `/api/v3/ticker/24hr` JSON array into canonical `LiveQuoteData`
         * (`LiveFeedSource.LIVE_BINANCE`) with zero external JSON libraries.
         */
        fun parseBinanceTickersJson(rawJson: String): Map<String, LiveQuoteData> {
            if (rawJson.isBlank()) return emptyMap()
            val result = LinkedHashMap<String, LiveQuoteData>()

            for (objMatch in JSON_OBJECT_REGEX.findAll(rawJson)) {
                val obj = objMatch.value
                val fields = HashMap<String, String>()
                for (m in JSON_STRING_FIELD_REGEX.findAll(obj)) {
                    fields[m.groupValues[1]] = m.groupValues[2]
                }
                for (m in JSON_NUMBER_FIELD_REGEX.findAll(obj)) {
                    fields.putIfAbsent(m.groupValues[1], m.groupValues[2])
                }

                val pair = fields["symbol"] ?: continue
                val canonical = BINANCE_PAIR_TO_SYMBOL[pair] ?: continue
                val price = fields["lastPrice"]?.toDoubleOrNull() ?: continue
                if (!price.isFinite() || price <= 0.0) continue

                val prevClose = fields["prevClosePrice"]?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
                    ?: fields["openPrice"]?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
                    ?: price

                val changePct = fields["priceChangePercent"]?.toDoubleOrNull()?.takeIf { it.isFinite() }
                    ?: if (prevClose > 0.0) ((price - prevClose) / prevClose) * 100.0 else 0.0

                val volume = fields["quoteVolume"]?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
                    ?: fields["volume"]?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
                    ?: 0.0

                val spec = MarketSimulatorEngine.symbolSpec(canonical)
                result[canonical] = LiveQuoteData(
                    symbol = canonical,
                    displayName = spec.zhName,
                    price = price,
                    prevClose = prevClose,
                    changePct = changePct,
                    volume = volume,
                    source = LiveFeedSource.LIVE_BINANCE,
                )
            }
            return result
        }

        /**
         * Parse Binance public `/api/v3/depth` JSON (`bids` and `asks` arrays) into `OrderBookLevel` lists.
         */
        fun parseBinanceDepthJson(rawJson: String): Pair<List<OrderBookLevel>, List<OrderBookLevel>> {
            if (rawJson.isBlank()) return emptyList<OrderBookLevel>() to emptyList()
            val bidsSection = extractJsonArrayBlock(rawJson, "bids")
            val asksSection = extractJsonArrayBlock(rawJson, "asks")

            val bids = parseDepthLevels(bidsSection).sortedByDescending { it.price }
            val asks = parseDepthLevels(asksSection).sortedBy { it.price }
            return bids to asks
        }

        private fun extractJsonArrayBlock(json: String, fieldName: String): String {
            val keyIndex = json.indexOf("\"$fieldName\"")
            if (keyIndex < 0) return ""
            val startBracket = json.indexOf('[', keyIndex)
            if (startBracket < 0) return ""

            var depth = 0
            var inString = false
            var escaped = false
            for (i in startBracket until json.length) {
                val ch = json[i]
                if (inString) {
                    if (escaped) escaped = false
                    else if (ch == '\\') escaped = true
                    else if (ch == '"') inString = false
                    continue
                }
                when (ch) {
                    '"' -> inString = true
                    '[' -> depth += 1
                    ']' -> {
                        depth -= 1
                        if (depth == 0) {
                            return json.substring(startBracket, i + 1)
                        }
                    }
                }
            }
            return ""
        }

        /** Split top-level `[...]` sub-arrays inside an outer `[[...], [...]]` JSON array string. */
        private fun splitNestedArrays(outerArray: String): List<String> {
            val out = ArrayList<String>()
            var depth = 0
            var rowStart = -1
            var inString = false
            var escaped = false

            for (i in outerArray.indices) {
                val ch = outerArray[i]
                if (inString) {
                    if (escaped) escaped = false
                    else if (ch == '\\') escaped = true
                    else if (ch == '"') inString = false
                    continue
                }
                when (ch) {
                    '"' -> inString = true
                    '[' -> {
                        depth += 1
                        if (depth == 2) rowStart = i
                    }
                    ']' -> {
                        if (depth == 2 && rowStart >= 0) {
                            out.add(outerArray.substring(rowStart, i + 1))
                            rowStart = -1
                        }
                        depth -= 1
                    }
                }
            }
            return out
        }

        private fun splitTopLevelObjects(arrayBlock: String): List<String> {
            val out = ArrayList<String>()
            var depth = 0
            var start = -1
            var inString = false
            var escaped = false
            for (i in arrayBlock.indices) {
                val ch = arrayBlock[i]
                if (inString) {
                    if (escaped) escaped = false
                    else if (ch == '\\') escaped = true
                    else if (ch == '"') inString = false
                    continue
                }
                when (ch) {
                    '"' -> inString = true
                    '{' -> {
                        if (depth == 0) start = i
                        depth += 1
                    }
                    '}' -> {
                        depth -= 1
                        if (depth == 0 && start >= 0) {
                            out.add(arrayBlock.substring(start, i + 1))
                            start = -1
                        }
                    }
                }
            }
            return out
        }

        private fun parseDepthLevels(section: String): List<OrderBookLevel> {
            if (section.isBlank()) return emptyList()
            val out = ArrayList<OrderBookLevel>()
            for (m in DEPTH_LEVEL_REGEX.findAll(section)) {
                val p = m.groupValues[1].toDoubleOrNull() ?: continue
                val s = m.groupValues[2].toDoubleOrNull() ?: continue
                if (p.isFinite() && p > 0.0 && s.isFinite() && s > 0.0) {
                    out.add(OrderBookLevel(price = p, size = s))
                }
            }
            return out
        }
    }
}
