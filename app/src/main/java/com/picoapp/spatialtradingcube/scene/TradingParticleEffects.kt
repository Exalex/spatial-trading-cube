package com.picoapp.spatialtradingcube.scene

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ParticleComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.particle.ParticleBlendingMode
import com.pico.spatial.core.ecs.particle.ParticleColorGradient
import com.pico.spatial.core.ecs.particle.ParticleColorMode
import com.pico.spatial.core.ecs.particle.ParticleColorVaryingProperty
import com.pico.spatial.core.ecs.particle.ParticleCurveType
import com.pico.spatial.core.ecs.particle.ParticleEmissionLocation
import com.pico.spatial.core.ecs.particle.ParticleEmitterShape
import com.pico.spatial.core.ecs.particle.ParticleEmitterShapeType
import com.pico.spatial.core.ecs.particle.ParticleFacingMode
import com.pico.spatial.core.ecs.particle.ParticleFloatProperty
import com.pico.spatial.core.ecs.particle.ParticleFloatVaryingProperty
import com.pico.spatial.core.ecs.particle.ParticleIntVaryingProperty
import com.pico.spatial.core.ecs.particle.ParticleMaterialType
import com.pico.spatial.core.ecs.particle.ParticlePropertyType
import com.pico.spatial.core.ecs.particle.ParticleSortOrder
import com.pico.spatial.core.ecs.particle.ParticleSpace
import com.pico.spatial.core.ecs.particle.ParticleType
import com.pico.spatial.core.ecs.particle.ParticleVaryingPropertyType
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.picoapp.spatialtradingcube.contract.TradingConstants
import com.picoapp.spatialtradingcube.contract.Vec3
import kotlin.math.sqrt

/**
 * V6 `pico-spatial-craft` L3 Living Museum-Vitrine Particle Atmosphere:
 * - Strictly mounts `ParticleComponent` onto `Entity` FIRST before configuring curves/gradients.
 * - Explicitly sets `ParticleColorMode.MULTIPLY` + `ParticleBlendingMode.ADDITIVE` (zero black edges/squares!).
 * - Two subtle continuous emitters (champagne-gold & ice-cyan micro dust motes drifting softly around
 *   both the 12-slot obsidian dock and the floating Hero Monolith + VPVR crystal prisms) plus a refined
 *   directional pulse of gold/teal micro-sparks on ticker switch / mode morph!
 */
class TradingParticleEffects {
    private var glowTexture: TextureResource? = null
    private var burstEntity: Entity? = null
    private var burstPc: ParticleComponent? = null
    private var dockAmbientEntity: Entity? = null
    private var monolithAmbientEntity: Entity? = null
    private var burstTimerSec: Float = 0f

    fun initialize(worldRoot: Entity, vaultChassisRoot: Entity) {
        val tex = createSoftGlowTexture(64).also { it.toGlobal() }
        glowTexture = tex

        // 1. Directional refined gold/teal micro-spark burst on ticker switch / mode morph
        val bEnt = Entity().apply {
            setName("vault_transition_micro_burst_vfx")
            components.get<TransformComponent>()?.position = Vector3(
                TradingConstants.HERO_MONOLITH_POS.x + 0.16f,
                TradingConstants.HERO_MONOLITH_POS.y,
                TradingConstants.HERO_MONOLITH_POS.z + 0.04f,
            )
        }
        worldRoot.addChild(bEnt)
        val bPc = ParticleComponent()
        bEnt.components.set(bPc) // CRITICAL Cookbook I.2: attach BEFORE configuring curves/gradients!
        configureBurstEmitter(bPc, tex, isAlert = false)
        burstEntity = bEnt
        burstPc = bPc

        // 2. Continuous refined museum-vitrine micro-motes drifting gently above the desk zone (active across ALL 4 themes!)
        val dockEnt = Entity().apply {
            setName("vault_dock_ambient_motes")
            components.get<TransformComponent>()?.position = Vector3(
                TradingConstants.VAULT_DESK_ANCHOR.x,
                TradingConstants.VAULT_DESK_ANCHOR.y + 0.08f,
                TradingConstants.VAULT_DESK_ANCHOR.z,
            )
        }
        worldRoot.addChild(dockEnt)
        val dockPc = ParticleComponent()
        dockEnt.components.set(dockPc)
        configureAmbientMotes(
            pc = dockPc,
            tex = tex,
            boxSize = Vector3(0.64f, 0.05f, 0.22f),
            birthRate = 11f,
            maxCount = 42,
            minSize = 0.0028f,
            maxSize = 0.0052f,
        )
        dockAmbientEntity = dockEnt

        // 3. Elevated architectural light-beam micro-motes floating softly around the Hero Monolith & VPVR prisms
        val monoEnt = Entity().apply {
            setName("monolith_optical_ambient_motes")
            components.get<TransformComponent>()?.position = Vector3(
                TradingConstants.HERO_MONOLITH_POS.x,
                TradingConstants.HERO_MONOLITH_POS.y - 0.04f,
                TradingConstants.HERO_MONOLITH_POS.z + 0.02f,
            )
        }
        worldRoot.addChild(monoEnt)
        val monoPc = ParticleComponent()
        monoEnt.components.set(monoPc)
        configureAmbientMotes(
            pc = monoPc,
            tex = tex,
            boxSize = Vector3(0.84f, 0.34f, 0.24f),
            birthRate = 12f,
            maxCount = 48,
            minSize = 0.0030f,
            maxSize = 0.0056f,
        )
        monolithAmbientEntity = monoEnt
    }

