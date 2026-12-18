package com.picoapp.spatialtradingcube.scene

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.EnvironmentLightingSettingsComponent
import com.pico.spatial.core.ecs.ImageBasedLightComponent
import com.pico.spatial.core.ecs.ImageBasedLightReceiverComponent
import com.pico.spatial.core.ecs.ImageBasedLightSource
import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.ObjectAudioComponent
import com.pico.spatial.core.ecs.PointLightComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.audio.AudioPlayerController
import com.pico.spatial.core.ecs.audio.Directivity
import com.pico.spatial.core.ecs.audio.DistanceAttenuationMode
import com.pico.spatial.core.ecs.event.SceneEvents
import com.pico.spatial.core.ecs.resource.AudioResource
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.ImageBasedLightingGenerationOption
import com.pico.spatial.core.ecs.resource.ImageBasedLightingSampleQuality
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.TextureEncoding
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.lifecycle.Cancellable
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.picoapp.spatialtradingcube.contract.AssetManifest
import com.picoapp.spatialtradingcube.contract.KlineSeriesData
import com.picoapp.spatialtradingcube.contract.RealKlineBar
import com.picoapp.spatialtradingcube.contract.TradingAction
import com.picoapp.spatialtradingcube.contract.TradingUiState
import com.picoapp.spatialtradingcube.contract.VaultSlabState
import com.picoapp.spatialtradingcube.contract.Vec3
import kotlinx.coroutines.Dispatchers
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
 * V10 Standalone Shared Space 3D Volumetric K-Line Ticker Controller (`Form.Volumetric`).
 *
 * Renders an open-air, zero-frame luxury 3D K-line sculpture (curved obsidian titanium plinth bar,
 * 44 3D emerald/ruby candles, platinum wicks, liquid-gold MA5 spline, gunmetal 3D volume strip,
 * glacier-cyan live price laser, and amber breakout pulse halo) centered at `(0, 0, 0)` inside an
 * independent PICO OS 6 `Form.Volumetric` container so native OS grab bar & `WorldScale.Dynamic`
 * move/scale it anywhere overhead or along side walls with zero drift.
 *
 * Assets are loaded strictly sequentially on `Dispatchers.IO` with `yield()` between every GLB,
 * every child model receives the split Keynote studio IBL, and [dispose] releases every entity,
 * prototype, texture, light and ECS subscription owned by this window.
 */
