package com.picoapp.spatialtradingcube.scene

import com.picoapp.spatialtradingcube.contract.CubeFaceId
import com.picoapp.spatialtradingcube.contract.GazeLodMode
import com.picoapp.spatialtradingcube.contract.TradingConstants
import com.picoapp.spatialtradingcube.contract.Vec3
import com.picoapp.spatialtradingcube.contract.WingSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TradingSceneMathTest {

    @Test
    fun clampsSafeDistanceAndWorldPositionToErgonomicZone() {
        assertEquals(TradingConstants.SAFE_DISTANCE_MIN_M, TradingSceneMath.clampSafeDistance(0.25f), 1e-4f)
        assertEquals(TradingConstants.SAFE_DISTANCE_MAX_M, TradingSceneMath.clampSafeDistance(5.0f), 1e-4f)
        assertEquals(1.08f, TradingSceneMath.clampSafeDistance(Float.NaN), 1e-4f)

        val clampedNear = TradingSceneMath.clampWorldPosition(Vec3(2.0f, 3.0f, -0.20f))
        assertEquals(1.25f, clampedNear.x, 1e-4f)
        assertEquals(2.20f, clampedNear.y, 1e-4f)
        assertEquals(-TradingConstants.SAFE_DISTANCE_MIN_M, clampedNear.z, 1e-4f)

        val clampedLow = TradingSceneMath.clampWorldPosition(Vec3(-2.0f, -0.20f, -5.0f))
        assertEquals(-1.25f, clampedLow.x, 1e-4f)
        assertEquals(0.45f, clampedLow.y, 1e-4f)
        assertEquals(-TradingConstants.SAFE_DISTANCE_MAX_M, clampedLow.z, 1e-4f)
    }

    @Test
    fun computesDualWingSymmetryFocusLiftAndExpandedArcMorph() {
        val leftPerip = TradingSceneMath.computeTargetCubePosition(
            wing = WingSlot.LEFT,
            expandedArc = false,
            isFocusedWing = false,
            lodMode = GazeLodMode.PERIPHERAL_30HZ,
        )
        val rightFocused = TradingSceneMath.computeTargetCubePosition(
            wing = WingSlot.RIGHT,
            expandedArc = false,
            isFocusedWing = true,
            lodMode = GazeLodMode.FOCUSED_90HZ,
        )
        assertEquals(-0.44f, leftPerip.x, 1e-4f)
        assertEquals(0.44f, rightFocused.x, 1e-4f)
        assertEquals(1.50f, leftPerip.y, 1e-4f)
        assertTrue("90Hz focus adds upward lift", rightFocused.y > leftPerip.y)

        // Expanded War-Room Arc brings focused wing to hero centerpiece and scales up volumetrically
        val expandedPos = TradingSceneMath.computeTargetCubePosition(
            wing = WingSlot.LEFT,
            expandedArc = true,
            isFocusedWing = true,
            lodMode = GazeLodMode.FOCUSED_90HZ,
        )
        assertEquals(-0.08f, expandedPos.x, 1e-4f)
        val expandedScale = TradingSceneMath.computeTargetCubeScale(
            expandedArc = true,
            isFocusedWing = true,
            lodMode = GazeLodMode.FOCUSED_90HZ,
        )
        assertTrue("expanded arc scales hero centerpiece wide (>= 2.0x)", expandedScale.x >= 2.0f)
    }

    @Test
    fun computesNinetyDegreeFaceYawsAndSmoothExpLerp() {
        val y0 = TradingSceneMath.computeTargetFaceYawDeg(WingSlot.LEFT, CubeFaceId.ORDERBOOK_TERRAIN, false)
        val y1 = TradingSceneMath.computeTargetFaceYawDeg(WingSlot.LEFT, CubeFaceId.CANDLES_3D, false)
        val y2 = TradingSceneMath.computeTargetFaceYawDeg(WingSlot.LEFT, CubeFaceId.CAPITAL_FLOW, false)
        val y3 = TradingSceneMath.computeTargetFaceYawDeg(WingSlot.LEFT, CubeFaceId.LIQUIDATION_RADAR, false)

        assertEquals(-90f, y1 - y0, 1e-4f)
        assertEquals(-90f, y2 - y1, 1e-4f)
        assertEquals(-90f, y3 - y2, 1e-4f)

        val stepped = TradingSceneMath.expLerp(0f, 10f, speed = 8f, dt = 0.05f)
        assertTrue(stepped in 0.5f..9.5f)
        val angled = TradingSceneMath.expLerpAngleDeg(350f, 10f, speed = 8f, dt = 0.05f)
        assertTrue("shortest-arc wrap goes forward across 360", angled > 350f)
    }
}