    fun triggerSlabBurst(worldPos: Vec3, isAlert: Boolean) {
        val ent = burstEntity ?: return
        val pc = burstPc ?: return
        val tex = glowTexture ?: return
        ent.components.get<TransformComponent>()?.position = Vector3(worldPos.x, worldPos.y, worldPos.z)
        pc.isEmitting = false
        configureBurstEmitter(pc, tex, isAlert = isAlert)
        pc.isEmitting = true
        burstTimerSec = 1.25f
    }

    fun tick(dt: Float) {
        if (burstTimerSec > 0f) {
            burstTimerSec = (burstTimerSec - dt).coerceAtLeast(0f)
            if (burstTimerSec == 0f) {
                burstPc?.isEmitting = false
            }
        }
    }

    fun dispose() {
        burstEntity?.let { runCatching { it.destroy(recursively = true) } }
        burstEntity = null
        burstPc = null
        dockAmbientEntity?.let { runCatching { it.destroy(recursively = true) } }
        dockAmbientEntity = null
        monolithAmbientEntity?.let { runCatching { it.destroy(recursively = true) } }
        monolithAmbientEntity = null
        glowTexture?.let { runCatching { it.close() } }
        glowTexture = null
    }

    private fun configureBurstEmitter(pc: ParticleComponent, tex: TextureResource, isAlert: Boolean) {
        val cA = if (isAlert) Color4(0.95f, 0.78f, 0.44f, 0.92f) else Color4(0.90f, 0.76f, 0.48f, 0.88f)
        val cB = if (isAlert) Color4(0.94f, 0.38f, 0.34f, 0.85f) else Color4(0.22f, 0.74f, 0.68f, 0.86f)

        pc.isEmitting = false
        pc.isLoop = false
        pc.isMainSimulationEnabled = true
        pc.isSubSimulationEnabled = false
        pc.emissionDuration = ParticleFloatProperty(ParticlePropertyType.CONSTANT, 0.24f, 0.24f)
        pc.emitterShape = ParticleEmitterShape(
            type = ParticleEmitterShapeType.BOX,
            size = Vector3(0.24f, 0.14f, 0.04f),
            emissionLocation = ParticleEmissionLocation.VOLUME,
        )
        pc.birthRateFull = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.CONSTANT, 0f, 0f)
        pc.mainBurstCount = ParticleIntVaryingProperty(ParticleVaryingPropertyType.RANDOM, 28, 44)
        pc.mainBurstCycles = 1
        pc.mainBurstStartTime = 0f
        pc.mainBurstTime = 0.16f
        pc.mainBurstInterval = 0.16f
        pc.mainBurstProbability = 1.0f