class VolumetricTickerController(
    private var symbol: String,
    private val dispatch: (TradingAction) -> Unit,
) {
    private data class TickerModels(
        val iblTex: TextureResource?,
        val candleEmerald: Entity,
        val candleRuby: Entity,
        val candleLive: Entity,
        val wickPlatinum: Entity,
        val maSegGold: Entity,
        val volBarMetal: Entity,
        val gridHairline: Entity,
        val liveLaserCyan: Entity,
        val plinthArc: Entity,
    )

    private data class CandleRig(
        val index: Int,
        val emerald: Entity?,
        val ruby: Entity?,
        val wick: Entity,
        val volBar: Entity,
    )

    private val root: Entity = Entity().apply { setName(ROOT_NAME) }
    private val pulseRoot: Entity = Entity().apply { setName(PULSE_ROOT_NAME) }
    private val lightsRoot: Entity = Entity().apply { setName(LIGHTS_ROOT_NAME) }

    private val prototypes = mutableListOf<Entity>()
    private val candleRigs = mutableListOf<CandleRig>()
    private val ma5Segments = mutableListOf<Entity>()
    private val gridHairlines = mutableListOf<Entity>()

    private var liveLaser: Entity? = null
    private var liveCandle: Entity? = null
    private var iblEntity: Entity? = null
    private var iblTexture: TextureResource? = null
    private var warmLight: Entity? = null
    private var alertAudioResource: AudioResource? = null
    private var alertAudioController: AudioPlayerController? = null

    private var latestState: TradingUiState = TradingUiState()
    private var lastAlertPulseSeq: Long = 0L
    private var initialized = false
    private var disposed = false
    private var updateSubscription: Cancellable? = null

    private var alertPulseTimerSec: Float = 0f
    private var pulseLightCooldownSec: Float = 0f
    private var pulseVisualActive: Boolean = false

    private var hasRenderedChart: Boolean = false
    private var lastRenderedBars: List<RealKlineBar> = emptyList()
    private var lastRenderedLivePrice: Double? = null

    suspend fun initialize(content: SpatialViewContent, initialState: TradingUiState) {
        if (initialized || disposed) return
        latestState = initialState
        lastAlertPulseSeq = initialState.alertPulseSeq

        // Serialize multi-window GLB/IBL loading across concurrent 3D Volumetric windows so PICO Spatial
        // Binder IPC is never saturated when spawning 3-4 overhead ticker windows together.
        val ready = loadMutex.withLock {
            if (initialized || disposed) return@withLock false
            val models = loadModelsSequentially() ?: return@withLock false
            if (disposed) {
                models.iblTex?.let { runCatching { it.close() } }
                return@withLock false
            }

            mountStudioIbl(content, models.iblTex)
            buildChart(models)
            if (disposed) return@withLock false

            mountLights()
            mountAlertAudio()
            root.addChild(lightsRoot)
            content.addEntity(root)
            true
        }
        if (!ready || disposed) return

        updateSubscription?.cancel()
        updateSubscription = content.subscribe(SceneEvents.Update::class.java) { event ->
            if (!disposed) {
                tickAlertPulse(event.deltaTime.coerceIn(0f, 0.1f))
            }
        }

        initialized = true
        hasRenderedChart = false
        lastRenderedBars = emptyList()
        lastRenderedLivePrice = null
        syncState(latestState)
    }

    fun setSymbol(newSymbol: String) {
        val normalized = newSymbol.trim()
        if (normalized.isEmpty() || normalized == symbol) return
        symbol = normalized
        if (!initialized || disposed) return
        cancelAlertPulse()
        hasRenderedChart = false
        lastRenderedBars = emptyList()
        lastRenderedLivePrice = null
        syncState(latestState)
    }

    fun getSymbol(): String = symbol

    fun syncState(state: TradingUiState) {
        latestState = state
        if (!initialized || disposed) return

        root.enabled = !state.privacyMask

        if (state.alertPulseSeq > lastAlertPulseSeq) {
            lastAlertPulseSeq = state.alertPulseSeq
            if (state.lastAlertSymbol == symbol) {
                triggerAlertPulse()
            }
        }

        val series = state.klineSeries[symbol]
        val slot = state.vaultSlots.firstOrNull { it.symbol == symbol }
        val realBars = series?.bars?.takeLast(CANDLE_COUNT).orEmpty()
        val bars = if (realBars.isNotEmpty()) realBars else buildSyntheticBars(slot, series)
        val slotPrice = slot?.price?.takeIf { it.isFinite() && it > 0.0 }
        val livePrice = slotPrice
            ?: bars.lastOrNull()?.close?.takeIf { it.isFinite() && it > 0.0 }

        if (!hasRenderedChart || bars != lastRenderedBars || livePrice != lastRenderedLivePrice) {
            hasRenderedChart = true
            lastRenderedBars = bars
            lastRenderedLivePrice = livePrice
            applyChart(bars, livePrice)
        }
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        initialized = false
        updateSubscription?.cancel()
        updateSubscription = null
        alertPulseTimerSec = 0f
        pulseVisualActive = false
        pulseLightCooldownSec = 0f
        candleRigs.clear()
        ma5Segments.clear()
        gridHairlines.clear()
        liveLaser = null
        liveCandle = null
        warmLight = null
        alertAudioController?.let { ctrl ->
            runCatching {
                if (ctrl.valid && ctrl.isPlaying()) ctrl.stop()
                ctrl.close()
            }
        }
        alertAudioController = null
        alertAudioResource?.let { runCatching { it.close() } }
        alertAudioResource = null
        prototypes.forEach { runCatching { it.destroy(recursively = true) } }
        prototypes.clear()
        runCatching { root.destroy(recursively = true) }
        iblEntity?.let { runCatching { it.destroy(recursively = true) } }
        iblEntity = null
        iblTexture?.let { runCatching { it.close() } }
        iblTexture = null
        hasRenderedChart = false
        lastRenderedBars = emptyList()
        lastRenderedLivePrice = null
    }

    // ---- Loading -----------------------------------------------------------------------------

    private suspend fun loadModelsSequentially(): TickerModels? {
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
                Log.w(TAG, "Volumetric studio HDR IBL load fallback: ${err.message}")
            }.getOrNull()
        }
        if (disposed) {
            iblTex?.let { runCatching { it.close() } }
            return null
        }
        yield()

        suspend fun loadPrototype(relativePath: String, fallback: () -> Entity): Entity? {
            if (disposed) return null
            val loaded = loadGlbOrFallback(relativePath, fallback)
            if (disposed) {
                runCatching { loaded.destroy(recursively = true) }
                return null
            }
            prototypes += loaded
            yield()
            return loaded
        }

        fun abandon(): TickerModels? {
            iblTex?.let { runCatching { it.close() } }
            return null
        }

        val candleEmerald = loadPrototype(AssetManifest.Models.V9_CANDLE_EMERALD) {
            fallbackCandle(Color4(0.0f, 0.82f, 0.52f, 1f))
        } ?: return abandon()
        val candleRuby = loadPrototype(AssetManifest.Models.V9_CANDLE_RUBY) {
            fallbackCandle(Color4(0.96f, 0.25f, 0.37f, 1f))
        } ?: return abandon()
        val candleLive = loadPrototype(AssetManifest.Models.V9_CANDLE_LIVE) {
            fallbackCandle(Color4(0.10f, 0.96f, 0.68f, 1f))
        } ?: return abandon()
        val wickPlatinum = loadPrototype(AssetManifest.Models.V9_WICK_PLATINUM, ::fallbackWick)
            ?: return abandon()
        val maSegGold = loadPrototype(AssetManifest.Models.V9_MA_SEG_GOLD) {
            fallbackMaSeg(Color4(0.96f, 0.69f, 0.25f, 1f))
        } ?: return abandon()
        val volBarMetal = loadPrototype(AssetManifest.Models.V9_VOL_BAR_METAL, ::fallbackVolBar)
            ?: return abandon()
        val gridHairline = loadPrototype(AssetManifest.Models.V9_GRID_HAIRLINE, ::fallbackGridHairline)
            ?: return abandon()
        val liveLaserCyan = loadPrototype(AssetManifest.Models.V9_LIVE_LASER_CYAN, ::fallbackCyanLaser)
            ?: return abandon()
        val plinthArc = loadPrototype(AssetManifest.Models.SKYLINE_TITANIUM_ARC, ::fallbackArcPlinth)
            ?: return abandon()

        return TickerModels(
            iblTex = iblTex,
            candleEmerald = candleEmerald,
            candleRuby = candleRuby,
            candleLive = candleLive,
            wickPlatinum = wickPlatinum,
            maSegGold = maSegGold,
            volBarMetal = volBarMetal,
            gridHairline = gridHairline,
            liveLaserCyan = liveLaserCyan,
            plinthArc = plinthArc,
        )
    }

    private fun mountStudioIbl(content: SpatialViewContent, texture: TextureResource?) {
        if (texture == null) return
        iblTexture = texture
        val ibl = Entity().apply {
            setName(IBL_ENTITY_NAME)
            components.set(
                ImageBasedLightComponent(
                    source = ImageBasedLightSource.Single(texture),
                    intensityExponent = 4.4f,
                ),
            )
        }
        content.addEntity(ibl)
        iblEntity = ibl
    }

    // ---- Chart construction ------------------------------------------------------------------

    private suspend fun buildChart(models: TickerModels) {
        root.components.get<TransformComponent>()?.apply {
            position = Vector3(0f, -0.008f, 0f)
            eulerAngles = EulerAngles(0f, 0f, 0f)
            scaleVector = Vector3(0.82f, 0.80f, 0.82f)
        }
        buildPlinth(models)
        buildCandles(models)
        buildMaSpline(models)
        buildGrid(models)
        buildLiveLaser(models)
        root.addChild(pulseRoot)
    }

    private fun buildPlinth(models: TickerModels) {
        val plinth = cloneOrFallback(models.plinthArc, ::fallbackArcPlinth).apply {
            setName(PLINTH_NAME)
            components.get<TransformComponent>()?.apply {
                position = Vector3(0f, PLINTH_Y, 0f)
                eulerAngles = EulerAngles(0f, 0f, 0f)
                scaleVector = PLINTH_SCALE
            }
        }
        attachSplitIblRecursively(plinth, iblEntity, defaultScale = 0.90f)
        root.addChild(plinth)
    }

    private suspend fun buildCandles(models: TickerModels) {
        candleRigs.clear()
        pulseRoot.components.get<TransformComponent>()?.apply {
            position = Vector3(0f, 0f, 0f)
            eulerAngles = EulerAngles(0f, 0f, 0f)
            scaleVector = Vector3(1f, 1f, 1f)
        }
        for (i in 0 until CANDLE_COUNT) {
            if (disposed) return
            val emerald = cloneOrFallback(models.candleEmerald) {
                fallbackCandle(Color4(0.0f, 0.82f, 0.52f, 1f))
            }.apply {
                setName("v10_vol_candle_emerald_$i")
                enabled = false
            }.also {
                attachSplitIblRecursively(it, iblEntity, defaultScale = 0.36f)
                pulseRoot.addChild(it)
            }
            val ruby = cloneOrFallback(models.candleRuby) {
                fallbackCandle(Color4(0.96f, 0.25f, 0.37f, 1f))
            }.apply {
                setName("v10_vol_candle_ruby_$i")
                enabled = false
            }.also {
                attachSplitIblRecursively(it, iblEntity, defaultScale = 0.36f)
                pulseRoot.addChild(it)
            }
            val wick = cloneOrFallback(models.wickPlatinum, ::fallbackWick).apply {
                setName("v10_vol_wick_$i")
                enabled = false
            }.also {
                attachSplitIblRecursively(it, iblEntity, defaultScale = 0.88f)
                pulseRoot.addChild(it)
            }
            val volBar = cloneOrFallback(models.volBarMetal, ::fallbackVolBar).apply {
                setName("v10_vol_bar_$i")
                enabled = false
            }.also {
                attachSplitIblRecursively(it, iblEntity, defaultScale = 0.88f)
                pulseRoot.addChild(it)
            }
            candleRigs += CandleRig(i, emerald, ruby, wick, volBar)
            if (i % 11 == 10) yield()
        }

        val live = cloneOrFallback(models.candleLive) {
            fallbackCandle(Color4(0.10f, 0.96f, 0.68f, 1f))
        }.apply {
            setName("v10_vol_candle_live")
            enabled = false
        }.also {
            attachSplitIblRecursively(it, iblEntity, defaultScale = 0.42f)
            pulseRoot.addChild(it)
        }
        liveCandle = live
    }

    private suspend fun buildMaSpline(models: TickerModels) {
        ma5Segments.clear()
        for (i in 0 until CANDLE_COUNT - 1) {
            if (disposed) return
            val seg = cloneOrFallback(models.maSegGold) {
                fallbackMaSeg(Color4(0.96f, 0.69f, 0.25f, 1f))
            }.apply {
                setName("v10_vol_ma5_seg_$i")
                enabled = false
            }.also {
                attachSplitIblRecursively(it, iblEntity, defaultScale = 0.84f)
                pulseRoot.addChild(it)
            }
            ma5Segments += seg
            if (i % 11 == 10) yield()
        }
    }

    private fun buildGrid(models: TickerModels) {
        gridHairlines.clear()
        for (i in 0 until GRID_LINE_COUNT) {
            val line = cloneOrFallback(models.gridHairline, ::fallbackGridHairline).apply {
                setName("v10_vol_grid_$i")
                enabled = false
            }.also {
                attachSplitIblRecursively(it, iblEntity, defaultScale = 0.72f)
                pulseRoot.addChild(it)
            }
            gridHairlines += line
        }
    }

    private fun buildLiveLaser(models: TickerModels) {
        val laser = cloneOrFallback(models.liveLaserCyan, ::fallbackCyanLaser).apply {
            setName("v10_vol_live_laser")
            enabled = false
        }.also {
            attachSplitIblRecursively(it, iblEntity, defaultScale = 0.40f)
            pulseRoot.addChild(it)
        }
        liveLaser = laser
    }

    // ---- Lighting & alert pulse --------------------------------------------------------------

    private fun mountLights() {
        val keyLight = Entity().apply {
            setName(KEY_LIGHT_NAME)
            components.get<TransformComponent>()?.eulerAngles = EulerAngles(-38f, 34f, 0f)
            components.set(
                DirectionalLightComponent(
                    color = Color4(0.98f, 0.99f, 1.0f, 1f),
                    intensity = KEY_LIGHT_INTENSITY,
                    castsShadowEnabled = false,
                ),
            )
        }
        lightsRoot.addChild(keyLight)

        val warm = Entity().apply {
            setName(WARM_LIGHT_NAME)
            components.get<TransformComponent>()?.position = Vector3(0.38f, 0.32f, 0.44f)
            components.set(
                PointLightComponent(
                    color = WARM_LIGHT_BASE_COLOR,
                    intensity = WARM_LIGHT_BASE_INTENSITY,
                    attenuationRadius = WARM_LIGHT_RADIUS,
                ),
            )
        }
        lightsRoot.addChild(warm)
        warmLight = warm
    }

    private suspend fun mountAlertAudio() {
        val loadedRes = withContext(Dispatchers.IO) {
            runCatching {
                AudioResource.load(
                    name = "vol_sfx_amber_alert",
                    path = AssetManifest.toAssetUri(AssetManifest.Audio.SFX_AMBER_ALERT),
                    loadType = LoadType.FROM_ASSETS,
                )
            }.onFailure { err ->
                Log.w(TAG, "Volumetric spatial alert audio load fallback: ${err.message}")
            }.getOrNull()
        }
        if (disposed || loadedRes == null || !loadedRes.valid) {
            loadedRes?.let { runCatching { it.close() } }
            return
        }
        alertAudioResource = loadedRes
        val emitter = Entity().apply {
            setName("v10_vol_alert_audio_emitter")
            components.get<TransformComponent>()?.position = Vector3(0f, 0.02f, 0f)
            components.set(
                ObjectAudioComponent(
                    volume = 0.92f,
                    directivity = Directivity(pattern = 0f, sharpness = 0f),
                    distanceAttenuationMode = DistanceAttenuationMode.INVERSE_SQUARED,
                    reverbVolume = 0.30f,
                    soundRadiusLevel = 0.18f,
                ),
            )
        }
        pulseRoot.addChild(emitter)
        val ctrl = runCatching { emitter.prepareAudio(loadedRes) }.getOrNull()
        if (ctrl != null && ctrl.valid) {
            ctrl.setLoop(false)
            ctrl.setVolume(if (latestState.sfxEnabled) 0.92f else 0f)
            alertAudioController = ctrl
        }
    }

    private fun triggerAlertPulse() {
        alertPulseTimerSec = ALERT_PULSE_DURATION_SEC
        pulseLightCooldownSec = 0f
        pulseVisualActive = true
        applyPulseScale(0f)
        applyPulseLight(0f)
        if (latestState.sfxEnabled) {
            alertAudioController?.let { ctrl ->
                if (ctrl.valid) {
                    runCatching {
                        if (ctrl.isPlaying()) ctrl.stop()
                        ctrl.setVolume(0.92f)
                        ctrl.seekTo(0L)
                        ctrl.play()
                    }
                }
            }
        }
    }

    private fun cancelAlertPulse() {
        alertPulseTimerSec = 0f
        pulseLightCooldownSec = 0f
        if (pulseVisualActive) {
            pulseVisualActive = false
            applyPulseScale(0f)
            applyPulseLight(0f)
        }
    }

    private fun tickAlertPulse(dt: Float) {
        if (!pulseVisualActive && alertPulseTimerSec <= 0f) return
        if (alertPulseTimerSec > 0f) {
            alertPulseTimerSec = (alertPulseTimerSec - dt).coerceAtLeast(0f)
        }
        val elapsed = (ALERT_PULSE_DURATION_SEC - alertPulseTimerSec)
            .coerceIn(0f, ALERT_PULSE_DURATION_SEC)
        val envelope = computePulseEnvelope(elapsed)
        applyPulseScale(envelope)

        pulseLightCooldownSec += dt
        val finished = alertPulseTimerSec <= 0f
        if (pulseLightCooldownSec >= PULSE_LIGHT_UPDATE_INTERVAL_SEC || finished) {
            pulseLightCooldownSec = 0f
            applyPulseLight(envelope)
        }
        if (finished) {
            pulseVisualActive = false
            applyPulseScale(0f)
            applyPulseLight(0f)
        }
    }

    /** Fast attack, slow decay across the fixed 1.4 s pulse window. */
    private fun computePulseEnvelope(elapsedSec: Float): Float {
        val t = (elapsedSec / ALERT_PULSE_DURATION_SEC).coerceIn(0f, 1f)
        return if (t < 0.12f) {
            t / 0.12f
        } else {
            val d = (t - 0.12f) / 0.88f
            val remain = (1f - d).coerceIn(0f, 1f)
            remain * remain
        }
    }

    private fun applyPulseScale(envelope: Float) {
        val scale = 1f + PULSE_SCALE_AMPLITUDE * envelope.coerceIn(0f, 1f)
        pulseRoot.components.get<TransformComponent>()?.scaleVector = Vector3(scale, scale, scale)
    }

    private fun applyPulseLight(envelope: Float) {
        val e = envelope.coerceIn(0f, 1f)
        val intensity = WARM_LIGHT_BASE_INTENSITY +
            (WARM_LIGHT_PEAK_INTENSITY - WARM_LIGHT_BASE_INTENSITY) * e
        val color = Color4(
            1.0f,
            0.84f + (0.60f - 0.84f) * e,
            0.56f + (0.16f - 0.56f) * e,
            1.0f,
        )
        warmLight?.components?.set(
            PointLightComponent(
                color = color,
                intensity = intensity,
                attenuationRadius = WARM_LIGHT_RADIUS,
            ),
        )
    }

    // ---- Chart state application -------------------------------------------------------------

    private fun applyChart(bars: List<RealKlineBar>, livePrice: Double?) {
        val layout = VolumetricChartMath.computeLayout(bars, livePrice)
        val hasBars = layout.bars.isNotEmpty()

        for (rig in candleRigs) {
            val bar = layout.bars.getOrNull(rig.index)
            if (bar == null) {
                rig.emerald?.enabled = false
                rig.ruby?.enabled = false
                rig.wick.enabled = false
                rig.volBar.enabled = false
                continue
            }
            rig.wick.enabled = true
            rig.volBar.enabled = true
            val showBody = !bar.isLive
            // V12: Unified Chinese Stock Market Convention (Red = Up, Green = Down)
            rig.ruby?.enabled = showBody && bar.isBull
            rig.emerald?.enabled = showBody && !bar.isBull
            val activeCandle = if (!showBody) null else if (bar.isBull) rig.ruby else rig.emerald
            activeCandle?.components?.get<TransformComponent>()?.apply {
                position = Vector3(bar.x, bar.bodyCenterY, VolumetricChartMath.WICK_Z)
                eulerAngles = EulerAngles(0f, 0f, 0f)
                scaleVector = Vector3(1f, bar.bodyHeight, 1f)
            }
            rig.wick.components.get<TransformComponent>()?.apply {
                position = Vector3(bar.x, bar.wickCenterY, VolumetricChartMath.WICK_Z)
                eulerAngles = EulerAngles(0f, 0f, 0f)
                scaleVector = Vector3(1f, bar.wickHeight, 1f)
            }
            rig.volBar.components.get<TransformComponent>()?.apply {
                position = Vector3(bar.x, VolumetricChartMath.VOLUME_BASE_Y, VolumetricChartMath.VOLUME_Z)
                eulerAngles = EulerAngles(0f, 0f, 0f)
                scaleVector = Vector3(1f, bar.volumeHeight, 1f)
            }
        }

        val liveBar = layout.bars.lastOrNull()
        liveCandle?.let { live ->
            if (liveBar == null) {
                live.enabled = false
            } else {
                live.enabled = true
                live.components.get<TransformComponent>()?.apply {
                    position = Vector3(liveBar.x, liveBar.bodyCenterY, VolumetricChartMath.WICK_Z)
                    eulerAngles = EulerAngles(0f, 0f, 0f)
                    scaleVector = Vector3(1f, liveBar.bodyHeight, 1f)
                }
            }
        }

        syncMa5Segments(if (hasBars) layout.ma5Points else emptyList())

        for (i in gridHairlines.indices) {
            val line = gridHairlines[i]
            val y = layout.gridYs.getOrNull(i)
            if (!hasBars || y == null) {
                line.enabled = false
                continue
            }
            line.enabled = true
            line.components.get<TransformComponent>()?.apply {
                position = Vector3(0f, y, VolumetricChartMath.GRID_Z)
                eulerAngles = EulerAngles(0f, 0f, 0f)
                scaleVector = Vector3(GRID_WIDTH_SCALE, 1f, 1f)
            }
        }

        liveLaser?.let { laser ->
            laser.enabled = hasBars
            if (hasBars) {
                laser.components.get<TransformComponent>()?.apply {
                    position = Vector3(0f, layout.liveLaserY, VolumetricChartMath.LIVE_LASER_Z)
                    eulerAngles = EulerAngles(0f, 0f, 0f)
                    scaleVector = Vector3(LASER_WIDTH_SCALE, 1f, 1f)
                }
            }
        }
    }

    private fun syncMa5Segments(points: List<Vec3>) {
        for (i in ma5Segments.indices) {
            val seg = ma5Segments[i]
            if (i + 1 >= points.size) {
                seg.enabled = false
                continue
            }
            val p0 = points[i]
            val p1 = points[i + 1]
            val dx = p1.x - p0.x
            val dy = p1.y - p0.y
            val dz = p1.z - p0.z
            val length = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.001f)
            val horizontal = hypot(dx, dz).coerceAtLeast(1e-6f)
            val yawDeg = (atan2(-dz, dx) * (180.0 / PI)).toFloat()
            val rollDeg = (atan2(dy, horizontal) * (180.0 / PI)).toFloat()

            seg.enabled = true
            seg.components.get<TransformComponent>()?.apply {
                position = Vector3(
                    (p0.x + p1.x) * 0.5f,
                    (p0.y + p1.y) * 0.5f,
                    (p0.z + p1.z) * 0.5f,
                )
                eulerAngles = EulerAngles(0f, yawDeg, rollDeg)
                scaleVector = Vector3(length * 1.05f, 1.0f, 1.0f)
            }
        }
    }

    private fun buildSyntheticBars(slot: VaultSlabState?, series: KlineSeriesData?): List<RealKlineBar> {
        val base = (
            slot?.price?.takeIf { it.isFinite() && it > 0.0 }
                ?: series?.bars?.lastOrNull()?.close?.takeIf { it.isFinite() && it > 0.0 }
                ?: 100.0
            )
        val slotIndex = slot?.slotIndex ?: 0
        val result = ArrayList<RealKlineBar>(CANDLE_COUNT)
        var previousClose = base * 0.985
        for (i in 0 until CANDLE_COUNT) {
            val u = i / (CANDLE_COUNT - 1).toDouble()
            val drift = sin(u * PI * 3.1 + slotIndex * 0.6) * base * 0.008 +
                (u - 0.5) * base * 0.012
            val open = previousClose
            val close = (base * 0.988 + drift).coerceAtLeast(1.0)
            val high = maxOf(open, close) + base * 0.0035
            val low = minOf(open, close) - base * 0.0035
            val volume = 50.0 + abs(sin(i * 0.7)) * 120.0
            result += RealKlineBar(
                timestampMs = i * 60_000L,
                open = open,
                high = high,
                low = low,
                close = close,
                volume = volume,
            )
            previousClose = close
        }
        return result
    }

    // ---- Shared scene helpers ----------------------------------------------------------------

    private suspend fun loadGlbOrFallback(relativePath: String, fallback: () -> Entity): Entity {
        val uri = AssetManifest.toAssetUri(relativePath)
        val loaded = runCatching {
            withContext(Dispatchers.IO) { Entity.loadSuspend(uri) }
        }.onFailure { err ->
            Log.w(TAG, "Volumetric GLB load fallback for $uri: ${err.message}")
        }.getOrNull()
        return loaded ?: withContext(Dispatchers.Main) { fallback() }
    }

    private fun cloneOrFallback(proto: Entity?, fallback: () -> Entity): Entity {
        if (proto == null) return fallback()
        return runCatching {
            proto.clone(Entity.CloneOptions(recursive = true, shouldShareMaterialInstance = true))
        }.getOrNull() ?: fallback()
    }

    private fun attachSplitIblRecursively(
        entity: Entity,
        ibl: Entity?,
        defaultScale: Float = 0.68f,
    ) {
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

    // ---- Main-thread procedural fallbacks ----------------------------------------------------

    private fun fallbackArcPlinth(): Entity {
        val mat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.56f, 0.62f, 0.70f, 1f))
            setMetallic(0.94f)
            setRoughness(0.16f)
        }
        return ModelEntity(MeshResource.createBox(Vector3(0.92f, 0.020f, 0.135f), 0.003f), mat)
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

    /** Unit volume bar whose pivot sits at its base, matching `v9_vol_bar_metal.glb`. */
    private fun fallbackVolBar(): Entity {
        val mat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.24f, 0.28f, 0.34f, 1f))
            setMetallic(0.90f)
            setRoughness(0.20f)
        }
        val bar = ModelEntity(MeshResource.createBox(Vector3(0.0064f, 1.0f, 0.0064f), 0.0008f), mat).apply {
            components.get<TransformComponent>()?.position = Vector3(0f, 0.5f, 0f)
        }
        return Entity().apply {
            setName("v10_fallback_vol_bar")
            addChild(bar)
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
        return ModelEntity(MeshResource.createBox(Vector3(0.6234f, 0.0014f, 0.0034f), 0.0003f), mat)
    }

    companion object {
        private const val TAG = "V10VolumetricTicker"
        private val loadMutex = Mutex()

        const val ROOT_NAME = "v10_volumetric_ticker_root"
        const val PULSE_ROOT_NAME = "v10_volumetric_pulse_root"
        const val PLINTH_NAME = "v10_volumetric_titanium_plinth"
        const val LIGHTS_ROOT_NAME = "v10_volumetric_lights"
        const val IBL_ENTITY_NAME = "v10_volumetric_studio_ibl"
        const val KEY_LIGHT_NAME = "v10_volumetric_key_light"
        const val WARM_LIGHT_NAME = "v10_volumetric_warm_light"

        private const val CANDLE_COUNT = VolumetricChartMath.MAX_BARS
        private const val GRID_LINE_COUNT = 3
        private const val PLINTH_Y = -0.165f
        private const val GRID_WIDTH_SCALE = 0.78f
        private const val LASER_WIDTH_SCALE = 0.80f

        private const val KEY_LIGHT_INTENSITY = 4800f
        private const val WARM_LIGHT_BASE_INTENSITY = 1700f
        private const val WARM_LIGHT_PEAK_INTENSITY = 3400f
        private const val WARM_LIGHT_RADIUS = 2.0f
        private const val ALERT_PULSE_DURATION_SEC = 1.4f
        private const val PULSE_SCALE_AMPLITUDE = 0.06f
        private const val PULSE_LIGHT_UPDATE_INTERVAL_SEC = 0.06f

        private val PLINTH_SCALE = Vector3(0.64f, 0.50f, 0.50f)
        private val WARM_LIGHT_BASE_COLOR = Color4(1.0f, 0.84f, 0.56f, 1f)
    }
}
