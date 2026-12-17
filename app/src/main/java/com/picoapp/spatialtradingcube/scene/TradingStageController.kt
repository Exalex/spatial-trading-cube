package com.picoapp.spatialtradingcube.scene

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.AnchorComponent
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
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * V9 Approved High-Tech Luxury 3-Mode Mixed-Reality ECS Stage Controller:
 * - **Mode 1 (`OBSIDIAN_SKYLINE` — Default Hero)**: Sweeping curved brushed gunmetal-titanium floating
 *   bridge + 12 dark smoked-obsidian skyscraper monoliths with 45° mirror-chrome roof caps & internal
 *   vertical emerald/ruby/gold laser filaments + center open-air 44-candle 3D OLED K-line, liquid-gold
 *   `MA5` spline, brushed-gunmetal 3D volume pillars & 3 hairline platinum price grids.
 * - **Mode 2 (`VOLUMETRIC_CONSOLE`)**: Anodized matte carbon-black & 35° brushed-titanium desktop
 *   console + glossy dark-sapphire optical well + 12 translucent glowing blue-sapphire stepped 3D
 *   orderbook/depth liquidity terraces behind the 44-candle 3D K-line & dual `MA5` (gold) / `MA20` (ice) curves.
 * - **Mode 3 (`HOLOGRAPHIC_OBSERVATORY`)**: Tilted (+16°) brushed-silver-titanium & dark smoked-sapphire
 *   deck + twin razor-thin electric ice-cyan (`#38BDF8`) vertical optical projection beams shooting straight
 *   from the selected deck cell up to the open-air 44-candle 3D K-line + horizontal live cyan laser beam!
 *
 * Strictly sequential `Dispatchers.IO` + `yield()` per-mode lazy loading keeps boot fast, `PSS <= 265 MB`,
 * `0 ANR`, and `0 Empty texture resource reply`.
 */
