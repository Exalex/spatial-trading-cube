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
 * V5 Primary Live Public Sources (all verified China-accessible without VPN):
 * 1. **OKX Public V5 API** (`www.okx.com/api/v5/market/candles` & `books`):
 *    60 × 15m real crypto K-lines (`BTC-USDT`, `ETH-USDT`, `SOL-USDT`, `BNB-USDT`) + BTC L2 orderbook (`LIVE_OKX`)
 * 2. **Gate.io Public V4 API** (`api.gateio.ws/api/v4/spot/candlesticks`):
 *    Automatic backup crypto 60 × 15m K-lines (`LIVE_GATE`)
 * 3. **Tencent Finance Public API** (`web.ifzq.gtimg.cn` + `qt.gtimg.cn` GBK):
 *    60-day real OHLCV K-lines + intraday real-time quotes for US Equities (`NVDA`, `AAPL`, `TSLA`, `MSFT`),
 *    HK (`00700.HK`, `09988.HK`), and A-Shares (`600519.SH`, `000001.SH`) (`LIVE_TENCENT`)
 * 4. **Binance Public API** (preserved for compatibility & unit tests)
 *
 * Gracefully degrades to partial results or empty maps when offline/rate-limited without ever crashing.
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
     * Fetch Tencent Finance OHLCV K-lines for US/HK/CN equities.
     *
     * Tencent's intraday minute endpoint is not reliable enough to parse across all three
     * markets, so we keep the well-defined daily K-line endpoint and label the series
     * honestly as `"60D"` regardless of the requested display timeframe. This avoids ever
     * presenting daily bars as if they were 15m/1H/4H candles.
     */
    fun fetchTencentKline(
        symbol: String,
        liveQuote: LiveQuoteData? = null,
        timeframe: KlineTimeframe = KlineTimeframe.M15,
    ): KlineSeriesData? {
        val url = tencentKlineUrl(symbol) ?: return null
        val raw = runCatching {
            performGet(url, StandardCharsets.UTF_8)
        }.getOrNull() ?: return null
        val parsed = parseTencentKlineJson(raw)
        if (parsed.isEmpty()) return null
        val merged = mergeLiveQuoteIntoLatestBar(parsed, liveQuote)
        return KlineIndicatorCalculator.buildSeries(
            symbol = symbol,
            timeframe = TENCENT_DAY_SERIES_TIMEFRAME,
            bars = merged,
            source = LiveFeedSource.LIVE_TENCENT,
        )
    }

    /**
     * Fetch 60 crypto K-lines for [timeframe] + derived live quote from OKX (primary),
     * falling back seamlessly to Gate.io backup if OKX fails.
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

        // 2. Backup: Gate.io Public V4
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
     * Fast priority hero fetch on startup (~500ms): fetches the 3 featured hero monoliths
     * (`BTC-USDT` OKX, `NVDA` Tencent, `00700.HK` Tencent) + all 8 Tencent real-time quotes concurrently
     * so the very first rendered frame shows 100% live OKX + Tencent 60-candle K-lines!
     */
    fun fetchPriorityHeroBatch(
        timeframe: KlineTimeframe = KlineTimeframe.M15,
    ): LiveMarketBatchResult =
        fetchAllLiveKlinesAndQuotes(PRIORITY_HERO_SYMBOLS, timeframe)

    /**
     * Concurrently fetch real 60-bar K-lines & live quotes for all requested symbols (bounded 6-thread pool).
     * Never throws; cleanly returns partial results when individual endpoints time out or are offline.
     */
    fun fetchAllLiveKlinesAndQuotes(
        symbols: List<String> = MarketSimulatorEngine.PRO_WATCHLIST,
        timeframe: KlineTimeframe = KlineTimeframe.M15,
    ): LiveMarketBatchResult {
        val startedMs = System.currentTimeMillis()
        val quotes = LinkedHashMap<String, LiveQuoteData>(symbols.size)
        val seriesMap = LinkedHashMap<String, KlineSeriesData>(symbols.size)

        // Step 1: Fetch all 8 Tencent real-time quotes in a single fast request
        val tencentQuotes = runCatching { fetchTencentQuotes() }.getOrDefault(emptyMap())
        quotes.putAll(tencentQuotes)

        // Step 2: Concurrently fetch 60-bar K-lines across crypto (OKX/Gate) & equities (Tencent)
        val poolSize = min(6, max(1, symbols.size))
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
                                val s = fetchTencentKline(sym, tencentQuotes[sym], timeframe)
                                val q = tencentQuotes[sym] ?: s?.let {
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
                    future.get(connectTimeoutMs.toLong() + readTimeoutMs.toLong() + 1_500L, TimeUnit.MILLISECONDS)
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
     * Fetch live quotes across Tencent + OKX/Gate (falling back to Binance if configured/mocked).
     * Never throws; returns whatever live feeds succeeded (or emptyMap when completely offline).
     */
    fun fetchAll(): Map<String, LiveQuoteData> {
        val merged = LinkedHashMap<String, LiveQuoteData>(12)
        runCatching { merged.putAll(fetchTencentQuotes()) }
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
        const val USER_AGENT: String = "HoloDesk3D-SpatialVault/5.0 (ReadOnlyMarketViz)"
        const val TENCENT_DAY_SERIES_TIMEFRAME: String = "60D"

        val GBK_CHARSET: Charset = runCatching { Charset.forName("GBK") }.getOrDefault(StandardCharsets.UTF_8)
        private val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneOffset.UTC)

        val CRYPTO_SYMBOLS: Set<String> = setOf("BTC-USDT", "ETH-USDT", "SOL-USDT", "BNB-USDT")
        val PRIORITY_HERO_SYMBOLS: List<String> = listOf("BTC-USDT", "NVDA", "00700.HK", "ETH-USDT", "TSLA", "600519.SH")

        const val TENCENT_QUOTES_URL: String =
            "https://qt.gtimg.cn/q=usNVDA,usAAPL,usTSLA,usMSFT,hk00700,hk09988,sh600519,sh000001"

        const val BINANCE_TICKERS_URL: String =
            "https://api.binance.com/api/v3/ticker/24hr?symbols=%5B%22BTCUSDT%22,%22ETHUSDT%22,%22SOLUSDT%22,%22BNBUSDT%22%5D"

        const val BINANCE_BTC_DEPTH_URL: String =
            "https://api.binance.com/api/v3/depth?symbol=BTCUSDT&limit=20"

        val TENCENT_CODE_TO_SYMBOL: Map<String, String> = mapOf(
            "usNVDA" to "NVDA",
            "usAAPL" to "AAPL",
            "usTSLA" to "TSLA",
            "usMSFT" to "MSFT",
            "hk00700" to "00700.HK",
            "hk09988" to "09988.HK",
            "sh600519" to "600519.SH",
            "sh000001" to "000001.SH",
        )

        val TENCENT_US_KLINE_CODES: Map<String, String> = mapOf(
            "NVDA" to "usNVDA.OQ",
            "AAPL" to "usAAPL.OQ",
            "TSLA" to "usTSLA.OQ",
            "MSFT" to "usMSFT.OQ",
        )

        val TENCENT_HK_CN_KLINE_CODES: Map<String, String> = mapOf(
            "00700.HK" to "hk00700",
            "09988.HK" to "hk09988",
            "600519.SH" to "sh600519",
            "000001.SH" to "sh000001",
        )

        val BINANCE_PAIR_TO_SYMBOL: Map<String, String> = mapOf(
            "BTCUSDT" to "BTC-USDT",
            "ETHUSDT" to "ETH-USDT",
            "SOLUSDT" to "SOL-USDT",
            "BNBUSDT" to "BNB-USDT",
        )

        fun okxCandlesUrl(symbol: String, bar: String = "15m", limit: Int = 60): String =
            "https://www.okx.com/api/v5/market/candles?instId=$symbol&bar=$bar&limit=$limit"

        fun okxOrderBookUrl(symbol: String, sz: Int = 20): String =
            "https://www.okx.com/api/v5/market/books?instId=$symbol&sz=$sz"

        fun gateCandlesUrl(symbol: String, interval: String = "15m", limit: Int = 60): String {
            val pair = symbol.replace('-', '_')
            return "https://api.gateio.ws/api/v4/spot/candlesticks?currency_pair=$pair&interval=$interval&limit=$limit"
        }

        fun tencentKlineUrl(symbol: String, count: Int = 60): String? {
            TENCENT_US_KLINE_CODES[symbol]?.let { code ->
                return "https://web.ifzq.gtimg.cn/appstock/app/usfqkline/get?param=$code,day,,,$count,qfq"
            }
            TENCENT_HK_CN_KLINE_CODES[symbol]?.let { code ->
                return "https://web.ifzq.gtimg.cn/appstock/app/fqkline/get?param=$code,day,,,$count,qfq"
            }
            return null
        }

        private val TENCENT_LINE_REGEX = Regex("""v_([A-Za-z0-9_]+)\s*=\s*"([^"]*)"""")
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
         * Parse Tencent Finance `usfqkline/get` or `fqkline/get` JSON response (`qfqday` or `day` array)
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
