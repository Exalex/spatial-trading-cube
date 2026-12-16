package com.picoapp.spatialtradingcube.scene

import com.pico.spatial.core.ecs.Component
import com.pico.spatial.core.ecs.EntityQueryCondition
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.picoapp.spatialtradingcube.contract.CubeFaceId
import com.picoapp.spatialtradingcube.contract.GazeLodMode
import com.picoapp.spatialtradingcube.contract.HighTechMode
import com.picoapp.spatialtradingcube.contract.KlineSeriesData
import com.picoapp.spatialtradingcube.contract.Quat4
import com.picoapp.spatialtradingcube.contract.SculptureMode
import com.picoapp.spatialtradingcube.contract.SculpturePinAnchors
import com.picoapp.spatialtradingcube.contract.TradingConstants
import com.picoapp.spatialtradingcube.contract.V9StageLayout
import com.picoapp.spatialtradingcube.contract.VaultPresentationMode
import com.picoapp.spatialtradingcube.contract.VaultSlabState
import com.picoapp.spatialtradingcube.contract.VaultWorldPose
import com.picoapp.spatialtradingcube.contract.Vec3
import com.picoapp.spatialtradingcube.contract.WingSlot
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/** Target 6DoF spatial pose for an individual Optical Crystal Slab */
data class SlabTargetPose(
    val worldPos: Vec3,
    val pitchDeg: Float,
    val yawDeg: Float,
    val rollDeg: Float,
    val scale: Float,
)

/**
 * Pure-JVM spatial math for V4 Concept B 12-Slot Obsidian Crystal Data Vault
 * (plus backwards-compatible helpers for existing unit tests).
 */
object TradingSceneMath {
    const val DEFAULT_CUBE_SCALE: Float = 1.32f
    const val FOCUSED_CUBE_SCALE: Float = 1.36f
    const val WARROOM_HERO_SCALE: Float = 1.78f
    const val WARROOM_WING_SCALE: Float = 1.06f

    /** 5 flagship slot indices pulled into the panoramic ±40° floating window gallery */
    val FLOATING_GALLERY_SLOTS: List<Int> = listOf(0, 4, 8, 1, 6)

    fun clampSafeDistance(distanceM: Float): Float {
        if (!distanceM.isFinite()) return 1.08f
        return distanceM.coerceIn(
            TradingConstants.SAFE_DISTANCE_MIN_M,
            TradingConstants.SAFE_DISTANCE_MAX_M,
        )
    }

    fun clampWorldPosition(pos: Vec3): Vec3 {
        val clampedZ = pos.z.coerceIn(-TradingConstants.SAFE_DISTANCE_MAX_M, -TradingConstants.SAFE_DISTANCE_MIN_M)
        val clampedX = pos.x.coerceIn(-1.25f, 1.25f)
        val clampedY = pos.y.coerceIn(0.45f, 2.20f)
        return Vec3(clampedX, clampedY, clampedZ)
    }

    /** Local coordinate of each of the 12 obsidian slots (2 tiered rows × 6 cols) */
    fun computeSlotLocalPosition(slotIndex: Int): Vec3 {
        val safeIdx = slotIndex.coerceIn(0, TradingConstants.VAULT_SLOT_COUNT - 1)
        val row = safeIdx / TradingConstants.VAULT_COLS // 0 = front row, 1 = elevated rear row
        val col = safeIdx % TradingConstants.VAULT_COLS // 0..5 left to right
        val x = -0.25f + col * TradingConstants.VAULT_COL_SPACING_M
        val z = if (row == 0) 0.050f else -0.050f
        val y = if (row == 0) 0.038f else 0.064f
        return Vec3(x, y, z)
    }

    /**
     * Exact Layer-1 Compose `SpatialKlineMonolithPanel` world position along the +Z normal of
     * a Layer-0 CNC Titanium Frame (`monolith_titanium_frame.glb`) at any yaw angle!
     */
    fun computeMonolithLayer1PanelPos(
        monolithRootPos: Vec3,
        yawDeg: Float,
        zOffsetMeters: Float = TradingConstants.MONOLITH_LAYER1_PANEL_Z_OFFSET_M,
    ): Vec3 {
        val yawRad = yawDeg * (PI.toFloat() / 180f)
        return Vec3(
            x = monolithRootPos.x + sin(yawRad) * zOffsetMeters,
            y = monolithRootPos.y,
            z = monolithRootPos.z + cos(yawRad) * zOffsetMeters,
        )
    }