class TradingStageController(
    private val dispatch: (TradingAction) -> Unit,
) {
    val worldPlacedRoot: Entity = Entity().apply { setName("v9_world_root") }
    val chartStageRoot: Entity = Entity().apply { setName(HERO_SCULPTURE_NAME) }
    val skylineRoot: Entity = Entity().apply { setName(SKYLINE_ROOT_NAME) }
    val consoleRoot: Entity = Entity().apply { setName(CONSOLE_ROOT_NAME) }
    val observatoryRoot: Entity = Entity().apply { setName(OBSERVATORY_ROOT_NAME) }

    private data class CoreModels(
        val iblTex: TextureResource?,
        val candleEmerald: Entity,
        val candleRuby: Entity,
        val candleLive: Entity,
        val wickPlatinum: Entity,
        val maSegGold: Entity,
        val maSegIce: Entity,
        val volBarMetal: Entity,
        val gridHairline: Entity,
        val liveLaserCyan: Entity,
    )

    private data class CandleRig(
        val index: Int,
        val emerald: Entity?,
        val ruby: Entity?,
        val live: Entity?,
        val wick: Entity,
        val volBar: Entity,
    )

    private data class SkylineTowerRig(
        val slotIndex: Int,
        val holder: Entity,
        val emerald: Entity,
        val ruby: Entity,
        val gold: Entity,
        val isInnerRight: Boolean,
    )

    private val stageScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val modeLoadMutex = Mutex()

    private var iblTexture: TextureResource? = null
    private var iblEntity: Entity? = null
    private var lightsRoot: Entity? = null
    private var coolGrazingLight: Entity? = null
    private var warmGoldLight: Entity? = null

    private val prototypes = mutableListOf<Entity>()
    private val builtModes = mutableSetOf<HighTechMode>()

    // Shared Open-Air 44-Candle 3D K-Line Core
    private val candleRigs = mutableListOf<CandleRig>()
    private val ma5SegEntities = mutableListOf<Entity>()
    private val ma20SegEntities = mutableListOf<Entity>()
    private val gridHairlineEntities = mutableListOf<Entity>()
    private var liveLaserCyanEntity: Entity? = null

    // Mode 1: OBSIDIAN_SKYLINE
    private val skylineTowers = mutableListOf<SkylineTowerRig>()

    // Mode 2: VOLUMETRIC_CONSOLE
    private val sapphireSteps = mutableListOf<Entity>()

    // Mode 3: HOLOGRAPHIC_OBSERVATORY
    private var beamLeftEntity: Entity? = null
    private var beamRightEntity: Entity? = null

    private val anchorManager = VaultAnchorManager(
        onVaultAnchorBound = { uuid ->
            dispatch(TradingAction.UpdateVaultPose(sculptureOffset, latestState.vaultPose.rot, uuid))
        },
        onSlabAnchorBound = { slotIndex, uuid ->
            latestState.vaultSlots.getOrNull(slotIndex)?.let { slot ->
                val pos = slot.customPos ?: TradingConstants.V9_CHART_CENTER_ANCHOR
                val rot = slot.customRot ?: latestState.vaultPose.rot
                dispatch(TradingAction.UpdateSlabPose(slotIndex, pos, rot, uuid))
            }
        },
        onAnchorTransformUpdated = { _, _ -> },
    )
    private val particleEffects = TradingParticleEffects()

    private var latestState: TradingUiState = TradingUiState()
    private var lastAlertPulseSeq: Long = 0L
    private var initialized = false
    private var disposed = false
    private var registeredSystemLocally = false
    private var updateSubscription: Cancellable? = null

    private var sculptureOffset: Vec3 = Vec3(0f, 0f, 0f)
    private var isDraggingBase = false
    private var lastAppliedVaultPos: Vec3 = TradingConstants.VAULT_DESK_ANCHOR

    // Backwards-compatible getter for legacy call sites
    var currentHelixSpinYawDeg: Float = 0f
        private set

    // Throttled accent lighting (~6Hz, >= 35 lm delta -> zero Binder spam!)
    private var lightBreathTimeSec: Float = 0f
    private var accentPulseTimerSec: Float = 0f
    private var lightUpdateCooldownSec: Float = 0f
    private var lastAppliedLightLm: Float = -1f

    suspend fun initialize(content: SpatialViewContent, initialState: TradingUiState) {
        if (initialized || disposed) return
        latestState = initialState
        lastAlertPulseSeq = initialState.alertPulseSeq
        lastAppliedVaultPos = initialState.vaultPose.pos

        registerSystem()
        registeredSystemLocally = true

        // 1. Sequentially load ONLY Shared Open-Air 3D K-Line Core .glbs + Keynote Studio HDR on Dispatchers.IO
        val core = loadCoreModelsSequentially()
        if (disposed) return

        // 2. Mount High-Contrast Keynote / Porsche Studio IBL + Cool-White & Warm-Gold Grazing Lights
        core.iblTex?.let { iblTex ->
            iblTexture = iblTex
            val iblEnt = Entity().apply {
                setName("v9_studio_ibl")
                components.set(
                    ImageBasedLightComponent(
                        source = ImageBasedLightSource.Single(iblTex),
                        intensityExponent = 5.0f,
                    ),
                )
            }
            content.addEntity(iblEnt)
            iblEntity = iblEnt
        }
        mountStudioLights(content)

        // 3. Mount World Root + Shared 3D Chart Core + Mode Containers
        content.addEntity(worldPlacedRoot)
        worldPlacedRoot.addChild(chartStageRoot)
        worldPlacedRoot.addChild(skylineRoot)
        worldPlacedRoot.addChild(consoleRoot)
        worldPlacedRoot.addChild(observatoryRoot)
        skylineRoot.enabled = false
        consoleRoot.enabled = false
        observatoryRoot.enabled = false

        // 4. Build Shared Open-Air 44-Candle 3D K-Line Core (ZERO 2D Chart Screen!)
        buildShared3dChartCore(core)
        if (disposed) return

        // Wide drag/tap collider so the hero K-line sculpture itself is also directly grabbable.
        attachBoxInteraction(chartStageRoot, Vector3(0.60f, 0.48f, 0.16f))

        // 5. Lazy-Load & Build ONLY the Active Boot Mode's 3D Luxury Base!
        ensureModeBuilt(initialState.highTechMode)
        if (disposed) return

        // 6. Initialize Sparse Living Museum Micro-Motes
        particleEffects.initialize(worldPlacedRoot, chartStageRoot)

        // 7. Subscribe per-frame update for particles & throttled Keynote accent lighting
        updateSubscription?.cancel()
        updateSubscription = content.subscribe(SceneEvents.Update::class.java) { event ->
            if (!disposed) {
                val dt = event.deltaTime.coerceIn(0f, 0.1f)
                particleEffects.tick(dt)
                tickChoreographedLights(dt)
            }
        }

        initialized = true
        syncState(latestState)

        // 8. Layer-2 Hardware WorldAnchor tracking + silent emulator fallback
        anchorManager.startTrackingUpdates()
        anchorManager.restoreAnchors(
            vaultPose = latestState.vaultPose,
            slots = latestState.vaultSlots,
            vaultEntityProvider = { worldPlacedRoot },
            slabEntityLookup = { null },
        )
    }

    private suspend fun loadCoreModelsSequentially(): CoreModels {
        val iblTex = withContext(Dispatchers.IO) {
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
            }.onFailure { err ->
                Log.w(TAG, "Keynote HDR IBL load fallback: ${err.message}")
            }.getOrNull()
        }
        yield()

        val candleEmerald = loadGlbOrFallback(AssetManifest.Models.V9_CANDLE_EMERALD) {
            fallbackCandle(Color4(0.0f, 0.82f, 0.52f, 1f))
        }.also { prototypes += it }; yield()

        val candleRuby = loadGlbOrFallback(AssetManifest.Models.V9_CANDLE_RUBY) {
            fallbackCandle(Color4(0.96f, 0.25f, 0.37f, 1f))
        }.also { prototypes += it }; yield()

        val candleLive = loadGlbOrFallback(AssetManifest.Models.V9_CANDLE_LIVE) {
            fallbackCandle(Color4(0.10f, 0.96f, 0.68f, 1f))
        }.also { prototypes += it }; yield()

        val wickPlatinum = loadGlbOrFallback(AssetManifest.Models.V9_WICK_PLATINUM, ::fallbackWick)
            .also { prototypes += it }; yield()

        val maSegGold = loadGlbOrFallback(AssetManifest.Models.V9_MA_SEG_GOLD) {
            fallbackMaSeg(Color4(0.96f, 0.69f, 0.25f, 1f))
        }.also { prototypes += it }; yield()

        val maSegIce = loadGlbOrFallback(AssetManifest.Models.V9_MA_SEG_ICE) {
            fallbackMaSeg(Color4(0.84f, 0.92f, 1.0f, 1f))
        }.also { prototypes += it }; yield()

        val volBarMetal = loadGlbOrFallback(AssetManifest.Models.V9_VOL_BAR_METAL, ::fallbackVolBar)
            .also { prototypes += it }; yield()

        val gridHairline = loadGlbOrFallback(AssetManifest.Models.V9_GRID_HAIRLINE, ::fallbackGridHairline)
            .also { prototypes += it }; yield()

        val liveLaserCyan = loadGlbOrFallback(AssetManifest.Models.V9_LIVE_LASER_CYAN, ::fallbackCyanLaser)
            .also { prototypes += it }; yield()

        return CoreModels(
            iblTex = iblTex,
            candleEmerald = candleEmerald,
            candleRuby = candleRuby,
            candleLive = candleLive,
            wickPlatinum = wickPlatinum,
            maSegGold = maSegGold,
            maSegIce = maSegIce,
            volBarMetal = volBarMetal,
            gridHairline = gridHairline,
            liveLaserCyan = liveLaserCyan,
        )
    }

    private suspend fun buildShared3dChartCore(core: CoreModels) {
        chartStageRoot.components.get<TransformComponent>()?.position = Vector3(
            TradingConstants.V9_CHART_CENTER_ANCHOR.x,
            TradingConstants.V9_CHART_CENTER_ANCHOR.y,
            TradingConstants.V9_CHART_CENTER_ANCHOR.z,
        )

        // 1. 44 Open-Air Luminous OLED 3D Candlesticks + 44 Platinum Wicks + 44 Brushed-Gunmetal Volume Pillars
        candleRigs.clear()
        for (i in 0 until CANDLE_COUNT) {
            if (disposed) return
            val isLive = i == CANDLE_COUNT - 1
            val emerald = if (!isLive) {
                cloneOrFallback(core.candleEmerald) { fallbackCandle(Color4(0.0f, 0.82f, 0.52f, 1f)) }.also {
                    attachSplitIblRecursively(it, iblEntity, defaultScale = 0.36f)
                    chartStageRoot.addChild(it)
                }
            } else {
                null
            }
            val ruby = if (!isLive) {
                cloneOrFallback(core.candleRuby) { fallbackCandle(Color4(0.96f, 0.25f, 0.37f, 1f)) }.apply {
                    enabled = false
                }.also {
                    attachSplitIblRecursively(it, iblEntity, defaultScale = 0.36f)
                    chartStageRoot.addChild(it)
                }
            } else {
                null
            }
            val live = if (isLive) {
                cloneOrFallback(core.candleLive) { fallbackCandle(Color4(0.10f, 0.96f, 0.68f, 1f)) }.also {
                    attachSplitIblRecursively(it, iblEntity, defaultScale = 0.42f)
                    chartStageRoot.addChild(it)
                }
            } else {
                null
            }
            val wick = cloneOrFallback(core.wickPlatinum, ::fallbackWick).also {
                attachSplitIblRecursively(it, iblEntity, defaultScale = 0.88f)
                chartStageRoot.addChild(it)
            }
            val volBar = cloneOrFallback(core.volBarMetal, ::fallbackVolBar).also {
                attachSplitIblRecursively(it, iblEntity, defaultScale = 0.88f)
                chartStageRoot.addChild(it)
            }
            candleRigs += CandleRig(i, emerald, ruby, live, wick, volBar)
            if (i % 11 == 10) yield()
        }

        // 2. 43 Connected Liquid-Gold MA5 Spline Segments (+10mm in front of candles!)
        ma5SegEntities.clear()
        for (i in 0 until CANDLE_COUNT - 1) {
            val seg = cloneOrFallback(core.maSegGold) { fallbackMaSeg(Color4(0.96f, 0.69f, 0.25f, 1f)) }.also {
                attachSplitIblRecursively(it, iblEntity, defaultScale = 0.84f)
                chartStageRoot.addChild(it)
            }
            ma5SegEntities += seg
        }
        yield()

        // 3. 43 Connected Ice-White MA20 Spline Segments (+15mm in front, enabled in VOLUMETRIC_CONSOLE!)
        ma20SegEntities.clear()
        for (i in 0 until CANDLE_COUNT - 1) {
            val seg = cloneOrFallback(core.maSegIce) { fallbackMaSeg(Color4(0.84f, 0.92f, 1.0f, 1f)) }.apply {
                enabled = false
            }.also {
                attachSplitIblRecursively(it, iblEntity, defaultScale = 0.82f)
                chartStageRoot.addChild(it)
            }
            ma20SegEntities += seg
        }
        yield()

        // 4. 3 Whisper-Thin Brushed-Platinum Horizontal Reference Price Gridlines (20% / 50% / 80% height)
        gridHairlineEntities.clear()
        for (g in 0 until 3) {
            val line = cloneOrFallback(core.gridHairline, ::fallbackGridHairline).apply {
                setName("v9_price_grid_$g")
            }.also {
                attachSplitIblRecursively(it, iblEntity, defaultScale = 0.72f)
                chartStageRoot.addChild(it)
            }
            gridHairlineEntities += line
        }

        // 5. Horizontal Glowing Electric Ice-Cyan Live-Price Laser Beam (HOLOGRAPHIC_OBSERVATORY)
        liveLaserCyanEntity = cloneOrFallback(core.liveLaserCyan, ::fallbackCyanLaser).apply {
            setName("v9_observatory_live_laser")
            enabled = false
        }.also {
            chartStageRoot.addChild(it)
        }
    }

    private suspend fun ensureModeBuilt(mode: HighTechMode) {
        if (disposed || mode in builtModes) return
        modeLoadMutex.withLock {
            if (disposed || mode in builtModes) return
            when (mode) {
                HighTechMode.OBSIDIAN_SKYLINE -> buildObsidianSkylineMode()
                HighTechMode.VOLUMETRIC_CONSOLE -> buildVolumetricConsoleMode()
                HighTechMode.HOLOGRAPHIC_OBSERVATORY -> buildObservatoryMode()
            }
            if (!disposed) {
                builtModes += mode
            }
        }
    }

    // ---- MODE 1: OBSIDIAN_SKYLINE (Curved Brushed Gunmetal Titanium Bridge + 12 Obsidian Laser Towers) ----
    private suspend fun buildObsidianSkylineMode() {
        val arcProto = loadGlbOrFallback(AssetManifest.Models.SKYLINE_TITANIUM_ARC, ::fallbackArcBridge)
            .also { prototypes += it }; yield()
        val emeraldProto = loadGlbOrFallback(AssetManifest.Models.SKYLINE_PRISM_EMERALD) {
            fallbackObsidianTower(Color4(0.0f, 0.85f, 0.52f, 1f))
        }.also { prototypes += it }; yield()
        val rubyProto = loadGlbOrFallback(AssetManifest.Models.SKYLINE_PRISM_RUBY) {
            fallbackObsidianTower(Color4(0.96f, 0.25f, 0.37f, 1f))
        }.also { prototypes += it }; yield()
        val goldProto = loadGlbOrFallback(AssetManifest.Models.SKYLINE_PRISM_GOLD) {
            fallbackObsidianTower(Color4(0.96f, 0.69f, 0.25f, 1f))
        }.also { prototypes += it }; yield()
        if (disposed) return

        skylineRoot.components.get<TransformComponent>()?.position = Vector3(
            TradingConstants.V9_SKYLINE_BRIDGE_ANCHOR.x,
            TradingConstants.V9_SKYLINE_BRIDGE_ANCHOR.y,
            TradingConstants.V9_SKYLINE_BRIDGE_ANCHOR.z,
        )
        attachBoxInteraction(skylineRoot, Vector3(0.90f, 0.045f, 0.16f))

        val arcVisual = cloneOrFallback(arcProto, ::fallbackArcBridge).apply {
            setName("skyline_titanium_arc_visual")
        }
        attachSplitIblRecursively(arcVisual, iblEntity, defaultScale = 0.90f)
        skylineRoot.addChild(arcVisual)

        // 12 Flanking Dark Smoked-Obsidian Skyscraper Monoliths:
        // Left Wing (0..5): front row (0,1,2) & staggered rear row (3,4,5)
        // Right Wing (6..11): front row (6,7,8) & staggered rear row (9,10,11)
        val towerCoords = listOf(
            // Left Wing Front (0, 1, 2)
            Triple(-0.420f, 0.068f, false),
            Triple(-0.370f, 0.056f, false),
            Triple(-0.320f, 0.044f, false),
            // Left Wing Back (3, 4, 5)
            Triple(-0.402f, 0.016f, false),
            Triple(-0.352f, 0.008f, false),
            Triple(-0.302f, -0.002f, false),
            // Right Wing Front (6, 7, 8) -> slot 6 is inner right (capped height so right price axis stays crystal clear!)
            Triple(0.320f, 0.044f, true),
            Triple(0.370f, 0.056f, false),
            Triple(0.420f, 0.068f, false),
            // Right Wing Back (9, 10, 11) -> slot 9 is inner right
            Triple(0.302f, -0.002f, true),
            Triple(0.352f, 0.008f, false),
            Triple(0.402f, 0.016f, false),
        )

        skylineTowers.clear()
        for (slot in towerCoords.indices) {
            if (disposed) return
            val (tx, tz, isInnerRight) = towerCoords[slot]
            val uNorm = (tx / 0.46f).coerceIn(-1f, 1f)
            val deckTopY = 0.010f + 0.004f * (1f - uNorm * uNorm)
            val holder = Entity().apply {
                setName("$SKYLINE_TOWER_PREFIX$slot")
                components.get<TransformComponent>()?.apply {
                    position = Vector3(tx, deckTopY, tz)
                    // Subtle amphitheater toe-in toward viewer
                    eulerAngles = EulerAngles(0f, if (tx < 0f) 10f else -10f, 0f)
                }
            }
            attachBoxInteraction(holder, Vector3(0.036f, 0.16f, 0.036f))

            val em = cloneOrFallback(emeraldProto) { fallbackObsidianTower(Color4(0.0f, 0.85f, 0.52f, 1f)) }
            val rb = cloneOrFallback(rubyProto) { fallbackObsidianTower(Color4(0.96f, 0.25f, 0.37f, 1f)) }.apply { enabled = false }
            val gd = cloneOrFallback(goldProto) { fallbackObsidianTower(Color4(0.96f, 0.69f, 0.25f, 1f)) }.apply { enabled = false }
            attachSplitIblRecursively(em, iblEntity, defaultScale = 0.60f)
            attachSplitIblRecursively(rb, iblEntity, defaultScale = 0.60f)
            attachSplitIblRecursively(gd, iblEntity, defaultScale = 0.68f)
            holder.addChild(em)
            holder.addChild(rb)
            holder.addChild(gd)
            skylineRoot.addChild(holder)
            skylineTowers += SkylineTowerRig(slot, holder, em, rb, gd, isInnerRight)
            if (slot % 4 == 3) yield()
        }
    }

    // ---- MODE 2: VOLUMETRIC_CONSOLE (Carbon-Black Wedge Console + 12 Glowing Blue-Sapphire Stepped Terraces) ----
    private suspend fun buildVolumetricConsoleMode() {
        val bodyProto = loadGlbOrFallback(AssetManifest.Models.CONSOLE_OBSIDIAN_BODY, ::fallbackConsoleBody)
            .also { prototypes += it }; yield()
        val stepProto = loadGlbOrFallback(AssetManifest.Models.CONSOLE_SAPPHIRE_STEP, ::fallbackSapphireStep)
            .also { prototypes += it }; yield()
        if (disposed) return

        consoleRoot.components.get<TransformComponent>()?.position = Vector3(
            TradingConstants.V9_CONSOLE_BODY_ANCHOR.x,
            TradingConstants.V9_CONSOLE_BODY_ANCHOR.y,
            TradingConstants.V9_CONSOLE_BODY_ANCHOR.z,
        )
        attachBoxInteraction(consoleRoot, Vector3(0.68f, 0.055f, 0.24f))

        val bodyVisual = cloneOrFallback(bodyProto, ::fallbackConsoleBody).apply {
            setName("console_obsidian_body_visual")
        }
        attachSplitIblRecursively(bodyVisual, iblEntity, defaultScale = 0.70f)
        consoleRoot.addChild(bodyVisual)

        // 12 Translucent Glowing Blue-Sapphire Stepped 3D Liquidity Terraces ascending behind the 44 3D candlesticks!
        sapphireSteps.clear()
        val stepCount = TradingConstants.V9_SAPPHIRE_STEP_COUNT
        val stepWidth = 0.048f
        val startX = -((stepCount - 1) * stepWidth) * 0.5f
        for (i in 0 until stepCount) {
            if (disposed) return
            val step = cloneOrFallback(stepProto, ::fallbackSapphireStep).apply {
                setName("console_sapphire_step_$i")
                components.get<TransformComponent>()?.apply {
                    // Seat directly out of the rear dark-sapphire optical well (`z = -0.095f` -> world `z = -1.135f`)
                    position = Vector3(startX + i * stepWidth, 0.025f, -0.095f)
                    scaleVector = Vector3(1.0f, 0.14f, 1.0f)
                }
            }
            attachSplitIblRecursively(step, iblEntity, defaultScale = 0.72f)
            consoleRoot.addChild(step)
            sapphireSteps += step
            if (i % 4 == 3) yield()
        }
    }

    // ---- MODE 3: HOLOGRAPHIC_OBSERVATORY (Tilted Brushed-Silver Deck + Twin Vertical Ice-Cyan Projection Beams) ----
    private suspend fun buildObservatoryMode() {
        val deckProto = loadGlbOrFallback(AssetManifest.Models.OBSERVATORY_DECK_FRAME, ::fallbackObservatoryDeck)
            .also { prototypes += it }; yield()
        val beamProto = loadGlbOrFallback(AssetManifest.Models.OBSERVATORY_LIGHT_BEAM, ::fallbackLightBeam)
            .also { prototypes += it }; yield()
        if (disposed) return

        observatoryRoot.components.get<TransformComponent>()?.apply {
            position = Vector3(
                TradingConstants.V9_OBSERVATORY_DECK_ANCHOR.x,
                TradingConstants.V9_OBSERVATORY_DECK_ANCHOR.y,
                TradingConstants.V9_OBSERVATORY_DECK_ANCHOR.z,
            )
            eulerAngles = EulerAngles(16f, 0f, 0f)
        }
        attachBoxInteraction(observatoryRoot, Vector3(0.58f, 0.025f, 0.28f))

        val deckVisual = cloneOrFallback(deckProto, ::fallbackObservatoryDeck).apply {
            setName("observatory_deck_frame_visual")
        }
        attachSplitIblRecursively(deckVisual, iblEntity, defaultScale = 0.80f)
        observatoryRoot.addChild(deckVisual)

        // Twin Vertical Ice-Cyan Optical Projection Beams mounted directly in worldPlacedRoot (pure vertical +Y!)
        beamLeftEntity = cloneOrFallback(beamProto, ::fallbackLightBeam).apply {
            setName("observatory_projection_beam_left")
            enabled = false
        }.also { worldPlacedRoot.addChild(it) }

        beamRightEntity = cloneOrFallback(beamProto, ::fallbackLightBeam).apply {
            setName("observatory_projection_beam_right")
            enabled = false
        }.also { worldPlacedRoot.addChild(it) }
    }

    fun syncState(state: TradingUiState) {
        val prevActive = latestState.activeSlotIndex
        val prevMode = latestState.highTechMode
        val previousAnchorUuid = latestState.vaultPose.anchorUuid
        latestState = state
        if (!initialized || disposed) return

        // Auto-clear local 6DoF offset whenever ResetAllPoses restores default anchor
        if (state.vaultPose.pos == TradingConstants.VAULT_DESK_ANCHOR &&
            lastAppliedVaultPos != TradingConstants.VAULT_DESK_ANCHOR
        ) {
            sculptureOffset = Vec3(0f, 0f, 0f)
            anchorManager.clearAnchor(worldPlacedRoot, previousAnchorUuid)
            worldPlacedRoot.components.get<TransformComponent>()?.position = Vector3(0f, 0f, 0f)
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

        // 1. Update Root Poses & Exclusive Mode Visibility
        worldPlacedRoot.components.get<TransformComponent>()?.position =
            Vector3(sculptureOffset.x, sculptureOffset.y, sculptureOffset.z)

        chartStageRoot.enabled = visible
        skylineRoot.enabled = visible && mode == HighTechMode.OBSIDIAN_SKYLINE && HighTechMode.OBSIDIAN_SKYLINE in builtModes
        consoleRoot.enabled = visible && mode == HighTechMode.VOLUMETRIC_CONSOLE && HighTechMode.VOLUMETRIC_CONSOLE in builtModes
        observatoryRoot.enabled = visible && mode == HighTechMode.HOLOGRAPHIC_OBSERVATORY && HighTechMode.HOLOGRAPHIC_OBSERVATORY in builtModes

        val showBeams = visible && mode == HighTechMode.HOLOGRAPHIC_OBSERVATORY && HighTechMode.HOLOGRAPHIC_OBSERVATORY in builtModes
        beamLeftEntity?.enabled = showBeams
        beamRightEntity?.enabled = showBeams
        liveLaserCyanEntity?.enabled = visible && mode == HighTechMode.HOLOGRAPHIC_OBSERVATORY

        // 2. Sync Active Mode's Signature 3D Luxury Geometry
        val activeSlot = state.activeSlot() ?: defaultPlaceholderSlab(state.activeSlotIndex)
        val activeSeries = state.klineSeries[activeSlot.symbol]

        when (mode) {
            HighTechMode.OBSIDIAN_SKYLINE -> if (HighTechMode.OBSIDIAN_SKYLINE in builtModes) {
                syncObsidianSkylineTowers(state)
            }
            HighTechMode.VOLUMETRIC_CONSOLE -> if (HighTechMode.VOLUMETRIC_CONSOLE in builtModes) {
                syncConsoleSapphireTerraces(activeSeries)
            }
            HighTechMode.HOLOGRAPHIC_OBSERVATORY -> if (HighTechMode.HOLOGRAPHIC_OBSERVATORY in builtModes) {
                syncObservatoryBeams(state.activeSlotIndex)
            }
        }

        // 3. Sync Shared Open-Air 44-Candle 3D K-Line Core + MA5 / MA20 + Volume Pillars + Gridlines + Live Cyan Laser
        syncShared3dCandles(activeSlot, activeSeries, mode)

        // 4. Choreographed Keynote Light Pulse & Micro-Spark on Ticker / Mode Switch
        if (didSwitchTicker || didSwitchMode) {
            triggerKeynoteLightPulse()
            particleEffects.triggerSlabBurst(TradingConstants.V9_CHART_CENTER_ANCHOR, isAlert = false)
        }
        if (state.alertPulseSeq > lastAlertPulseSeq) {
            lastAlertPulseSeq = state.alertPulseSeq
            triggerKeynoteLightPulse()
            particleEffects.triggerSlabBurst(TradingConstants.V9_CHART_CENTER_ANCHOR, isAlert = true)
        }
    }

    private fun syncObsidianSkylineTowers(state: TradingUiState) {
        val activeIdx = state.activeSlotIndex.coerceIn(0, TradingConstants.VAULT_SLOT_COUNT - 1)
        for (rig in skylineTowers) {
            val slab = state.vaultSlots.getOrNull(rig.slotIndex) ?: defaultPlaceholderSlab(rig.slotIndex)
            val series = state.klineSeries[slab.symbol]
            val isActive = rig.slotIndex == activeIdx
            val isUp = slab.change24hPct >= 0.0

            rig.gold.enabled = isActive
            rig.emerald.enabled = !isActive && isUp
            rig.ruby.enabled = !isActive && !isUp

            // Architectural skyline amphitheater profile + live momentum/volatility modulation
            val momentumFactor = (abs(slab.change24hPct).toFloat() / 3.5f).coerceIn(0f, 1f)
            val barRangeBoost = series?.bars?.takeLast(12)?.let { recent ->
                if (recent.size >= 4) {
                    val hi = recent.maxOf { it.high }
                    val lo = recent.minOf { it.low }
                    val avg = recent.last().close.coerceAtLeast(1e-6)
                    (((hi - lo) / avg).toFloat() * 14f).coerceIn(0f, 0.35f)
                } else {
                    0.12f
                }
            } ?: 0.12f

            // Back row towers stand slightly taller behind front row; inner right towers stay <= 0.135m so Right Price Axis is 100% clear!
            val isBackRow = (rig.slotIndex in 3..5) || (rig.slotIndex in 9..11)
            val baseH = if (isBackRow) 0.128f else 0.092f
            val maxH = if (rig.isInnerRight) 0.132f else if (isBackRow) 0.188f else 0.155f
            val activeLift = if (isActive) 0.018f else 0f
            val finalH = (baseH + momentumFactor * 0.036f + barRangeBoost * 0.032f + activeLift).coerceIn(0.078f, maxH)

            val activePrism = if (isActive) rig.gold else if (isUp) rig.emerald else rig.ruby
            activePrism.components.get<TransformComponent>()?.scaleVector =
                Vector3(if (isActive) 1.08f else 1.0f, finalH, if (isActive) 1.08f else 1.0f)
        }
    }

    private fun syncConsoleSapphireTerraces(series: KlineSeriesData?) {
        val bins = series?.vpvrBins.orEmpty()
        val count = sapphireSteps.size
        for (i in 0 until count) {
            val step = sapphireSteps[i]
            // Descending architectural staircase from left to right modulated by real VPVR liquidity bins!
            val u = i / (count - 1).coerceAtLeast(1).toFloat()
            val stairBase = 0.44f * (1f - u * 0.78f)
            val binMod = if (bins.isNotEmpty()) {
                val b = bins[(i * bins.size) / count]
                b.normalizedVolume.coerceIn(0.15f, 1.0f) * 0.10f
            } else {
                0.04f * sin(i * 0.9f)
            }
            val heightM = (stairBase + binMod).coerceIn(0.065f, 0.47f)
            step.components.get<TransformComponent>()?.scaleVector = Vector3(1.0f, heightM, 1.0f)
        }
    }

    private fun syncObservatoryBeams(activeSlotIndex: Int) {
        val cellWorld = TradingSceneMath.computeV9DeckCellWorldPos(activeSlotIndex)
        val targetBottomY = TradingConstants.V9_CHART_CENTER_ANCHOR.y - 0.125f
        val beamH = (targetBottomY - cellWorld.y).coerceIn(0.12f, 0.36f)

        beamLeftEntity?.components?.get<TransformComponent>()?.apply {
            position = Vector3(cellWorld.x - 0.046f, cellWorld.y, cellWorld.z)
            scaleVector = Vector3(1.0f, beamH, 1.0f)
        }
        beamRightEntity?.components?.get<TransformComponent>()?.apply {
            position = Vector3(cellWorld.x + 0.046f, cellWorld.y, cellWorld.z)
            scaleVector = Vector3(1.0f, beamH, 1.0f)
        }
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
        val bottomY = when (mode) {
            HighTechMode.OBSIDIAN_SKYLINE -> -0.155f
            HighTechMode.VOLUMETRIC_CONSOLE -> -0.165f
            HighTechMode.HOLOGRAPHIC_OBSERVATORY -> -0.125f
        }
        val topY = when (mode) {
            HighTechMode.OBSIDIAN_SKYLINE -> 0.165f
            HighTechMode.VOLUMETRIC_CONSOLE -> 0.165f
            HighTechMode.HOLOGRAPHIC_OBSERVATORY -> 0.185f
        }
        val heightSpan = topY - bottomY
        val showVolBars = mode != HighTechMode.VOLUMETRIC_CONSOLE
        val showMa20 = mode == HighTechMode.VOLUMETRIC_CONSOLE

        val ma5Points = ArrayList<Vec3>(n)
        val ma20Points = ArrayList<Vec3>(n)
        val origin = Vec3(0f, 0f, 0f)

        // Volume pillar base Y in local chartStageRoot coordinates:
        // - OBSIDIAN_SKYLINE: seated right on top of the curved titanium bridge (`1.374 - 1.670 = -0.296f`)!
        // - HOLOGRAPHIC_OBSERVATORY: sleek floating volume row below the candles (`1.445 - 1.670 = -0.225f`)!
        val volBaseY = if (mode == HighTechMode.OBSIDIAN_SKYLINE) -0.296f else -0.225f
        val volMaxH = if (mode == HighTechMode.OBSIDIAN_SKYLINE) 0.105f else 0.072f

        for (i in 0 until CANDLE_COUNT) {
            val rig = candleRigs[i]
            if (i >= n) {
                rig.emerald?.enabled = false
                rig.ruby?.enabled = false
                rig.live?.enabled = false
                rig.wick.enabled = false
                rig.volBar.enabled = false
                continue
            }
            val bar = bars[i]
            val isBull = bar.close >= bar.open
            val isLive = i == n - 1

            val lowNorm = ((bar.low - minLow) / priceSpan).toFloat().coerceIn(0f, 1f)
            val highNorm = ((bar.high - minLow) / priceSpan).toFloat().coerceIn(lowNorm + 0.02f, 1f)
            val bodyLowNorm = ((minOf(bar.open, bar.close) - minLow) / priceSpan).toFloat().coerceIn(0f, 1f)
            val bodyHighNorm = ((maxOf(bar.open, bar.close) - minLow) / priceSpan).toFloat().coerceIn(bodyLowNorm, 1f)
            val bodyMidNorm = (bodyLowNorm + bodyHighNorm) * 0.5f
            val wickMidNorm = (lowNorm + highNorm) * 0.5f
            val volNorm = (bar.volume / maxVol).toFloat().coerceIn(0.12f, 1.0f)

            // Smooth MA5 & MA20 points
            var ma5Sum = 0.0
            val ma5Start = (i - 4).coerceAtLeast(0)
            for (k in ma5Start..i) ma5Sum += bars[k].close
            val ma5Norm = (((ma5Sum / (i - ma5Start + 1)) - minLow) / priceSpan).toFloat().coerceIn(0.02f, 0.98f)

            var ma20Sum = 0.0
            val ma20Start = (i - 15).coerceAtLeast(0)
            for (k in ma20Start..i) ma20Sum += bars[k].close
            val ma20Norm = (((ma20Sum / (i - ma20Start + 1)) - minLow) / priceSpan).toFloat().coerceIn(0.02f, 0.98f)

            rig.wick.enabled = true
            rig.volBar.enabled = showVolBars
            if (isLive) {
                rig.live?.enabled = true
                rig.emerald?.enabled = false
                rig.ruby?.enabled = false
            } else {
                rig.live?.enabled = false
                rig.emerald?.enabled = isBull
                rig.ruby?.enabled = !isBull
            }
            val activeCandle = if (isLive) rig.live else if (isBull) rig.emerald else rig.ruby

            val bodyPos = TradingSceneMath.computeV9BarPosition(i, n, bodyMidNorm, mode, origin)
            val wickPos = TradingSceneMath.computeV9BarPosition(i, n, wickMidNorm, mode, origin)
            val bodyH = ((bodyHighNorm - bodyLowNorm) * heightSpan).coerceIn(0.012f, 0.135f)
            val wickH = ((highNorm - lowNorm) * heightSpan).coerceIn(bodyH + 0.012f, 0.21f)

            activeCandle?.components?.get<TransformComponent>()?.apply {
                position = Vector3(bodyPos.x, bodyPos.y, bodyPos.z)
                eulerAngles = EulerAngles(0f, 0f, 0f)
                scaleVector = Vector3(1.0f, bodyH, 1.0f)
            }
            rig.wick.components.get<TransformComponent>()?.apply {
                position = Vector3(wickPos.x, wickPos.y, wickPos.z)
                eulerAngles = EulerAngles(0f, 0f, 0f)
                scaleVector = Vector3(1.0f, wickH, 1.0f)
            }

            if (showVolBars) {
                val volH = 0.014f + volNorm * (volMaxH - 0.014f)
                val uNorm = (bodyPos.x / 0.46f).coerceIn(-1f, 1f)
                val deckCrownOffset = if (mode == HighTechMode.OBSIDIAN_SKYLINE) 0.004f * (1f - uNorm * uNorm) else 0f
                rig.volBar.components.get<TransformComponent>()?.apply {
                    position = Vector3(bodyPos.x, volBaseY + deckCrownOffset, bodyPos.z)
                    eulerAngles = EulerAngles(0f, 0f, 0f)
                    scaleVector = Vector3(1.0f, volH, 1.0f)
                }
            }

            val ma5Base = TradingSceneMath.computeV9BarPosition(i, n, ma5Norm, mode, origin)
            ma5Points += Vec3(ma5Base.x, ma5Base.y, ma5Base.z + 0.010f)

            if (showMa20) {
                val ma20Base = TradingSceneMath.computeV9BarPosition(i, n, ma20Norm, mode, origin)
                ma20Points += Vec3(ma20Base.x, ma20Base.y, ma20Base.z + 0.015f)
            }
        }

        // Connect 43 Liquid-Gold MA5 Spline Segments
        syncSplineSegments(ma5SegEntities, ma5Points, enabled = true)
        // Connect 43 Ice-White MA20 Spline Segments (VOLUMETRIC_CONSOLE only)
        syncSplineSegments(ma20SegEntities, ma20Points, enabled = showMa20)

        // Position 3 Hairline Brushed-Platinum Horizontal Price Gridlines at 20% / 50% / 80% height
        val gridWidthScale = if (mode == HighTechMode.OBSIDIAN_SKYLINE) 0.84f else 0.90f
        val gridFractions = floatArrayOf(0.20f, 0.50f, 0.80f)
        for (g in gridHairlineEntities.indices) {
            val gy = bottomY + gridFractions[g] * heightSpan
            gridHairlineEntities[g].components.get<TransformComponent>()?.apply {
                position = Vector3(0f, gy, -0.014f)
                scaleVector = Vector3(gridWidthScale, 1.0f, 1.0f)
            }
        }

        // Position Horizontal Electric Ice-Cyan Live-Price Laser Beam at live close height (HOLOGRAPHIC_OBSERVATORY)
        if (mode == HighTechMode.HOLOGRAPHIC_OBSERVATORY) {
            val livePrice = if (activeSlot.price > 0.0) activeSlot.price else bars.last().close
            val liveNorm = ((livePrice - minLow) / priceSpan).toFloat().coerceIn(0.02f, 0.98f)
            val laserY = bottomY + liveNorm * heightSpan
            liveLaserCyanEntity?.components?.get<TransformComponent>()?.apply {
                position = Vector3(0.02f, laserY, 0.008f)
                scaleVector = Vector3(0.94f, 1.0f, 1.0f)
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

        val towerSlot = resolvePrefixedIndex(hitEntity, SKYLINE_TOWER_PREFIX)
        if (towerSlot != null) {
            dispatch(TradingAction.SelectSlot(towerSlot))
            dispatch(TradingAction.PullOutSlab(towerSlot))
            return true
        }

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
        val isBase = targetEntity != null && (
            findNamedAncestor(targetEntity, SKYLINE_ROOT_NAME) != null ||
                findNamedAncestor(targetEntity, CONSOLE_ROOT_NAME) != null ||
                findNamedAncestor(targetEntity, OBSERVATORY_ROOT_NAME) != null ||
                findNamedAncestor(targetEntity, HERO_SCULPTURE_NAME) != null
            )
        if (isBase) {
            if (!isDraggingBase) {
                isDraggingBase = true
                handleDragStart()
            }
            sculptureOffset = Vec3(
                x = (sculptureOffset.x + deltaMetersX).coerceIn(-1.6f, 1.6f),
                y = (sculptureOffset.y + deltaMetersY).coerceIn(-0.6f, 1.2f),
                z = (sculptureOffset.z + deltaMetersZ).coerceIn(-2.0f, 0.6f),
            )
            worldPlacedRoot.components.get<TransformComponent>()?.position =
                Vector3(sculptureOffset.x, sculptureOffset.y, sculptureOffset.z)
        }
    }

    /** Detach the hardware world anchor as soon as a drag gesture begins. */
    fun handleDragStart() {
        if (disposed) return
        runCatching { worldPlacedRoot.components.remove(AnchorComponent::class.java) }
    }

    fun handleDragEnd() {
        if (!isDraggingBase) return
        isDraggingBase = false
        val finalWorld = Vec3(
            sculptureOffset.x,
            sculptureOffset.y,
            sculptureOffset.z,
        )
        dispatch(TradingAction.UpdateVaultPose(finalWorld, latestState.vaultPose.rot, latestState.vaultPose.anchorUuid))
        anchorManager.persistVaultAnchor(
            previousUuid = latestState.vaultPose.anchorUuid,
            worldPos = finalWorld,
            worldQuat = latestState.vaultPose.rot,
            entityProvider = { worldPlacedRoot },
        )
    }

    fun attachHudPanel(panel: Entity) {
        worldPlacedRoot.addChild(panel)
    }

    fun resetSculptureOffset() {
        sculptureOffset = Vec3(0f, 0f, 0f)
        anchorManager.clearAnchor(worldPlacedRoot, latestState.vaultPose.anchorUuid)
        if (initialized && !disposed) {
            worldPlacedRoot.components.get<TransformComponent>()?.position = Vector3(0f, 0f, 0f)
        }
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        initialized = false
        stageScope.cancel()
        updateSubscription?.cancel()
        updateSubscription = null
        anchorManager.dispose()
        particleEffects.dispose()
        candleRigs.clear()
        ma5SegEntities.clear()
        ma20SegEntities.clear()
        gridHairlineEntities.clear()
        skylineTowers.clear()
        sapphireSteps.clear()
        builtModes.clear()
        liveLaserCyanEntity = null
        beamLeftEntity = null
        beamRightEntity = null
        coolGrazingLight = null
        warmGoldLight = null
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

    private fun mountStudioLights(content: SpatialViewContent) {
        val root = Entity().apply { setName("v9_keynote_studio_lights") }

        // Oblique shadow-free Keynote directional key light sculpting brushed gunmetal titanium & chrome chamfers
        val keyLight = Entity().apply {
            setName("v9_key_directional")
            components.get<TransformComponent>()?.eulerAngles = EulerAngles(-38f, 34f, 0f)
            components.set(
                DirectionalLightComponent(
                    color = Color4(0.98f, 0.99f, 1.0f, 1.0f),
                    intensity = 5800f,
                    castsShadowEnabled = false,
                ),
            )
        }
        root.addChild(keyLight)

        // Cool-white architectural rim light grazing across the curved titanium bridge & obsidian prism chamfers
        val coolLight = Entity().apply {
            setName("v9_cool_grazing_light")
            components.get<TransformComponent>()?.position = Vector3(-0.46f, 1.62f, -0.76f)
            components.set(
                PointLightComponent(
                    color = Color4(0.86f, 0.94f, 1.0f, 1.0f),
                    intensity = 2200f,
                    attenuationRadius = 2.6f,
                ),
            )
        }
        root.addChild(coolLight)
        coolGrazingLight = coolLight

        // Warm liquid-gold Keynote accent light catching the titanium arc & MA5 spline
        val warmLight = Entity().apply {
            setName("v9_warm_gold_accent_light")
            components.get<TransformComponent>()?.position = Vector3(0.42f, 1.72f, -0.80f)
            components.set(
                PointLightComponent(
                    color = Color4(1.0f, 0.84f, 0.56f, 1.0f),
                    intensity = 1750f,
                    attenuationRadius = 2.5f,
                ),
            )
        }
        root.addChild(warmLight)
        warmGoldLight = warmLight

        content.addEntity(root)
        lightsRoot = root
    }

    private fun triggerKeynoteLightPulse() {
        accentPulseTimerSec = 0.95f
    }

    private fun tickChoreographedLights(dt: Float) {
        lightBreathTimeSec += dt
        lightUpdateCooldownSec += dt
        if (accentPulseTimerSec > 0f) {
            accentPulseTimerSec = (accentPulseTimerSec - dt).coerceAtLeast(0f)
        }
        if (lightUpdateCooldownSec < 0.16f) return
        lightUpdateCooldownSec = 0f

        val breathLm = 1750f + sin(lightBreathTimeSec * 1.4f) * 260f
        val intensity = if (accentPulseTimerSec > 0f) {
            val t = (accentPulseTimerSec / 0.95f).coerceIn(0f, 1f)
            breathLm + (3400f - breathLm) * t * t
        } else {
            breathLm
        }
        if (abs(intensity - lastAppliedLightLm) < 35f && accentPulseTimerSec <= 0f) return
        lastAppliedLightLm = intensity
        warmGoldLight?.components?.set(
            PointLightComponent(
                color = Color4(1.0f, 0.84f, 0.56f, 1.0f),
                intensity = intensity,
                attenuationRadius = 2.5f,
            ),
        )
    }

    private fun attachSplitIblRecursively(entity: Entity, ibl: Entity?, defaultScale: Float = 0.68f) {
        if (ibl == null) return
        runCatching {
            val n = entity.getName().lowercase()
            val splitScale = when {
                "obsidian" in n -> 0.24f
                "chrome" in n -> 0.96f
                "titanium" in n -> 0.90f
                "oled_candle" in n -> 0.36f
                "laser" in n -> 0.40f
                "sapphire" in n || "glass" in n -> 0.70f
                "gold" in n || "platinum" in n || "ice" in n -> 0.86f
                else -> defaultScale
            }
            if (entity.components.has<ModelComponent>()) {
                entity.components.set(ImageBasedLightReceiverComponent(ibl))
                entity.components.set(EnvironmentLightingSettingsComponent(splitScale))
            }
            entity.getChildren().forEach { child ->
                attachSplitIblRecursively(child, ibl, defaultScale)
            }
        }
    }

    private fun resolvePrefixedIndex(entity: Entity, prefix: String): Int? {
        var cur: Entity? = entity
        var depth = 0
        while (cur != null && depth <= 12) {
            val name = cur.getName()
            if (name.startsWith(prefix)) {
                return name.removePrefix(prefix).toIntOrNull()
            }
            cur = cur.getParent()
            depth++
        }
        return null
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
        marketTag = if (index < 4) "CRYPTO" else if (index < 8) "US" else "HK",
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

    // ---- Main-thread procedural fallbacks ----

    private fun fallbackArcBridge(): Entity {
        val mat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.56f, 0.62f, 0.70f, 1f))
            setMetallic(0.94f)
            setRoughness(0.16f)
        }
        return ModelEntity(MeshResource.createBox(Vector3(0.92f, 0.020f, 0.135f), 0.003f), mat)
    }

    private fun fallbackObsidianTower(glow: Color4): Entity {
        val mat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.02f, 0.025f, 0.035f, 1f))
            setEmissiveColor(glow)
            setRoughness(0.32f)
        }
        return ModelEntity(MeshResource.createBox(Vector3(0.028f, 1.0f, 0.028f), 0.002f), mat).apply {
            components.get<TransformComponent>()?.position = Vector3(0f, 0.5f, 0f)
        }
    }

    private fun fallbackConsoleBody(): Entity {
        val mat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.02f, 0.024f, 0.032f, 1f))
            setMetallic(0.20f)
            setRoughness(0.42f)
        }
        return ModelEntity(MeshResource.createBox(Vector3(0.68f, 0.048f, 0.24f), 0.004f), mat)
    }

    private fun fallbackSapphireStep(): Entity {
        val mat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(0.12f, 0.54f, 0.96f, 0.36f))
            setOpacity(0.36f)
            setDepthWrite(false)
        }
        return ModelEntity(MeshResource.createBox(Vector3(0.048f, 1.0f, 0.038f), 0.001f), mat).apply {
            components.get<TransformComponent>()?.position = Vector3(0f, 0.5f, 0f)
        }
    }

    private fun fallbackObservatoryDeck(): Entity {
        val mat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.04f, 0.06f, 0.10f, 1f))
            setMetallic(0.60f)
            setRoughness(0.22f)
        }
        return ModelEntity(MeshResource.createBox(Vector3(0.58f, 0.016f, 0.28f), 0.003f), mat)
    }

    private fun fallbackLightBeam(): Entity {
        val mat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(0.22f, 0.74f, 0.97f, 0.90f))
            setOpacity(0.90f)
            setDepthWrite(false)
        }
        return ModelEntity(MeshResource.createBox(Vector3(0.0022f, 1.0f, 0.0022f), 0.0005f), mat).apply {
            components.get<TransformComponent>()?.position = Vector3(0f, 0.5f, 0f)
        }
    }

    private fun fallbackCandle(color: Color4): Entity {
        val mat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(color)
            setEmissiveColor(color)
            setRoughness(0.14f)
        }
        return ModelEntity(MeshResource.createBox(Vector3(0.0078f, 1.0f, 0.0078f), 0.001f), mat)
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
            setMetallic(0.72f)
            setRoughness(0.16f)
        }
        return ModelEntity(MeshResource.createBox(Vector3(1.0f, 0.0030f, 0.0030f), 0.0005f), mat)
    }

    private fun fallbackVolBar(): Entity {
        val mat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.24f, 0.28f, 0.34f, 1f))
            setMetallic(0.90f)
            setRoughness(0.20f)
        }
        return ModelEntity(MeshResource.createBox(Vector3(0.0064f, 1.0f, 0.0064f), 0.0008f), mat).apply {
            components.get<TransformComponent>()?.position = Vector3(0f, 0.5f, 0f)
        }
    }

    private fun fallbackGridHairline(): Entity {
        val mat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(0.68f, 0.76f, 0.86f, 0.36f))
            setOpacity(0.36f)
            setDepthWrite(false)
        }
        return ModelEntity(MeshResource.createBox(Vector3(0.64f, 0.0009f, 0.0009f), 0.0002f), mat)
    }

    private fun fallbackCyanLaser(): Entity {
        val mat = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.22f, 0.74f, 0.97f, 1f))
        }
        return ModelEntity(MeshResource.createBox(Vector3(0.62f, 0.0014f, 0.0014f), 0.0003f), mat)
    }

    companion object {
        private const val TAG = "V9LuxuryStageCtrl"
        const val VAULT_CHASSIS_NAME = "v9_skyline_titanium_arc_root"
        const val SKYLINE_ROOT_NAME = VAULT_CHASSIS_NAME
        const val CONSOLE_ROOT_NAME = "v9_volumetric_console_root"
        const val OBSERVATORY_ROOT_NAME = "v9_holographic_observatory_root"
        const val HERO_SCULPTURE_NAME = "v9_open_air_3d_kline_root"
        const val SKYLINE_TOWER_PREFIX = "v9_skyline_tower_"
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
