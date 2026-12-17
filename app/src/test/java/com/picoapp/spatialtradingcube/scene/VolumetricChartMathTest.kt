package com.picoapp.spatialtradingcube.scene

import com.picoapp.spatialtradingcube.contract.RealKlineBar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class VolumetricChartMathTest {

    private val epsilon = 1e-5f

    private fun bar(
        open: Double,
        high: Double,
        low: Double,
        close: Double,
        volume: Double = 100.0,
        index: Int = 0,
    ): RealKlineBar = RealKlineBar(
        timestampMs = index * 60_000L,
        open = open,
        high = high,
        low = low,
        close = close,
        volume = volume,
    )

    private fun sampleBars(count: Int = 44): List<RealKlineBar> = (0 until count).map { i ->
        val baseline = 100.0 + i * 0.18 + ((i % 5) - 2) * 0.35
        val open = baseline - 0.15
        val close = baseline + ((i % 3) - 1) * 0.22
        val high = maxOf(open, close) + 0.62 + (i % 4) * 0.08
        val low = minOf(open, close) - 0.55 - (i % 3) * 0.07
        bar(
            open = open,
            high = high,
            low = low,
            close = close,
            volume = 60.0 + (i % 7) * 35.0 + if (i == count - 1) 180.0 else 0.0,
            index = i,
        )
    }

    private fun assertFiniteLayout(layout: VolumetricChartLayout) {
        assertTrue("live laser Y must be finite", layout.liveLaserY.isFinite())
        assertTrue(
            "live laser must stay inside price box",
            layout.liveLaserY in VolumetricChartMath.PRICE_BOTTOM_Y..VolumetricChartMath.PRICE_TOP_Y,
        )
        layout.gridYs.forEach { y ->
            assertTrue("grid Y must be finite", y.isFinite())
            assertTrue(
                "grid Y must stay inside price box",
                y in VolumetricChartMath.PRICE_BOTTOM_Y..VolumetricChartMath.PRICE_TOP_Y,
            )
        }
        layout.ma5Points.forEach { point ->
            assertTrue("MA5 X must be finite", point.x.isFinite())
            assertTrue("MA5 Y must be finite", point.y.isFinite())
            assertTrue("MA5 Z must be finite", point.z.isFinite())
        }
        layout.bars.forEach { candle ->
            assertTrue("candle x must be finite", candle.x.isFinite())
            assertTrue("body center must be finite", candle.bodyCenterY.isFinite())
            assertTrue("body height must be finite", candle.bodyHeight.isFinite())
            assertTrue("wick center must be finite", candle.wickCenterY.isFinite())
            assertTrue("wick height must be finite", candle.wickHeight.isFinite())
            assertTrue("volume height must be finite", candle.volumeHeight.isFinite())
            assertTrue("volume top must be finite", candle.volumeTopY.isFinite())
            assertTrue("close Y must be finite", candle.closeY.isFinite())
        }
    }

    @Test
    fun mapsFortyFourBarsIntoTheLocalVolumeBox() {
        val bars = sampleBars(44)
        val layout = VolumetricChartMath.computeLayout(bars, livePrice = bars.last().close)

        assertEquals(44, layout.bars.size)
        assertEquals(44, layout.ma5Points.size)
        assertEquals(3, layout.gridYs.size)
        assertEquals(-VolumetricChartMath.HALF_WIDTH_M, layout.bars.first().x, epsilon)
        assertEquals(VolumetricChartMath.HALF_WIDTH_M, layout.bars.last().x, epsilon)
        assertEquals(bars.maxOf { it.high }, layout.maxHigh, 1e-9)
        assertEquals(bars.minOf { it.low }, layout.minLow, 1e-9)
        assertTrue(layout.bars.last().isLive)
        assertFalse(layout.bars.dropLast(1).any { it.isLive })

        layout.bars.forEach { candle ->
            assertTrue(
                "x out of box: ${candle.x}",
                candle.x in -VolumetricChartMath.HALF_WIDTH_M..VolumetricChartMath.HALF_WIDTH_M,
            )
            val bodyBottom = candle.bodyCenterY - candle.bodyHeight * 0.5f
            val bodyTop = candle.bodyCenterY + candle.bodyHeight * 0.5f
            assertTrue(bodyBottom >= VolumetricChartMath.PRICE_BOTTOM_Y - epsilon)
            assertTrue(bodyTop <= VolumetricChartMath.PRICE_TOP_Y + epsilon)
            assertTrue(candle.bodyHeight >= VolumetricChartMath.MIN_BODY_HEIGHT_M - epsilon)

            val wickBottom = candle.wickCenterY - candle.wickHeight * 0.5f
            val wickTop = candle.wickCenterY + candle.wickHeight * 0.5f
            assertTrue(wickBottom >= VolumetricChartMath.PRICE_BOTTOM_Y - epsilon)
            assertTrue(wickTop <= VolumetricChartMath.PRICE_TOP_Y + epsilon)
            assertTrue(candle.wickHeight >= VolumetricChartMath.MIN_WICK_HEIGHT_M - epsilon)
            assertTrue("wick must cover body", candle.wickHeight >= candle.bodyHeight - epsilon)

            assertTrue(
                "close Y must stay inside price box",
                candle.closeY in VolumetricChartMath.PRICE_BOTTOM_Y - epsilon..
                    VolumetricChartMath.PRICE_TOP_Y + epsilon,
            )
            assertTrue(
                "volume height must be positive",
                candle.volumeHeight >= VolumetricChartMath.VOLUME_MIN_HEIGHT_M - epsilon,
            )
            assertTrue(
                "volume pillar must stay below price box",
                candle.volumeTopY <= VolumetricChartMath.PRICE_BOTTOM_Y + epsilon,
            )
            assertTrue(
                "volume pillar must rise from the plinth line",
                candle.volumeTopY >= VolumetricChartMath.VOLUME_BASE_Y,
            )
            assertTrue(
                "volume pillar must not exceed volume ceiling",
                candle.volumeTopY <= VolumetricChartMath.VOLUME_BASE_Y +
                    VolumetricChartMath.VOLUME_MAX_HEIGHT_M + epsilon,
            )
        }

        layout.ma5Points.forEachIndexed { index, point ->
            assertTrue(point.x in -VolumetricChartMath.HALF_WIDTH_M..VolumetricChartMath.HALF_WIDTH_M)
            assertTrue(point.y in VolumetricChartMath.PRICE_BOTTOM_Y..VolumetricChartMath.PRICE_TOP_Y)
            assertEquals(VolumetricChartMath.MA5_Z, point.z, epsilon)
            assertEquals(layout.bars[index].x, point.x, epsilon)
        }
        assertEquals(
            "MA5 of the very first bar equals its close",
            layout.bars.first().closeY,
            layout.ma5Points.first().y,
            epsilon,
        )

        assertFiniteLayout(layout)
    }

    @Test
    fun handlesEmptyFlatSingleAndNaNInputsWithoutNaNs() {
        val empty = VolumetricChartMath.computeLayout(emptyList(), livePrice = null)
        assertTrue(empty.bars.isEmpty())
        assertTrue(empty.ma5Points.isEmpty())
        assertEquals(3, empty.gridYs.size)
        assertFiniteLayout(empty)

        val flatBars = (0 until 5).map { i -> bar(100.0, 100.0, 100.0, 100.0, index = i) }
        val flat = VolumetricChartMath.computeLayout(flatBars, livePrice = 100.0)
        assertEquals(5, flat.bars.size)
        assertFiniteLayout(flat)
        val midpoint = (VolumetricChartMath.PRICE_BOTTOM_Y + VolumetricChartMath.PRICE_TOP_Y) * 0.5f
        flat.bars.forEach { candle ->
            assertEquals(midpoint, candle.bodyCenterY, epsilon)
            assertEquals(midpoint, candle.wickCenterY, epsilon)
            assertTrue(candle.bodyCenterY - candle.bodyHeight * 0.5f >= VolumetricChartMath.PRICE_BOTTOM_Y - epsilon)
            assertTrue(candle.bodyCenterY + candle.bodyHeight * 0.5f <= VolumetricChartMath.PRICE_TOP_Y + epsilon)
        }
        assertEquals(midpoint, flat.liveLaserY, epsilon)

        val contaminated = listOf(
            bar(Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, index = 0),
            bar(100.0, Double.NaN, Double.NaN, 101.0, Double.NaN, index = 1),
        )
        val repaired = VolumetricChartMath.computeLayout(contaminated, livePrice = Double.NaN)
        assertEquals(1, repaired.bars.size)
        assertFiniteLayout(repaired)

        val single = VolumetricChartMath.computeLayout(
            listOf(bar(10.0, 12.0, 9.0, 11.0)),
            livePrice = 11.0,
        )
        assertEquals(1, single.bars.size)
        assertEquals(0f, single.bars.single().x, epsilon)
        assertTrue(single.bars.single().isLive)
        assertFiniteLayout(single)
    }

    @Test
    fun truncatesToFortyFourMostRecentBars() {
        val layout = VolumetricChartMath.computeLayout(sampleBars(60), livePrice = 111.0)
        assertEquals(VolumetricChartMath.MAX_BARS, layout.bars.size)
        assertEquals(-VolumetricChartMath.HALF_WIDTH_M, layout.bars.first().x, epsilon)
        assertEquals(VolumetricChartMath.HALF_WIDTH_M, layout.bars.last().x, epsilon)
        assertTrue(layout.bars.all { it.x in -VolumetricChartMath.HALF_WIDTH_M..VolumetricChartMath.HALF_WIDTH_M })
        assertFiniteLayout(layout)
    }

    @Test
    fun liveLaserTracksLivePriceFallsBackToCloseAndStaysClamped() {
        val bars = listOf(
            bar(100.0, 110.0, 90.0, 105.0, 100.0, index = 0),
            bar(105.0, 112.0, 99.0, 108.0, 120.0, index = 1),
        )
        val layout = VolumetricChartMath.computeLayout(bars, livePrice = 105.0)
        assertEquals(90.0, layout.minLow, 1e-9)
        assertEquals(112.0, layout.maxHigh, 1e-9)
        assertEquals(
            VolumetricChartMath.priceToY(105.0, 90.0, 112.0),
            layout.liveLaserY,
            1e-4f,
        )
        assertTrue(layout.liveLaserY in VolumetricChartMath.PRICE_BOTTOM_Y..VolumetricChartMath.PRICE_TOP_Y)

        val fallbackFromZero = VolumetricChartMath.computeLayout(bars, livePrice = 0.0)
        val fallbackFromNull = VolumetricChartMath.computeLayout(bars, livePrice = null)
        val fallbackFromNaN = VolumetricChartMath.computeLayout(bars, livePrice = Double.NaN)
        assertEquals(fallbackFromNull.liveLaserY, fallbackFromZero.liveLaserY, 1e-6f)
        assertEquals(fallbackFromNull.liveLaserY, fallbackFromNaN.liveLaserY, 1e-6f)
        // fallback price is inside the 2%-98% laser band for these bars
        assertEquals(
            VolumetricChartMath.priceToY(bars.last().close, 90.0, 112.0),
            fallbackFromNull.liveLaserY,
            1e-4f,
        )

        val huge = VolumetricChartMath.computeLayout(bars, livePrice = 1_000_000.0)
        assertTrue(huge.liveLaserY <= VolumetricChartMath.PRICE_TOP_Y)
        assertTrue(huge.liveLaserY > VolumetricChartMath.PRICE_BOTTOM_Y)
        val negative = VolumetricChartMath.computeLayout(bars, livePrice = -1_000_000.0)
        assertTrue(negative.liveLaserY >= VolumetricChartMath.PRICE_BOTTOM_Y)
        assertTrue(negative.liveLaserY < VolumetricChartMath.PRICE_TOP_Y)

        // priceToY is strictly monotonic inside the price box
        val lowY = VolumetricChartMath.priceToY(95.0, 90.0, 112.0)
        val highY = VolumetricChartMath.priceToY(108.0, 90.0, 112.0)
        assertTrue(highY > lowY)
        assertEquals(VolumetricChartMath.PRICE_BOTTOM_Y, VolumetricChartMath.priceToY(90.0, 90.0, 112.0), epsilon)
        assertEquals(VolumetricChartMath.PRICE_TOP_Y, VolumetricChartMath.priceToY(112.0, 90.0, 112.0), epsilon)
        assertTrue(abs(VolumetricChartMath.computeBarX(0, 44) - (-0.25f)) < epsilon)
        assertTrue(abs(VolumetricChartMath.computeBarX(43, 44) - 0.25f) < epsilon)
        assertEquals(0f, VolumetricChartMath.computeBarX(7, 1), epsilon)
    }
}