    /** Target world position & pitch angle of the 12-Slot Obsidian Vault across all 3 presentation modes */
    fun computeVaultTargetPose(
        mode: VaultPresentationMode,
        savedPose: VaultWorldPose,
    ): Pair<Vec3, Float> = when (mode) {
        VaultPresentationMode.DESK_SCULPTURE ->
            clampWorldPosition(savedPose.pos) to 12f
        VaultPresentationMode.LEVITATING_HALO ->
            clampWorldPosition(
                Vec3(
                    x = savedPose.pos.x,
                    y = TradingConstants.VAULT_LEVITATE_ANCHOR.y,
                    z = savedPose.pos.z.coerceAtMost(TradingConstants.VAULT_LEVITATE_ANCHOR.z),
                ),
            ) to 10f
        VaultPresentationMode.FLOATING_WINDOWS ->
            clampWorldPosition(
                Vec3(
                    x = savedPose.pos.x,
                    y = TradingConstants.VAULT_WINDOWS_DOCK_ANCHOR.y,
                    z = TradingConstants.VAULT_WINDOWS_DOCK_ANCHOR.z,
                ),
            ) to 14f
    }

    /**
     * Computes exact world-space 6DoF pose for each of the 12 Optical Crystal Slabs
     * across `DESK_SCULPTURE`, `LEVITATING_HALO`, `FLOATING_WINDOWS`, and free 6DoF drag.
     */
    fun computeSlabTargetWorldPose(
        slotIndex: Int,
        slab: VaultSlabState,
        mode: VaultPresentationMode,
        vaultWorldPos: Vec3,
        vaultPitchDeg: Float,
        isActiveSlot: Boolean,
    ): SlabTargetPose {
        // 1. Free 6DoF custom user-dragged pose always wins when pulled out in DESK / LEVITATE
        if (slab.isPulledOut && slab.customPos != null && mode != VaultPresentationMode.FLOATING_WINDOWS) {
            val yaw = slab.customRot?.let { quatToYawDeg(it) } ?: 0f
            return SlabTargetPose(
                worldPos = clampWorldPosition(slab.customPos),
                pitchDeg = 0f,
                yawDeg = yaw,
                rollDeg = 0f,
                scale = TradingConstants.SLAB_PULLED_SCALE,
            )
        }

        val local = computeSlotLocalPosition(slotIndex)
        val pitchRad = vaultPitchDeg * (PI.toFloat() / 180f)
        val rotatedY = local.y * cos(pitchRad) - local.z * sin(pitchRad)
        val rotatedZ = local.y * sin(pitchRad) + local.z * cos(pitchRad)
        val dockedWorld = Vec3(
            x = vaultWorldPos.x + local.x,
            y = vaultWorldPos.y + rotatedY,
            z = vaultWorldPos.z + rotatedZ,
        )

        // 2. FLOATING_WINDOWS: 3 featured blades gently rise in the dock while 3 Hero Monoliths deploy above!
        if (mode == VaultPresentationMode.FLOATING_WINDOWS) {
            val isFeatured = slotIndex == 0 || slotIndex == 4 || slotIndex == 8
            return SlabTargetPose(
                worldPos = Vec3(
                    x = dockedWorld.x,
                    y = dockedWorld.y + if (isFeatured) 0.028f else 0.0f,
                    z = dockedWorld.z,
                ),
                pitchDeg = if (isFeatured) vaultPitchDeg - 4f else vaultPitchDeg,
                yawDeg = 0f,
                rollDeg = 0f,
                scale = if (isFeatured) 1.06f else TradingConstants.SLAB_DOCKED_SCALE,
            )
        }

        // 3. LEVITATING_HALO: all 12 smoked crystal blades float gracefully in a clean zero-G fan
        if (mode == VaultPresentationMode.LEVITATING_HALO) {
            val col = slotIndex % TradingConstants.VAULT_COLS
            val colNorm = (col - 2.5f) / 2.5f
            val lift = if (isActiveSlot || slab.isPulledOut) 0.032f else 0.014f
            return SlabTargetPose(
                worldPos = Vec3(
                    x = dockedWorld.x + colNorm * 0.008f,
                    y = dockedWorld.y + lift + (1f - abs(colNorm)) * 0.006f,
                    z = dockedWorld.z,
                ),
                pitchDeg = vaultPitchDeg - 4f,
                yawDeg = -colNorm * 5f,
                rollDeg = -colNorm * 3f,
                scale = if (isActiveSlot) 1.06f else 1.01f,
            )
        }

        // 4. DESK_SCULPTURE: active blade tactically pops +3.2cm out of its obsidian slot while the
        //    full 3-Layer Titanium-Glass K-Line Monolith floats cleanly above the dock!
        if (isActiveSlot || slab.isPulledOut) {
            return SlabTargetPose(
                worldPos = Vec3(
                    x = dockedWorld.x,
                    y = dockedWorld.y + 0.032f,
                    z = dockedWorld.z + 0.006f,
                ),
                pitchDeg = vaultPitchDeg - 4f,
                yawDeg = 0f,
                rollDeg = 0f,
                scale = 1.06f,
            )
        }

        return SlabTargetPose(
            worldPos = dockedWorld,
            pitchDeg = vaultPitchDeg,
            yawDeg = 0f,
            rollDeg = 0f,
            scale = TradingConstants.SLAB_DOCKED_SCALE,
        )
    }

