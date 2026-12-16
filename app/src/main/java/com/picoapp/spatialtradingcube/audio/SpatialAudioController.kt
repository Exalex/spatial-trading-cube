package com.picoapp.spatialtradingcube.audio

import android.os.SystemClock
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.ChannelAudioComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.ObjectAudioComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.audio.AudioInterpolatorType
import com.pico.spatial.core.ecs.audio.AudioPlayerController
import com.pico.spatial.core.ecs.audio.Directivity
import com.pico.spatial.core.ecs.audio.DistanceAttenuationMode
import com.pico.spatial.core.ecs.resource.AudioResource
import com.pico.spatial.core.math.Vector3
import com.picoapp.spatialtradingcube.contract.AssetManifest
import com.picoapp.spatialtradingcube.contract.TradingConstants
import com.picoapp.spatialtradingcube.contract.TradingUiState
import com.picoapp.spatialtradingcube.contract.Vec3
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Spatial Audio Controller for HoloDesk 3D on PICO Spatial SDK 6.3.4.
 *
 * Uses:
 * - `ChannelAudioComponent` for subtle stereo ambient trading room soundscape
 * - `ObjectAudioComponent` for directional 3D HRTF point-source cues anchored to Left Wing (-0.42m)
 *   or Right Wing (+0.42m) Sapphire Crystal Cube coordinates
 * Strictly capped at <= 20 pooled AudioPlayerControllers (SDK hard limit = 40).
 */
class SpatialAudioController {
    private data class PooledEmitter(
        val entity: Entity,
        val controller: AudioPlayerController,
    )

    private data class EmitterPool(
        val emitters: List<PooledEmitter>,
        var cursor: Int = 0,
        var lastPlayedMs: Long = 0L,
    )

    private var audioRoot: Entity? = null
    private var bgmController: AudioPlayerController? = null
    private val loadedResources = LinkedHashMap<String, AudioResource>()
    private val sfxPools = LinkedHashMap<String, EmitterPool>()

    private var initialized: Boolean = false
    private var released: Boolean = false
    private var bgmEnabled: Boolean = true
    private var sfxEnabled: Boolean = true
    private var bgmStarted: Boolean = false
    private var lastHandledSeqId: Long = -1L

    suspend fun initialize(content: SpatialViewContent) {
        if (initialized || released) return

        val loaded = withContext(Dispatchers.IO) {
            val map = LinkedHashMap<String, AudioResource>(AssetManifest.Audio.ALL.size)
            for (path in AssetManifest.Audio.ALL) {
                val uri = AssetManifest.toAssetUri(path)
                val name = path.substringAfterLast('/').substringBeforeLast('.')
                runCatching {
                    AudioResource.load(name = name, path = uri, loadType = LoadType.FROM_ASSETS)
                }.onSuccess { res ->
                    if (res.valid) map[path] = res
                }.onFailure { err ->
                    Log.w(TAG, "Failed to load spatial audio $uri: ${err.message}")
                }
            }
            map
        }

        withContext(Dispatchers.Main) {
            if (released) {
                loaded.values.forEach { runCatching { it.close() } }
                return@withContext
            }
            loadedResources.putAll(loaded)

            val root = Entity().apply { setName("trading_audio_root") }
            audioRoot = root
            content.addEntity(root)

            // 1. Stereo Ambient Loop (ChannelAudioComponent)
            loadedResources[AssetManifest.Audio.BGM_TRADING_AMBIENT]?.let { bgmRes ->
                val bgmEntity = Entity().apply {
                    setName("audio_bgm_trading_ambient")
                    components.set(ChannelAudioComponent(volume = BGM_VOLUME))
                }
                root.addChild(bgmEntity)
                val ctrl = bgmEntity.prepareAudio(bgmRes)
                if (ctrl.valid) {
                    ctrl.setLoop(true)
                    ctrl.setVolume(if (bgmEnabled) BGM_VOLUME else 0f)
                    bgmController = ctrl
                }
            }

            // 2. Directional 3D Point-Source SFX Pools (ObjectAudioComponent, strictly <= 20 total)
            var totalControllers = if (bgmController != null) 1 else 0
            for (path in AssetManifest.Audio.ALL) {
                if (path == AssetManifest.Audio.BGM_TRADING_AMBIENT) continue
                val res = loadedResources[path] ?: continue
                val poolSize = poolSizeFor(path)
                val emitters = ArrayList<PooledEmitter>(poolSize)
                val baseName = path.substringAfterLast('/').substringBeforeLast('.')
                val isUi = path == AssetManifest.Audio.SFX_UI_CLICK

                for (slot in 0 until poolSize) {
                    if (totalControllers >= MAX_CONTROLLERS) break
                    val emitter = Entity().apply {
                        setName("audio_sfx_${baseName}_$slot")
                        components.get<TransformComponent>()?.position = DEFAULT_WORLD_POS
                        components.set(
                            ObjectAudioComponent(
                                volume = volumeFor(path),
                                directivity = Directivity(pattern = 0f, sharpness = 0f),
                                distanceAttenuationMode = if (isUi) {
                                    DistanceAttenuationMode.FIXED
                                } else {
                                    DistanceAttenuationMode.INVERSE_SQUARED
                                },
                                reverbVolume = if (isUi) 0.10f else 0.34f,
                                soundRadiusLevel = 0.18f,
                            ),
                        )
                    }
                    root.addChild(emitter)
                    val ctrl = emitter.prepareAudio(res)
                    if (ctrl.valid) {
                        ctrl.setLoop(false)
                        ctrl.setVolume(if (sfxEnabled) volumeFor(path) else 0f)
                        emitters += PooledEmitter(emitter, ctrl)
                        totalControllers++
                    }
                }
                if (emitters.isNotEmpty()) {
                    sfxPools[path] = EmitterPool(emitters)
                }
            }

            initialized = true
            if (bgmStarted && bgmEnabled) {
                startBgmInternal()
            }
        }
    }

