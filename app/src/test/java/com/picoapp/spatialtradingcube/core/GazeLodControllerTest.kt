package com.picoapp.spatialtradingcube.core

import com.picoapp.spatialtradingcube.contract.GazeLodMode
import com.picoapp.spatialtradingcube.contract.TradingConstants
import com.picoapp.spatialtradingcube.contract.WingSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class GazeLodControllerTest {

    @Test
    fun walksThroughFortyHundredOneFiftyTwoHundredMillisecondStages() {
        val lod = GazeLodController()
        assertEquals(GazeLodMode.PERIPHERAL_30HZ, lod.getMode())

        val t0 = 1_000L
        val s0 = lod.updateGaze(true, t0)
        assertEquals(GazeDwellStage.IDLE, s0.stage)
        assertEquals(30, s0.targetFps)
        assertFalse(s0.isTooltipLocked)

        assertEquals(GazeDwellStage.IDLE, lod.updateGaze(true, t0 + 39).stage)
        assertEquals(GazeDwellStage.PREWARM_40MS, lod.updateGaze(true, t0 + 40).stage)
        assertEquals(GazeDwellStage.PREWARM_40MS, lod.updateGaze(true, t0 + 99).stage)
        assertEquals(GazeDwellStage.HOVER_LIFT_100MS, lod.updateGaze(true, t0 + 100).stage)
        assertFalse(lod.getSnapshot().isTooltipLocked)

        val s150 = lod.updateGaze(true, t0 + 150, targetCellId = "bid-level-10")
        assertEquals(GazeDwellStage.TOOLTIP_LOCK_150MS, s150.stage)
        assertTrue(s150.isTooltipLocked)
        assertEquals("bid-level-10", s150.focusedCellId)
        assertEquals("30Hz until the 200ms focus lock", GazeLodMode.PERIPHERAL_30HZ, s150.mode)

        val s199 = lod.updateGaze(true, t0 + 199, targetCellId = "bid-level-10")
        assertEquals(GazeLodMode.PERIPHERAL_30HZ, s199.mode)

        val s200 = lod.updateGaze(true, t0 + 200, targetCellId = "bid-level-10")
        assertEquals(GazeDwellStage.FOCUS_LOCK_200MS, s200.stage)
        assertEquals(GazeLodMode.FOCUSED_90HZ, s200.mode)
        assertEquals(90, s200.targetFps)
        assertTrue(s200.isTooltipLocked)
    }

    @Test
    fun decaysToThirtyHertzOnlyAfterMoreThan1500msAway() {
        val lod = GazeLodController()
        lod.updateGaze(true, 0)
        lod.updateGaze(true, 200)
        assertEquals(GazeLodMode.FOCUSED_90HZ, lod.getMode())

        val leave = lod.updateGaze(false, 1_000)
        assertEquals(GazeLodMode.FOCUSED_90HZ, leave.mode)
        assertEquals(0L, leave.awayDurationMs)
        assertFalse(leave.isGazing)
        assertNull(leave.focusedCellId)

        val at1500 = lod.updateGaze(false, 2_500)
        assertEquals("exactly 1500ms is not yet > 1500ms", GazeLodMode.FOCUSED_90HZ, at1500.mode)
        assertEquals(1_500L, at1500.awayDurationMs)

        val at1501 = lod.updateGaze(false, 2_501)
        assertEquals(GazeLodMode.PERIPHERAL_30HZ, at1501.mode)
        assertEquals(30, at1501.targetFps)
    }

    @Test
    fun briefGlanceBackResetsAwayTimerHysteresis() {
        val lod = GazeLodController()
        lod.updateGaze(true, 0)
        lod.updateGaze(true, 200)
        lod.updateGaze(false, 1_000)
        assertEquals(GazeLodMode.FOCUSED_90HZ, lod.updateGaze(false, 2_000).mode)

        // Glance back at the cube: away timer must restart, not accumulate
        lod.updateGaze(true, 2_100)
        lod.updateGaze(false, 2_200)
        assertEquals(GazeLodMode.FOCUSED_90HZ, lod.updateGaze(false, 3_600).mode) // only 1400ms away
        assertEquals(GazeLodMode.PERIPHERAL_30HZ, lod.updateGaze(false, 3_701).mode) // 1501ms away
    }

    @Test
    fun forceModeAndResetBehave() {
        val lod = GazeLodController()
        lod.forceMode(GazeLodMode.FOCUSED_90HZ)
        assertEquals(GazeLodMode.FOCUSED_90HZ, lod.getMode())
        assertEquals(GazeDwellStage.FOCUS_LOCK_200MS, lod.getSnapshot().stage)
        lod.reset()
        assertEquals(GazeLodMode.PERIPHERAL_30HZ, lod.getMode())
        assertEquals(GazeDwellStage.IDLE, lod.getSnapshot().stage)
        assertNull(lod.getSnapshot().focusedCellId)
    }

    @Test
    fun validatesSixtyMillimeterHitTargetsAtReferenceDistance() {
        assertEquals(1.35f, TradingConstants.HIT_TARGET_REF_DIST_M, 0f)
        assertEquals(60f, TradingConstants.MIN_HIT_TARGET_MM_AT_REF, 0f)

        val ok = GazeLodController.validateErgonomicHitTarget(60f, 60f, 1.35f, 16f)
        assertTrue(ok.valid)
        assertTrue(ok.spacingOk)
        assertNull(ok.reason)
        assertTrue("60mm @ 1.35m must be >= 2.5 deg", ok.angularWidthDeg >= 2.5f)

        val tooNarrow = GazeLodController.validateErgonomicHitTarget(59f, 60f, 1.35f, 16f)
        assertFalse(tooNarrow.valid)
        assertNotNull(tooNarrow.reason)

        val tooShort = GazeLodController.validateErgonomicHitTarget(60f, 44f, 1.35f, 16f)
        assertFalse(tooShort.valid)

        val tightSpacing = GazeLodController.validateErgonomicHitTarget(60f, 60f, 1.35f, 10f)
        assertFalse(tightSpacing.valid)
        assertFalse(tightSpacing.spacingOk)

        // Requirement scales proportionally with distance (2.0m -> ~88.9mm / ~23.7mm)
        assertFalse(GazeLodController.validateErgonomicHitTarget(80f, 80f, 2.0f, 24f).valid)
        assertTrue(GazeLodController.validateErgonomicHitTarget(90f, 90f, 2.0f, 25f).valid)
    }

    @Test
    fun angularSizeMathIsAccurate() {
        // 2*atan(0.03/1.35) = 2.5462 deg
        assertEquals(2.546f, GazeLodController.computeAngularSizeDeg(60f, 1.35f), 0.01f)
        assertEquals(0f, GazeLodController.computeAngularSizeDeg(-1f, 1.35f), 0f)
        assertEquals(0f, GazeLodController.computeAngularSizeDeg(60f, 0f), 0f)
        assertEquals(0f, GazeLodController.computeAngularSizeDeg(Float.NaN, 1.35f), 0f)
    }

    @Test
    fun clampsViewingDistanceToSafeBandAndAvoidsDangerZone() {
        assertEquals(0.65f, GazeLodController.clampSafeViewingDistance(0.30f), 0f)
        assertEquals(0.65f, GazeLodController.clampSafeViewingDistance(0.54f), 0f)
        assertEquals(1.35f, GazeLodController.clampSafeViewingDistance(1.35f), 0f)
        assertEquals(2.50f, GazeLodController.clampSafeViewingDistance(4.20f), 0f)
        assertEquals(0.65f, GazeLodController.clampSafeViewingDistance(Float.NaN), 0f)
        assertTrue(TradingConstants.DANGER_ZONE_M < TradingConstants.SAFE_DISTANCE_MIN_M)
    }

    @Test
    fun rejectsEveryHeadLockedHudModeButAllowsWorldBodyLazy() {
        for (ok in listOf("world_anchored", "body_anchored", "lazy_follow", "World-Anchored")) {
            GazeLodController.assertNoHeadLockedHud(ok)
        }
        for (bad in listOf("head_locked", "HEAD_LOCKED", "head-locked", "headlocked", "camera_locked", "view_locked", "hud_head_lock")) {
            val ex = assertThrows(IllegalArgumentException::class.java) {
                GazeLodController.assertNoHeadLockedHud(bad)
            }
            assertTrue(ex.message!!.contains("Head-Locked"))
        }
    }

    @Test
    fun dualWingContractLeavesCenterDeskClearAndWithinSafeDistance() {
        assertEquals(-35f, WingSlot.LEFT.azimuthDeg, 0f)
        assertEquals(35f, WingSlot.RIGHT.azimuthDeg, 0f)
        assertEquals(-8f, TradingConstants.EYE_PITCH_DEG, 0f)
        assertEquals(0.22f, TradingConstants.DEFAULT_CUBE_SIZE_M, 0f)
        assertEquals(0.90f, TradingConstants.EXPANDED_ARC_WIDTH_M, 0f)
        assertEquals(0.04f, TradingConstants.DESK_CLEARANCE_M, 0f)

        val left = WingSlot.LEFT.defaultAnchor
        val right = WingSlot.RIGHT.defaultAnchor
        assertEquals("wings must be mirror-symmetric", -left.x, right.x, 1e-6f)
        assertEquals(left.y, right.y, 0f)
        assertEquals(left.z, right.z, 0f)
        // Center 0 deg workspace (laptop) must stay unobstructed: cube edge (x - size/2) clear of |x| < 0.25m
        val half = TradingConstants.DEFAULT_CUBE_SIZE_M / 2f
        assertTrue(right.x - half > 0.25f)
        assertTrue(left.x + half < -0.25f)

        for (anchor in listOf(left, right, TradingConstants.EXPANDED_ARC_ANCHOR)) {
            val d = sqrt(anchor.x * anchor.x + anchor.z * anchor.z)
            assertTrue("anchor distance $d must be within [0.65, 2.50]", d >= TradingConstants.SAFE_DISTANCE_MIN_M && d <= TradingConstants.SAFE_DISTANCE_MAX_M)
            assertTrue("anchors must sit in front of the user (negative z)", anchor.z < 0f)
        }
    }
}