    fun quatToYawDeg(q: Quat4): Float {
        val siny = 2f * (q.w * q.y + q.x * q.z)
        val cosy = 1f - 2f * (q.y * q.y + q.z * q.z)
        return (atan2(siny, cosy) * (180f / PI.toFloat()))
    }

    fun yawDegToQuat(yawDeg: Float): Quat4 {
        val half = yawDeg * (PI.toFloat() / 360f)
        return Quat4(0f, sin(half), 0f, cos(half))
    }

    // ---- Backwards-compatible methods for existing unit tests ----

    fun computeTargetCubePosition(
        wing: WingSlot,
        expandedArc: Boolean,
        isFocusedWing: Boolean,
        lodMode: GazeLodMode,
    ): Vec3 {
        val hoverLift = if (lodMode == GazeLodMode.FOCUSED_90HZ) 0.012f else 0.0f
        if (!expandedArc) {
            val base = wing.defaultAnchor
            return Vec3(base.x, base.y + hoverLift, base.z)
        }
        return if (isFocusedWing) {
            Vec3(
                TradingConstants.EXPANDED_ARC_ANCHOR.x,
                TradingConstants.EXPANDED_ARC_ANCHOR.y + hoverLift,
                TradingConstants.EXPANDED_ARC_ANCHOR.z,
            )
        } else {
            val sideX = if (wing == WingSlot.RIGHT) 0.54f else -0.62f
            Vec3(sideX, 1.48f, -0.98f)
        }
    }

    fun computeTargetCubeScale(
        expandedArc: Boolean,
        isFocusedWing: Boolean,
        lodMode: GazeLodMode,
    ): Vec3 {
        val baseScale = if (lodMode == GazeLodMode.FOCUSED_90HZ) FOCUSED_CUBE_SCALE else DEFAULT_CUBE_SCALE
        if (!expandedArc) {
            return Vec3(baseScale, baseScale, baseScale)
        }
        return if (isFocusedWing) {
            Vec3(WARROOM_HERO_SCALE * 1.18f, WARROOM_HERO_SCALE, WARROOM_HERO_SCALE * 0.92f)
        } else {
            Vec3(WARROOM_WING_SCALE, WARROOM_WING_SCALE, WARROOM_WING_SCALE)
        }
    }

    fun computeTargetFaceYawDeg(
        wing: WingSlot,
        face: CubeFaceId,
        expandedArc: Boolean,
        isFocusedWing: Boolean = true,
    ): Float {
        val toeIn = when {
            expandedArc && isFocusedWing -> 4f
            expandedArc && !isFocusedWing -> if (wing == WingSlot.RIGHT) -24f else 24f
            wing == WingSlot.LEFT -> 18f
            else -> -18f
        }
        return toeIn - (face.index * 90f)
    }

    fun expLerp(current: Float, target: Float, speed: Float, dt: Float): Float {
        val alpha = 1f - exp(-speed * dt.coerceIn(0f, 0.1f))
        return current + (target - current) * alpha
    }

    fun expLerpAngleDeg(currentDeg: Float, targetDeg: Float, speed: Float, dt: Float): Float {
        val diff = ((targetDeg - currentDeg + 540f) % 360f) - 180f
        if (abs(diff) < 0.01f) return targetDeg
        val alpha = 1f - exp(-speed * dt.coerceIn(0f, 0.1f))
        return currentDeg + diff * alpha
    }

    /**
     * V8 Zero-Screen Pure-3D River / Helix coordinate math shared cleanly between
     * `TradingStageController` (3D crystal candles) and `HomeStage` (frameless museum pin callouts).
     */
    const val RIVER_HALF_WIDTH_M: Float = 0.34f
    const val RIVER_BOTTOM_Y_OFFSET: Float = -0.135f
    const val RIVER_TOP_Y_OFFSET: Float = 0.175f
    const val RIVER_CONCAVE_CURVE_Z: Float = 0.045f

    const val HELIX_RADIUS_M: Float = 0.145f
    const val HELIX_TURNS: Float = 2.2f
    const val HELIX_BOTTOM_Y_OFFSET: Float = -0.175f
    const val HELIX_TOP_Y_OFFSET: Float = 0.185f

