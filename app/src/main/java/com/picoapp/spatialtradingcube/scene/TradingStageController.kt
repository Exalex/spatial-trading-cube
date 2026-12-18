package com.picoapp.spatialtradingcube.scene

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.EnvironmentLightingSettingsComponent
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.ImageBasedLightComponent
import com.pico.spatial.core.ecs.ImageBasedLightReceiverComponent
import com.pico.spatial.core.ecs.ImageBasedLightSource
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.PointLightComponent
import com.pico.spatial.core.ecs.System
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.event.SceneEvents
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.ImageBasedLightingGenerationOption
import com.pico.spatial.core.ecs.resource.ImageBasedLightingSampleQuality
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.TextureEncoding
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.lifecycle.Cancellable
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.picoapp.spatialtradingcube.contract.AssetManifest
import com.picoapp.spatialtradingcube.contract.HighTechMode
import com.picoapp.spatialtradingcube.contract.KlineSeriesData
import com.picoapp.spatialtradingcube.contract.RealKlineBar
import com.picoapp.spatialtradingcube.contract.TradingAction
import com.picoapp.spatialtradingcube.contract.TradingConstants
import com.picoapp.spatialtradingcube.contract.TradingUiState
import com.picoapp.spatialtradingcube.contract.VaultSlabState
import com.picoapp.spatialtradingcube.contract.Vec3
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * V12 Photorealistic ~2006 Chinese Securities Brokerage Trading Hall Stage Controller.
 *
 * Harmonizes authentic early-2000s Chinese brokerage architecture with spatial computing:
 * - Far Layer (`z = -3.57m`): Full-wall pitch-black LED Big Board in brushed aluminum housing,
 *   crowned by sculpted crimson "证券交易大厅" + classic red "股市有风险 入市需谨慎" signage,
 *   flanked by red/blue striped institutional pillars, quartz wall clock, notice boards,
 *   perforated steel waiting benches, and vintage beige self-service order kiosks.
 * - Mid Foreground Layer (`y = 1.15m, z = -1.26m`, below eye-level): Floating 44-candle 3D K-line
 *   sculpture using strict Chinese market colors (RED = UP, GREEN = DOWN, AMBER GOLD = MA5) with
 *   matching red/green 3D volume bars — positioned cleanly below the LED wall so zero rows are blocked.
 * - Three cohesive spatial modes:
 *   1. `NYSE_1994_HALL` ("营业部大厅"): Full panoramic 2006 brokerage hall under balanced fluorescent lighting.
 *   2. `TICKER_DESK` ("前排看盘座"): Adds tactile oak-laminate counter with magnetic-card mechanical keyboard,
 *      spiral notebook, white ceramic tea mug, and twin outer-flank Qianlong/Dazhihui beige CRT monitors.
 *   3. `BIG_BOARD_GALLERY` ("夜间大屏"): Dims overhead fluorescent lights & IBL so the pitch-black red/green
 *      LED Big Board and floating 3D candlesticks glow as the sole luminous focal point.
 * - Stationary architecture & wall LED board stay rock-solid under `worldPlacedRoot`; dragging only translates
 *   the foreground 3D K-line cluster (`chartOffsetRoot`) with safe clamping & one-tap reset.
 */
