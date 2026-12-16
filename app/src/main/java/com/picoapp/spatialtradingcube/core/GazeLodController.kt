package com.picoapp.spatialtradingcube.core

import com.picoapp.spatialtradingcube.contract.GazeLodMode
import com.picoapp.spatialtradingcube.contract.TradingConstants
import kotlin.math.atan2
import kotlin.math.PI

/** 4-stage Eye-Gaze dwell progression (Design System & Blueprint 2.3) */
enum class GazeDwellStage {
    IDLE,
    PREWARM_40MS,
    HOVER_LIFT_100MS,
    TOOLTIP_LOCK_150MS,
    FOCUS_LOCK_200MS,
}

/** Snapshot of Eye-Gaze LOD controller state */
data class GazeLodSnapshot(
    val mode: GazeLodMode,
    val targetFps: Int,
    val stage: GazeDwellStage,
    val isGazing: Boolean,
    val isTooltipLocked: Boolean,
    val gazeDurationMs: Long,
    val awayDurationMs: Long,
    val focusedCellId: String? = null,
)

/** Ergonomic hit-target validation result (Design QA Gate) */
data class HitTargetValidationResult(
    val valid: Boolean,
    val widthMm: Float,
    val heightMm: Float,
    val distanceM: Float,
    val requiredMinMmAtDistance: Float,
    val requiredSpacingMmAtDistance: Float,
    val angularWidthDeg: Float,
    val angularHeightDeg: Float,
    val spacingOk: Boolean,
    val reason: String? = null,
)

/**
 * Eye-Gaze 30Hz <-> 90Hz LOD hysteresis controller + Spatial ergonomics validators.
 *
 * Timing rules:
 * - >= 40ms gaze enter  -> PREWARM_40MS
 * - >= 100ms gaze dwell -> HOVER_LIFT_100MS
 * - >= 150ms gaze dwell -> TOOLTIP_LOCK_150MS (micro-quote tooltip locks)
 * - >= 200ms gaze dwell -> FOCUS_LOCK_200MS + switches LOD to FOCUSED_90HZ
 * - > 1500ms gaze away  -> decays LOD back to PERIPHERAL_30HZ
 */