    fun computeRiverBarPosition(
        barIndex: Int,
        totalBars: Int,
        normalizedPriceY: Float,
        rootPos: Vec3 = TradingConstants.RIVER_CENTER_ANCHOR,
    ): Vec3 {
        val denom = (totalBars - 1).coerceAtLeast(1).toFloat()
        val u = (barIndex / denom) * 2f - 1f // -1.0 .. +1.0
        val x = rootPos.x + u * RIVER_HALF_WIDTH_M
        val y = rootPos.y + RIVER_BOTTOM_Y_OFFSET + normalizedPriceY.coerceIn(0f, 1f) * (RIVER_TOP_Y_OFFSET - RIVER_BOTTOM_Y_OFFSET)
        val z = rootPos.z + RIVER_CONCAVE_CURVE_Z * (u * u)
        return Vec3(x, y, z)
    }

    fun computeHelixBarPosition(
        barIndex: Int,
        totalBars: Int,
        normalizedPriceY: Float,
        rootPos: Vec3 = TradingConstants.HELIX_CENTER_ANCHOR,
        spinYawDeg: Float = 0f,
    ): Vec3 {
        val denom = (totalBars - 1).coerceAtLeast(1).toFloat()
        val t = (barIndex / denom).coerceIn(0f, 1f)
        val angleRad = (t * HELIX_TURNS * 2f * PI.toFloat()) + (spinYawDeg * PI.toFloat() / 180f)
        val r = HELIX_RADIUS_M * (0.86f + normalizedPriceY.coerceIn(0f, 1f) * 0.28f)
        val x = rootPos.x + sin(angleRad) * r
        val z = rootPos.z + cos(angleRad) * r
        val y = rootPos.y + HELIX_BOTTOM_Y_OFFSET + t * (HELIX_TOP_Y_OFFSET - HELIX_BOTTOM_Y_OFFSET)
        return Vec3(x, y, z)
    }

    /**
     * Pure-JVM exact world coordinates for `@ui-interaction`'s frameless museum pin callouts
     * (`LiveTipPinLabel`, `PeakPinLabel` High & Low), locked millimeter-accurately to the 3D crystal candles!
     */
    fun computeSculpturePinAnchors(
        series: KlineSeriesData?,
        mode: SculptureMode,
        sculptureRootPos: Vec3 = if (mode == SculptureMode.HELICAL_TOWER) {
            TradingConstants.HELIX_CENTER_ANCHOR
        } else {
            TradingConstants.RIVER_CENTER_ANCHOR
        },
        helixSpinYawDeg: Float = 0f,
    ): SculpturePinAnchors {
        val bars = series?.bars?.takeLast(TradingConstants.SCULPTURE_CANDLE_COUNT).orEmpty()
        if (bars.isEmpty()) {
            val base = sculptureRootPos
            return SculpturePinAnchors(
                liveTipPos = Vec3(base.x + 0.34f, base.y + 0.14f, base.z + 0.045f),
                highPeakPos = Vec3(base.x + 0.08f, base.y + 0.17f, base.z + 0.01f),
                lowTroughPos = Vec3(base.x - 0.14f, base.y - 0.14f, base.z + 0.02f),
                highPrice = 0.0,
                lowPrice = 0.0,
                pocPrice = 0.0,
            )
        }

        var minIdx = 0
        var maxIdx = 0
        var minLow = bars[0].low
        var maxHigh = bars[0].high
        for (i in bars.indices) {
            if (bars[i].low < minLow) {
                minLow = bars[i].low
                minIdx = i
            }
            if (bars[i].high > maxHigh) {
                maxHigh = bars[i].high
                maxIdx = i
            }
        }
        val span = (maxHigh - minLow).coerceAtLeast(1e-6)
        val liveBar = bars.last()
        val liveNormY = ((liveBar.high - minLow) / span).toFloat().coerceIn(0.05f, 1.0f)
        val pocPrice = series?.vpvrBins?.firstOrNull { it.isPoc }?.priceLevel ?: ((minLow + maxHigh) * 0.5)

        return if (mode == SculptureMode.HELICAL_TOWER) {
            val livePos = computeHelixBarPosition(bars.lastIndex, bars.size, liveNormY, sculptureRootPos, helixSpinYawDeg)
            val highPos = computeHelixBarPosition(maxIdx, bars.size, 1.0f, sculptureRootPos, helixSpinYawDeg)
            val lowPos = computeHelixBarPosition(minIdx, bars.size, 0.0f, sculptureRootPos, helixSpinYawDeg)
            SculpturePinAnchors(
                liveTipPos = Vec3(livePos.x + 0.04f, livePos.y + 0.024f, livePos.z + 0.02f),
                highPeakPos = Vec3(sculptureRootPos.x - 0.18f, highPos.y + 0.030f, sculptureRootPos.z + 0.08f),
                lowTroughPos = Vec3(sculptureRootPos.x - 0.18f, lowPos.y - 0.024f, sculptureRootPos.z + 0.08f),
                highPrice = maxHigh,
                lowPrice = minLow,
                pocPrice = pocPrice,
            )
        } else {
            val livePos = computeRiverBarPosition(bars.lastIndex, bars.size, liveNormY, sculptureRootPos)
            val highPos = computeRiverBarPosition(maxIdx, bars.size, 1.0f, sculptureRootPos)
            val lowPos = computeRiverBarPosition(minIdx, bars.size, 0.0f, sculptureRootPos)
            SculpturePinAnchors(
                liveTipPos = Vec3(livePos.x, livePos.y + 0.022f, livePos.z),
                highPeakPos = Vec3(highPos.x, highPos.y + 0.035f, highPos.z),
                lowTroughPos = Vec3(lowPos.x, lowPos.y - 0.035f, lowPos.z),
                highPrice = maxHigh,
                lowPrice = minLow,
                pocPrice = pocPrice,
            )
        }
    }

