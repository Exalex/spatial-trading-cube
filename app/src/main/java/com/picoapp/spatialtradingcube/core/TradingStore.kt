package com.picoapp.spatialtradingcube.core

import com.picoapp.spatialtradingcube.contract.AlertTriggerEvent
import com.picoapp.spatialtradingcube.contract.AlertTriggerType
import com.picoapp.spatialtradingcube.contract.AIAnomalyBrief
import com.picoapp.spatialtradingcube.contract.AnomalyKind
import com.picoapp.spatialtradingcube.contract.AssetManifest
import com.picoapp.spatialtradingcube.contract.COMPLIANCE_DISCLAIMER_EN
import com.picoapp.spatialtradingcube.contract.CubeFaceId
import com.picoapp.spatialtradingcube.contract.CubeSpatialState
import com.picoapp.spatialtradingcube.contract.GazeLodMode
import com.picoapp.spatialtradingcube.contract.HighTechMode
import com.picoapp.spatialtradingcube.contract.KlineSeriesData
import com.picoapp.spatialtradingcube.contract.KlineTimeframe
import com.picoapp.spatialtradingcube.contract.LiveFeedSource
import com.picoapp.spatialtradingcube.contract.LiveQuoteData
import com.picoapp.spatialtradingcube.contract.OrderBookSnapshot3D
import com.picoapp.spatialtradingcube.contract.Quat4
import com.picoapp.spatialtradingcube.contract.SculptureMode
import com.picoapp.spatialtradingcube.contract.SpatialContainerIds
import com.picoapp.spatialtradingcube.contract.SpatialArtTheme
import com.picoapp.spatialtradingcube.contract.SpatialAudioCue
import com.picoapp.spatialtradingcube.contract.SubscriptionTier
import com.picoapp.spatialtradingcube.contract.TechnicalSignalReport
import com.picoapp.spatialtradingcube.contract.TradingAction
import com.picoapp.spatialtradingcube.contract.TradingConstants
import com.picoapp.spatialtradingcube.contract.TradingUiState
import com.picoapp.spatialtradingcube.contract.VaultPresentationMode
import com.picoapp.spatialtradingcube.contract.VaultSlabState
import com.picoapp.spatialtradingcube.contract.VaultWorldPose
import com.picoapp.spatialtradingcube.contract.Vec3
import com.picoapp.spatialtradingcube.contract.WingCubeUiState
import com.picoapp.spatialtradingcube.contract.WingSlot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * Unidirectional MVI Store for HoloDesk 3D V5 (pure JVM Kotlin).
 *
 * Coordinates:
 * - 12-Slot Architectural Obsidian & Brushed-Titanium Dock + 3-Layer Z-Depth K-Line Monoliths
 * - Real 60-candle OHLCV K-lines (`KlineSeriesData` with MA5/MA10/MA20 + 12-bin VPVR) from
 *   OKX Public V5 (primary crypto), Gate.io (backup crypto), and Tencent Finance (US/HK/A-Shares)
 * - Atomic 6DoF spatial pose persistence via `VaultPersistence`
 * - Blueprint 2.2(2) state machines, 30Hz<->90Hz Gaze LOD controllers, 3D Laser Alerts & Doubao AI briefs.
 */
