package com.picoapp.spatialtradingcube.core

import com.picoapp.spatialtradingcube.contract.CubeFaceId
import com.picoapp.spatialtradingcube.contract.CubeSpatialState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CubeStateMachineTest {

    private val allStates = CubeSpatialState.entries

    @Test
    fun startsInAnchorInitOnOrderbookTerrainFace() {
        val m = CubeStateMachine()
        val s = m.getSnapshot()
        assertEquals(CubeSpatialState.ANCHOR_INIT, s.state)
        assertEquals(CubeFaceId.ORDERBOOK_TERRAIN, s.activeFace)
        assertFalse(s.expandedArc)
        assertEquals(0, s.transitionCount)
        assertTrue(s.history.isEmpty())
        assertEquals(8, allStates.size)
    }

    @Test
    fun transitionGraphContainsEveryBlueprintEdgeAndNoForbiddenShortcuts() {
        val required = listOf(
            CubeSpatialState.ANCHOR_INIT to CubeSpatialState.PERIPHERAL_GUARD,
            CubeSpatialState.PERIPHERAL_GUARD to CubeSpatialState.GAZE_INSPECT,
            CubeSpatialState.GAZE_INSPECT to CubeSpatialState.PERIPHERAL_GUARD,
            CubeSpatialState.GAZE_INSPECT to CubeSpatialState.CUBE_ROTATE,
            CubeSpatialState.CUBE_ROTATE to CubeSpatialState.GAZE_INSPECT,
            CubeSpatialState.GAZE_INSPECT to CubeSpatialState.LASER_ALERT_SET,
            CubeSpatialState.LASER_ALERT_SET to CubeSpatialState.GAZE_INSPECT,
            CubeSpatialState.GAZE_INSPECT to CubeSpatialState.EXPANDED_ARC,
            CubeSpatialState.EXPANDED_ARC to CubeSpatialState.PERIPHERAL_GUARD,
            CubeSpatialState.PERIPHERAL_GUARD to CubeSpatialState.ALERT_PULSE_BLOOM,
            CubeSpatialState.GAZE_INSPECT to CubeSpatialState.ALERT_PULSE_BLOOM,
            CubeSpatialState.ALERT_PULSE_BLOOM to CubeSpatialState.AI_BRIEF_OVERLAY,
            CubeSpatialState.AI_BRIEF_OVERLAY to CubeSpatialState.GAZE_INSPECT,
        )
        for ((from, to) in required) {
            assertTrue("Blueprint edge $from -> $to must be allowed", CubeStateMachine.canTransition(from, to))
        }

        val forbidden = listOf(
            CubeSpatialState.ANCHOR_INIT to CubeSpatialState.GAZE_INSPECT,
            CubeSpatialState.ANCHOR_INIT to CubeSpatialState.CUBE_ROTATE,
            CubeSpatialState.ANCHOR_INIT to CubeSpatialState.ALERT_PULSE_BLOOM,
            CubeSpatialState.ANCHOR_INIT to CubeSpatialState.EXPANDED_ARC,
            CubeSpatialState.PERIPHERAL_GUARD to CubeSpatialState.CUBE_ROTATE,
            CubeSpatialState.PERIPHERAL_GUARD to CubeSpatialState.LASER_ALERT_SET,
            CubeSpatialState.PERIPHERAL_GUARD to CubeSpatialState.EXPANDED_ARC,
            CubeSpatialState.PERIPHERAL_GUARD to CubeSpatialState.AI_BRIEF_OVERLAY,
            CubeSpatialState.CUBE_ROTATE to CubeSpatialState.LASER_ALERT_SET,
            CubeSpatialState.CUBE_ROTATE to CubeSpatialState.EXPANDED_ARC,
            CubeSpatialState.LASER_ALERT_SET to CubeSpatialState.CUBE_ROTATE,
            CubeSpatialState.ALERT_PULSE_BLOOM to CubeSpatialState.CUBE_ROTATE,
            CubeSpatialState.ALERT_PULSE_BLOOM to CubeSpatialState.LASER_ALERT_SET,
            CubeSpatialState.AI_BRIEF_OVERLAY to CubeSpatialState.CUBE_ROTATE,
        )
        for ((from, to) in forbidden) {
            assertFalse("Edge $from -> $to must be rejected", CubeStateMachine.canTransition(from, to))
        }

        // Nothing can ever re-enter ANCHOR_INIT and no state self-loops
        for (from in allStates) {
            assertFalse(CubeStateMachine.canTransition(from, CubeSpatialState.ANCHOR_INIT))
            assertFalse(CubeStateMachine.canTransition(from, from))
        }
    }

    @Test
    fun runsFullBlueprintLifecycleThroughAllEightStates() {
        val m = CubeStateMachine()
        val visited = mutableSetOf(m.getState())
        fun step(e: CubeStateEvent, t: Long): CubeSpatialState {
            assertTrue("event $e must be accepted from ${m.getState()}", m.dispatch(e, t))
            visited += m.getState()
            return m.getState()
        }

        assertEquals(CubeSpatialState.PERIPHERAL_GUARD, step(CubeStateEvent.WsConnected, 1100))
        assertEquals(CubeSpatialState.GAZE_INSPECT, step(CubeStateEvent.GazeFocusLocked, 1300))
        assertEquals(CubeSpatialState.PERIPHERAL_GUARD, step(CubeStateEvent.GazeAwayTimeout, 2900))
        assertEquals(CubeSpatialState.GAZE_INSPECT, step(CubeStateEvent.GazeFocusLocked, 3100))

        assertEquals(CubeSpatialState.CUBE_ROTATE, step(CubeStateEvent.RotateStart(true), 3200))
        assertEquals(CubeFaceId.CANDLES_3D, m.getActiveFace())
        assertEquals(CubeSpatialState.GAZE_INSPECT, step(CubeStateEvent.RotateComplete, 3500))

        assertEquals(CubeSpatialState.LASER_ALERT_SET, step(CubeStateEvent.PinchLaserStart, 3600))
        assertEquals(CubeSpatialState.GAZE_INSPECT, step(CubeStateEvent.LaserAlertCommitted, 3700))

        assertEquals(CubeSpatialState.EXPANDED_ARC, step(CubeStateEvent.StretchExpandArc, 3800))
        assertTrue(m.getSnapshot().expandedArc)
        assertEquals(CubeSpatialState.PERIPHERAL_GUARD, step(CubeStateEvent.CollapseToDesk, 4200))
        assertFalse(m.getSnapshot().expandedArc)

        assertEquals(CubeSpatialState.ALERT_PULSE_BLOOM, step(CubeStateEvent.AlertTriggered, 5000))
        assertEquals(CubeSpatialState.AI_BRIEF_OVERLAY, step(CubeStateEvent.AiBriefReady, 5500))
        assertEquals(CubeSpatialState.GAZE_INSPECT, step(CubeStateEvent.AiBriefDismissed, 8000))

        assertEquals("all 8 states must be reachable", 8, visited.size)
        assertEquals(13, m.getSnapshot().transitionCount)
        assertEquals(13, m.getHistory().size)
        // Audit log is chronological and chained
        val h = m.getHistory()
        for (i in 1 until h.size) {
            assertEquals(h[i - 1].to, h[i].from)
            assertTrue(h[i].timestampMs >= h[i - 1].timestampMs)
        }
    }

    @Test
    fun alertCanInterruptGazeInspectAndExpandedArc() {
        val inspect = CubeStateMachine(initialState = CubeSpatialState.GAZE_INSPECT)
        assertTrue(inspect.dispatch(CubeStateEvent.AlertTriggered))
        assertEquals(CubeSpatialState.ALERT_PULSE_BLOOM, inspect.getState())

        val arc = CubeStateMachine(initialState = CubeSpatialState.EXPANDED_ARC)
        assertTrue(arc.getSnapshot().expandedArc)
        assertTrue(arc.dispatch(CubeStateEvent.AlertTriggered))
        assertEquals(CubeSpatialState.ALERT_PULSE_BLOOM, arc.getState())
    }

    @Test
    fun cyclesAllFourFacesNinetyDegreesForwardAndBackward() {
        assertEquals(
            listOf(
                CubeFaceId.ORDERBOOK_TERRAIN,
                CubeFaceId.CANDLES_3D,
                CubeFaceId.CAPITAL_FLOW,
                CubeFaceId.LIQUIDATION_RADAR,
            ),
            CubeFaceId.entries.toList(),
        )

        val m = CubeStateMachine(initialState = CubeSpatialState.GAZE_INSPECT)
        val seen = mutableListOf(m.getActiveFace())
        repeat(4) {
            assertTrue(m.dispatch(CubeStateEvent.RotateStart(forward = true)))
            assertTrue(m.dispatch(CubeStateEvent.RotateComplete))
            seen += m.getActiveFace()
        }
        assertEquals(
            listOf(
                CubeFaceId.ORDERBOOK_TERRAIN,
                CubeFaceId.CANDLES_3D,
                CubeFaceId.CAPITAL_FLOW,
                CubeFaceId.LIQUIDATION_RADAR,
                CubeFaceId.ORDERBOOK_TERRAIN,
            ),
            seen,
        )

        assertEquals(CubeFaceId.LIQUIDATION_RADAR, CubeFaceId.ORDERBOOK_TERRAIN.prev())
        assertEquals(CubeFaceId.CAPITAL_FLOW, CubeFaceId.LIQUIDATION_RADAR.prev())
        assertEquals(CubeFaceId.CANDLES_3D, CubeFaceId.CAPITAL_FLOW.prev())
        assertEquals(CubeFaceId.ORDERBOOK_TERRAIN, CubeFaceId.CANDLES_3D.prev())

        assertTrue(m.dispatch(CubeStateEvent.RotateStart(forward = false)))
        assertEquals(CubeFaceId.LIQUIDATION_RADAR, m.getActiveFace())
    }

    @Test
    fun rejectsEveryIllegalEventWithoutMutatingStateOrHistory() {
        val cases: List<Pair<CubeSpatialState, CubeStateEvent>> = listOf(
            CubeSpatialState.ANCHOR_INIT to CubeStateEvent.GazeFocusLocked,
            CubeSpatialState.ANCHOR_INIT to CubeStateEvent.RotateStart(true),
            CubeSpatialState.ANCHOR_INIT to CubeStateEvent.AlertTriggered,
            CubeSpatialState.ANCHOR_INIT to CubeStateEvent.StretchExpandArc,
            CubeSpatialState.ANCHOR_INIT to CubeStateEvent.AiBriefReady,
            CubeSpatialState.PERIPHERAL_GUARD to CubeStateEvent.WsConnected,
            CubeSpatialState.PERIPHERAL_GUARD to CubeStateEvent.RotateStart(true),
            CubeSpatialState.PERIPHERAL_GUARD to CubeStateEvent.PinchLaserStart,
            CubeSpatialState.PERIPHERAL_GUARD to CubeStateEvent.StretchExpandArc,
            CubeSpatialState.PERIPHERAL_GUARD to CubeStateEvent.AiBriefReady,
            CubeSpatialState.PERIPHERAL_GUARD to CubeStateEvent.AiBriefDismissed,
            CubeSpatialState.PERIPHERAL_GUARD to CubeStateEvent.GazeAwayTimeout,
            CubeSpatialState.GAZE_INSPECT to CubeStateEvent.WsConnected,
            CubeSpatialState.GAZE_INSPECT to CubeStateEvent.CollapseToDesk,
            CubeSpatialState.GAZE_INSPECT to CubeStateEvent.AiBriefReady,
            CubeSpatialState.GAZE_INSPECT to CubeStateEvent.RotateComplete,
            CubeSpatialState.GAZE_INSPECT to CubeStateEvent.LaserAlertCommitted,
            CubeSpatialState.GAZE_INSPECT to CubeStateEvent.GazeFocusLocked,
            CubeSpatialState.CUBE_ROTATE to CubeStateEvent.GazeFocusLocked,
            CubeSpatialState.CUBE_ROTATE to CubeStateEvent.LaserAlertCommitted,
            CubeSpatialState.CUBE_ROTATE to CubeStateEvent.StretchExpandArc,
            CubeSpatialState.CUBE_ROTATE to CubeStateEvent.PinchLaserStart,
            CubeSpatialState.LASER_ALERT_SET to CubeStateEvent.RotateComplete,
            CubeSpatialState.LASER_ALERT_SET to CubeStateEvent.StretchExpandArc,
            CubeSpatialState.LASER_ALERT_SET to CubeStateEvent.RotateStart(true),
            CubeSpatialState.EXPANDED_ARC to CubeStateEvent.RotateStart(true),
            CubeSpatialState.EXPANDED_ARC to CubeStateEvent.PinchLaserStart,
            CubeSpatialState.EXPANDED_ARC to CubeStateEvent.GazeAwayTimeout,
            CubeSpatialState.EXPANDED_ARC to CubeStateEvent.AiBriefReady,
            CubeSpatialState.ALERT_PULSE_BLOOM to CubeStateEvent.AiBriefDismissed,
            CubeSpatialState.ALERT_PULSE_BLOOM to CubeStateEvent.RotateStart(true),
            CubeSpatialState.ALERT_PULSE_BLOOM to CubeStateEvent.StretchExpandArc,
            CubeSpatialState.ALERT_PULSE_BLOOM to CubeStateEvent.AlertTriggered,
            CubeSpatialState.AI_BRIEF_OVERLAY to CubeStateEvent.GazeFocusLocked,
            CubeSpatialState.AI_BRIEF_OVERLAY to CubeStateEvent.CollapseToDesk,
            CubeSpatialState.AI_BRIEF_OVERLAY to CubeStateEvent.RotateStart(true),
            CubeSpatialState.AI_BRIEF_OVERLAY to CubeStateEvent.AiBriefReady,
        )

        for ((initial, event) in cases) {
            val m = CubeStateMachine(initialState = initial)
            assertFalse("$event must be rejected in $initial", m.canDispatch(event))
            val before = m.getSnapshot()
            assertFalse("$event must be rejected in $initial", m.dispatch(event, 500L))
            val after = m.getSnapshot()
            assertEquals(initial, after.state)
            assertEquals(before.activeFace, after.activeFace)
            assertEquals(before.transitionCount, after.transitionCount)
            assertTrue(after.history.isEmpty())
            assertNotNull("rejection reason must be recorded", after.lastRejectionReason)
            assertTrue(after.lastRejectionReason!!.contains("Illegal transition"))
        }
    }

    @Test
    fun acceptedTransitionClearsPreviousRejectionReason() {
        val m = CubeStateMachine()
        assertFalse(m.dispatch(CubeStateEvent.RotateStart(true)))
        assertNotNull(m.getSnapshot().lastRejectionReason)
        assertTrue(m.dispatch(CubeStateEvent.WsConnected))
        assertNull(m.getSnapshot().lastRejectionReason)
    }

    @Test
    fun pureTransitionIsImmutableAndDeterministic() {
        val start = CubeStateMachine().getSnapshot()
        val a = CubeStateMachine.transition(start, CubeStateEvent.WsConnected, nowMs = 42L)
        val b = CubeStateMachine.transition(start, CubeStateEvent.WsConnected, nowMs = 42L)
        assertEquals(a, b)
        assertEquals(CubeSpatialState.ANCHOR_INIT, start.state)
        assertTrue(start.history.isEmpty())
        assertEquals(CubeSpatialState.PERIPHERAL_GUARD, a.state)
        assertSame(start.activeFace, a.activeFace)
    }

    @Test
    fun capsHistoryAtSixtyFourEntriesAndSupportsReset() {
        val m = CubeStateMachine(initialState = CubeSpatialState.PERIPHERAL_GUARD)
        repeat(50) { i ->
            assertTrue(m.dispatch(CubeStateEvent.GazeFocusLocked, i * 2000L + 100))
            assertTrue(m.dispatch(CubeStateEvent.GazeAwayTimeout, i * 2000L + 1700))
        }
        assertEquals(100, m.getSnapshot().transitionCount)
        assertEquals(64, m.getHistory().size)
        // The retained window is the most recent one
        assertEquals(50 * 2000L - 2000L + 1700, m.getHistory().last().timestampMs)

        m.reset(initialFace = CubeFaceId.LIQUIDATION_RADAR)
        val s = m.getSnapshot()
        assertEquals(CubeSpatialState.ANCHOR_INIT, s.state)
        assertEquals(CubeFaceId.LIQUIDATION_RADAR, s.activeFace)
        assertEquals(0, s.transitionCount)
        assertTrue(s.history.isEmpty())
    }
}