    /**
     * V9 Approved High-Tech Luxury 3-Mode Open-Air 3D K-Line coordinate math shared cleanly between
     * `TradingStageController` (44-candle 3D stage + 3 mode bases) and `HomeStage` (frameless header,
     * right 4-level price axis, and interactive 12-asset decks).
     */
    fun computeV9BarPosition(
        barIndex: Int,
        totalBars: Int,
        normalizedPriceY: Float,
        mode: HighTechMode,
        rootPos: Vec3 = TradingConstants.V9_CHART_CENTER_ANCHOR,
    ): Vec3 {
        val denom = (totalBars - 1).coerceAtLeast(1).toFloat()
        val u = (barIndex / denom) * 2f - 1f // -1.0 .. +1.0
        val halfW = when (mode) {
            HighTechMode.OBSIDIAN_SKYLINE -> TradingConstants.V9_CHART_HALF_WIDTH_M
            HighTechMode.VOLUMETRIC_CONSOLE -> 0.265f
            HighTechMode.HOLOGRAPHIC_OBSERVATORY -> 0.265f
        }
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
        val curveZ = if (mode == HighTechMode.OBSIDIAN_SKYLINE) 0.022f else 0.0f
        val x = rootPos.x + u * halfW
        val y = rootPos.y + bottomY + normalizedPriceY.coerceIn(0f, 1f) * (topY - bottomY)
        val z = rootPos.z + curveZ * (u * u)
        return Vec3(x, y, z)
    }

    /**
     * Exact world-space cell position on the tilted (+16°) 3×4 Observatory Deck (`col 0..3`, `row 0..2`)
     * so twin vertical ice-cyan projection beams shoot straight out of the active ticker tile!
     */
    fun computeV9DeckCellWorldPos(
        slotIndex: Int,
        deckAnchor: Vec3 = TradingConstants.V9_OBSERVATORY_DECK_ANCHOR,
    ): Vec3 {
        val clamped = slotIndex.coerceIn(0, TradingConstants.VAULT_SLOT_COUNT - 1)
        val col = clamped % 4
        val row = clamped / 4 // 0 = rear row, 1 = middle row, 2 = front row
        val localX = -0.195f + col * 0.130f
        val localZ = -0.082f + row * 0.082f
        val tiltRad = 16f * (PI.toFloat() / 180f)
        val worldY = deckAnchor.y + 0.012f - sin(tiltRad) * localZ
        val worldZ = deckAnchor.z + cos(tiltRad) * localZ
        return Vec3(deckAnchor.x + localX, worldY, worldZ)
    }

