package com.picoapp.spatialtradingcube.core

import com.picoapp.spatialtradingcube.contract.CubeFaceId
import com.picoapp.spatialtradingcube.contract.CubeSpatialState

/** Events driving the Blueprint 2.2(2) 8-state Spatial Trading Cube State Machine */
sealed interface CubeStateEvent {
    data object WsConnected : CubeStateEvent
    data object GazeFocusLocked : CubeStateEvent
    data object GazeAwayTimeout : CubeStateEvent
    data class RotateStart(val forward: Boolean = true) : CubeStateEvent
    data object RotateComplete : CubeStateEvent
    data object PinchLaserStart : CubeStateEvent
    data object LaserAlertCommitted : CubeStateEvent
    data object StretchExpandArc : CubeStateEvent
    data object CollapseToDesk : CubeStateEvent
    data object AlertTriggered : CubeStateEvent
    data object AiBriefReady : CubeStateEvent
    data object AiBriefDismissed : CubeStateEvent
}

/** Immutable audit record of an accepted state transition */
data class StateTransitionRecord(
    val from: CubeSpatialState,
    val to: CubeSpatialState,
    val eventName: String,
    val faceAfter: CubeFaceId,
    val timestampMs: Long,
)

/** Immutable snapshot of the state machine */
data class CubeMachineSnapshot(
    val state: CubeSpatialState,
    val activeFace: CubeFaceId,
    val expandedArc: Boolean,
    val transitionCount: Int,
    val lastRejectionReason: String? = null,
    val history: List<StateTransitionRecord> = emptyList(),
)

/**
 * Pure deterministic 8-state Spatial Trading Cube State Machine (Blueprint 2.2(2)).
 * Strictly rejects illegal transitions while maintaining an immutable transition log.
 */
