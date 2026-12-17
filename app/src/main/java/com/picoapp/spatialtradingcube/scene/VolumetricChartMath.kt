package com.picoapp.spatialtradingcube.scene

import com.picoapp.spatialtradingcube.contract.RealKlineBar
import com.picoapp.spatialtradingcube.contract.Vec3
import kotlin.math.max
import kotlin.math.min

/**
 * Layout of a single 3D candle inside the standalone volumetric ticker's local chart box.
 * Every coordinate is in meters relative to the ticker root at `(0, 0, 0)`.
 */
data class VolumetricBarLayout(
    val index: Int,
    val x: Float,
    val bodyCenterY: Float,
    val bodyHeight: Float,
    val wickCenterY: Float,
    val wickHeight: Float,
    val volumeHeight: Float,
    val volumeTopY: Float,
    val closeY: Float,
    val isBull: Boolean,
    val isLive: Boolean,
)

/**
 * Complete pure-JVM layout for the standalone 3D K-line ticker.
 *
 * The price box is `x in [-0.25, 0.25]`, `y in [-0.095, 0.145]`; volume pillars grow
 * upward from the plinth line `yBase = -0.155`, and the live-price laser sits at
 * [liveLaserY] (clamped slightly inside the price box so it never escapes the frame).
 */
data class VolumetricChartLayout(
    val bars: List<VolumetricBarLayout>,
    val ma5Points: List<Vec3>,
    val gridYs: List<Float>,
    val liveLaserY: Float,
    val minLow: Double,
    val maxHigh: Double,
)

/**
 * Pure-JVM math for the V10 standalone Shared Space 3D Volumetric K-Line Ticker.
 *
 * Kept free of Android / ECS dependencies so the exact same coordinates drive the
 * scene controller and can be verified by fast JVM unit tests.
 */
object VolumetricChartMath {
    const val MAX_BARS: Int = 44
    const val HALF_WIDTH_M: Float = 0.25f
    const val PRICE_BOTTOM_Y: Float = -0.095f
    const val PRICE_TOP_Y: Float = 0.145f
    const val VOLUME_BASE_Y: Float = -0.155f
    const val VOLUME_MIN_HEIGHT_M: Float = 0.008f
    const val VOLUME_MAX_HEIGHT_M: Float = 0.048f
    const val MIN_BODY_HEIGHT_M: Float = 0.006f
    const val MIN_WICK_HEIGHT_M: Float = 0.012f

    const val MA5_Z: Float = 0.014f
    const val GRID_Z: Float = -0.014f
    const val LIVE_LASER_Z: Float = 0.010f
    const val WICK_Z: Float = 0.0f
    const val VOLUME_Z: Float = 0.0f

    val GRID_FRACTIONS: List<Float> = listOf(0.20f, 0.50f, 0.80f)

    const val LIVE_LASER_NORM_MIN: Float = 0.02f
    const val LIVE_LASER_NORM_MAX: Float = 0.98f

    private const val PRICE_SPAN_Y: Float = PRICE_TOP_Y - PRICE_BOTTOM_Y
    private const val MA_WINDOW: Int = 5
    private const val FLAT_RANGE_EPSILON: Double = 1e-12

    /**
     * Maps the most recent [MAX_BARS] valid bars into the local chart box.
     *
     * - x is evenly distributed across `[-0.25, 0.25]`
     * - candle body & wick stay inside `[-0.095, 0.145]`
     * - volume pillars grow from `y = -0.155` and stay below the price box
     * - the live laser follows [livePrice], or the final close when no usable live price exists
     * - all outputs are finite even for empty, flat, or NaN-contaminated input
     */
    fun computeLayout(
        rawBars: List<RealKlineBar>,
        livePrice: Double? = null,
    ): VolumetricChartLayout {
        val bars = sanitizeBars(rawBars).takeLast(MAX_BARS)
        val gridYs = GRID_FRACTIONS.map { PRICE_BOTTOM_Y + it * PRICE_SPAN_Y }

        if (bars.isEmpty()) {
            return VolumetricChartLayout(
                bars = emptyList(),
                ma5Points = emptyList(),
                gridYs = gridYs,
                liveLaserY = PRICE_BOTTOM_Y + PRICE_SPAN_Y * 0.5f,
                minLow = 0.0,
                maxHigh = 0.0,
            )
        }

        var minLow = bars.first().low
        var maxHigh = bars.first().high
        var maxVolume = 0.0
        for (bar in bars) {
            if (bar.low < minLow) minLow = bar.low
            if (bar.high > maxHigh) maxHigh = bar.high
            if (bar.volume > maxVolume) maxVolume = bar.volume
        }

        val count = bars.size
        val barLayouts = ArrayList<VolumetricBarLayout>(count)
        val ma5Points = ArrayList<Vec3>(count)
        var rollingCloseSum = 0.0

        for (i in 0 until count) {
            val bar = bars[i]
            val x = computeBarX(i, count)

            val openY = priceToY(bar.open, minLow, maxHigh)
            val closeY = priceToY(bar.close, minLow, maxHigh)
            val bodyBottom = min(openY, closeY)
            val bodyTop = max(openY, closeY)
            val bodyHeight = (bodyTop - bodyBottom).coerceIn(MIN_BODY_HEIGHT_M, PRICE_SPAN_Y)
            val bodyCenterY = clampCenter((bodyTop + bodyBottom) * 0.5f, bodyHeight)

            val lowY = priceToY(bar.low, minLow, maxHigh)
            val highY = priceToY(bar.high, minLow, maxHigh)
            val wickHeight = (highY - lowY).coerceIn(MIN_WICK_HEIGHT_M, PRICE_SPAN_Y)
            val wickCenterY = clampCenter((highY + lowY) * 0.5f, wickHeight)

            val volumeNorm = if (maxVolume > 0.0) {
                (bar.volume / maxVolume).toFloat().let { if (it.isFinite()) it.coerceIn(0f, 1f) else 0f }
            } else {
                0f
            }
            val volumeHeight = VOLUME_MIN_HEIGHT_M +
                (VOLUME_MAX_HEIGHT_M - VOLUME_MIN_HEIGHT_M) * volumeNorm

            barLayouts += VolumetricBarLayout(
                index = i,
                x = x,
                bodyCenterY = bodyCenterY,
                bodyHeight = bodyHeight,
                wickCenterY = wickCenterY,
                wickHeight = wickHeight,
                volumeHeight = volumeHeight,
                volumeTopY = VOLUME_BASE_Y + volumeHeight,
                closeY = closeY,
                isBull = bar.close >= bar.open,
                isLive = i == count - 1,
            )

            rollingCloseSum += bar.close
            if (i >= MA_WINDOW) {
                rollingCloseSum -= bars[i - MA_WINDOW].close
            }
            val windowSize = min(i + 1, MA_WINDOW)
            val ma5Average = rollingCloseSum / windowSize
            val ma5Y = priceToY(ma5Average, minLow, maxHigh)
                .coerceIn(PRICE_BOTTOM_Y, PRICE_TOP_Y)
            ma5Points += Vec3(x, ma5Y, MA5_Z)
        }

        val lastClose = bars.last().close
        val effectiveLivePrice = livePrice?.takeIf { it.isFinite() && it > 0.0 } ?: lastClose
        val liveLaserY = computeLiveLaserY(effectiveLivePrice, minLow, maxHigh)

        return VolumetricChartLayout(
            bars = barLayouts,
            ma5Points = ma5Points,
            gridYs = gridYs,
            liveLaserY = liveLaserY,
            minLow = minLow,
            maxHigh = maxHigh,
        )
    }