    fun computeV9StageLayout(
        series: KlineSeriesData?,
        mode: HighTechMode,
        activeSlotIndex: Int,
        liveFallbackPrice: Double = 0.0,
        chartCenter: Vec3 = TradingConstants.V9_CHART_CENTER_ANCHOR,
    ): V9StageLayout {
        val clampedSlot = activeSlotIndex.coerceIn(0, TradingConstants.VAULT_SLOT_COUNT - 1)
        val activeDeckCol = clampedSlot % 4
        val activeDeckRow = clampedSlot / 4

        val bars = series?.bars?.takeLast(TradingConstants.V9_CANDLE_COUNT).orEmpty()
        val lowPrice: Double
        val highPrice: Double
        val livePrice: Double
        if (bars.isNotEmpty()) {
            lowPrice = bars.minOf { it.low }
            highPrice = bars.maxOf { it.high }
            livePrice = if (liveFallbackPrice > 0.0) liveFallbackPrice else bars.last().close
        } else {
            val base = liveFallbackPrice.coerceAtLeast(1.0)
            lowPrice = base * 0.985
            highPrice = base * 1.015
            livePrice = base
        }
        val span = (highPrice - lowPrice).coerceAtLeast(1e-6)
        val midLowPrice = lowPrice + span * (1.0 / 3.0)
        val midHighPrice = lowPrice + span * (2.0 / 3.0)
        val liveNormY = ((livePrice - lowPrice) / span).toFloat().coerceIn(0.02f, 0.98f)

        val headerPos = when (mode) {
            HighTechMode.OBSIDIAN_SKYLINE -> Vec3(chartCenter.x, chartCenter.y + 0.245f, chartCenter.z + 0.01f)
            HighTechMode.VOLUMETRIC_CONSOLE -> Vec3(chartCenter.x + 0.08f, chartCenter.y + 0.245f, chartCenter.z + 0.01f)
            HighTechMode.HOLOGRAPHIC_OBSERVATORY -> Vec3(chartCenter.x - 0.03f, chartCenter.y + 0.250f, chartCenter.z + 0.01f)
        }
        val priceAxisPos = when (mode) {
            // Sits crisply at x=+0.312m, y=1.685m cleanly ABOVE the inner right obsidian tower (capped at 1.52m)
            HighTechMode.OBSIDIAN_SKYLINE -> Vec3(chartCenter.x + 0.312f, chartCenter.y + 0.015f, chartCenter.z + 0.008f)
            HighTechMode.VOLUMETRIC_CONSOLE -> Vec3(chartCenter.x + 0.335f, chartCenter.y, chartCenter.z + 0.008f)
            HighTechMode.HOLOGRAPHIC_OBSERVATORY -> Vec3(chartCenter.x + 0.335f, chartCenter.y + 0.030f, chartCenter.z + 0.008f)
        }

        return V9StageLayout(
            headerPos = headerPos,
            priceAxisPos = priceAxisPos,
            highPrice = highPrice,
            midHighPrice = midHighPrice,
            midLowPrice = midLowPrice,
            lowPrice = lowPrice,
            livePrice = livePrice,
            livePriceNormY = liveNormY,
            activeDeckCol = activeDeckCol,
            activeDeckRow = activeDeckRow,
        )
    }

    fun horizontalDistanceMeters(pos: Vec3): Float =
        sqrt(pos.x * pos.x + pos.z * pos.z)
}

/** Smooth pose & magnetic levitation bobbing for the 12-Slot Obsidian Crystal Vault chassis */
class VaultChassisAnimComponent : Component() {
    var currentPos: Vec3 = TradingConstants.VAULT_DESK_ANCHOR
    var targetPos: Vec3 = TradingConstants.VAULT_DESK_ANCHOR
    var currentPitchDeg: Float = 12f
    var targetPitchDeg: Float = 12f
    var currentYawDeg: Float = 0f
    var targetYawDeg: Float = 0f
    var mode: VaultPresentationMode = VaultPresentationMode.DESK_SCULPTURE
    var timeSec: Float = 0f
    var isDragging: Boolean = false

    fun snapToTarget() {
        currentPos = targetPos
        currentPitchDeg = targetPitchDeg
        currentYawDeg = targetYawDeg
    }

    override fun clone(): Component = VaultChassisAnimComponent().also {
        it.currentPos = currentPos
        it.targetPos = targetPos
        it.currentPitchDeg = currentPitchDeg
        it.targetPitchDeg = targetPitchDeg
        it.currentYawDeg = currentYawDeg
        it.targetYawDeg = targetYawDeg
        it.mode = mode
        it.timeSec = timeSec
        it.isDragging = isDragging
    }
}

/** L1 Spring Overshoot + 6DoF world-space levitation component for each of the 12 Optical Crystal Slabs */
class CrystalSlabAnimComponent(
    var slotIndex: Int = 0,
) : Component() {
    var currentPos: Vec3 = TradingConstants.VAULT_DESK_ANCHOR
    var targetPos: Vec3 = TradingConstants.VAULT_DESK_ANCHOR
    var currentPitchDeg: Float = 12f
    var targetPitchDeg: Float = 12f
    var currentYawDeg: Float = 0f
    var targetYawDeg: Float = 0f
    var currentRollDeg: Float = 0f
    var targetRollDeg: Float = 0f
    var currentScale: Float = 1f
    var targetScale: Float = 1f
    var isPulledOut: Boolean = false
    var isDragging: Boolean = false
    var springTimerSec: Float = 1.0f
    var phaseTimeSec: Float = slotIndex * 0.55f

    fun triggerPullOvershoot() {
        springTimerSec = 0f
    }

    fun snapToTarget() {
        currentPos = targetPos
        currentPitchDeg = targetPitchDeg
        currentYawDeg = targetYawDeg
        currentRollDeg = targetRollDeg
        currentScale = targetScale
    }

    override fun clone(): Component = CrystalSlabAnimComponent(slotIndex).also {
        it.currentPos = currentPos
        it.targetPos = targetPos
        it.currentPitchDeg = currentPitchDeg
        it.targetPitchDeg = targetPitchDeg
        it.currentYawDeg = currentYawDeg
        it.targetYawDeg = targetYawDeg
        it.currentRollDeg = currentRollDeg
        it.targetRollDeg = targetRollDeg
        it.currentScale = currentScale
        it.targetScale = targetScale
        it.isPulledOut = isPulledOut
        it.isDragging = isDragging
        it.springTimerSec = springTimerSec
        it.phaseTimeSec = phaseTimeSec
    }
}

