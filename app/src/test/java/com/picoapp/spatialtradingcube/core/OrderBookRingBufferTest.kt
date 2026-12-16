package com.picoapp.spatialtradingcube.core

import com.picoapp.spatialtradingcube.contract.OrderBookLevel
import com.picoapp.spatialtradingcube.contract.TradingConstants
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class OrderBookRingBufferTest {

    private fun lv(price: Double, size: Double) = OrderBookLevel(price, size)

    @Test
    fun defaultsToSixtyFramesByEightyLevelsAndRejectsInvalidCapacity() {
        val rb = OrderBookRingBuffer()
        assertEquals(60, rb.capacityFrames)
        assertEquals(80, rb.levelsPerFrame)
        assertEquals(TradingConstants.RING_CAPACITY_FRAMES, rb.capacityFrames)
        assertEquals(4800, rb.totalDepthFloats)

        val m = rb.getMetrics()
        assertEquals(0, m.filledFrames)
        assertEquals(0L, m.writes)
        assertEquals(0L, m.droppedFrames)
        assertEquals(0.0, m.utilizationPct, 0.0)
        // 4800 floats + 60 price floats + 60 timestamp longs
        assertEquals(4800 * 4 + 60 * 4 + 60 * 8, m.byteLength)

        assertThrows(IllegalArgumentException::class.java) { OrderBookRingBuffer(0, 80) }
        assertThrows(IllegalArgumentException::class.java) { OrderBookRingBuffer(60, -4) }
    }

    @Test
    fun preservesStrictChronologicalOrderAcrossWrapAround() {
        val rb = OrderBookRingBuffer(capacityFrames = 4, levelsPerFrame = 4) // 2 bid + 2 ask per frame

        for (frame in 1..7) {
            rb.push(
                bids = listOf(lv(100.0 - frame, frame * 10.0 + 1), lv(99.0 - frame, frame * 10.0 + 2)),
                asks = listOf(lv(101.0 + frame, frame * 10.0 + 3), lv(102.0 + frame, frame * 10.0 + 4)),
                lastPrice = 1000.0 + frame,
                timestampMs = 5000L + frame * 100L,
            )
        }

        val out = FloatArray(rb.totalDepthFloats)
        rb.copyChronological(out)
        // Retained frames are 4,5,6,7 oldest -> newest
        val expected = floatArrayOf(
            41f, 42f, 43f, 44f,
            51f, 52f, 53f, 54f,
            61f, 62f, 63f, 64f,
            71f, 72f, 73f, 74f,
        )
        assertArrayEquals(expected, out, 1e-4f)

        val prices = FloatArray(4)
        val stamps = LongArray(4)
        assertEquals(4, rb.copyPriceHistory(prices))
        assertEquals(4, rb.copyTimestampHistory(stamps))
        assertArrayEquals(floatArrayOf(1004f, 1005f, 1006f, 1007f), prices, 1e-4f)
        assertArrayEquals(longArrayOf(5400L, 5500L, 5600L, 5700L), stamps)
        assertEquals(1007f, rb.getLatestPrice(), 1e-4f)
        assertEquals(1006f, rb.getPreviousPrice(), 1e-4f)
        assertEquals(5700L, rb.getLatestTimestampMs())
    }

    @Test
    fun keepsSixtyByEightyDepthSliceIntegrityAfterManyWrites() {
        val rb = OrderBookRingBuffer(60, 80)
        val totalWrites = 155

        for (w in 1..totalWrites) {
            val bids = List(40) { i -> lv(94_000.0 - i, w + i * 0.1) }
            val asks = List(40) { i -> lv(94_100.0 + i, w + 500 + i * 0.1) }
            rb.push(bids, asks, 94_050.0 + w * 0.5, 1_700_000_000_000L + w * 100L)
        }

        val scratch = rb.readChronologicalScratch()
        assertEquals(4800, scratch.size)
        for (v in scratch) {
            assertTrue("every float must be finite", v.isFinite())
            assertTrue("every float must be non-negative", v >= 0f)
        }

        val oldest = FloatArray(80)
        val newest = FloatArray(80)
        assertTrue(rb.copyFrameAt(0, oldest))
        assertTrue(rb.copyFrameAt(59, newest))
        assertFalse(rb.copyFrameAt(60, newest))
        assertFalse(rb.copyFrameAt(-1, newest))

        // Oldest retained write is w = 155 - 60 + 1 = 96, newest is 155
        assertEquals(96f, oldest[0], 1e-3f)
        assertEquals(96f + 500f, oldest[40], 1e-3f)
        assertEquals(155f, newest[0], 1e-3f)
        assertEquals(155f + 500f, newest[40], 1e-3f)

        val m = rb.getMetrics()
        assertEquals(totalWrites.toLong(), m.writes)
        assertEquals(60, m.filledFrames)
        assertEquals(100.0, m.utilizationPct, 0.0)
        assertEquals(0L, m.droppedFrames)
    }

    @Test
    fun sanitizesNanInfinityAndNegativeInputs() {
        val rb = OrderBookRingBuffer(4, 4)
        rb.push(
            bids = listOf(lv(100.0, Double.NaN), lv(99.0, -42.5)),
            asks = listOf(lv(101.0, Double.POSITIVE_INFINITY), lv(102.0, 7.25)),
            lastPrice = Double.NaN,
            timestampMs = 0L,
        )
        val out = FloatArray(16)
        rb.copyChronological(out)
        assertEquals(0f, out[0], 0f)
        assertEquals(0f, out[1], 0f)
        assertEquals(0f, out[2], 0f)
        assertEquals(7.25f, out[3], 1e-4f)
        assertEquals(0f, rb.getLatestPrice(), 0f)
        for (i in 4 until 16) assertEquals(0f, out[i], 0f)
    }

    @Test
    fun tracksDropsPartialUtilizationPushSliceAndReset() {
        val rb = OrderBookRingBuffer(10, 4)

        assertFalse(rb.pushSlice(floatArrayOf(1f, 2f), 500.0, 1000L))
        assertEquals(1L, rb.getMetrics().droppedFrames)
        assertEquals(0L, rb.getMetrics().writes)

        assertTrue(rb.pushSlice(floatArrayOf(10f, 20f, 30f, 40f), 501.0, 1100L))
        assertTrue(rb.pushSlice(floatArrayOf(11f, 21f, 31f, 41f), 502.0, 1200L))
        rb.recordDrop(2)

        val m = rb.getMetrics()
        assertEquals(2, m.filledFrames)
        assertEquals(2L, m.writes)
        assertEquals(3L, m.droppedFrames)
        assertEquals(20.0, m.utilizationPct, 0.0)

        assertThrows(IllegalArgumentException::class.java) { rb.copyChronological(FloatArray(8)) }

        rb.reset()
        val r = rb.getMetrics()
        assertEquals(0, r.filledFrames)
        assertEquals(0L, r.writes)
        assertEquals(0L, r.droppedFrames)
        assertEquals(0f, rb.getLatestPrice(), 0f)
    }
}