class TradingStageController(
    private val dispatch: (TradingAction) -> Unit,
) {
    val worldPlacedRoot: Entity = Entity().apply { setName("v12_cn2006_world_root") }
    val chartOffsetRoot: Entity = Entity().apply { setName("v12_cn2006_chart_offset_root") }
    val chartStageRoot: Entity = Entity().apply { setName(HERO_SCULPTURE_NAME) }
    private val shellRoot: Entity = Entity().apply { setName("v12_cn2006_hall_root") }
    private val traderDeskRoot: Entity = Entity().apply { setName(TICKER_DESK_ROOT_NAME) }

    private data class CoreModels(
        val iblTex: TextureResource?,
        val candleEmerald: Entity,
        val candleRuby: Entity,
        val wickPlatinum: Entity,
        val maSegGold: Entity,
        val maSegIce: Entity,
        val gridHairline: Entity,
    )

    private data class CandleRig(
        val index: Int,
        val redUp: Entity,
        val greenDown: Entity,
        val wick: Entity,
        val volRed: Entity,
        val volGreen: Entity,
    )

    private val stageScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val modeLoadMutex = Mutex()

    private var iblTexture: TextureResource? = null
    private var iblEntity: Entity? = null
    private var lightsRoot: Entity? = null
    private var keyDirectionalLight: Entity? = null
    private var ceilingFluorescentA: Entity? = null
    private var ceilingFluorescentB: Entity? = null
    private var ledWallBounceLight: Entity? = null
    private var deskTaskLight: Entity? = null

    private val prototypes = mutableListOf<Entity>()
    private val builtModes = mutableSetOf<HighTechMode>()
    private var shellBuilt = false
    private var deskBuilt = false

    private val candleRigs = mutableListOf<CandleRig>()
    private val ma5SegEntities = mutableListOf<Entity>()
    private val ma20SegEntities = mutableListOf<Entity>()
    private val gridHairlineEntities = mutableListOf<Entity>()

    private var latestState: TradingUiState = TradingUiState()
    private var lastAlertPulseSeq: Long = 0L
    private var lastAppliedLightingMode: HighTechMode? = null
    private var initialized = false
    private var disposed = false
    private var registeredSystemLocally = false
    private var updateSubscription: Cancellable? = null

    private var sculptureOffset: Vec3 = Vec3(0f, 0f, 0f)
    private var isDraggingBase = false
    private var lastAppliedVaultPos: Vec3 = TradingConstants.VAULT_DESK_ANCHOR

    private var lightBreathTimeSec: Float = 0f
    private var accentPulseTimerSec: Float = 0f
    private var lightUpdateCooldownSec: Float = 0f
    private var lastAppliedBounceLm: Float = -1f

    private val particleEffects = TradingParticleEffects()

    suspend fun initialize(content: SpatialViewContent, initialState: TradingUiState) {
        if (initialized || disposed) return
        latestState = initialState
        lastAlertPulseSeq = initialState.alertPulseSeq
        lastAppliedVaultPos = initialState.vaultPose.pos

        registerSystem()
        registeredSystemLocally = true

        // 1. Sequentially load shared 3D K-line core .glbs + calibrated ~2006 indoor fluorescent HDR IBL
        val core = loadCoreModelsSequentially()
        if (disposed) return

        // 2. Mount indoor IBL + physically balanced fluorescent & LED-bounce lighting
        core.iblTex?.let { iblTex ->
            iblTexture = iblTex
            val initialIblExp = if (initialState.highTechMode == HighTechMode.BIG_BOARD_GALLERY) 2.5f else 4.15f
            val iblEnt = Entity().apply {
                setName("v12_cn2006_ibl")
                components.set(
                    ImageBasedLightComponent(
                        source = ImageBasedLightSource.Single(iblTex),
                        intensityExponent = initialIblExp,
                    ),
                )
            }
            content.addEntity(iblEnt)
            iblEntity = iblEnt
        }
        mountBrokerageLights(content)

        // 3. Mount stationary world root, movable foreground chart root, and architectural shells
        content.addEntity(worldPlacedRoot)
        worldPlacedRoot.addChild(chartOffsetRoot)
        chartOffsetRoot.addChild(chartStageRoot)
        worldPlacedRoot.addChild(shellRoot)
        worldPlacedRoot.addChild(traderDeskRoot)
        traderDeskRoot.enabled = false

        chartStageRoot.components.get<TransformComponent>()?.position = CN2006_CHART_ANCHOR

        // 4. Build shared 44-candle Red-Up / Green-Down 3D K-Line core
        buildShared3dChartCore(core)
        if (disposed) return

        // 5. Comfortable tap/drag collider on the low-hovering 3D candlestick sculpture
        attachBoxInteraction(chartStageRoot, Vector3(0.76f, 0.44f, 0.20f))

        // 6. Build architectural hall + active mode furniture
        ensureModeBuilt(initialState.highTechMode)
        if (disposed) return

        chartOffsetRoot.components.get<TransformComponent>()?.position = Vector3(0f, 0f, 0f)

        // 7. Subtle ambient motes + LED bounce pulse loop
        particleEffects.initialize(worldPlacedRoot, chartStageRoot)
        updateSubscription?.cancel()
        updateSubscription = content.subscribe(SceneEvents.Update::class.java) { event ->
            if (!disposed) {
                val dt = event.deltaTime.coerceIn(0f, 0.1f)
                particleEffects.tick(dt)
                tickChoreographedLights(dt)
            }
        }

        initialized = true
        applyLightingForMode(initialState.highTechMode)
        syncState(latestState)
    }

    private suspend fun loadCoreModelsSequentially(): CoreModels {
        val iblTex = withContext(Dispatchers.IO) {
            runCatching {
                TextureResource.load(
                    path = AssetManifest.CN2006_BROKERAGE_HDR_ENVMAP,
                    loadType = LoadType.FROM_ASSETS,
                    option = ImageBasedLightingGenerationOption().apply {
                        desiredCubemapFaceSize = 128L
                        sampleQuality = ImageBasedLightingSampleQuality.NORMAL
                        textureEncoding = TextureEncoding.LINEAR
                    },
                )
            }.onFailure { err ->
                Log.w(TAG, "CN2006 HDR IBL load fallback: ${err.message}")
                runCatching {
                    TextureResource.load(
                        path = AssetManifest.STUDIO_HDR_ENVMAP,
                        loadType = LoadType.FROM_ASSETS,
                        option = ImageBasedLightingGenerationOption().apply {
                            desiredCubemapFaceSize = 128L
                            sampleQuality = ImageBasedLightingSampleQuality.NORMAL
                            textureEncoding = TextureEncoding.LINEAR
                        },
                    )
                }.getOrNull()
            }.getOrNull()
        }
        yield()

        val candleEmerald = loadGlbOrFallback(AssetManifest.Models.V9_CANDLE_EMERALD) {
            fallbackCandle(Color4(0.14f, 0.86f, 0.42f, 1f))
        }.also { prototypes += it }; yield()

        val candleRuby = loadGlbOrFallback(AssetManifest.Models.V9_CANDLE_RUBY) {
            fallbackCandle(Color4(0.98f, 0.24f, 0.22f, 1f))
        }.also { prototypes += it }; yield()

        val wickPlatinum = loadGlbOrFallback(AssetManifest.Models.V9_WICK_PLATINUM, ::fallbackWick)
            .also { prototypes += it }; yield()

        val maSegGold = loadGlbOrFallback(AssetManifest.Models.V9_MA_SEG_GOLD) {
            fallbackMaSeg(Color4(1.0f, 0.78f, 0.26f, 1f))
        }.also { prototypes += it }; yield()

        val maSegIce = loadGlbOrFallback(AssetManifest.Models.V9_MA_SEG_ICE) {
            fallbackMaSeg(Color4(0.94f, 0.90f, 0.80f, 1f))
        }.also { prototypes += it }; yield()

        val gridHairline = loadGlbOrFallback(AssetManifest.Models.V9_GRID_HAIRLINE, ::fallbackGridHairline)
            .also { prototypes += it }; yield()

        return CoreModels(
            iblTex = iblTex,
            candleEmerald = candleEmerald,
            candleRuby = candleRuby,
            wickPlatinum = wickPlatinum,
            maSegGold = maSegGold,
            maSegIce = maSegIce,
            gridHairline = gridHairline,
        )
    }

    private suspend fun buildShared3dChartCore(core: CoreModels) {
        chartStageRoot.components.get<TransformComponent>()?.apply {
            position = CN2006_CHART_ANCHOR
            eulerAngles = EulerAngles(0f, 0f, 0f)
            scaleVector = Vector3(1.18f, 1.12f, 1.0f)
        }

        candleRigs.clear()
        for (i in 0 until CANDLE_COUNT) {
            if (disposed) return
            val redUp = cloneOrFallback(core.candleRuby) { fallbackCandle(Color4(0.98f, 0.24f, 0.22f, 1f)) }.also {
                attachSplitIblRecursively(it, iblEntity, defaultScale = 0.44f)
                chartStageRoot.addChild(it)
            }
            val greenDown = cloneOrFallback(core.candleEmerald) { fallbackCandle(Color4(0.14f, 0.86f, 0.42f, 1f)) }.apply {
                enabled = false
            }.also {
                attachSplitIblRecursively(it, iblEntity, defaultScale = 0.44f)
                chartStageRoot.addChild(it)
            }
            val wick = cloneOrFallback(core.wickPlatinum, ::fallbackWick).also {
                attachSplitIblRecursively(it, iblEntity, defaultScale = 0.82f)
                chartStageRoot.addChild(it)
            }
            val volRed = cloneOrFallback(core.candleRuby) { fallbackCandle(Color4(0.95f, 0.25f, 0.22f, 1f)) }.also {
                attachSplitIblRecursively(it, iblEntity, defaultScale = 0.36f)
                chartStageRoot.addChild(it)
            }
            val volGreen = cloneOrFallback(core.candleEmerald) { fallbackCandle(Color4(0.14f, 0.84f, 0.42f, 1f)) }.apply {
                enabled = false
            }.also {
                attachSplitIblRecursively(it, iblEntity, defaultScale = 0.36f)
                chartStageRoot.addChild(it)
            }
            candleRigs += CandleRig(i, redUp, greenDown, wick, volRed, volGreen)
            if (i % 11 == 10) yield()
        }

        ma5SegEntities.clear()
        for (i in 0 until CANDLE_COUNT - 1) {
            val seg = cloneOrFallback(core.maSegGold) { fallbackMaSeg(Color4(1.0f, 0.78f, 0.26f, 1f)) }.also {
                attachSplitIblRecursively(it, iblEntity, defaultScale = 0.78f)
                chartStageRoot.addChild(it)
            }
            ma5SegEntities += seg
        }
        yield()

        ma20SegEntities.clear()
        for (i in 0 until CANDLE_COUNT - 1) {
            val seg = cloneOrFallback(core.maSegIce) { fallbackMaSeg(Color4(0.94f, 0.90f, 0.80f, 1f)) }.apply {
                enabled = false
            }.also {
                attachSplitIblRecursively(it, iblEntity, defaultScale = 0.76f)
                chartStageRoot.addChild(it)
            }
            ma20SegEntities += seg
        }
        yield()

        gridHairlineEntities.clear()
        for (g in 0 until 3) {
            val line = cloneOrFallback(core.gridHairline, ::fallbackGridHairline).apply {
                setName("v12_price_grid_$g")
            }.also {
                attachSplitIblRecursively(it, iblEntity, defaultScale = 0.55f)
                chartStageRoot.addChild(it)
            }
            gridHairlineEntities += line
        }
    }

    private suspend fun ensureModeBuilt(mode: HighTechMode) {
        if (disposed || mode in builtModes) return
        modeLoadMutex.withLock {
            if (disposed || mode in builtModes) return
            if (!shellBuilt) {
                val hallProto = loadGlbOrFallback(AssetManifest.Models.CN2006_BROKERAGE_HALL, ::fallbackBrokerageHall)
                    .also { prototypes += it }
                yield()
                if (disposed) return
                val hallVisual = cloneOrFallback(hallProto, ::fallbackBrokerageHall).apply {
                    setName("v12_cn2006_brokerage_hall_visual")
                }
                attachSplitIblRecursively(hallVisual, iblEntity, defaultScale = 0.76f)
                shellRoot.components.get<TransformComponent>()?.apply {
                    position = Vector3(0f, 0f, 0f)
                    eulerAngles = EulerAngles(0f, 0f, 0f)
                    scaleVector = Vector3(1f, 1f, 1f)
                }
                shellRoot.addChild(hallVisual)
                shellBuilt = true
            }
            if (mode == HighTechMode.TICKER_DESK && !deskBuilt) {
                val deskProto = loadGlbOrFallback(AssetManifest.Models.CN2006_TRADER_DESK, ::fallbackTraderDesk)
                    .also { prototypes += it }
                yield()
                if (disposed) return
                val deskVisual = cloneOrFallback(deskProto, ::fallbackTraderDesk).apply {
                    setName("v12_cn2006_trader_desk_visual")
                }
                attachSplitIblRecursively(deskVisual, iblEntity, defaultScale = 0.80f)
                traderDeskRoot.components.get<TransformComponent>()?.apply {
                    position = Vector3(0f, 0f, -1.04f)
                    eulerAngles = EulerAngles(0f, 0f, 0f)
                    scaleVector = Vector3(1f, 1f, 1f)
                }
                traderDeskRoot.addChild(deskVisual)
                deskBuilt = true
            }
            if (!disposed) {
                builtModes += mode
            }
        }
    }

    fun syncState(state: TradingUiState) {
        val prevActive = latestState.activeSlotIndex
        val prevMode = latestState.highTechMode
        latestState = state
        if (!initialized || disposed) return

        if (state.vaultPose.pos == TradingConstants.VAULT_DESK_ANCHOR &&
            lastAppliedVaultPos != TradingConstants.VAULT_DESK_ANCHOR
        ) {
            sculptureOffset = Vec3(0f, 0f, 0f)
            chartOffsetRoot.components.get<TransformComponent>()?.position = Vector3(0f, 0f, 0f)
        }
        lastAppliedVaultPos = state.vaultPose.pos

        val mode = state.highTechMode
        if (mode !in builtModes) {
            stageScope.launch {
                ensureModeBuilt(mode)
                if (!disposed) syncState(latestState)
            }
        }

        val visible = !state.privacyMask
        val didSwitchTicker = state.activeSlotIndex != prevActive
        val didSwitchMode = mode != prevMode

        chartOffsetRoot.components.get<TransformComponent>()?.position =
            Vector3(sculptureOffset.x, sculptureOffset.y, sculptureOffset.z)

        chartStageRoot.enabled = visible
        shellRoot.enabled = visible
        traderDeskRoot.enabled = visible && mode == HighTechMode.TICKER_DESK && deskBuilt

        if (lastAppliedLightingMode != mode) {
            applyLightingForMode(mode)
        }

        val activeSlot = state.activeSlot() ?: defaultPlaceholderSlab(state.activeSlotIndex)
        val activeSeries = state.klineSeries[activeSlot.symbol]
        syncShared3dCandles(activeSlot, activeSeries, mode)

        if (didSwitchTicker || didSwitchMode) {
            triggerKeynoteLightPulse()
            particleEffects.triggerSlabBurst(
                Vec3(CN2006_CHART_ANCHOR.x, CN2006_CHART_ANCHOR.y, CN2006_CHART_ANCHOR.z),
                isAlert = false,
            )
        }
        if (state.alertPulseSeq > lastAlertPulseSeq) {
            lastAlertPulseSeq = state.alertPulseSeq
            triggerKeynoteLightPulse()
            particleEffects.triggerSlabBurst(
                Vec3(CN2006_CHART_ANCHOR.x, CN2006_CHART_ANCHOR.y, CN2006_CHART_ANCHOR.z),
                isAlert = true,
            )
        }
    }

    private fun applyLightingForMode(mode: HighTechMode) {
        lastAppliedLightingMode = mode
        val isNight = mode == HighTechMode.BIG_BOARD_GALLERY
        val isDesk = mode == HighTechMode.TICKER_DESK

        iblTexture?.let { tex ->
            iblEntity?.components?.set(
                ImageBasedLightComponent(
                    source = ImageBasedLightSource.Single(tex),
                    intensityExponent = if (isNight) 2.15f else 3.92f,
                ),
            )
        }
        keyDirectionalLight?.components?.set(
            DirectionalLightComponent(
                color = if (isNight) Color4(0.82f, 0.86f, 0.94f, 1f) else Color4(0.98f, 0.97f, 0.94f, 1f),
                intensity = if (isNight) 260f else 1850f,
                castsShadowEnabled = false,
            ),
        )
        val ceilIntensity = if (isNight) 180f else 1680f
        ceilingFluorescentA?.components?.set(
            PointLightComponent(
                color = Color4(0.93f, 0.96f, 1.0f, 1f),
                intensity = ceilIntensity,
                attenuationRadius = 5.6f,
            ),
        )
        ceilingFluorescentB?.components?.set(
            PointLightComponent(
                color = Color4(0.93f, 0.96f, 1.0f, 1f),
                intensity = ceilIntensity,
                attenuationRadius = 5.6f,
            ),
        )
        deskTaskLight?.enabled = isDesk
    }

    private fun syncShared3dCandles(
        activeSlot: VaultSlabState,
        series: KlineSeriesData?,
        mode: HighTechMode,
    ) {
        val rawBars = series?.bars?.takeLast(CANDLE_COUNT).orEmpty()
        val bars: List<RealKlineBar> = if (rawBars.size >= 8) rawBars else buildSyntheticFallbackBars(activeSlot)
        val n = bars.size.coerceAtMost(CANDLE_COUNT)

        var minLow = Double.MAX_VALUE
        var maxHigh = -Double.MAX_VALUE
        var maxVol = 1e-6
        for (i in 0 until n) {
            val b = bars[i]
            if (b.low < minLow) minLow = b.low
            if (b.high > maxHigh) maxHigh = b.high
            if (b.volume > maxVol) maxVol = b.volume
        }
        val priceSpan = (maxHigh - minLow).coerceAtLeast(1e-6)

        // Compact floating sculpture band positioned cleanly in lower-center foreground below the giant LED board
        val bottomY = -0.095f
        val topY = 0.118f
        val heightSpan = topY - bottomY
        val halfSpanX = 0.265f
        val showMa20 = mode == HighTechMode.TICKER_DESK

        val volBaseY = -0.178f
        val volMaxH = 0.058f

        val ma5Points = ArrayList<Vec3>(n)
        val ma20Points = ArrayList<Vec3>(n)

        for (i in 0 until CANDLE_COUNT) {
            val rig = candleRigs[i]
            if (i >= n) {
                rig.redUp.enabled = false
                rig.greenDown.enabled = false
                rig.wick.enabled = false
                rig.volRed.enabled = false
                rig.volGreen.enabled = false
                continue
            }
            val bar = bars[i]
            // STRICT Chinese Stock Market Convention: RED = UP (close >= open), GREEN = DOWN (close < open)
            val isBull = bar.close >= bar.open

            val u = if (n <= 1) 0.5f else i.toFloat() / (n - 1).toFloat()
            val barX = -halfSpanX + u * (halfSpanX * 2f)
            val barZ = sin(u * PI).toFloat() * -0.018f

            val lowNorm = ((bar.low - minLow) / priceSpan).toFloat().coerceIn(0f, 1f)
            val highNorm = ((bar.high - minLow) / priceSpan).toFloat().coerceIn(lowNorm + 0.02f, 1f)
            val bodyLowNorm = ((minOf(bar.open, bar.close) - minLow) / priceSpan).toFloat().coerceIn(0f, 1f)
            val bodyHighNorm = ((maxOf(bar.open, bar.close) - minLow) / priceSpan).toFloat().coerceIn(bodyLowNorm, 1f)
            val bodyMidNorm = (bodyLowNorm + bodyHighNorm) * 0.5f
            val wickMidNorm = (lowNorm + highNorm) * 0.5f
            val volNorm = (bar.volume / maxVol).toFloat().coerceIn(0.14f, 1.0f)

            var ma5Sum = 0.0
            val ma5Start = (i - 4).coerceAtLeast(0)
            for (k in ma5Start..i) ma5Sum += bars[k].close
            val ma5Norm = (((ma5Sum / (i - ma5Start + 1)) - minLow) / priceSpan).toFloat().coerceIn(0.02f, 0.98f)

            var ma20Sum = 0.0
            val ma20Start = (i - 15).coerceAtLeast(0)
            for (k in ma20Start..i) ma20Sum += bars[k].close
            val ma20Norm = (((ma20Sum / (i - ma20Start + 1)) - minLow) / priceSpan).toFloat().coerceIn(0.02f, 0.98f)

            rig.wick.enabled = true
            rig.redUp.enabled = isBull
            rig.greenDown.enabled = !isBull
            rig.volRed.enabled = isBull
            rig.volGreen.enabled = !isBull

            val bodyY = bottomY + bodyMidNorm * heightSpan
            val wickY = bottomY + wickMidNorm * heightSpan
            val bodyH = ((bodyHighNorm - bodyLowNorm) * heightSpan).coerceIn(0.010f, 0.115f)
            val wickH = ((highNorm - lowNorm) * heightSpan).coerceIn(bodyH + 0.010f, 0.18f)

            val activeCandle = if (isBull) rig.redUp else rig.greenDown
            activeCandle.components.get<TransformComponent>()?.apply {
                position = Vector3(barX, bodyY, barZ)
                eulerAngles = EulerAngles(0f, 0f, 0f)
                scaleVector = Vector3(0.92f, bodyH, 0.92f)
            }
            rig.wick.components.get<TransformComponent>()?.apply {
                position = Vector3(barX, wickY, barZ)
                eulerAngles = EulerAngles(0f, 0f, 0f)
                scaleVector = Vector3(1.0f, wickH, 1.0f)
            }

            val volH = 0.010f + volNorm * (volMaxH - 0.010f)
            val activeVol = if (isBull) rig.volRed else rig.volGreen
            activeVol.components.get<TransformComponent>()?.apply {
                position = Vector3(barX, volBaseY + volH * 0.5f, barZ)
                eulerAngles = EulerAngles(0f, 0f, 0f)
                scaleVector = Vector3(0.68f, volH, 0.68f)
            }

            ma5Points += Vec3(barX, bottomY + ma5Norm * heightSpan, barZ + 0.010f)
            if (showMa20) {
                ma20Points += Vec3(barX, bottomY + ma20Norm * heightSpan, barZ + 0.016f)
            }
        }

        syncSplineSegments(ma5SegEntities, ma5Points, enabled = true)
        syncSplineSegments(ma20SegEntities, ma20Points, enabled = showMa20)

        val gridFractions = floatArrayOf(0.20f, 0.50f, 0.80f)
        for (g in gridHairlineEntities.indices) {
            val gy = bottomY + gridFractions[g] * heightSpan
            gridHairlineEntities[g].components.get<TransformComponent>()?.apply {
                position = Vector3(0f, gy, -0.022f)
                scaleVector = Vector3(0.92f, 1.0f, 1.0f)
            }
        }
    }

    private fun syncSplineSegments(segments: List<Entity>, points: List<Vec3>, enabled: Boolean) {
        for (i in segments.indices) {
            val seg = segments[i]
            if (!enabled || i + 1 >= points.size) {
                seg.enabled = false
                continue
            }
            seg.enabled = true
            val p0 = points[i]
            val p1 = points[i + 1]
            val dx = p1.x - p0.x
            val dy = p1.y - p0.y
            val dz = p1.z - p0.z
            val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.001f)
            val horiz = hypot(dx, dz).coerceAtLeast(1e-6f)
            val yawDeg = (atan2(-dz, dx) * (180.0 / PI)).toFloat()
            val rollDeg = (atan2(dy, horiz) * (180.0 / PI)).toFloat()

            seg.components.get<TransformComponent>()?.apply {
                position = Vector3((p0.x + p1.x) * 0.5f, (p0.y + p1.y) * 0.5f, (p0.z + p1.z) * 0.5f)
                eulerAngles = EulerAngles(0f, yawDeg, rollDeg)
                scaleVector = Vector3(len * 1.05f, 1.0f, 1.0f)
            }
        }
    }

    private fun buildSyntheticFallbackBars(slot: VaultSlabState): List<RealKlineBar> {
        val base = slot.price.coerceAtLeast(10.0)
        val list = ArrayList<RealKlineBar>(CANDLE_COUNT)
        var p = base * 0.985
        for (i in 0 until CANDLE_COUNT) {
            val u = i / (CANDLE_COUNT - 1).toDouble()
            val drift = sin(u * PI * 3.1 + slot.slotIndex * 0.6) * base * 0.008 + (u - 0.5) * base * 0.012
            val open = p
            val close = (base * 0.988 + drift).coerceAtLeast(1.0)
            val high = maxOf(open, close) + base * 0.0035
            val low = minOf(open, close) - base * 0.0035
            val vol = 50.0 + abs(sin(i * 0.7)) * 120.0
            list += RealKlineBar(i.toLong() * 60_000L, open, high, low, close, vol)
            p = close
        }
        return list
    }

    fun handleTap(hitEntity: Entity): Boolean {
        if (!initialized || disposed) return false
        if (findNamedAncestor(hitEntity, HERO_SCULPTURE_NAME) != null) {
            dispatch(TradingAction.CycleActiveSlot(1))
            return true
        }
        return false
    }

    fun handleDragDelta(
        targetEntity: Entity?,
        deltaMetersX: Float,
        deltaMetersY: Float = 0f,
        deltaMetersZ: Float = 0f,
    ) {
        if (!initialized || disposed) return
        val isChart = targetEntity != null &&
            findNamedAncestor(targetEntity, HERO_SCULPTURE_NAME) != null
        if (isChart) {
            if (!isDraggingBase) {
                isDraggingBase = true
                handleDragStart()
            }
            sculptureOffset = Vec3(
                x = (sculptureOffset.x + deltaMetersX).coerceIn(-0.90f, 0.90f),
                y = (sculptureOffset.y + deltaMetersY).coerceIn(-0.30f, 0.55f),
                z = (sculptureOffset.z + deltaMetersZ).coerceIn(-0.75f, 0.45f),
            )
            chartOffsetRoot.components.get<TransformComponent>()?.position =
                Vector3(sculptureOffset.x, sculptureOffset.y, sculptureOffset.z)
        }
    }

    fun handleDragStart() {
        // Stationary brokerage hall stays rock-solid; only foreground 3D chart offset translates.
    }

    fun handleDragEnd() {
        if (!isDraggingBase) return
        isDraggingBase = false
        dispatch(
            TradingAction.UpdateVaultPose(
                Vec3(sculptureOffset.x, sculptureOffset.y, sculptureOffset.z),
                latestState.vaultPose.rot,
                latestState.vaultPose.anchorUuid,
            ),
        )
    }

    /** Parents foreground chart HUD panels (header & price axis) to the movable 3D chart offset root. */
    fun attachHudPanel(panel: Entity) {
        chartOffsetRoot.addChild(panel)
    }

    /** Parents wall-mounted Big Board & stationary foreground control bar directly to the rock-solid room root. */
    fun attachStaticWorldPanel(panel: Entity) {
        worldPlacedRoot.addChild(panel)
    }

    fun resetSculptureOffset() {
        sculptureOffset = Vec3(0f, 0f, 0f)
        if (initialized && !disposed) {
            chartOffsetRoot.components.get<TransformComponent>()?.position = Vector3(0f, 0f, 0f)
        }
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        initialized = false
        stageScope.cancel()
        updateSubscription?.cancel()
        updateSubscription = null
        particleEffects.dispose()
        candleRigs.clear()
        ma5SegEntities.clear()
        ma20SegEntities.clear()
        gridHairlineEntities.clear()
        builtModes.clear()
        keyDirectionalLight = null
        ceilingFluorescentA = null
        ceilingFluorescentB = null
        ledWallBounceLight = null
        deskTaskLight = null
        prototypes.forEach { runCatching { it.destroy(recursively = true) } }
        prototypes.clear()
        lightsRoot?.let { runCatching { it.destroy(recursively = true) } }
        lightsRoot = null
        iblEntity?.let { runCatching { it.destroy(recursively = true) } }
        iblEntity = null
        iblTexture?.let { runCatching { it.close() } }
        iblTexture = null
        runCatching { worldPlacedRoot.destroy(recursively = true) }
        if (registeredSystemLocally) {
            unregisterSystem()
            registeredSystemLocally = false
        }
    }

    private fun mountBrokerageLights(content: SpatialViewContent) {
        val root = Entity().apply { setName("v12_cn2006_lights") }

        val keyLight = Entity().apply {
            setName("v12_cn2006_key_directional")
            components.get<TransformComponent>()?.eulerAngles = EulerAngles(-44f, 20f, 0f)
            components.set(
                DirectionalLightComponent(
                    color = Color4(0.98f, 0.97f, 0.94f, 1.0f),
                    intensity = 1850f,
                    castsShadowEnabled = false,
                ),
            )
        }
        root.addChild(keyLight)
        keyDirectionalLight = keyLight

        val ceilA = Entity().apply {
            setName("v12_cn2006_fluorescent_a")
            components.get<TransformComponent>()?.position = Vector3(-2.0f, 3.42f, -1.70f)
            components.set(
                PointLightComponent(
                    color = Color4(0.93f, 0.96f, 1.0f, 1f),
                    intensity = 1680f,
                    attenuationRadius = 5.6f,
                ),
            )
        }
        root.addChild(ceilA)
        ceilingFluorescentA = ceilA

        val ceilB = Entity().apply {
            setName("v12_cn2006_fluorescent_b")
            components.get<TransformComponent>()?.position = Vector3(2.0f, 3.42f, -1.70f)
            components.set(
                PointLightComponent(
                    color = Color4(0.93f, 0.96f, 1.0f, 1f),
                    intensity = 1680f,
                    attenuationRadius = 5.6f,
                ),
            )
        }
        root.addChild(ceilB)
        ceilingFluorescentB = ceilB

        // Red/green LED spill light cast forward from the elevated Big Board onto floor tiles & 3D candles
        val ledBounce = Entity().apply {
            setName("v12_cn2006_led_bounce")
            components.get<TransformComponent>()?.position = Vector3(0.0f, 2.25f, -2.92f)
            components.set(
                PointLightComponent(
                    color = Color4(1.0f, 0.36f, 0.28f, 1f),
                    intensity = 460f,
                    attenuationRadius = 4.4f,
                ),
            )
        }
        root.addChild(ledBounce)
        ledWallBounceLight = ledBounce

        // Soft warm task light over the front trader desk (Mode 2)
        val deskLight = Entity().apply {
            setName("v12_cn2006_desk_task_light")
            components.get<TransformComponent>()?.position = Vector3(0.0f, 1.50f, -1.02f)
            components.set(
                PointLightComponent(
                    color = Color4(1.0f, 0.92f, 0.78f, 1f),
                    intensity = 720f,
                    attenuationRadius = 2.5f,
                ),
            )
        }
        root.addChild(deskLight)
        deskTaskLight = deskLight

        content.addEntity(root)
        lightsRoot = root
    }

    private fun triggerKeynoteLightPulse() {
        accentPulseTimerSec = 0.85f
    }

    private fun tickChoreographedLights(dt: Float) {
        lightBreathTimeSec += dt
        lightUpdateCooldownSec += dt
        if (accentPulseTimerSec > 0f) {
            accentPulseTimerSec = (accentPulseTimerSec - dt).coerceAtLeast(0f)
        }
        if (lightUpdateCooldownSec < 0.16f) return
        lightUpdateCooldownSec = 0f

        val isNight = latestState.highTechMode == HighTechMode.BIG_BOARD_GALLERY
        val baseLm = (if (isNight) 580f else 420f) + sin(lightBreathTimeSec * 1.1f) * 45f
        val intensity = if (accentPulseTimerSec > 0f) {
            val t = (accentPulseTimerSec / 0.85f).coerceIn(0f, 1f)
            baseLm + 420f * t * t
        } else {
            baseLm
        }
        if (abs(intensity - lastAppliedBounceLm) < 18f && accentPulseTimerSec <= 0f) return
        lastAppliedBounceLm = intensity
        val isUp = (latestState.activeSlot()?.change24hPct ?: 0.0) >= 0.0
        ledWallBounceLight?.components?.set(
            PointLightComponent(
                color = if (isUp) Color4(1.0f, 0.36f, 0.30f, 1f) else Color4(0.24f, 0.92f, 0.48f, 1f),
                intensity = intensity,
                attenuationRadius = 3.8f,
            ),
        )
    }

    private fun attachSplitIblRecursively(
        entity: Entity,
        ibl: Entity?,
        defaultScale: Float = 0.76f,
    ) {
        if (ibl == null) return
        runCatching {
            val n = entity.getName().lowercase()
            val emitDip = when {
                "fluorescent" in n || "crt_screen" in n || "kiosk_screen" in n || "red_led_trim" in n -> 0.22f
                "led_backplate" in n || "led_inner" in n -> 0.16f
                "header_sign" in n -> 0.60f
                "wall_plaster" in n || "acoustic_ceiling" in n -> 0.60f
                "wainscot" in n || "dado_rail" in n -> 0.54f
                "ceramic_floor" in n -> 0.88f
                "granite" in n || "counter_stone" in n || "service_counter" in n -> 0.78f
                "aluminum" in n || "chrome" in n || "brass" in n -> 0.92f
                "oled_candle" in n -> 0.44f
                "oak_top" in n -> 0.76f
                else -> defaultScale
            }
            if (entity.components.has<ModelComponent>()) {
                entity.components.set(ImageBasedLightReceiverComponent(ibl))
                entity.components.set(EnvironmentLightingSettingsComponent(emitDip))
            }
            entity.getChildren().forEach { child ->
                attachSplitIblRecursively(child, ibl, defaultScale)
            }
        }
    }

    private fun findNamedAncestor(entity: Entity, targetName: String): Entity? {
        var cur: Entity? = entity
        var depth = 0
        while (cur != null && depth <= 12) {
            if (cur.getName() == targetName) return cur
            cur = cur.getParent()
            depth++
        }
        return null
    }

    private fun defaultPlaceholderSlab(index: Int): VaultSlabState = VaultSlabState(
        slotIndex = index,
        symbol = "SLOT-${index + 1}",
        displayName = "Asset ${index + 1}",
        marketTag = if (index < 2) "CRYPTO" else if (index < 13) "US" else if (index < 15) "HK" else "CN",
        price = 100.0,
        change24hPct = if (index % 2 == 0) 1.4 else -0.8,
        isPulledOut = index == 0,
    )

    private fun cloneOrFallback(proto: Entity?, fallback: () -> Entity): Entity {
        if (proto == null) return fallback()
        return runCatching {
            proto.clone(Entity.CloneOptions(recursive = true, shouldShareMaterialInstance = true))
        }.getOrNull() ?: fallback()
    }

    private suspend fun loadGlbOrFallback(relativePath: String, fallback: () -> Entity): Entity {
        val uri = AssetManifest.toAssetUri(relativePath)
        val loaded = runCatching {
            withContext(Dispatchers.IO) { Entity.loadSuspend(uri) }
        }.onFailure { err ->
            Log.w(TAG, "GLB load fallback for $uri: ${err.message}")
        }.getOrNull()
        return loaded ?: withContext(Dispatchers.Main) { fallback() }
    }

    private fun attachBoxInteraction(entity: Entity, sizeMeters: Vector3) {
        entity.components.set(
            CollisionComponent(
                collisionShape = listOf(ShapeResource.createBox(sizeMeters)),
                physicsMaterial = PhysicsMaterialResource(),
            ),
        )
        entity.components.set(InteractableComponent())
        entity.components.set(HoverEffectComponent())
    }

    private fun fallbackBrokerageHall(): Entity {
        val floor = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.68f, 0.66f, 0.62f, 1f))
            setRoughness(0.32f)
        }
        return ModelEntity(MeshResource.createBox(Vector3(7.6f, 0.06f, 7.2f), 0.01f), floor).apply {
            components.get<TransformComponent>()?.position = Vector3(0f, -0.03f, 0f)
        }
    }

    private fun fallbackTraderDesk(): Entity {
        val oak = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.62f, 0.48f, 0.30f, 1f))
            setRoughness(0.46f)
        }
        return ModelEntity(MeshResource.createBox(Vector3(2.1f, 0.05f, 0.68f), 0.01f), oak).apply {
            components.get<TransformComponent>()?.position = Vector3(0f, 0.72f, 0f)
        }
    }

    private fun fallbackCandle(color: Color4): Entity {
        val mat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(color)
            setEmissiveColor(color)
            setRoughness(0.14f)
        }
        return ModelEntity(MeshResource.createBox(Vector3(0.0080f, 1.0f, 0.0080f), 0.001f), mat)
    }

    private fun fallbackWick(): Entity {
        val mat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.84f, 0.88f, 0.94f, 1f))
            setMetallic(0.92f)
            setRoughness(0.14f)
        }
        return ModelEntity(MeshResource.createBox(Vector3(0.0016f, 1.0f, 0.0016f), 0.0003f), mat)
    }

    private fun fallbackMaSeg(color: Color4): Entity {
        val mat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(color)
            setEmissiveColor(color)
            setMetallic(0.70f)
            setRoughness(0.16f)
        }
        return ModelEntity(MeshResource.createBox(Vector3(1.0f, 0.0030f, 0.0030f), 0.0005f), mat)
    }

    private fun fallbackGridHairline(): Entity {
        val mat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(0.82f, 0.68f, 0.36f, 0.28f))
            setOpacity(0.28f)
            setDepthWrite(false)
        }
        return ModelEntity(MeshResource.createBox(Vector3(0.64f, 0.0009f, 0.0009f), 0.0002f), mat)
    }

    companion object {
        private const val TAG = "V12Cn2006BrokerageCtrl"
        const val HERO_SCULPTURE_NAME = "v12_open_air_3d_kline_root"
        const val NYSE_PODIUM_ROOT_NAME = "v12_hall_root"
        const val TICKER_DESK_ROOT_NAME = "v12_trader_desk_root"
        const val TRADING_PIT_ROOT_NAME = "v12_night_focus_root"
        val CN2006_CHART_ANCHOR = Vector3(0.0f, 1.14f, -1.28f)
        private const val CANDLE_COUNT = TradingConstants.V9_CANDLE_COUNT

        private var systemRefCount = 0

        @Synchronized
        private fun registerSystem() {
            if (systemRefCount == 0) {
                System.register(TradingAnimationSystem::class.java)
            }
            systemRefCount++
        }

        @Synchronized
        private fun unregisterSystem() {
            if (systemRefCount <= 0) return
            systemRefCount--
            if (systemRefCount == 0) {
                System.unregister(TradingAnimationSystem::class.java)
            }
        }
    }
}