class CubeStateMachine(
    initialState: CubeSpatialState = CubeSpatialState.ANCHOR_INIT,
    initialFace: CubeFaceId = CubeFaceId.ORDERBOOK_TERRAIN,
    private val maxHistorySize: Int = 64,
) {
    private var snapshot: CubeMachineSnapshot = CubeMachineSnapshot(
        state = initialState,
        activeFace = initialFace,
        expandedArc = initialState == CubeSpatialState.EXPANDED_ARC,
        transitionCount = 0,
    )

    fun getSnapshot(): CubeMachineSnapshot = snapshot

    fun getState(): CubeSpatialState = snapshot.state

    fun getActiveFace(): CubeFaceId = snapshot.activeFace

    fun getHistory(): List<StateTransitionRecord> = snapshot.history

    fun canDispatch(event: CubeStateEvent): Boolean {
        val target = resolveTargetState(snapshot.state, event) ?: return false
        return canTransition(snapshot.state, target)
    }

    /**
     * Dispatch an event. Returns true if the transition was legal and applied,
     * or false if rejected (state stays unchanged and lastRejectionReason is recorded).
     */
    fun dispatch(event: CubeStateEvent, nowMs: Long = System.currentTimeMillis()): Boolean {
        val next = transition(snapshot, event, nowMs, maxHistorySize)
        val accepted = next.transitionCount > snapshot.transitionCount
        snapshot = next
        return accepted
    }

    fun reset(
        initialState: CubeSpatialState = CubeSpatialState.ANCHOR_INIT,
        initialFace: CubeFaceId = CubeFaceId.ORDERBOOK_TERRAIN,
    ) {
        snapshot = CubeMachineSnapshot(
            state = initialState,
            activeFace = initialFace,
            expandedArc = initialState == CubeSpatialState.EXPANDED_ARC,
            transitionCount = 0,
        )
    }

    companion object {
        /** Strict Blueprint 2.2(2) transition graph */
        val ALLOWED_TRANSITIONS: Map<CubeSpatialState, Set<CubeSpatialState>> = mapOf(
            CubeSpatialState.ANCHOR_INIT to setOf(
                CubeSpatialState.PERIPHERAL_GUARD,
            ),
            CubeSpatialState.PERIPHERAL_GUARD to setOf(
                CubeSpatialState.GAZE_INSPECT,
                CubeSpatialState.ALERT_PULSE_BLOOM,
            ),
            CubeSpatialState.GAZE_INSPECT to setOf(
                CubeSpatialState.PERIPHERAL_GUARD,
                CubeSpatialState.CUBE_ROTATE,
                CubeSpatialState.LASER_ALERT_SET,
                CubeSpatialState.EXPANDED_ARC,
                CubeSpatialState.ALERT_PULSE_BLOOM,
            ),
            CubeSpatialState.CUBE_ROTATE to setOf(
                CubeSpatialState.GAZE_INSPECT,
                CubeSpatialState.ALERT_PULSE_BLOOM,
            ),
            CubeSpatialState.LASER_ALERT_SET to setOf(
                CubeSpatialState.GAZE_INSPECT,
                CubeSpatialState.ALERT_PULSE_BLOOM,
            ),
            CubeSpatialState.EXPANDED_ARC to setOf(
                CubeSpatialState.PERIPHERAL_GUARD,
                CubeSpatialState.GAZE_INSPECT,
                CubeSpatialState.ALERT_PULSE_BLOOM,
            ),
            CubeSpatialState.ALERT_PULSE_BLOOM to setOf(
                CubeSpatialState.AI_BRIEF_OVERLAY,
                CubeSpatialState.GAZE_INSPECT,
                CubeSpatialState.PERIPHERAL_GUARD,
            ),
            CubeSpatialState.AI_BRIEF_OVERLAY to setOf(
                CubeSpatialState.GAZE_INSPECT,
                CubeSpatialState.PERIPHERAL_GUARD,
                CubeSpatialState.ALERT_PULSE_BLOOM,
            ),
        )

        fun canTransition(from: CubeSpatialState, to: CubeSpatialState): Boolean =
            ALLOWED_TRANSITIONS[from]?.contains(to) == true

        fun resolveTargetState(
            current: CubeSpatialState,
            event: CubeStateEvent,
        ): CubeSpatialState? = when (event) {
            CubeStateEvent.WsConnected ->
                if (current == CubeSpatialState.ANCHOR_INIT) CubeSpatialState.PERIPHERAL_GUARD else null
            CubeStateEvent.GazeFocusLocked ->
                when (current) {
                    CubeSpatialState.PERIPHERAL_GUARD,
                    CubeSpatialState.EXPANDED_ARC,
                    CubeSpatialState.ALERT_PULSE_BLOOM -> CubeSpatialState.GAZE_INSPECT
                    else -> null
                }
            CubeStateEvent.GazeAwayTimeout ->
                when (current) {
                    CubeSpatialState.GAZE_INSPECT,
                    CubeSpatialState.ALERT_PULSE_BLOOM,
                    CubeSpatialState.AI_BRIEF_OVERLAY -> CubeSpatialState.PERIPHERAL_GUARD
                    else -> null
                }
            is CubeStateEvent.RotateStart ->
                if (current == CubeSpatialState.GAZE_INSPECT) CubeSpatialState.CUBE_ROTATE else null
            CubeStateEvent.RotateComplete ->
                if (current == CubeSpatialState.CUBE_ROTATE) CubeSpatialState.GAZE_INSPECT else null
            CubeStateEvent.PinchLaserStart ->
                if (current == CubeSpatialState.GAZE_INSPECT) CubeSpatialState.LASER_ALERT_SET else null
            CubeStateEvent.LaserAlertCommitted ->
                if (current == CubeSpatialState.LASER_ALERT_SET) CubeSpatialState.GAZE_INSPECT else null
            CubeStateEvent.StretchExpandArc ->
                if (current == CubeSpatialState.GAZE_INSPECT) CubeSpatialState.EXPANDED_ARC else null
            CubeStateEvent.CollapseToDesk ->
                if (current == CubeSpatialState.EXPANDED_ARC) CubeSpatialState.PERIPHERAL_GUARD else null
            CubeStateEvent.AlertTriggered ->
                if (current != CubeSpatialState.ANCHOR_INIT && current != CubeSpatialState.ALERT_PULSE_BLOOM) {
                    CubeSpatialState.ALERT_PULSE_BLOOM
                } else {
                    null
                }
            CubeStateEvent.AiBriefReady ->
                if (current == CubeSpatialState.ALERT_PULSE_BLOOM) CubeSpatialState.AI_BRIEF_OVERLAY else null
            CubeStateEvent.AiBriefDismissed ->
                if (current == CubeSpatialState.AI_BRIEF_OVERLAY) CubeSpatialState.GAZE_INSPECT else null
        }

        /** Pure immutable transition function */
        fun transition(
            current: CubeMachineSnapshot,
            event: CubeStateEvent,
            nowMs: Long = System.currentTimeMillis(),
            maxHistorySize: Int = 64,
        ): CubeMachineSnapshot {
            val target = resolveTargetState(current.state, event)
            if (target == null || !canTransition(current.state, target)) {
                return current.copy(
                    lastRejectionReason = "Illegal transition: ${current.state} cannot handle ${event::class.simpleName}",
                )
            }

            val nextFace = when (event) {
                is CubeStateEvent.RotateStart ->
                    if (event.forward) current.activeFace.next() else current.activeFace.prev()
                else -> current.activeFace
            }

            val nextExpanded = when (target) {
                CubeSpatialState.EXPANDED_ARC -> true
                CubeSpatialState.PERIPHERAL_GUARD -> false
                else -> current.expandedArc
            }

            val record = StateTransitionRecord(
                from = current.state,
                to = target,
                eventName = event::class.simpleName ?: "Event",
                faceAfter = nextFace,
                timestampMs = nowMs,
            )
            val updatedHistory = (current.history + record).takeLast(maxHistorySize)

            return CubeMachineSnapshot(
                state = target,
                activeFace = nextFace,
                expandedArc = nextExpanded,
                transitionCount = current.transitionCount + 1,
                lastRejectionReason = null,
                history = updatedHistory,
            )
        }
    }
}