    /** Evenly spaced X coordinate for [index] among [totalBars], clamped to `[-0.25, 0.25]`. */
    fun computeBarX(index: Int, totalBars: Int): Float {
        if (totalBars <= 1) return 0f
        val clampedIndex = index.coerceIn(0, totalBars - 1)
        val u = (clampedIndex / (totalBars - 1).toFloat()) * 2f - 1f
        return (u * HALF_WIDTH_M).coerceIn(-HALF_WIDTH_M, HALF_WIDTH_M)
    }

    /** Maps a price into the chart's Y box. Non-finite or flat ranges map to the box midpoint. */
    fun priceToY(price: Double, minLow: Double, maxHigh: Double): Float {
        val norm = normalizePrice(price, minLow, maxHigh)
        return PRICE_BOTTOM_Y + norm * PRICE_SPAN_Y
    }

    /** Maps a live price to the laser Y, clamped inside the price box. */
    fun computeLiveLaserY(livePrice: Double, minLow: Double, maxHigh: Double): Float {
        val norm = normalizePrice(livePrice, minLow, maxHigh)
            .coerceIn(LIVE_LASER_NORM_MIN, LIVE_LASER_NORM_MAX)
        return PRICE_BOTTOM_Y + norm * PRICE_SPAN_Y
    }

    private fun normalizePrice(price: Double, minLow: Double, maxHigh: Double): Float {
        val span = maxHigh - minLow
        if (!price.isFinite() || !span.isFinite() || span <= FLAT_RANGE_EPSILON) {
            return 0.5f
        }
        val norm = ((price - minLow) / span).toFloat()
        return if (norm.isFinite()) norm.coerceIn(0f, 1f) else 0.5f
    }

    private fun clampCenter(centerY: Float, height: Float): Float {
        val half = height * 0.5f
        val lower = PRICE_BOTTOM_Y + half
        val upper = PRICE_TOP_Y - half
        if (lower > upper) return (PRICE_BOTTOM_Y + PRICE_TOP_Y) * 0.5f
        return centerY.coerceIn(lower, upper)
    }

    /** Drops bars without an open/close, repairs NaN OHLCV fields, and enforces high >= low. */
    private fun sanitizeBars(rawBars: List<RealKlineBar>): List<RealKlineBar> {
        if (rawBars.isEmpty()) return emptyList()
        val sanitized = ArrayList<RealKlineBar>(rawBars.size)
        for (bar in rawBars) {
            val open = bar.open.takeIf { it.isFinite() }
            val close = bar.close.takeIf { it.isFinite() }
            val anchor = open ?: close ?: continue
            val safeOpen = open ?: anchor
            val safeClose = close ?: anchor
            val rawHigh = bar.high.takeIf { it.isFinite() } ?: max(safeOpen, safeClose)
            val rawLow = bar.low.takeIf { it.isFinite() } ?: min(safeOpen, safeClose)
            val safeHigh = max(rawHigh, max(safeOpen, safeClose))
            val safeLow = min(rawLow, min(safeOpen, safeClose))
            val safeVolume = bar.volume.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
            sanitized += bar.copy(
                open = safeOpen,
                high = safeHigh,
                low = safeLow,
                close = safeClose,
                volume = safeVolume,
            )
        }
        return sanitized
    }
}