/** Smooth continuous turntable rotation for magnetic levitation halo & gold alert ring */
class HaloSpinComponent(
    var speedDegPerSec: Float = 26f,
    var tiltXDeg: Float = 0f,
) : Component() {
    var yawDeg: Float = 0f

    override fun clone(): Component = HaloSpinComponent(speedDegPerSec, tiltXDeg).also {
        it.yawDeg = yawDeg
    }
}

/**
 * V6 L1 Articulated CNC Side Caliper Wing (`monolith_caliper_wing.glb`, pivot at (0,0,0)):
 * Smoothly unfolds on mode deployment / ticker switch with `EaseOutBack` spring overshoot
 * and subtle architectural mechanical breathing!
 */
class CaliperWingAnimComponent(
    var sideSign: Float = -1f, // -1f = left hinge, +1f = right hinge
    var baseRollDeg: Float = 0f,
) : Component() {
    var animTimeSec: Float = 0f
    var idlePhaseSec: Float = if (sideSign < 0f) 0f else 1.1f
    val durationSec: Float = 0.62f

    fun triggerUnfold() {
        animTimeSec = 0f
    }

    override fun clone(): Component = CaliperWingAnimComponent(sideSign, baseRollDeg).also {
        it.animTimeSec = animTimeSec
        it.idlePhaseSec = idlePhaseSec
    }
}

/**
 * V6 L1 Articulated 3D Sliding Gold Micrometer Price Caliper (`price_caliper_3d.glb`):
 * Smoothly tracks the live close price vertically along the monolith's right titanium scale rail!
 */
class SlidingPriceCaliperComponent(
    var localX: Float = 0.252f,
    var localZ: Float = 0.022f,
) : Component() {
    var currentY: Float = 0f
    var targetY: Float = 0f

    fun snapToTarget() {
        currentY = targetY
    }

    override fun clone(): Component = SlidingPriceCaliperComponent(localX, localZ).also {
        it.currentY = currentY
        it.targetY = targetY
    }
}

/**
 * Per-frame PICO Spatial SDK ECS System driving:
 * 1. Obsidian Vault smooth transitions + 0.25Hz magnetic levitation bob
 * 2. All 12 Optical Crystal Blades with L1 EaseOutBack pull-out spring overshoot & zero-G hover
 * 3. V6 L1 Articulated CNC Caliper Wings (`EaseOutBack` mechanical hinge unfold)
 * 4. V6 L1 Articulated 3D Sliding Gold Micrometer Price Caliper tracking live price
 * 5. Legacy HaloSpinComponent compatibility
 */
