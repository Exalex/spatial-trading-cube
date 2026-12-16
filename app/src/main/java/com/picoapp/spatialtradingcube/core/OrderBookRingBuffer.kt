package com.picoapp.spatialtradingcube.core

import com.picoapp.spatialtradingcube.contract.OrderBookLevel
import com.picoapp.spatialtradingcube.contract.TradingConstants

/** Telemetry metrics for OrderBookRingBuffer */
data class RingBufferMetrics(
    val capacityFrames: Int,
    val levelsPerFrame: Int,
    val filledFrames: Int,
    val writes: Long,
    val droppedFrames: Long,
    val utilizationPct: Double,
    val byteLength: Int,
)

/**
 * Zero-GC fixed-size FloatArray circular ring buffer for Z-axis historical
 * 3D Order Book depth slices (default 60 frames × 80 bid/ask levels = 4800 floats),
 * paired with fixed-size price and timestamp tick history rings.
 *
 * Pure JVM Kotlin — zero per-frame allocations on push and copy paths.
 */
class OrderBookRingBuffer(
    val capacityFrames: Int = TradingConstants.RING_CAPACITY_FRAMES,
    val levelsPerFrame: Int = TradingConstants.RING_LEVELS_PER_FRAME,
) {
    init {
        require(capacityFrames > 0) { "capacityFrames must be positive, got $capacityFrames" }
        require(levelsPerFrame > 0) { "levelsPerFrame must be positive, got $levelsPerFrame" }
    }

    val totalDepthFloats: Int = capacityFrames * levelsPerFrame

    private val depthBuffer = FloatArray(totalDepthFloats)
    private val priceBuffer = FloatArray(capacityFrames)
    private val timestampBuffer = LongArray(capacityFrames)
    private val chronologicalScratch = FloatArray(totalDepthFloats)

    /** Next slot to write (also the oldest slot once filledFrames == capacityFrames) */
    private var head: Int = 0
    private var filledFrames: Int = 0
    private var writes: Long = 0L
    private var droppedFrames: Long = 0L

    /**
     * Push a new order-book depth frame in O(1) without heap allocations.
     * Layout per frame: [0 .. half-1] = bid sizes, [half .. levelsPerFrame-1] = ask sizes.
     */
    fun push(
        bids: List<OrderBookLevel>,
        asks: List<OrderBookLevel>,
        lastPrice: Double,
        timestampMs: Long,
    ) {
        val slotOffset = head * levelsPerFrame
        val half = levelsPerFrame / 2
        val askCount = levelsPerFrame - half

        for (i in 0 until half) {
            val size = if (i < bids.size) bids[i].size.toFloat() else 0f
            depthBuffer[slotOffset + i] = sanitizeNonNegative(size)
        }
        for (i in 0 until askCount) {
            val size = if (i < asks.size) asks[i].size.toFloat() else 0f
            depthBuffer[slotOffset + half + i] = sanitizeNonNegative(size)
        }

        priceBuffer[head] = sanitizeFinite(lastPrice.toFloat(), 0f)
        timestampBuffer[head] = timestampMs

        advanceHead()
    }

    /**
     * Push a pre-packed FloatArray slice of length >= levelsPerFrame in O(1).
     * Returns false and increments droppedFrames if slice is undersized.
     */
    fun pushSlice(
        slice: FloatArray,
        lastPrice: Double = 0.0,
        timestampMs: Long = 0L,
    ): Boolean {
        if (slice.size < levelsPerFrame) {
            droppedFrames += 1L
            return false
        }

        val slotOffset = head * levelsPerFrame
        for (i in 0 until levelsPerFrame) {
            depthBuffer[slotOffset + i] = sanitizeNonNegative(slice[i])
        }
        priceBuffer[head] = sanitizeFinite(lastPrice.toFloat(), 0f)
        timestampBuffer[head] = timestampMs

        advanceHead()
        return true
    }

    fun recordDrop(count: Int = 1) {
        if (count > 0) {
            droppedFrames += count.toLong()
        }
    }

    /**
     * Copy all stored depth slices in strict chronological order (oldest -> newest)
     * into the caller's preallocated FloatArray with zero allocations.
     *
     * Frame `i` (0 <= i < filledFrames) starts at `i * levelsPerFrame`.
     * Remaining unfilled slots [filledFrames .. capacityFrames - 1] are zeroed.
     */
    fun copyChronological(dest: FloatArray): FloatArray {
        require(dest.size >= totalDepthFloats) {
            "Target FloatArray size (${dest.size}) is smaller than required ($totalDepthFloats)"
        }

        val count = filledFrames
        val oldestSlot = if (count < capacityFrames) 0 else head

        for (frameIdx in 0 until count) {
            val srcSlot = (oldestSlot + frameIdx) % capacityFrames
            val srcBase = srcSlot * levelsPerFrame
            val dstBase = frameIdx * levelsPerFrame
            for (lvl in 0 until levelsPerFrame) {
                dest[dstBase + lvl] = depthBuffer[srcBase + lvl]
            }
        }

        val filledFloats = count * levelsPerFrame
        for (i in filledFloats until totalDepthFloats) {
            dest[i] = 0f
        }
        return dest
    }

    /** Updates and returns the internal reusable chronological FloatArray (Zero-GC). */
    fun readChronologicalScratch(): FloatArray = copyChronological(chronologicalScratch)

    /** Copy a single chronological frame (0 = oldest, filledFrames - 1 = newest) into dest. */
    fun copyFrameAt(chronologicalIndex: Int, dest: FloatArray): Boolean {
        if (chronologicalIndex < 0 || chronologicalIndex >= filledFrames || dest.size < levelsPerFrame) {
            return false
        }
        val oldestSlot = if (filledFrames < capacityFrames) 0 else head
        val slot = (oldestSlot + chronologicalIndex) % capacityFrames
        val srcBase = slot * levelsPerFrame
        for (lvl in 0 until levelsPerFrame) {
            dest[lvl] = depthBuffer[srcBase + lvl]
        }
        return true
    }

    /** Copy chronological price history (oldest -> newest) into dest. Returns points written. */
    fun copyPriceHistory(dest: FloatArray): Int {
        val count = minOf(filledFrames, dest.size)
        val oldestSlot = if (filledFrames < capacityFrames) 0 else head
        for (i in 0 until count) {
            val slot = (oldestSlot + i) % capacityFrames
            dest[i] = priceBuffer[slot]
        }
        for (i in count until dest.size) {
            dest[i] = 0f
        }
        return count
    }

    /** Copy chronological timestamps (oldest -> newest) into dest. Returns points written. */
    fun copyTimestampHistory(dest: LongArray): Int {
        val count = minOf(filledFrames, dest.size)
        val oldestSlot = if (filledFrames < capacityFrames) 0 else head
        for (i in 0 until count) {
            val slot = (oldestSlot + i) % capacityFrames
            dest[i] = timestampBuffer[slot]
        }
        for (i in count until dest.size) {
            dest[i] = 0L
        }
        return count
    }

    fun getLatestPrice(): Float {
        if (filledFrames == 0) return 0f
        val latestSlot = (head - 1 + capacityFrames) % capacityFrames
        return priceBuffer[latestSlot]
    }

    fun getPreviousPrice(): Float {
        if (filledFrames < 2) return getLatestPrice()
        val prevSlot = (head - 2 + capacityFrames) % capacityFrames
        return priceBuffer[prevSlot]
    }

    fun getLatestTimestampMs(): Long {
        if (filledFrames == 0) return 0L
        val latestSlot = (head - 1 + capacityFrames) % capacityFrames
        return timestampBuffer[latestSlot]
    }

    fun getFilledFrames(): Int = filledFrames

    fun getMetrics(): RingBufferMetrics {
        val utilPct = kotlin.math.round((filledFrames.toDouble() / capacityFrames.toDouble()) * 10000.0) / 100.0
        val byteLen = depthBuffer.size * Float.SIZE_BYTES +
            priceBuffer.size * Float.SIZE_BYTES +
            timestampBuffer.size * Long.SIZE_BYTES
        return RingBufferMetrics(
            capacityFrames = capacityFrames,
            levelsPerFrame = levelsPerFrame,
            filledFrames = filledFrames,
            writes = writes,
            droppedFrames = droppedFrames,
            utilizationPct = utilPct,
            byteLength = byteLen,
        )
    }

    fun reset() {
        depthBuffer.fill(0f)
        priceBuffer.fill(0f)
        timestampBuffer.fill(0L)
        chronologicalScratch.fill(0f)
        head = 0
        filledFrames = 0
        writes = 0L
        droppedFrames = 0L
    }

    private fun advanceHead() {
        head = (head + 1) % capacityFrames
        if (filledFrames < capacityFrames) {
            filledFrames += 1
        }
        writes += 1L
    }

    private fun sanitizeNonNegative(value: Float): Float =
        if (!value.isFinite() || value < 0f) 0f else value

    private fun sanitizeFinite(value: Float, fallback: Float): Float =
        if (value.isFinite()) value else fallback
}