class TradingStore(
    val simulator: MarketSimulatorEngine = MarketSimulatorEngine(),
    val alertEngine: AlertRuleEngine = AlertRuleEngine(),
    val aiService: DoubaoAnomalyService = DoubaoAnomalyService(),
    initialTier: SubscriptionTier = SubscriptionTier.PRO,
    private val persistence: VaultPersistence? = null,
    val liveFeedClient: LiveMarketFeedClient = LiveMarketFeedClient(),
    private val livePollIntervalMs: Long = DEFAULT_LIVE_POLL_INTERVAL_MS,
) {
    private val audioSeq = AtomicLong(0L)
    private val pulseSeq = AtomicLong(0L)
    private val rotationSeq = AtomicLong(0L)
    private val demoAlertSeq = AtomicLong(0L)
    private val pullOutSeq = AtomicLong(0L)

    private val stateMachines = mapOf(
        WingSlot.LEFT to CubeStateMachine(
            initialState = CubeSpatialState.GAZE_INSPECT,
            initialFace = CubeFaceId.CANDLES_3D,
        ),
        WingSlot.RIGHT to CubeStateMachine(
            initialState = CubeSpatialState.PERIPHERAL_GUARD,
            initialFace = CubeFaceId.CAPITAL_FLOW,
        ),
    )

    private val gazeControllers = mapOf(
        WingSlot.LEFT to GazeLodController(GazeLodMode.FOCUSED_90HZ),
        WingSlot.RIGHT to GazeLodController(GazeLodMode.PERIPHERAL_30HZ),
    )

    private val _state: MutableStateFlow<TradingUiState>
    val state: StateFlow<TradingUiState>

    private val _audioCueFlow = MutableSharedFlow<SpatialAudioCue>(extraBufferCapacity = 32)
    val audioCueFlow: SharedFlow<SpatialAudioCue> = _audioCueFlow.asSharedFlow()

    private val _alertEventFlow = MutableSharedFlow<AlertTriggerEvent>(extraBufferCapacity = 16)
    val alertEventFlow: SharedFlow<AlertTriggerEvent> = _alertEventFlow.asSharedFlow()

    private var tickerJob: Job? = null
    private var liveFeedJob: Job? = null
    private var timeframeRefetchJob: Job? = null
    private var feedScope: CoroutineScope? = null

    init {
        val persisted = runCatching { persistence?.load() }.getOrNull()
        val persistedBySlot = persisted?.slabs?.associateBy { it.slotIndex }.orEmpty()

        val initialSlots = ArrayList<VaultSlabState>(TradingConstants.VAULT_SLOT_COUNT)
        val initialSnapshots = LinkedHashMap<String, OrderBookSnapshot3D>(TradingConstants.VAULT_SLOT_COUNT)
        val initialKlines = LinkedHashMap<String, KlineSeriesData>(TradingConstants.VAULT_SLOT_COUNT)
        val defaultRules = alertEngine.getRules()
        val alertSymbols = defaultRules.filter { it.enabled }.map { it.symbol }.toSet()

        MarketSimulatorEngine.SYMBOL_CATALOG.forEachIndexed { idx, spec ->
            simulator.ensureSymbol(spec.symbol)
            val snap = simulator.getSnapshot(spec.symbol) ?: simulator.tickSymbol(spec.symbol)
            initialSnapshots[spec.symbol] = snap
            initialKlines[spec.symbol] = KlineIndicatorCalculator.buildFallbackSeries(snap, targetBars = 60)
            val saved = persistedBySlot[idx]
            initialSlots.add(
                VaultSlabState(
                    slotIndex = idx,
                    symbol = spec.symbol,
                    displayName = spec.zhName,
                    marketTag = spec.marketTag,
                    price = snap.lastPrice,
                    change24hPct = snap.change24hPct,
                    liveSource = LiveFeedSource.SIMULATED,
                    isPulledOut = saved?.isPulledOut ?: (idx == 0),
                    customPos = saved?.customPos,
                    customRot = saved?.customRot,
                    anchorUuid = saved?.anchorUuid,
                    hasAlert = spec.symbol in alertSymbols,
                )
            )
        }

        val leftSnap = initialSnapshots["BTC-USDT"] ?: simulator.tickSymbol("BTC-USDT")
        val rightSnap = initialSnapshots["NVDA"] ?: simulator.tickSymbol("NVDA")
        val quota = aiService.getQuotaStatus(initialTier)
        val initialSignals = initialSlots.associate { slot ->
            slot.symbol to TechnicalSignalAnalyzer.analyze(
                symbol = slot.symbol,
                timeframe = KlineTimeframe.M15,
                series = initialKlines[slot.symbol],
                livePrice = slot.price,
                change24hPct = slot.change24hPct,
            )
        }

        val restoredMode = persisted?.presentationMode ?: VaultPresentationMode.DESK_SCULPTURE
        val restoredTheme = persisted?.artTheme ?: SpatialArtTheme.TITANIUM_VAULT
        val restoredSculptureMode = persisted?.sculptureMode ?: SculptureMode.CANYON_RIVER
        val restoredHighTechMode = persisted?.highTechMode ?: HighTechMode.NYSE_1994_HALL
        val restoredActiveSlot = (persisted?.activeSlotIndex ?: 0).coerceIn(0, (initialSlots.size - 1).coerceAtLeast(0))
        val restoredVaultPose = persisted?.vaultPose ?: VaultWorldPose(pos = defaultAnchorForMode(restoredMode))

        val initial = TradingUiState(
            leftCube = WingCubeUiState(
                wing = WingSlot.LEFT,
                symbol = "BTC-USDT",
                activeFace = CubeFaceId.CANDLES_3D,
                spatialState = CubeSpatialState.GAZE_INSPECT,
                lodMode = GazeLodMode.FOCUSED_90HZ,
                snapshot = leftSnap,
                isGazeHovered = true,
                anchorPos = WingSlot.LEFT.defaultAnchor,
            ),
            rightCube = WingCubeUiState(
                wing = WingSlot.RIGHT,
                symbol = "NVDA",
                activeFace = CubeFaceId.CAPITAL_FLOW,
                spatialState = CubeSpatialState.PERIPHERAL_GUARD,
                lodMode = GazeLodMode.PERIPHERAL_30HZ,
                snapshot = rightSnap,
                isGazeHovered = false,
                anchorPos = WingSlot.RIGHT.defaultAnchor,
            ),
            focusedWing = WingSlot.LEFT,
            expandedArc = restoredMode == VaultPresentationMode.FLOATING_WINDOWS,
            tier = initialTier,
            privacyMask = false,
            bgmEnabled = true,
            sfxEnabled = true,
            alertRules = defaultRules,
            activeBrief = null,
            voiceQaHistory = emptyList(),
            freeAiQuotaRemaining = if (quota.isUnlimited) Int.MAX_VALUE else quota.remaining,
            ringBufferWrites = simulator.getAggregateWrites(listOf("BTC-USDT", "NVDA")),
            lastAudioCue = createCue(AssetManifest.Audio.SFX_CRYSTAL_SEAT, restoredVaultPose.pos),
            feedConnected = true,
            feedLabel = feedLabelFor(initialTier),
            presentationMode = restoredMode,
            vaultSlots = initialSlots,
            activeSlotIndex = restoredActiveSlot,
            vaultPose = restoredVaultPose,
            liveFeedSummary = "● 正在同步 腾讯财经 · OKX 真实 60 根 K 线",
            lastLiveSyncMs = 0L,
            slotSnapshots = initialSnapshots,
            pullOutAnimSeq = 0L,
            klineSeries = initialKlines,
            featuredWindowSlots = DEFAULT_FEATURED_WINDOW_SLOTS,
            artTheme = restoredTheme,
            sculptureMode = restoredSculptureMode,
            highTechMode = restoredHighTechMode,
            technicalSignals = initialSignals,
        )
        _state = MutableStateFlow(initial)
        state = _state.asStateFlow()
    }

    /**
     * Launch the 100ms (Pro/Elite) or 1000ms (Free) market ticker loop AND the
     * real public 60-candle live feed poller (OKX + Tencent Finance on Dispatchers.IO).
     */
    fun startTicker(scope: CoroutineScope) {
        stopTicker()
        tickerJob = scope.launch {
            while (isActive) {
                val intervalMs = _state.value.tier.refreshIntervalMs
                delay(intervalMs)
                stepTick(System.currentTimeMillis())
            }
        }
        startLiveFeedPolling(scope)
    }

    /**
     * Priority-first live 60-candle fetch on Dispatchers.IO:
     * 1. Immediately fetches the 3 hero monoliths (`BTC-USDT` OKX, `NVDA` & `00700.HK` Tencent) + all 8 Tencent live quotes (~500ms)
     * 2. Immediately fills all remaining 12 slots with real 60-candle OKX/Tencent K-lines
     * 3. Polls continuously every `livePollIntervalMs` (default 5s)
     */
    fun startLiveFeedPolling(scope: CoroutineScope) {
        feedScope = scope
        liveFeedJob?.cancel()
        liveFeedJob = scope.launch(Dispatchers.IO) {
            // Stage 1: Fast priority batch so hero monoliths show real OKX + Tencent 60-candle K-lines within ~1s
            val priorityTimeframe = _state.value.selectedTimeframe
            val priority = runCatching { liveFeedClient.fetchPriorityHeroBatch(priorityTimeframe) }.getOrNull()
            if (priority != null &&
                _state.value.selectedTimeframe == priorityTimeframe &&
                (priority.quotes.isNotEmpty() || priority.klineSeries.isNotEmpty())
            ) {
                println(
                    "[LiveMarketFeed] priority sync: quotes=${priority.quotes.size} klines=${priority.klineSeries.size} " +
                        "sources=${priority.klineSeries.values.map { "${it.symbol}:${it.liveSource.name}(${it.bars.size})" }}"
                )
                dispatch(
                    TradingAction.ApplyLiveFeedBatch(
                        updates = priority.quotes,
                        syncedAtMs = priority.fetchedAtMs,
                        klineSeries = priority.klineSeries,
                    )
                )
            }

            // Stage 2: Full 12-slot live 60-candle fetch, then steady polling loop
            while (isActive) {
                val timeframe = _state.value.selectedTimeframe
                val full = runCatching {
                    liveFeedClient.fetchAllLiveKlinesAndQuotes(timeframe = timeframe)
                }.getOrNull()
                if (full != null && _state.value.selectedTimeframe == timeframe) {
                    println(
                        "[LiveMarketFeed] full sync: quotes=${full.quotes.size} klines=${full.klineSeries.size} " +
                            "sources=${full.klineSeries.values.map { "${it.symbol}:${it.liveSource.name}(${it.bars.size})" }}"
                    )
                    dispatch(
                        TradingAction.ApplyLiveFeedBatch(
                            updates = full.quotes,
                            syncedAtMs = full.fetchedAtMs,
                            klineSeries = full.klineSeries,
                        )
                    )
                }
                delay(livePollIntervalMs)
            }
        }
    }

    fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
        timeframeRefetchJob?.cancel()
        timeframeRefetchJob = null
        liveFeedJob?.cancel()
        liveFeedJob = null
        feedScope = null
    }

    /**
     * Advance active vault symbols by one deterministic simulation tick and dispatch snapshots.
     */
    fun stepTick(nowMs: Long = System.currentTimeMillis()) {
        val current = _state.value
        val activeSymbols = buildList {
            add(current.leftCube.symbol)
            add(current.rightCube.symbol)
            current.vaultSlots.forEach { slot ->
                if (slot.isPulledOut || slot.slotIndex == current.activeSlotIndex) {
                    add(slot.symbol)
                }
            }
        }.distinct()

        val snapshots = simulator.tickAll(activeSymbols, nowMs)
        val totalWrites = simulator.getAggregateWrites(activeSymbols)
        for (snap in snapshots.values) {
            dispatch(TradingAction.MarketTickReceived(snap, totalWrites))
        }
    }

    fun getStateMachine(wing: WingSlot): CubeStateMachine = stateMachines.getValue(wing)

    fun getGazeController(wing: WingSlot): GazeLodController = gazeControllers.getValue(wing)

    /** Return chronological price history (prefers real live 60-candle closes when available). */
    fun getPriceHistory(symbol: String): List<Double> {
        val liveSeries = _state.value.klineSeries[symbol]
        if (liveSeries != null && liveSeries.bars.isNotEmpty()) {
            return liveSeries.bars.map { it.close }
        }
        val ringPrices = simulator.getPriceHistory(symbol)
        if (ringPrices.size >= MarketSimulatorEngine.DEFAULT_CANDLE_COUNT) {
            return ringPrices.map { it.toDouble() }
        }
        val candleCloses = simulator.getSnapshot(symbol)?.candles?.map { it.close } ?: emptyList()
        return if (candleCloses.isNotEmpty()) candleCloses else ringPrices.map { it.toDouble() }
    }

    fun dispatch(action: TradingAction) {
        val current = _state.value
        val result = reduce(current, action)
        _state.value = result.nextState

        if (result.shouldPersist && persistence != null) {
            val snap = VaultPersistenceStore.fromUiState(result.nextState)
            runCatching { persistence?.save(snap) }
        }

        result.audioCue?.let { cue ->
            if (result.nextState.sfxEnabled) {
                _audioCueFlow.tryEmit(cue)
            }
        }
        for (event in result.alertEvents) {
            _alertEventFlow.tryEmit(event)
        }

        // Multi-timeframe switch: asynchronously refetch live K-lines using the existing feed scope.
        if (action is TradingAction.SetKlineTimeframe) {
            triggerTimeframeRefetch(action.timeframe)
        }
    }

    /**
     * Refetch live K-lines for [timeframe] using the store's existing live feed scope.
     * No-op when the store has not been started (pure-JVM tests) and never throws offline.
     */
    private fun triggerTimeframeRefetch(timeframe: KlineTimeframe) {
        val scope = feedScope ?: return
        if (!scope.isActive) return
        timeframeRefetchJob?.cancel()
        timeframeRefetchJob = scope.launch(Dispatchers.IO) {
            val batch = runCatching {
                liveFeedClient.fetchAllLiveKlinesAndQuotes(
                    symbols = MarketSimulatorEngine.PRO_WATCHLIST,
                    timeframe = timeframe,
                )
            }.getOrNull() ?: return@launch
            if (batch.quotes.isEmpty() && batch.klineSeries.isEmpty()) return@launch
            if (_state.value.selectedTimeframe != timeframe) return@launch
            dispatch(
                TradingAction.ApplyLiveFeedBatch(
                    updates = batch.quotes,
                    syncedAtMs = batch.fetchedAtMs,
                    klineSeries = batch.klineSeries,
                )
            )
        }
    }

    private data class ReduceResult(
        val nextState: TradingUiState,
        val audioCue: SpatialAudioCue? = null,
        val alertEvents: List<AlertTriggerEvent> = emptyList(),
        val shouldPersist: Boolean = false,
    )

    private fun reduce(state: TradingUiState, action: TradingAction): ReduceResult = when (action) {
        is TradingAction.FocusWing -> handleFocusWing(state, action.wing)
        is TradingAction.SetGazeState -> handleSetGazeState(state, action.wing, action.isGazing, action.nowMs)
        is TradingAction.RotateCubeFace -> handleRotateFace(state, action.wing, action.forward)
        is TradingAction.SelectCubeFace -> handleSelectFace(state, action.wing, action.face)
        is TradingAction.SelectSymbol -> handleSelectSymbol(state, action.wing, action.symbol)
        is TradingAction.InspectCell -> handleInspectCell(state, action)
        is TradingAction.AddLaserAlert -> handleAddLaserAlert(state, action)
        is TradingAction.RemoveLaserAlert -> handleRemoveLaserAlert(state, action.ruleId)
        is TradingAction.ToggleLaserAlert -> handleToggleLaserAlert(state, action.ruleId)
        is TradingAction.TriggerDemoAnomaly -> handleTriggerDemoAnomaly(state, action.wing, action.kind)
        TradingAction.ToggleExpandedArc -> handleToggleExpandedArc(state)
        is TradingAction.SetTier -> handleSetTier(state, action.tier)
        TradingAction.TogglePrivacyMask -> {
            val cue = createCue(AssetManifest.Audio.SFX_UI_CLICK, state.vaultPose.pos)
            ReduceResult(
                state.copy(privacyMask = !state.privacyMask, lastAudioCue = cue),
                audioCue = cue,
            )
        }
        TradingAction.ToggleAudioMute -> {
            val nextSfx = !state.sfxEnabled
            ReduceResult(state.copy(sfxEnabled = nextSfx, bgmEnabled = nextSfx))
        }
        is TradingAction.AskVoiceQuestion -> handleAskVoiceQuestion(state, action.question)
        TradingAction.DismissAiBrief -> handleDismissAiBrief(state)
        is TradingAction.MarketTickReceived -> handleMarketTick(state, action.snapshot, action.ringWrites)

        // V4 / V5 Concept B: 12-Slot Obsidian Dock, 3-Layer K-Line Monoliths & Live Feeds
        is TradingAction.SetPresentationMode -> handleSetPresentationMode(state, action.mode)
        is TradingAction.PullOutSlab -> handlePullOutSlab(state, action.slotIndex)
        is TradingAction.DockSlab -> handleDockSlab(state, action.slotIndex)
        TradingAction.DockAllSlabs -> handleDockAllSlabs(state)
        is TradingAction.SelectSlot -> handleSelectSlot(state, action.slotIndex)
        is TradingAction.CycleActiveSlot -> handleCycleActiveSlot(state, action.step)
        is TradingAction.UpdateSlabPose -> handleUpdateSlabPose(state, action)
        is TradingAction.UpdateVaultPose -> handleUpdateVaultPose(state, action)
        TradingAction.ResetAllPoses -> handleResetAllPoses(state)
        is TradingAction.ApplyLiveFeedBatch ->
            handleApplyLiveFeedBatch(state, action.updates, action.syncedAtMs, action.klineSeries)
        is TradingAction.ApplyLiveKlineBatch ->
            handleApplyLiveKlineBatch(state, action.series, action.syncedAtMs)
        is TradingAction.SetArtTheme -> handleSetArtTheme(state, action.theme)
        is TradingAction.SetSculptureMode -> handleSetSculptureMode(state, action.mode)
        is TradingAction.SetHighTechMode -> handleSetHighTechMode(state, action.mode)

        // V10 Shared Space Multi-Window, Multi-Timeframe & Technical Attribution
        is TradingAction.SetKlineTimeframe -> handleSetKlineTimeframe(state, action.timeframe)
        is TradingAction.OpenVolumetricWindow -> handleOpenVolumetricWindow(state, action.symbol)
        is TradingAction.CloseVolumetricWindow -> handleCloseVolumetricWindow(state, action.symbol)
        is TradingAction.SetOverheadRowPreset -> handleSetOverheadRowPreset(state, action.symbols)
        is TradingAction.SetIntelWindowOpen -> handleSetIntelWindowOpen(state, action.open)
        is TradingAction.SetImmersiveHallActive -> handleSetImmersiveHallActive(state, action.active)
        is TradingAction.AddQuickPriceAlert -> handleAddQuickPriceAlert(state, action)
        is TradingAction.TriggerSymbolBreakoutDemo -> handleTriggerSymbolBreakoutDemo(state, action.symbol)
    }

    // -------------------------------------------------------------------------
    // V4 / V5 Concept B Handlers
    // -------------------------------------------------------------------------

    private fun handleSetArtTheme(
        state: TradingUiState,
        theme: SpatialArtTheme,
    ): ReduceResult {
        val cue = createCue(AssetManifest.Audio.SFX_UI_CLICK, state.vaultPose.pos)
        val updated = state.copy(
            artTheme = theme,
            lastAudioCue = cue,
        )
        return ReduceResult(updated, audioCue = cue, shouldPersist = true)
    }

    private fun handleSetSculptureMode(
        state: TradingUiState,
        mode: SculptureMode,
    ): ReduceResult {
        val cue = createCue(AssetManifest.Audio.SFX_UI_CLICK, state.vaultPose.pos)
        val updated = state.copy(
            sculptureMode = mode,
            lastAudioCue = cue,
        )
        return ReduceResult(updated, audioCue = cue, shouldPersist = true)
    }

    private fun handleSetHighTechMode(
        state: TradingUiState,
        mode: HighTechMode,
    ): ReduceResult {
        val cue = createCue(AssetManifest.Audio.SFX_UI_CLICK, state.vaultPose.pos)
        val updated = state.copy(
            highTechMode = mode,
            lastAudioCue = cue,
        )
        return ReduceResult(updated, audioCue = cue, shouldPersist = true)
    }

    private fun handleSetPresentationMode(
        state: TradingUiState,
        mode: VaultPresentationMode,
    ): ReduceResult {
        val nextVaultPos = defaultAnchorForMode(mode)
        val nextSlots = when (mode) {
            VaultPresentationMode.DESK_SCULPTURE -> {
                val targetActive = state.activeSlotIndex.coerceIn(0, (state.vaultSlots.size - 1).coerceAtLeast(0))
                state.vaultSlots.map {
                    it.copy(isPulledOut = (it.slotIndex == targetActive), customPos = null, customRot = null)
                }
            }
            VaultPresentationMode.LEVITATING_HALO -> {
                val targetActive = state.activeSlotIndex.coerceIn(0, (state.vaultSlots.size - 1).coerceAtLeast(0))
                state.vaultSlots.map {
                    it.copy(isPulledOut = (it.slotIndex == targetActive), customPos = null, customRot = null)
                }
            }
            VaultPresentationMode.FLOATING_WINDOWS -> {
                val featured = state.featuredWindowSlots.toSet()
                state.vaultSlots.map { slot ->
                    slot.copy(
                        isPulledOut = slot.slotIndex in featured,
                        customPos = null,
                        customRot = null,
                    )
                }
            }
        }

        val cue = createCue(AssetManifest.Audio.SFX_ARC_MORPH, nextVaultPos)
        val updated = state.copy(
            presentationMode = mode,
            expandedArc = mode == VaultPresentationMode.FLOATING_WINDOWS,
            vaultPose = state.vaultPose.copy(pos = nextVaultPos, rot = Quat4()),
            vaultSlots = nextSlots,
            pullOutAnimSeq = pullOutSeq.incrementAndGet(),
            lastAudioCue = cue,
        )
        return ReduceResult(updated, audioCue = cue, shouldPersist = true)
    }

    private fun handlePullOutSlab(state: TradingUiState, slotIndex: Int): ReduceResult {
        if (slotIndex !in state.vaultSlots.indices) return ReduceResult(state)
        val targetSlot = state.vaultSlots[slotIndex]
        val nextSlots = state.vaultSlots.map { slot ->
            if (slot.slotIndex == slotIndex) slot.copy(isPulledOut = true) else slot
        }
        val snap = state.slotSnapshots[targetSlot.symbol] ?: simulator.getSnapshot(targetSlot.symbol)
        val cue = createCue(AssetManifest.Audio.SFX_CRYSTAL_SEAT, targetSlot.customPos ?: state.vaultPose.pos)

        val updated = state.copy(
            vaultSlots = nextSlots,
            activeSlotIndex = slotIndex,
            leftCube = if (snap != null) state.leftCube.copy(symbol = targetSlot.symbol, snapshot = snap) else state.leftCube,
            pullOutAnimSeq = pullOutSeq.incrementAndGet(),
            lastAudioCue = cue,
        )
        return ReduceResult(updated, audioCue = cue, shouldPersist = true)
    }

    private fun handleCycleActiveSlot(state: TradingUiState, step: Int): ReduceResult {
        val count = state.vaultSlots.size
        if (count == 0) return ReduceResult(state)
        val nextIndex = ((state.activeSlotIndex + step) % count + count) % count
        val targetSlot = state.vaultSlots[nextIndex]
        val snap = state.slotSnapshots[targetSlot.symbol] ?: simulator.getSnapshot(targetSlot.symbol)

        val nextSlots = if (state.presentationMode == VaultPresentationMode.FLOATING_WINDOWS) {
            state.vaultSlots
        } else {
            state.vaultSlots.map { slot ->
                slot.copy(isPulledOut = slot.slotIndex == nextIndex)
            }
        }

        val nextFeatured = if (state.presentationMode == VaultPresentationMode.FLOATING_WINDOWS) {
            val leftIdx = ((nextIndex - 1) % count + count) % count
            val rightIdx = (nextIndex + 1) % count
            listOf(leftIdx, nextIndex, rightIdx)
        } else {
            state.featuredWindowSlots
        }

        val cue = createCue(AssetManifest.Audio.SFX_CRYSTAL_SEAT, TradingConstants.HERO_MONOLITH_POS)
        val updated = state.copy(
            activeSlotIndex = nextIndex,
            vaultSlots = nextSlots,
            featuredWindowSlots = nextFeatured,
            leftCube = if (snap != null) state.leftCube.copy(symbol = targetSlot.symbol, snapshot = snap) else state.leftCube,
            pullOutAnimSeq = pullOutSeq.incrementAndGet(),
            lastAudioCue = cue,
        )
        return ReduceResult(updated, audioCue = cue, shouldPersist = true)
    }

    private fun handleDockSlab(state: TradingUiState, slotIndex: Int): ReduceResult {
        if (slotIndex !in state.vaultSlots.indices) return ReduceResult(state)
        val nextSlots = state.vaultSlots.map { slot ->
            if (slot.slotIndex == slotIndex) {
                slot.copy(isPulledOut = false, customPos = null, customRot = null, anchorUuid = null)
            } else {
                slot
            }
        }
        val nextActive = nextSlots.firstOrNull { it.isPulledOut }?.slotIndex ?: slotIndex
        val cue = createCue(AssetManifest.Audio.SFX_UI_CLICK, state.vaultPose.pos)
        val updated = state.copy(
            vaultSlots = nextSlots,
            activeSlotIndex = nextActive,
            pullOutAnimSeq = pullOutSeq.incrementAndGet(),
            lastAudioCue = cue,
        )
        return ReduceResult(updated, audioCue = cue, shouldPersist = true)
    }

    private fun handleDockAllSlabs(state: TradingUiState): ReduceResult {
        val nextSlots = state.vaultSlots.map { slot ->
            slot.copy(isPulledOut = false, customPos = null, customRot = null, anchorUuid = null)
        }
        val cue = createCue(AssetManifest.Audio.SFX_UI_CLICK, state.vaultPose.pos)
        val updated = state.copy(
            vaultSlots = nextSlots,
            pullOutAnimSeq = pullOutSeq.incrementAndGet(),
            lastAudioCue = cue,
        )
        return ReduceResult(updated, audioCue = cue, shouldPersist = true)
    }

    private fun handleSelectSlot(state: TradingUiState, slotIndex: Int): ReduceResult {
        if (slotIndex !in state.vaultSlots.indices) return ReduceResult(state)
        val target = state.vaultSlots[slotIndex]
        val snap = state.slotSnapshots[target.symbol] ?: simulator.getSnapshot(target.symbol)
        val cue = createCue(AssetManifest.Audio.SFX_UI_CLICK, state.vaultPose.pos)
        val updated = state.copy(
            activeSlotIndex = slotIndex,
            leftCube = if (snap != null) state.leftCube.copy(symbol = target.symbol, snapshot = snap) else state.leftCube,
            lastAudioCue = cue,
        )
        return ReduceResult(updated, audioCue = cue)
    }

    private fun handleUpdateSlabPose(
        state: TradingUiState,
        action: TradingAction.UpdateSlabPose,
    ): ReduceResult {
        if (action.slotIndex !in state.vaultSlots.indices) return ReduceResult(state)
        val nextSlots = state.vaultSlots.map { slot ->
            if (slot.slotIndex == action.slotIndex) {
                slot.copy(
                    isPulledOut = true,
                    customPos = action.pos,
                    customRot = action.rot,
                    anchorUuid = action.anchorUuid ?: slot.anchorUuid,
                )
            } else {
                slot
            }
        }
        val updated = state.copy(
            vaultSlots = nextSlots,
            activeSlotIndex = action.slotIndex,
        )
        return ReduceResult(updated, shouldPersist = true)
    }

    private fun handleUpdateVaultPose(
        state: TradingUiState,
        action: TradingAction.UpdateVaultPose,
    ): ReduceResult {
        val updated = state.copy(
            vaultPose = VaultWorldPose(
                pos = action.pos,
                rot = action.rot,
                anchorUuid = action.anchorUuid ?: state.vaultPose.anchorUuid,
            ),
        )
        return ReduceResult(updated, shouldPersist = true)
    }

    private fun handleResetAllPoses(state: TradingUiState): ReduceResult {
        val resetPose = VaultWorldPose(pos = TradingConstants.VAULT_DESK_ANCHOR, rot = Quat4(), anchorUuid = null)
        val resetSlots = state.vaultSlots.map { slot ->
            slot.copy(
                isPulledOut = slot.slotIndex == 0,
                customPos = null,
                customRot = null,
                anchorUuid = null,
            )
        }
        val cue = createCue(AssetManifest.Audio.SFX_CRYSTAL_SEAT, resetPose.pos)
        val updated = state.copy(
            presentationMode = VaultPresentationMode.DESK_SCULPTURE,
            expandedArc = false,
            vaultPose = resetPose,
            vaultSlots = resetSlots,
            activeSlotIndex = 0,
            featuredWindowSlots = DEFAULT_FEATURED_WINDOW_SLOTS,
            pullOutAnimSeq = pullOutSeq.incrementAndGet(),
            lastAudioCue = cue,
        )
        return ReduceResult(updated, audioCue = cue, shouldPersist = true)
    }

    private fun handleApplyLiveFeedBatch(
        state: TradingUiState,
        updates: Map<String, LiveQuoteData>,
        syncedAtMs: Long,
        incomingKlines: Map<String, KlineSeriesData>,
    ): ReduceResult {
        if (updates.isEmpty() && incomingKlines.isEmpty()) {
            val anyExistingLive = state.vaultSlots.any { it.liveSource != LiveFeedSource.SIMULATED } ||
                state.klineSeries.values.any { it.liveSource != LiveFeedSource.SIMULATED }
            val summary = if (anyExistingLive) state.liveFeedSummary else "离线仿真 · 60 根 K 线"
            return ReduceResult(
                state.copy(
                    liveFeedSummary = summary,
                    feedConnected = true,
                    technicalSignals = recomputeTechnicalSignals(state),
                )
            )
        }

        val updatedSnapshots = LinkedHashMap(state.slotSnapshots)
        for (quote in updates.values) {
            val snap = simulator.applyLiveQuote(quote, syncedAtMs)
            updatedSnapshots[quote.symbol] = snap
        }

        val mergedKlines = LinkedHashMap(state.klineSeries)
        for ((sym, series) in incomingKlines) {
            if (series.bars.isNotEmpty()) {
                mergedKlines[sym] = series
            }
        }

        val updatedSlots = state.vaultSlots.map { slot ->
            val q = updates[slot.symbol]
            val k = mergedKlines[slot.symbol]
            when {
                q != null -> slot.copy(
                    displayName = q.displayName.ifBlank { slot.displayName },
                    price = q.price,
                    change24hPct = q.changePct,
                    liveSource = q.source,
                )
                k != null && k.liveSource != LiveFeedSource.SIMULATED && k.bars.isNotEmpty() -> {
                    val last = k.bars.last()
                    val first = k.bars.first()
                    val pct = if (first.open > 0.0) ((last.close - first.open) / first.open) * 100.0 else slot.change24hPct
                    slot.copy(
                        price = last.close,
                        change24hPct = pct,
                        liveSource = k.liveSource,
                    )
                }
                else -> slot
            }
        }

        val summary = formatLiveFeedSummary(updatedSlots, mergedKlines)
        val leftSnap = updatedSnapshots[state.leftCube.symbol] ?: state.leftCube.snapshot
        val rightSnap = updatedSnapshots[state.rightCube.symbol] ?: state.rightCube.snapshot

        return ReduceResult(
            state.copy(
                vaultSlots = updatedSlots,
                slotSnapshots = updatedSnapshots,
                klineSeries = mergedKlines,
                leftCube = state.leftCube.copy(snapshot = leftSnap),
                rightCube = state.rightCube.copy(snapshot = rightSnap),
                liveFeedSummary = summary,
                lastLiveSyncMs = syncedAtMs,
                feedConnected = true,
                ringBufferWrites = simulator.getAggregateWrites(updatedSnapshots.keys),
                technicalSignals = recomputeTechnicalSignals(
                    state = state,
                    klines = mergedKlines,
                    slots = updatedSlots,
                ),
            )
        )
    }

    private fun handleApplyLiveKlineBatch(
        state: TradingUiState,
        seriesBatch: Map<String, KlineSeriesData>,
        syncedAtMs: Long,
    ): ReduceResult = handleApplyLiveFeedBatch(
        state = state,
        updates = emptyMap(),
        syncedAtMs = syncedAtMs,
        incomingKlines = seriesBatch,
    )

    // -------------------------------------------------------------------------
    // V10 Shared Space Multi-Window, Multi-Timeframe & Technical Attribution
    // -------------------------------------------------------------------------

    private fun handleSetKlineTimeframe(
        state: TradingUiState,
        timeframe: KlineTimeframe,
    ): ReduceResult {
        val updated = state.copy(
            selectedTimeframe = timeframe,
            technicalSignals = recomputeTechnicalSignals(state, timeframe = timeframe),
        )
        return ReduceResult(updated)
    }

    private fun handleOpenVolumetricWindow(
        state: TradingUiState,
        symbol: String,
    ): ReduceResult {
        val target = symbol.trim()
        if (target.isEmpty()) return ReduceResult(state)

        val existing = state.openVolumetricSymbols
        val nextSymbols = if (target in existing) {
            existing
        } else {
            val appended = existing + target
            if (appended.size > SpatialContainerIds.MAX_VOLUMETRIC_WINDOWS) {
                appended.takeLast(SpatialContainerIds.MAX_VOLUMETRIC_WINDOWS)
            } else {
                appended
            }
        }
        val slotIndex = state.vaultSlots.indexOfFirst { it.symbol == target }
        return ReduceResult(
            state.copy(
                openVolumetricSymbols = nextSymbols,
                activeSlotIndex = if (slotIndex >= 0) slotIndex else state.activeSlotIndex,
            )
        )
    }

    private fun handleCloseVolumetricWindow(
        state: TradingUiState,
        symbol: String,
    ): ReduceResult {
        val target = symbol.trim()
        if (state.openVolumetricSymbols.none { it == target }) return ReduceResult(state)
        return ReduceResult(
            state.copy(openVolumetricSymbols = state.openVolumetricSymbols.filterNot { it == target })
        )
    }

    private fun handleSetOverheadRowPreset(
        state: TradingUiState,
        symbols: List<String>,
    ): ReduceResult = ReduceResult(
        state.copy(
            openVolumetricSymbols = symbols.take(SpatialContainerIds.MAX_VOLUMETRIC_WINDOWS),
        )
    )

    private fun handleSetIntelWindowOpen(state: TradingUiState, open: Boolean): ReduceResult =
        ReduceResult(state.copy(intelWindowOpen = open))

    private fun handleSetImmersiveHallActive(state: TradingUiState, active: Boolean): ReduceResult =
        ReduceResult(state.copy(immersiveHallActive = active))

    private fun handleAddQuickPriceAlert(
        state: TradingUiState,
        action: TradingAction.AddQuickPriceAlert,
    ): ReduceResult {
        val symbol = action.symbol.trim()
        if (symbol.isEmpty()) return ReduceResult(state)

        val pctOffset = if (action.pctOffset.isFinite()) action.pctOffset else 0.0
        val basePrice = resolveSlotPrice(state, symbol)
        if (!basePrice.isFinite() || basePrice <= 0.0) return ReduceResult(state)

        val targetPrice = basePrice * (1.0 + pctOffset)
        if (!targetPrice.isFinite() || targetPrice <= 0.0) return ReduceResult(state)

        val triggerType = if (pctOffset >= 0.0) {
            AlertTriggerType.PRICE_CROSS_UP
        } else {
            AlertTriggerType.PRICE_CROSS_DOWN
        }
        val signedPct = String.format(Locale.US, "%+.1f%%", pctOffset * 100.0)
        val label = "$signedPct ${if (pctOffset >= 0.0) "突破" else "跌破"}"

        // Reuse the existing laser-alert commit path so state machines, audio cues and rules stay consistent.
        return handleAddLaserAlert(
            state = state,
            action = TradingAction.AddLaserAlert(
                symbol = symbol,
                targetPrice = targetPrice,
                triggerType = triggerType,
                label = label,
            ),
        )
    }

    private fun handleTriggerSymbolBreakoutDemo(
        state: TradingUiState,
        rawSymbol: String,
    ): ReduceResult {
        val symbol = rawSymbol.trim().ifEmpty {
            state.activeSlot()?.symbol ?: state.leftCube.symbol
        }
        val report = state.technicalSignals[symbol] ?: buildTechnicalSignalReport(state, symbol)

        val bullets = report.summaryBullets
            .filter { it.isNotBlank() }
            .take(3)
            .toMutableList()
        while (bullets.size < 3) {
            bullets.add(
                when (bullets.size) {
                    0 -> "技术结构指标已基于公开 K 线样本计算。"
                    1 -> "支撑、压力与筹码峰均来自公开行情统计。"
                    else -> "本简报仅做行情结构描述，不构成投资建议。"
                }
            )
        }

        val nowMs = System.currentTimeMillis()
        val headline = "$symbol ${report.trendBadgeZh}".take(18)
        val slot = state.vaultSlots.firstOrNull { it.symbol == symbol }
        val sentiment = ((slot?.change24hPct ?: 0.0) / 6.0).coerceIn(-1.0, 1.0).toFloat()
        val brief = AIAnomalyBrief(
            briefId = "breakout-$symbol-$nowMs-${demoAlertSeq.incrementAndGet()}",
            symbol = symbol,
            triggeredAtMs = nowMs,
            headline = headline,
            bullets = bullets.toList(),
            sentimentScore = sentiment,
            sources = listOf("公开行情 K 线", "技术结构指标统计"),
            disclaimer = COMPLIANCE_DISCLAIMER_EN,
            provider = "local_offline",
            triggerType = AlertTriggerType.PRICE_CROSS_UP,
        )

        val wing = when {
            state.leftCube.symbol == symbol -> WingSlot.LEFT
            state.rightCube.symbol == symbol -> WingSlot.RIGHT
            else -> state.focusedWing
        }
        val cue = createCue(AssetManifest.Audio.SFX_AMBER_ALERT, state.cubeFor(wing).anchorPos)
        return ReduceResult(
            nextState = state.copy(
                alertPulseSeq = pulseSeq.incrementAndGet(),
                alertPulseWing = wing,
                lastAlertSymbol = symbol,
                activeBrief = brief,
                lastAudioCue = cue,
            ),
            audioCue = cue,
        )
    }

    private fun recomputeTechnicalSignals(
        state: TradingUiState,
        klines: Map<String, KlineSeriesData> = state.klineSeries,
        slots: List<VaultSlabState> = state.vaultSlots,
        timeframe: KlineTimeframe = state.selectedTimeframe,
    ): Map<String, TechnicalSignalReport> {
        val symbols = if (slots.isNotEmpty()) {
            slots.map { it.symbol }.distinct()
        } else {
            MarketSimulatorEngine.PRO_WATCHLIST
        }
        val out = LinkedHashMap<String, TechnicalSignalReport>(symbols.size)
        for (symbol in symbols) {
            val slot = slots.firstOrNull { it.symbol == symbol }
            val series = klines[symbol]
            val price = slot?.price?.takeIf { it.isFinite() && it > 0.0 }
                ?: series?.bars?.lastOrNull()?.close
                ?: resolveSlotPrice(state, symbol)
            out[symbol] = TechnicalSignalAnalyzer.analyze(
                symbol = symbol,
                timeframe = timeframe,
                series = series,
                livePrice = price,
                change24hPct = slot?.change24hPct ?: 0.0,
            )
        }
        return out
    }

    private fun buildTechnicalSignalReport(
        state: TradingUiState,
        symbol: String,
    ): TechnicalSignalReport {
        val slot = state.vaultSlots.firstOrNull { it.symbol == symbol }
        val series = state.klineSeries[symbol]
        val price = slot?.price?.takeIf { it.isFinite() && it > 0.0 }
            ?: series?.bars?.lastOrNull()?.close
            ?: resolveSlotPrice(state, symbol)
        return TechnicalSignalAnalyzer.analyze(
            symbol = symbol,
            timeframe = state.selectedTimeframe,
            series = series,
            livePrice = price,
            change24hPct = slot?.change24hPct ?: 0.0,
        )
    }

    private fun resolveSlotPrice(state: TradingUiState, symbol: String): Double {
        state.vaultSlots.firstOrNull { it.symbol == symbol }?.price
            ?.takeIf { it.isFinite() && it > 0.0 }
            ?.let { return it }
        state.slotSnapshots[symbol]?.lastPrice
            ?.takeIf { it.isFinite() && it > 0.0 }
            ?.let { return it }
        state.klineSeries[symbol]?.bars?.lastOrNull()?.close
            ?.takeIf { it.isFinite() && it > 0.0 }
            ?.let { return it }
        return MarketSimulatorEngine.symbolSpec(symbol).basePrice
    }

    private fun formatLiveFeedSummary(
        slots: List<VaultSlabState>,
        klines: Map<String, KlineSeriesData>,
    ): String {
        val sources = HashSet<LiveFeedSource>()
        slots.forEach { if (it.liveSource != LiveFeedSource.SIMULATED) sources.add(it.liveSource) }
        klines.values.forEach { if (it.liveSource != LiveFeedSource.SIMULATED) sources.add(it.liveSource) }

        val hasSina = LiveFeedSource.LIVE_SINA in sources
        val hasEastMoney = LiveFeedSource.LIVE_EASTMONEY in sources
        val hasTencent = LiveFeedSource.LIVE_TENCENT in sources
        val cryptoName = when {
            LiveFeedSource.LIVE_OKX in sources -> "OKX"
            LiveFeedSource.LIVE_GATE in sources -> "Gate"
            LiveFeedSource.LIVE_BINANCE in sources -> "Binance"
            else -> null
        }
        val eqSummary = when {
            hasTencent -> "腾讯财经"
            hasSina -> "新浪财经"
            hasEastMoney -> "东方财富"
            else -> null
        }

        return when {
            eqSummary != null && cryptoName != null -> "● LIVE $eqSummary · $cryptoName 真实 60 根 K 线"
            eqSummary != null -> "● LIVE $eqSummary 真实 60 根 K 线"
            cryptoName != null -> "● LIVE $cryptoName 真实 60 根 K 线"
            else -> "离线仿真 · 60 根 K 线"
        }
    }

    // -------------------------------------------------------------------------
    // Core / Backwards-Compatible Cube, Alert & AI Handlers
    // -------------------------------------------------------------------------

    private fun handleFocusWing(state: TradingUiState, wing: WingSlot): ReduceResult {
        val other = if (wing == WingSlot.LEFT) WingSlot.RIGHT else WingSlot.LEFT
        gazeControllers.getValue(wing).forceMode(GazeLodMode.FOCUSED_90HZ)
        gazeControllers.getValue(other).forceMode(GazeLodMode.PERIPHERAL_30HZ)

        val smFocus = stateMachines.getValue(wing)
        if (smFocus.getState() == CubeSpatialState.PERIPHERAL_GUARD) {
            smFocus.dispatch(CubeStateEvent.GazeFocusLocked)
        }
        val smOther = stateMachines.getValue(other)
        if (smOther.getState() == CubeSpatialState.GAZE_INSPECT) {
            smOther.dispatch(CubeStateEvent.GazeAwayTimeout)
        }

        val cue = createCue(AssetManifest.Audio.SFX_UI_CLICK, state.cubeFor(wing).anchorPos)
        val updated = state.copy(
            focusedWing = wing,
            leftCube = syncWingFromControllers(state.leftCube, wing == WingSlot.LEFT),
            rightCube = syncWingFromControllers(state.rightCube, wing == WingSlot.RIGHT),
            lastAudioCue = cue,
        )
        return ReduceResult(updated, audioCue = cue)
    }

    private fun handleSetGazeState(
        state: TradingUiState,
        wing: WingSlot,
        isGazing: Boolean,
        nowMs: Long,
    ): ReduceResult {
        val controller = gazeControllers.getValue(wing)
        val snap = controller.updateGaze(isGazing, nowMs)
        val sm = stateMachines.getValue(wing)

        if (snap.mode == GazeLodMode.FOCUSED_90HZ && sm.getState() == CubeSpatialState.PERIPHERAL_GUARD) {
            sm.dispatch(CubeStateEvent.GazeFocusLocked, nowMs)
        } else if (snap.mode == GazeLodMode.PERIPHERAL_30HZ && sm.getState() == CubeSpatialState.GAZE_INSPECT) {
            sm.dispatch(CubeStateEvent.GazeAwayTimeout, nowMs)
        }

        val nextFocused = if (isGazing && snap.mode == GazeLodMode.FOCUSED_90HZ) wing else state.focusedWing
        val updated = updateWing(state, wing) { cube ->
            cube.copy(
                lodMode = snap.mode,
                spatialState = sm.getState(),
                isGazeHovered = isGazing,
                inspectCell = if (!isGazing) null else cube.inspectCell,
            )
        }.copy(focusedWing = nextFocused)

        return ReduceResult(updated)
    }

    private fun handleRotateFace(
        state: TradingUiState,
        wing: WingSlot,
        forward: Boolean,
    ): ReduceResult {
        val sm = stateMachines.getValue(wing)
        ensureGazeInspect(sm, wing)
        sm.dispatch(CubeStateEvent.RotateStart(forward))
        val nextFace = sm.getActiveFace()
        sm.dispatch(CubeStateEvent.RotateComplete)

        val cue = createCue(AssetManifest.Audio.SFX_CUBE_RATCHET, state.cubeFor(wing).anchorPos)
        val updated = updateWing(state, wing) { cube ->
            cube.copy(
                activeFace = nextFace,
                spatialState = sm.getState(),
                lodMode = GazeLodMode.FOCUSED_90HZ,
                isGazeHovered = true,
                rotationStepSeq = rotationSeq.incrementAndGet(),
            )
        }.copy(focusedWing = wing, lastAudioCue = cue)

        return ReduceResult(updated, audioCue = cue)
    }

    private fun handleSelectFace(
        state: TradingUiState,
        wing: WingSlot,
        face: CubeFaceId,
    ): ReduceResult {
        val sm = stateMachines.getValue(wing)
        ensureGazeInspect(sm, wing)
        var guard = 0
        while (sm.getActiveFace() != face && guard < 4) {
            sm.dispatch(CubeStateEvent.RotateStart(forward = true))
            sm.dispatch(CubeStateEvent.RotateComplete)
            guard += 1
        }

        val cue = createCue(AssetManifest.Audio.SFX_CUBE_RATCHET, state.cubeFor(wing).anchorPos)
        val updated = updateWing(state, wing) { cube ->
            cube.copy(
                activeFace = face,
                spatialState = sm.getState(),
                lodMode = GazeLodMode.FOCUSED_90HZ,
                rotationStepSeq = rotationSeq.incrementAndGet(),
            )
        }.copy(focusedWing = wing, lastAudioCue = cue)

        return ReduceResult(updated, audioCue = cue)
    }

    private fun handleSelectSymbol(
        state: TradingUiState,
        wing: WingSlot,
        symbol: String,
    ): ReduceResult {
        val allowed = MarketSimulatorEngine.watchlistForTier(state.tier)
        val resolvedSymbol = if (symbol in allowed) symbol else allowed.first()
        simulator.ensureSymbol(resolvedSymbol)
        val snap = simulator.getSnapshot(resolvedSymbol) ?: simulator.tickSymbol(resolvedSymbol)

        val matchingSlot = state.vaultSlots.indexOfFirst { it.symbol == resolvedSymbol }
        val cue = createCue(AssetManifest.Audio.SFX_CRYSTAL_SEAT, state.cubeFor(wing).anchorPos)
        val updated = updateWing(state, wing) { cube ->
            cube.copy(
                symbol = resolvedSymbol,
                snapshot = snap,
                inspectCell = null,
                activeAlert = null,
            )
        }.copy(
            focusedWing = wing,
            activeSlotIndex = if (matchingSlot >= 0) matchingSlot else state.activeSlotIndex,
            slotSnapshots = state.slotSnapshots + (resolvedSymbol to snap),
            ringBufferWrites = simulator.getAggregateWrites(
                listOf(state.leftCube.symbol, state.rightCube.symbol, resolvedSymbol).distinct(),
            ),
            lastAudioCue = cue,
        )
        return ReduceResult(updated, audioCue = cue)
    }

    private fun handleInspectCell(
        state: TradingUiState,
        action: TradingAction.InspectCell,
    ): ReduceResult {
        val cell = action.cell
        if (cell == null) {
            val cleared = state.copy(
                leftCube = state.leftCube.copy(inspectCell = null),
                rightCube = state.rightCube.copy(inspectCell = null),
            )
            return ReduceResult(cleared)
        }
        val updated = updateWing(state, cell.wing) { cube ->
            cube.copy(inspectCell = cell, isGazeHovered = true, lodMode = GazeLodMode.FOCUSED_90HZ)
        }.copy(focusedWing = cell.wing)
        return ReduceResult(updated)
    }

    private fun handleAddLaserAlert(
        state: TradingUiState,
        action: TradingAction.AddLaserAlert,
    ): ReduceResult {
        val wing = if (state.rightCube.symbol == action.symbol) WingSlot.RIGHT else WingSlot.LEFT
        val sm = stateMachines.getValue(wing)
        ensureGazeInspect(sm, wing)
        sm.dispatch(CubeStateEvent.PinchLaserStart)

        val currentPrice = state.slotSnapshots[action.symbol]?.lastPrice
            ?: state.cubeFor(wing).snapshot?.lastPrice
            ?: MarketSimulatorEngine.symbolSpec(action.symbol).basePrice
        alertEngine.createPriceLaserRule(
            symbol = action.symbol,
            targetPrice = action.targetPrice,
            currentPrice = currentPrice,
            triggerType = action.triggerType,
            label = action.label,
        )
        sm.dispatch(CubeStateEvent.LaserAlertCommitted)

        val rules = alertEngine.getRules()
        val cue = createCue(AssetManifest.Audio.SFX_LASER_LOCK, state.cubeFor(wing).anchorPos)
        val updated = updateWing(state, wing) { cube ->
            cube.copy(spatialState = sm.getState())
        }.copy(
            alertRules = rules,
            vaultSlots = syncSlotAlertFlags(state.vaultSlots, rules),
            lastAudioCue = cue,
        )
        return ReduceResult(updated, audioCue = cue)
    }

    private fun handleRemoveLaserAlert(state: TradingUiState, ruleId: String): ReduceResult {
        alertEngine.removeRule(ruleId)
        val rules = alertEngine.getRules()
        val cue = createCue(AssetManifest.Audio.SFX_UI_CLICK, state.cubeFor(state.focusedWing).anchorPos)
        return ReduceResult(
            state.copy(
                alertRules = rules,
                vaultSlots = syncSlotAlertFlags(state.vaultSlots, rules),
                lastAudioCue = cue,
            ),
            audioCue = cue,
        )
    }

    private fun handleToggleLaserAlert(state: TradingUiState, ruleId: String): ReduceResult {
        alertEngine.toggleRule(ruleId)
        val rules = alertEngine.getRules()
        val cue = createCue(AssetManifest.Audio.SFX_UI_CLICK, state.cubeFor(state.focusedWing).anchorPos)
        return ReduceResult(
            state.copy(
                alertRules = rules,
                vaultSlots = syncSlotAlertFlags(state.vaultSlots, rules),
                lastAudioCue = cue,
            ),
            audioCue = cue,
        )
    }

    private fun handleTriggerDemoAnomaly(
        state: TradingUiState,
        wing: WingSlot,
        kind: AnomalyKind,
    ): ReduceResult {
        val cube = state.cubeFor(wing)
        val prevSnapshot = cube.snapshot
        val prevPrice = prevSnapshot?.lastPrice ?: MarketSimulatorEngine.symbolSpec(cube.symbol).basePrice
        val nowMs = System.currentTimeMillis()

        val anomalySnap = simulator.injectAnomaly(cube.symbol, kind, nowMs)
        val evaluated = alertEngine.evaluate(
            snapshot = anomalySnap,
            previousPriceOverride = prevPrice,
            previousSnapshotOverride = prevSnapshot,
        )

        val triggerType = when (kind) {
            AnomalyKind.BREAKOUT_SPIKE -> AlertTriggerType.PRICE_CROSS_UP
            AnomalyKind.FLASH_CRASH -> AlertTriggerType.PRICE_CROSS_DOWN
            AnomalyKind.WHALE_PULL -> AlertTriggerType.WHALE_PULL
            AnomalyKind.VOLUME_SURGE -> AlertTriggerType.VOL_SPIKE
        }

        val event = evaluated.firstOrNull() ?: AlertTriggerEvent(
            eventId = "demo-${cube.symbol}-$nowMs-${demoAlertSeq.incrementAndGet()}",
            rule = alertEngine.getRules(cube.symbol).firstOrNull() ?: alertEngine.createPriceLaserRule(
                symbol = cube.symbol,
                targetPrice = anomalySnap.lastPrice,
                currentPrice = prevPrice,
                triggerType = triggerType,
                label = "${cube.symbol} ${kind.name}",
                nowMs = nowMs,
            ),
            symbol = cube.symbol,
            triggeredAtMs = nowMs,
            currentPrice = anomalySnap.lastPrice,
            previousPrice = prevPrice,
            triggerReason = when (kind) {
                AnomalyKind.BREAKOUT_SPIKE -> "${cube.symbol} +2.4% breakout surge detected"
                AnomalyKind.FLASH_CRASH -> "${cube.symbol} -2.5% liquidity flush detected"
                AnomalyKind.WHALE_PULL -> "${cube.symbol} bid whale wall abruptly pulled"
                AnomalyKind.VOLUME_SURGE -> "${cube.symbol} 5.5x 1m volume spike detected"
            },
            severity = "critical",
        )

        return applyAlertEvent(
            state = state,
            wing = wing,
            snapshot = anomalySnap,
            event = event,
            explicitTriggerType = triggerType,
        )
    }

    private fun handleToggleExpandedArc(state: TradingUiState): ReduceResult {
        val expanding = !state.expandedArc
        val focusedWing = state.focusedWing
        val sm = stateMachines.getValue(focusedWing)

        if (expanding) {
            ensureGazeInspect(sm, focusedWing)
            sm.dispatch(CubeStateEvent.StretchExpandArc)
        } else {
            sm.dispatch(CubeStateEvent.CollapseToDesk)
            sm.dispatch(CubeStateEvent.GazeFocusLocked)
        }

        val leftAnchor = if (expanding) {
            Vec3(-0.28f, TradingConstants.EXPANDED_ARC_ANCHOR.y, TradingConstants.EXPANDED_ARC_ANCHOR.z)
        } else {
            WingSlot.LEFT.defaultAnchor
        }
        val rightAnchor = if (expanding) {
            Vec3(0.28f, TradingConstants.EXPANDED_ARC_ANCHOR.y, TradingConstants.EXPANDED_ARC_ANCHOR.z)
        } else {
            WingSlot.RIGHT.defaultAnchor
        }

        val nextMode = if (expanding) VaultPresentationMode.FLOATING_WINDOWS else VaultPresentationMode.DESK_SCULPTURE
        val cue = createCue(AssetManifest.Audio.SFX_ARC_MORPH, TradingConstants.EXPANDED_ARC_ANCHOR)
        val updated = state.copy(
            expandedArc = expanding,
            presentationMode = nextMode,
            leftCube = state.leftCube.copy(
                anchorPos = leftAnchor,
                spatialState = if (focusedWing == WingSlot.LEFT) sm.getState() else state.leftCube.spatialState,
            ),
            rightCube = state.rightCube.copy(
                anchorPos = rightAnchor,
                spatialState = if (focusedWing == WingSlot.RIGHT) sm.getState() else state.rightCube.spatialState,
            ),
            lastAudioCue = cue,
        )
        return ReduceResult(updated, audioCue = cue, shouldPersist = true)
    }

    private fun handleSetTier(state: TradingUiState, tier: SubscriptionTier): ReduceResult {
        val allowed = MarketSimulatorEngine.watchlistForTier(tier)
        val leftSym = if (state.leftCube.symbol in allowed) state.leftCube.symbol else allowed.first()
        val rightSym = if (state.rightCube.symbol in allowed) state.rightCube.symbol else allowed.last()
        val quota = aiService.getQuotaStatus(tier)

        val cue = createCue(AssetManifest.Audio.SFX_UI_CLICK, state.cubeFor(state.focusedWing).anchorPos)
        val updated = state.copy(
            tier = tier,
            leftCube = state.leftCube.copy(
                symbol = leftSym,
                snapshot = simulator.getSnapshot(leftSym) ?: state.leftCube.snapshot,
            ),
            rightCube = state.rightCube.copy(
                symbol = rightSym,
                snapshot = simulator.getSnapshot(rightSym) ?: state.rightCube.snapshot,
            ),
            freeAiQuotaRemaining = if (quota.isUnlimited) Int.MAX_VALUE else quota.remaining,
            feedLabel = feedLabelFor(tier),
            lastAudioCue = cue,
        )
        return ReduceResult(updated, audioCue = cue)
    }

    private fun handleAskVoiceQuestion(state: TradingUiState, question: String): ReduceResult {
        if (question.isBlank()) return ReduceResult(state)
        val targetSymbol = state.activeBrief?.symbol
            ?: state.activeSlot()?.symbol
            ?: state.cubeFor(state.focusedWing).symbol
        val snap = state.slotSnapshots[targetSymbol] ?: simulator.getSnapshot(targetSymbol) ?: simulator.tickSymbol(targetSymbol)

        val qa = aiService.askVoiceFollowUp(
            question = question,
            snapshot = snap,
            brief = state.activeBrief,
        )
        val cue = createCue(AssetManifest.Audio.SFX_UI_CLICK, state.vaultPose.pos)
        val updated = state.copy(
            voiceQaHistory = (state.voiceQaHistory + qa).takeLast(8),
            lastAudioCue = cue,
        )
        return ReduceResult(updated, audioCue = cue)
    }

    private fun handleDismissAiBrief(state: TradingUiState): ReduceResult {
        val wing = state.alertPulseWing
        val sm = stateMachines.getValue(wing)
        sm.dispatch(CubeStateEvent.AiBriefDismissed)

        val cue = createCue(AssetManifest.Audio.SFX_UI_CLICK, state.cubeFor(wing).anchorPos)
        val updated = updateWing(state, wing) { cube ->
            cube.copy(
                spatialState = sm.getState(),
                activeAlert = null,
            )
        }.copy(
            activeBrief = null,
            lastAudioCue = cue,
        )
        return ReduceResult(updated, audioCue = cue)
    }

    private fun handleMarketTick(
        state: TradingUiState,
        snapshot: OrderBookSnapshot3D,
        ringWrites: Long,
    ): ReduceResult {
        val updatedSlots = state.vaultSlots.map { slot ->
            if (slot.symbol == snapshot.symbol && slot.liveSource == LiveFeedSource.SIMULATED) {
                slot.copy(
                    price = snapshot.lastPrice,
                    change24hPct = snapshot.change24hPct,
                )
            } else {
                slot
            }
        }
        val updatedSnapshots = state.slotSnapshots + (snapshot.symbol to snapshot)

        // Only update simulated fallback K-lines on ticks; never overwrite genuine OKX/Tencent/Gate live series
        val existingSeries = state.klineSeries[snapshot.symbol]
        val updatedKlines = if (existingSeries == null || existingSeries.liveSource == LiveFeedSource.SIMULATED) {
            state.klineSeries + (snapshot.symbol to KlineIndicatorCalculator.buildFallbackSeries(snapshot, targetBars = 60))
        } else {
            state.klineSeries
        }

        val matchingWing = when {
            state.leftCube.symbol == snapshot.symbol -> WingSlot.LEFT
            state.rightCube.symbol == snapshot.symbol -> WingSlot.RIGHT
            else -> null
        }

        val prevSnapshot = state.slotSnapshots[snapshot.symbol]
            ?: matchingWing?.let { state.cubeFor(it).snapshot }
        val events = alertEngine.evaluate(
            snapshot = snapshot,
            previousPriceOverride = prevSnapshot?.lastPrice,
            previousSnapshotOverride = prevSnapshot,
        )

        var baseState = state.copy(
            vaultSlots = updatedSlots,
            slotSnapshots = updatedSnapshots,
            klineSeries = updatedKlines,
            ringBufferWrites = ringWrites,
        )
        if (matchingWing != null) {
            baseState = updateWing(baseState, matchingWing) { cube ->
                cube.copy(snapshot = snapshot)
            }
        }

        val firstEvent = events.firstOrNull() ?: return ReduceResult(baseState)
        return applyAlertEvent(
            state = baseState,
            wing = matchingWing ?: WingSlot.LEFT,
            snapshot = snapshot,
            event = firstEvent,
            explicitTriggerType = firstEvent.rule.triggerType,
        )
    }

    private fun applyAlertEvent(
        state: TradingUiState,
        wing: WingSlot,
        snapshot: OrderBookSnapshot3D,
        event: AlertTriggerEvent,
        explicitTriggerType: AlertTriggerType,
    ): ReduceResult {
        val sm = stateMachines.getValue(wing)
        if (sm.getState() == CubeSpatialState.ANCHOR_INIT) {
            sm.dispatch(CubeStateEvent.WsConnected, event.triggeredAtMs)
        }
        sm.dispatch(CubeStateEvent.AlertTriggered, event.triggeredAtMs)

        val brief = if (event.rule.autoInvokeDoubaoAI) {
            runCatching {
                aiService.generateAnomalyBrief(
                    snapshot = snapshot,
                    alertEvent = event,
                    triggerType = explicitTriggerType,
                    tier = state.tier,
                    nowMs = event.triggeredAtMs,
                )
            }.getOrNull()
        } else {
            null
        }

        if (brief != null) {
            sm.dispatch(CubeStateEvent.AiBriefReady, event.triggeredAtMs)
        }

        val quota = aiService.getQuotaStatus(state.tier, event.triggeredAtMs)
        val anchor = state.cubeFor(wing).anchorPos
        val cue = if (event.rule.enableSpatialAudio) {
            createCue(AssetManifest.Audio.SFX_AMBER_ALERT, anchor)
        } else {
            null
        }

        val updatedSlots = state.vaultSlots.map { slot ->
            if (slot.symbol == snapshot.symbol) {
                slot.copy(
                    price = snapshot.lastPrice,
                    change24hPct = snapshot.change24hPct,
                    hasAlert = true,
                )
            } else {
                slot
            }
        }

        val updated = updateWing(state, wing) { cube ->
            cube.copy(
                snapshot = snapshot,
                spatialState = sm.getState(),
                lodMode = GazeLodMode.FOCUSED_90HZ,
                activeAlert = event,
            )
        }.copy(
            focusedWing = wing,
            alertRules = alertEngine.getRules(),
            vaultSlots = updatedSlots,
            slotSnapshots = state.slotSnapshots + (snapshot.symbol to snapshot),
            activeBrief = brief ?: state.activeBrief,
            freeAiQuotaRemaining = if (quota.isUnlimited) Int.MAX_VALUE else quota.remaining,
            ringBufferWrites = simulator.getAggregateWrites(
                listOf(state.leftCube.symbol, state.rightCube.symbol).distinct(),
            ),
            lastAudioCue = cue ?: state.lastAudioCue,
            alertPulseSeq = pulseSeq.incrementAndGet(),
            alertPulseWing = wing,
            lastAlertSymbol = event.symbol,
        )

        return ReduceResult(
            nextState = updated,
            audioCue = cue,
            alertEvents = listOf(event),
        )
    }

    private fun ensureGazeInspect(sm: CubeStateMachine, wing: WingSlot) {
        gazeControllers.getValue(wing).forceMode(GazeLodMode.FOCUSED_90HZ)
        when (sm.getState()) {
            CubeSpatialState.ANCHOR_INIT -> {
                sm.dispatch(CubeStateEvent.WsConnected)
                sm.dispatch(CubeStateEvent.GazeFocusLocked)
            }
            CubeSpatialState.PERIPHERAL_GUARD,
            CubeSpatialState.EXPANDED_ARC,
            CubeSpatialState.ALERT_PULSE_BLOOM -> sm.dispatch(CubeStateEvent.GazeFocusLocked)
            CubeSpatialState.AI_BRIEF_OVERLAY -> sm.dispatch(CubeStateEvent.AiBriefDismissed)
            CubeSpatialState.CUBE_ROTATE -> sm.dispatch(CubeStateEvent.RotateComplete)
            CubeSpatialState.LASER_ALERT_SET -> sm.dispatch(CubeStateEvent.LaserAlertCommitted)
            CubeSpatialState.GAZE_INSPECT -> Unit
        }
    }

    private fun syncWingFromControllers(cube: WingCubeUiState, isFocused: Boolean): WingCubeUiState {
        val sm = stateMachines.getValue(cube.wing)
        val gaze = gazeControllers.getValue(cube.wing)
        return cube.copy(
            spatialState = sm.getState(),
            lodMode = gaze.getMode(),
            isGazeHovered = isFocused,
        )
    }

    private fun syncSlotAlertFlags(
        slots: List<VaultSlabState>,
        rules: List<com.picoapp.spatialtradingcube.contract.SpatialAlertRule>,
    ): List<VaultSlabState> {
        val alertSymbols = rules.filter { it.enabled }.map { it.symbol }.toSet()
        return slots.map { slot -> slot.copy(hasAlert = slot.symbol in alertSymbols) }
    }

    private fun updateWing(
        state: TradingUiState,
        wing: WingSlot,
        transform: (WingCubeUiState) -> WingCubeUiState,
    ): TradingUiState = when (wing) {
        WingSlot.LEFT -> state.copy(leftCube = transform(state.leftCube))
        WingSlot.RIGHT -> state.copy(rightCube = transform(state.rightCube))
    }

    private fun createCue(assetPath: String, worldPos: Vec3?): SpatialAudioCue =
        SpatialAudioCue(
            sequenceId = audioSeq.incrementAndGet(),
            assetPath = assetPath,
            worldPosition = worldPos,
        )

    private fun defaultAnchorForMode(mode: VaultPresentationMode): Vec3 = when (mode) {
        VaultPresentationMode.DESK_SCULPTURE -> TradingConstants.VAULT_DESK_ANCHOR
        VaultPresentationMode.LEVITATING_HALO -> TradingConstants.VAULT_LEVITATE_ANCHOR
        VaultPresentationMode.FLOATING_WINDOWS -> TradingConstants.VAULT_WINDOWS_DOCK_ANCHOR
    }

    private fun feedLabelFor(tier: SubscriptionTier): String = when (tier) {
        SubscriptionTier.FREE -> "1s Free L2 (3 Symbols)"
        SubscriptionTier.PRO -> "100ms Pro L2 (12 Slots)"
        SubscriptionTier.ELITE -> "100ms Elite L2 (12 Slots)"
    }

    companion object {
        const val DEFAULT_LIVE_POLL_INTERVAL_MS: Long = 5_000L

        /** 3 flagship live K-line monoliths for FLOATING_WINDOWS panoramic arc: Left=NVDA(2), Center=BTC-USDT(0), Right=SPX(10) */
        val DEFAULT_FEATURED_WINDOW_SLOTS: List<Int> = listOf(2, 0, 10)
    }
}