class TradingAnimationSystem : System() {
    override fun update(context: SceneUpdateContext) {
        val dt = context.deltaTime.coerceIn(0f, 0.1f)
        if (dt <= 0f) return

        // 1. 12-Slot Obsidian Vault Chassis
        val vaults = context.scene.queryEntity(
            EntityQueryCondition.hasComponent(VaultChassisAnimComponent::class.java),
        )
        for (entity in vaults) {
            val comp = entity.components.get<VaultChassisAnimComponent>() ?: continue
            comp.timeSec += dt
            if (!comp.isDragging) {
                val speed = 6.2f
                comp.currentPos = Vec3(
                    TradingSceneMath.expLerp(comp.currentPos.x, comp.targetPos.x, speed, dt),
                    TradingSceneMath.expLerp(comp.currentPos.y, comp.targetPos.y, speed, dt),
                    TradingSceneMath.expLerp(comp.currentPos.z, comp.targetPos.z, speed, dt),
                )
                comp.currentPitchDeg = TradingSceneMath.expLerpAngleDeg(comp.currentPitchDeg, comp.targetPitchDeg, speed, dt)
                comp.currentYawDeg = TradingSceneMath.expLerpAngleDeg(comp.currentYawDeg, comp.targetYawDeg, speed, dt)
            }
            val levitateBob = if (comp.mode == VaultPresentationMode.LEVITATING_HALO && !comp.isDragging) {
                sin(comp.timeSec * 1.65f) * 0.008f
            } else {
                0f
            }
            entity.components.get<TransformComponent>()?.apply {
                position = Vector3(comp.currentPos.x, comp.currentPos.y + levitateBob, comp.currentPos.z)
                eulerAngles = EulerAngles(comp.currentPitchDeg, comp.currentYawDeg, 0f)
            }
        }

        // 2. All 12 Optical Crystal Blades (with L1 spring pull-out overshoot!)
        val slabs = context.scene.queryEntity(
            EntityQueryCondition.hasComponent(CrystalSlabAnimComponent::class.java),
        )
        for (entity in slabs) {
            val comp = entity.components.get<CrystalSlabAnimComponent>() ?: continue
            comp.phaseTimeSec += dt
            if (comp.springTimerSec < 0.65f) {
                comp.springTimerSec += dt
            }
            if (!comp.isDragging) {
                val speed = 7.2f
                comp.currentPos = Vec3(
                    TradingSceneMath.expLerp(comp.currentPos.x, comp.targetPos.x, speed, dt),
                    TradingSceneMath.expLerp(comp.currentPos.y, comp.targetPos.y, speed, dt),
                    TradingSceneMath.expLerp(comp.currentPos.z, comp.targetPos.z, speed, dt),
                )
                comp.currentPitchDeg = TradingSceneMath.expLerpAngleDeg(comp.currentPitchDeg, comp.targetPitchDeg, speed, dt)
                comp.currentYawDeg = TradingSceneMath.expLerpAngleDeg(comp.currentYawDeg, comp.targetYawDeg, speed, dt)
                comp.currentRollDeg = TradingSceneMath.expLerpAngleDeg(comp.currentRollDeg, comp.targetRollDeg, speed, dt)
                comp.currentScale = TradingSceneMath.expLerp(comp.currentScale, comp.targetScale, speed, dt)
            }
            val springBumpY = if (comp.springTimerSec < 0.55f) {
                val p = comp.springTimerSec / 0.55f
                sin(p * PI.toFloat()) * exp(-p * 3.0f) * 0.032f
            } else {
                0f
            }
            val hoverY = if (comp.isPulledOut && !comp.isDragging) {
                sin(comp.phaseTimeSec * 1.85f) * 0.0045f
            } else {
                0f
            }
            entity.components.get<TransformComponent>()?.apply {
                position = Vector3(comp.currentPos.x, comp.currentPos.y + springBumpY + hoverY, comp.currentPos.z)
                eulerAngles = EulerAngles(comp.currentPitchDeg, comp.currentYawDeg, comp.currentRollDeg)
                scaleVector = Vector3(comp.currentScale, comp.currentScale, comp.currentScale)
            }
        }

        // 3. V6 L1 Articulated CNC Caliper Wings (EaseOutBack hinge unfold!)
        val wings = context.scene.queryEntity(
            EntityQueryCondition.hasComponent(CaliperWingAnimComponent::class.java),
        )
        for (entity in wings) {
            if (!entity.selfEnabled) continue
            val wing = entity.components.get<CaliperWingAnimComponent>() ?: continue
            wing.idlePhaseSec += dt
            if (wing.animTimeSec < wing.durationSec) {
                wing.animTimeSec = (wing.animTimeSec + dt).coerceAtMost(wing.durationSec)
            }
            val t = (wing.animTimeSec / wing.durationSec).coerceIn(0f, 1f)
            // Classic EaseOutBack (c1 = 1.70158, c3 = 2.70158) for tactile mechanical detent!
            val tm1 = t - 1f
            val easeOutBack = 1f + 2.70158f * tm1 * tm1 * tm1 + 1.70158f * tm1 * tm1
            val startYaw = wing.sideSign * 38f
            val microBreath = sin(wing.idlePhaseSec * 1.35f) * 0.65f
            val yaw = startYaw * (1f - easeOutBack) + microBreath
            entity.components.get<TransformComponent>()?.eulerAngles = EulerAngles(0f, yaw, wing.baseRollDeg)
        }

        // 4. V6 L1 Articulated 3D Sliding Gold Micrometer Price Caliper
        val calipers = context.scene.queryEntity(
            EntityQueryCondition.hasComponent(SlidingPriceCaliperComponent::class.java),
        )
        for (entity in calipers) {
            if (!entity.selfEnabled) continue
            val cal = entity.components.get<SlidingPriceCaliperComponent>() ?: continue
            cal.currentY = TradingSceneMath.expLerp(cal.currentY, cal.targetY, 9.5f, dt)
            entity.components.get<TransformComponent>()?.position = Vector3(cal.localX, cal.currentY, cal.localZ)
        }

        // 5. Spinning Halo / Ring compatibility
        val halos = context.scene.queryEntity(
            EntityQueryCondition.hasComponent(HaloSpinComponent::class.java),
        )
        for (entity in halos) {
            if (!entity.selfEnabled) continue
            val spin = entity.components.get<HaloSpinComponent>() ?: continue
            spin.yawDeg = (spin.yawDeg + spin.speedDegPerSec * dt) % 360f
            entity.components.get<TransformComponent>()?.eulerAngles = EulerAngles(spin.tiltXDeg, spin.yawDeg, 0f)
        }
    }
}