        pc.mainSimulation.apply {
            maxParticleCount = 64
            simulationSpace = ParticleSpace.LOCAL
            startColor = ParticleColorVaryingProperty(ParticleVaryingPropertyType.RANDOM, cA, cB)
            startSize = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.0032f, 0.0072f)
            startSpeed = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.08f, 0.22f)
            startRotation = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0f, 360f)
            lifetime = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.65f, 1.15f)
            emitSpreadingAngle = 110f

            isMotionEnabled = true
            acceleration = Vector3(0f, 0.06f, 0f)
            drag = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.CONSTANT, 1.4f, 1.4f)

            isColorGradientEnabled = true
            colorGradient = ParticleColorGradient(
                startColor = Color4(1f, 1f, 1f, 0.95f),
                endColor = Color4(1f, 1f, 1f, 0f),
            )
            isSizeCurveEnabled = true
            sizeCurveX.apply { curveType = ParticleCurveType.LINEAR; start = 1.0f; end = 0.08f }
            sizeCurveY.apply { curveType = ParticleCurveType.LINEAR; start = 1.0f; end = 0.08f }
            sizeCurveZ.apply { curveType = ParticleCurveType.LINEAR; start = 1.0f; end = 0.08f }

            particleType = ParticleType.BILLBOARD
            facingMode = ParticleFacingMode.CAMERA_POSITION
            sortOrder = ParticleSortOrder.INCREASING_AGE
            material.apply {
                materialType = ParticleMaterialType.DEFAULT_UNLIT
                colorMode = ParticleColorMode.MULTIPLY
                blendingMode = ParticleBlendingMode.ADDITIVE
                baseColorMap = tex
            }
        }
    }

    private fun configureAmbientMotes(
        pc: ParticleComponent,
        tex: TextureResource,
        boxSize: Vector3,
        birthRate: Float,
        maxCount: Int,
        minSize: Float,
        maxSize: Float,
    ) {
        pc.isEmitting = true
        pc.isLoop = true
        pc.isMainSimulationEnabled = true
        pc.isSubSimulationEnabled = false
        pc.warmupDuration = 2.0f
        pc.emitterShape = ParticleEmitterShape(
            type = ParticleEmitterShapeType.BOX,
            size = boxSize,
            emissionLocation = ParticleEmissionLocation.VOLUME,
        )
        pc.birthRateFull = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.CONSTANT, birthRate, birthRate)

        pc.mainSimulation.apply {
            maxParticleCount = maxCount
            simulationSpace = ParticleSpace.LOCAL
            // Champagne-gold & ice-cyan museum-vitrine micro dust motes
            startColor = ParticleColorVaryingProperty(
                ParticleVaryingPropertyType.RANDOM,
                Color4(0.92f, 0.78f, 0.48f, 0.78f),
                Color4(0.56f, 0.88f, 0.96f, 0.72f),
            )
            startSize = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, minSize, maxSize)
            startSpeed = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.015f, 0.042f)
            startRotation = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0f, 360f)
            lifetime = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 2.2f, 3.8f)
            emitSpreadingAngle = 24f

            isMotionEnabled = true
            acceleration = Vector3(0f, 0.022f, 0f)
            drag = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.CONSTANT, 0.45f, 0.45f)

            isColorGradientEnabled = true
            colorGradient = ParticleColorGradient(
                startColor = Color4(1f, 1f, 1f, 0.86f),
                endColor = Color4(1f, 1f, 1f, 0f),
            )
            particleType = ParticleType.BILLBOARD
            facingMode = ParticleFacingMode.CAMERA_POSITION
            sortOrder = ParticleSortOrder.INCREASING_AGE
            material.apply {
                materialType = ParticleMaterialType.DEFAULT_UNLIT
                colorMode = ParticleColorMode.MULTIPLY
                blendingMode = ParticleBlendingMode.ADDITIVE
                baseColorMap = tex
            }
        }
    }

    private fun createSoftGlowTexture(size: Int = 64): TextureResource {
        val safe = size.coerceIn(16, 128)
        val half = safe / 2f
        val bitmap = Bitmap.createBitmap(safe, safe, Bitmap.Config.ARGB_8888)
        for (y in 0 until safe) {
            for (x in 0 until safe) {
                val dx = x - half
                val dy = y - half
                val dist = (sqrt(dx * dx + dy * dy) / half).coerceIn(0f, 1f)
                val core = (1f - dist) * (1f - dist) * (1f - dist * 0.4f)
                val alpha = (255f * core.coerceIn(0f, 1f)).toInt().coerceIn(0, 255)
                bitmap.setPixel(x, y, AndroidColor.argb(alpha, 255, 255, 255))
            }
        }
        return TextureResource.create(bitmap)
    }
}