    fun startBgm() {
        bgmStarted = true
        if (!initialized || released || !bgmEnabled) return
        startBgmInternal()
    }

    fun syncState(state: TradingUiState) {
        if (bgmEnabled != state.bgmEnabled || sfxEnabled != state.sfxEnabled) {
            bgmEnabled = state.bgmEnabled
            sfxEnabled = state.sfxEnabled
            applyVolumeState()
        }
        val cue = state.lastAudioCue ?: return
        if (cue.sequenceId > lastHandledSeqId) {
            lastHandledSeqId = cue.sequenceId
            playSfx(cue.assetPath, cue.worldPosition)
        }
    }

    fun playSfx(assetPath: String, worldPos: Vec3? = null) {
        if (!initialized || released || !sfxEnabled) return
        val key = assetPath.removePrefix(AssetManifest.ASSET_URI_PREFIX)
        val pool = sfxPools[key] ?: return

        val now = SystemClock.elapsedRealtime()
        if (now - pool.lastPlayedMs < RETRIGGER_GUARD_MS) return
        pool.lastPlayedMs = now

        val chosen = pool.emitters.firstOrNull { it.controller.valid && !it.controller.isPlaying() }
            ?: pool.emitters[pool.cursor % pool.emitters.size].also {
                pool.cursor = (pool.cursor + 1) % pool.emitters.size
            }

        chosen.entity.components.get<TransformComponent>()?.position =
            if (worldPos != null) Vector3(worldPos.x, worldPos.y, worldPos.z) else DEFAULT_WORLD_POS

        val ctrl = chosen.controller
        if (!ctrl.valid) return
        runCatching {
            if (ctrl.isPlaying()) ctrl.stop()
            ctrl.setVolume(volumeFor(key))
            ctrl.seekTo(0L)
            ctrl.play()
        }
    }

    fun release() {
        if (released) return
        released = true
        initialized = false

        bgmController?.let { ctrl ->
            runCatching {
                if (ctrl.valid && ctrl.isPlaying()) ctrl.stop()
                ctrl.close()
            }
        }
        bgmController = null

        sfxPools.values.forEach { pool ->
            pool.emitters.forEach { e ->
                runCatching {
                    if (e.controller.valid && e.controller.isPlaying()) e.controller.stop()
                    e.controller.close()
                }
            }
        }
        sfxPools.clear()

        loadedResources.values.forEach { runCatching { it.close() } }
        loadedResources.clear()

        audioRoot?.let { root ->
            runCatching { if (root.valid) root.destroy(recursively = true) }
        }
        audioRoot = null
    }

    private fun startBgmInternal() {
        val ctrl = bgmController ?: return
        if (!ctrl.valid) return
        runCatching {
            ctrl.setLoop(true)
            ctrl.setVolume(BGM_VOLUME)
            if (!ctrl.isPlaying()) ctrl.play()
        }
    }

    private fun applyVolumeState() {
        if (!initialized || released) return
        bgmController?.let { ctrl ->
            if (ctrl.valid) {
                runCatching {
                    if (bgmEnabled) {
                        if (bgmStarted && !ctrl.isPlaying()) ctrl.play()
                        ctrl.fade(BGM_VOLUME, 220L, AudioInterpolatorType.CUBIC)
                    } else {
                        ctrl.fade(0f, 220L, AudioInterpolatorType.CUBIC)
                        if (ctrl.isPlaying()) ctrl.pause()
                    }
                }
            }
        }
        sfxPools.forEach { (key, pool) ->
            val v = if (sfxEnabled) volumeFor(key) else 0f
            pool.emitters.forEach { e ->
                if (e.controller.valid) {
                    runCatching {
                        e.controller.setVolume(v)
                        if (!sfxEnabled && e.controller.isPlaying()) e.controller.stop()
                    }
                }
            }
        }
    }

    private fun poolSizeFor(path: String): Int = when (path) {
        AssetManifest.Audio.SFX_AMBER_ALERT,
        AssetManifest.Audio.SFX_CUBE_RATCHET,
        AssetManifest.Audio.SFX_LASER_LOCK -> 2
        else -> 2
    }

    private fun volumeFor(path: String): Float = when (path) {
        AssetManifest.Audio.SFX_UI_CLICK -> 0.52f
        AssetManifest.Audio.SFX_AMBER_ALERT -> 0.95f
        AssetManifest.Audio.SFX_LASER_LOCK -> 0.88f
        else -> 0.80f
    }

    companion object {
        private const val TAG = "TradingSpatialAudio"
        const val MAX_CONTROLLERS = 20
        private const val BGM_VOLUME = 0.28f
        private const val RETRIGGER_GUARD_MS = 35L
        private val DEFAULT_WORLD_POS = Vector3(
            TradingConstants.LEFT_WING_ANCHOR.x,
            TradingConstants.LEFT_WING_ANCHOR.y,
            TradingConstants.LEFT_WING_ANCHOR.z,
        )
    }
}