class GazeLodController(
    initialMode: GazeLodMode = GazeLodMode.PERIPHERAL_30HZ,
) {
    private var mode: GazeLodMode = initialMode
    private var stage: GazeDwellStage =
        if (initialMode == GazeLodMode.FOCUSED_90HZ) GazeDwellStage.FOCUS_LOCK_200MS else GazeDwellStage.IDLE
    private var isGazing: Boolean = initialMode == GazeLodMode.FOCUSED_90HZ
    private var gazeStartMs: Long? = null
    private var awayStartMs: Long? = null
    private var lastGazeDurationMs: Long = 0L
    private var lastAwayDurationMs: Long = 0L
    private var focusedCellId: String? = null

    fun getMode(): GazeLodMode = mode

    fun getSnapshot(): GazeLodSnapshot = GazeLodSnapshot(
        mode = mode,
        targetFps = mode.targetFps,
        stage = stage,
        isGazing = isGazing,
        isTooltipLocked = stage == GazeDwellStage.TOOLTIP_LOCK_150MS ||
            stage == GazeDwellStage.FOCUS_LOCK_200MS,
        gazeDurationMs = lastGazeDurationMs,
        awayDurationMs = lastAwayDurationMs,
        focusedCellId = focusedCellId,
    )

    fun updateGaze(
        isGazingCube: Boolean,
        nowMs: Long,
        targetCellId: String? = null,
    ): GazeLodSnapshot {
        if (isGazingCube) {
            if (gazeStartMs == null) {
                gazeStartMs = nowMs
            }
            awayStartMs = null
            lastAwayDurationMs = 0L
            isGazing = true

            val dwell = (nowMs - (gazeStartMs ?: nowMs)).coerceAtLeast(0L)
            lastGazeDurationMs = dwell

            stage = when {
                dwell >= TradingConstants.GAZE_FOCUS_LOCK_MS -> GazeDwellStage.FOCUS_LOCK_200MS
                dwell >= TradingConstants.GAZE_TOOLTIP_LOCK_MS -> GazeDwellStage.TOOLTIP_LOCK_150MS
                dwell >= TradingConstants.GAZE_HOVER_LIFT_MS -> GazeDwellStage.HOVER_LIFT_100MS
                dwell >= TradingConstants.GAZE_PREWARM_MS -> GazeDwellStage.PREWARM_40MS
                else -> GazeDwellStage.IDLE
            }

            if (dwell >= TradingConstants.GAZE_TOOLTIP_LOCK_MS) {
                focusedCellId = targetCellId ?: focusedCellId
            }

            if (dwell >= TradingConstants.GAZE_FOCUS_LOCK_MS) {
                mode = GazeLodMode.FOCUSED_90HZ
            }
        } else {
            if (awayStartMs == null) {
                awayStartMs = nowMs
            }
            gazeStartMs = null
            lastGazeDurationMs = 0L
            isGazing = false
            focusedCellId = null
            stage = GazeDwellStage.IDLE

            val away = (nowMs - (awayStartMs ?: nowMs)).coerceAtLeast(0L)
            lastAwayDurationMs = away

            // Hysteresis: only decay from 90Hz -> 30Hz strictly after > 1500ms gaze away
            if (mode == GazeLodMode.FOCUSED_90HZ && away > TradingConstants.GAZE_AWAY_DECAY_MS) {
                mode = GazeLodMode.PERIPHERAL_30HZ
            }
        }

        return getSnapshot()
    }

    fun forceMode(targetMode: GazeLodMode) {
        mode = targetMode
        isGazing = targetMode == GazeLodMode.FOCUSED_90HZ
        stage = if (isGazing) GazeDwellStage.FOCUS_LOCK_200MS else GazeDwellStage.IDLE
        gazeStartMs = null
        awayStartMs = null
        lastGazeDurationMs = if (isGazing) TradingConstants.GAZE_FOCUS_LOCK_MS else 0L
        lastAwayDurationMs = 0L
    }

    fun reset(initialMode: GazeLodMode = GazeLodMode.PERIPHERAL_30HZ) {
        forceMode(initialMode)
        focusedCellId = null
    }

    companion object {
        private val FORBIDDEN_HEAD_LOCKED_MODES = setOf(
            "head_locked",
            "headlocked",
            "head",
            "camera_locked",
            "view_locked",
            "hud_head_lock",
        )

        /** Clamp viewing distance strictly to ergonomic safe zone [0.65m, 2.50m]. */
        fun clampSafeViewingDistance(distanceM: Float): Float {
            if (!distanceM.isFinite()) return TradingConstants.SAFE_DISTANCE_MIN_M
            return distanceM.coerceIn(
                TradingConstants.SAFE_DISTANCE_MIN_M,
                TradingConstants.SAFE_DISTANCE_MAX_M,
            )
        }

        /** Compute visual angular size (degrees) for physical dimension (mm) at distance (m). */
        fun computeAngularSizeDeg(sizeMm: Float, distanceM: Float): Float {
            if (!sizeMm.isFinite() || !distanceM.isFinite() || sizeMm <= 0f || distanceM <= 0f) {
                return 0f
            }
            val sizeM = sizeMm / 1000.0
            val rad = 2.0 * atan2(sizeM / 2.0, distanceM.toDouble())
            return (rad * 180.0 / PI).toFloat()
        }

        /**
         * Validate spatial hit-target ergonomics:
         * >= 60mm × 60mm and >= 16mm spacing at 1.35m reference distance (scaled proportionally by distance).
         */
        fun validateErgonomicHitTarget(
            widthMm: Float,
            heightMm: Float,
            distanceM: Float = TradingConstants.HIT_TARGET_REF_DIST_M,
            spacingMm: Float = TradingConstants.MIN_TARGET_SPACING_MM_AT_REF,
        ): HitTargetValidationResult {
            val safeDist = distanceM.coerceAtLeast(0.1f)
            val scale = safeDist / TradingConstants.HIT_TARGET_REF_DIST_M
            val reqMinMm = TradingConstants.MIN_HIT_TARGET_MM_AT_REF * scale
            val reqSpacingMm = TradingConstants.MIN_TARGET_SPACING_MM_AT_REF * scale

            val sizeOk = widthMm >= reqMinMm - 0.01f && heightMm >= reqMinMm - 0.01f
            val spacingOk = spacingMm >= reqSpacingMm - 0.01f
            val valid = sizeOk && spacingOk

            val reason = when {
                !sizeOk -> "Hit target ${widthMm}x${heightMm}mm is below minimum ${"%.1f".format(reqMinMm)}mm at ${safeDist}m"
                !spacingOk -> "Spacing ${spacingMm}mm is below minimum ${"%.1f".format(reqSpacingMm)}mm at ${safeDist}m"
                else -> null
            }

            return HitTargetValidationResult(
                valid = valid,
                widthMm = widthMm,
                heightMm = heightMm,
                distanceM = safeDist,
                requiredMinMmAtDistance = reqMinMm,
                requiredSpacingMmAtDistance = reqSpacingMm,
                angularWidthDeg = computeAngularSizeDeg(widthMm, safeDist),
                angularHeightDeg = computeAngularSizeDeg(heightMm, safeDist),
                spacingOk = spacingOk,
                reason = reason,
            )
        }

        /**
         * Strictly forbid Head-Locked HUD modes (anti-motion-sickness PICO OS 6 red line).
         * Throws IllegalArgumentException if a head-locked mode is passed.
         */
        fun assertNoHeadLockedHud(anchorMode: String) {
            val normalized = anchorMode.trim().lowercase().replace("-", "_")
            if (normalized in FORBIDDEN_HEAD_LOCKED_MODES || normalized.contains("head_lock")) {
                throw IllegalArgumentException(
                    "Spatial UX violation: Head-Locked HUD ('$anchorMode') is strictly forbidden. " +
                        "Use world_anchored, body_anchored, or lazy_follow."
                )
            }
        }
    }
}
