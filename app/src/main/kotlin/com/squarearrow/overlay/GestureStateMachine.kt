package com.squarearrow.overlay

import com.squarearrow.model.Arrow
import com.squarearrow.model.ArrowSet
import com.squarearrow.model.Square

enum class CancelReason {
    ACTION_CANCEL,
    SCREEN_OFF,
    SERVICE_RESTART,
    ROTATION,
    WATCHDOG_TIMEOUT,
}

sealed interface GesturePhase {
    data object Idle : GesturePhase

    data class HoldingPill(
        val pillDownAtMs: Long,
    ) : GesturePhase

    /**
     * One-finger Draw Lock mode (toggled by quick-tapping the pill) so users can draw
     * arrows over external chess apps without holding two fingers at once.
     */
    data class DrawLocked(
        val lockedAtMs: Long,
    ) : GesturePhase

    data class Drawing(
        val pillDown: Boolean,
        val returnToLocked: Boolean = false,
        val startSquare: Square,
        val currentSquare: Square,
        val lastEventAtMs: Long,
    ) : GesturePhase
}

sealed interface GestureEvent {
    data class PillDown(val nowMs: Long) : GestureEvent
    data class PillUp(val nowMs: Long) : GestureEvent
    data class ToggleDrawLock(val nowMs: Long) : GestureEvent
    data class CanvasDown(val square: Square?, val nowMs: Long) : GestureEvent
    data class CanvasMove(val square: Square?, val nowMs: Long) : GestureEvent
    data class CanvasUp(val square: Square?, val nowMs: Long) : GestureEvent
    data class OutsideTouch(val nowMs: Long) : GestureEvent
    data class Cancel(val reason: CancelReason, val nowMs: Long) : GestureEvent
    data class WatchdogTick(val nowMs: Long) : GestureEvent
    data class SetTouchToClear(val enabled: Boolean) : GestureEvent
}

data class GestureState(
    val phase: GesturePhase = GesturePhase.Idle,
    val arrowSet: ArrowSet = ArrowSet(),
    val touchToClearEnabled: Boolean = true,
    val orphanTouchableSinceMs: Long? = null,
    val lastCommittedArrow: Arrow? = null,
) {
    /**
     * Canvas is touchable while holding the pill, in explicit Draw Lock, or finishing a draw.
     */
    val canvasTouchable: Boolean
        get() = phase !is GesturePhase.Idle

    val isDrawLocked: Boolean
        get() = phase is GesturePhase.DrawLocked ||
            (phase is GesturePhase.Drawing && phase.returnToLocked)

    val isFingerDown: Boolean
        get() = when (phase) {
            GesturePhase.Idle -> false
            is GesturePhase.HoldingPill -> true
            is GesturePhase.DrawLocked -> true
            is GesturePhase.Drawing -> true
        }

    val previewArrow: Arrow?
        get() {
            val drawing = phase as? GesturePhase.Drawing ?: return null
            return if (drawing.startSquare != drawing.currentSquare) {
                Arrow(drawing.startSquare, drawing.currentSquare)
            } else {
                null
            }
        }
}

/**
 * Pure, deterministic state machine ensuring the board can never stay blocked unexpectedly.
 */
object GestureStateMachine {
    const val WATCHDOG_TIMEOUT_MS: Long = 8_000L

    fun reduce(state: GestureState, event: GestureEvent): GestureState = when (event) {
        is GestureEvent.SetTouchToClear -> state.copy(touchToClearEnabled = event.enabled)
        is GestureEvent.PillDown -> onPillDown(state, event.nowMs)
        is GestureEvent.PillUp -> onPillUp(state, event.nowMs)
        is GestureEvent.ToggleDrawLock -> onToggleDrawLock(state, event.nowMs)
        is GestureEvent.CanvasDown -> onCanvasDown(state, event.square, event.nowMs)
        is GestureEvent.CanvasMove -> onCanvasMove(state, event.square, event.nowMs)
        is GestureEvent.CanvasUp -> onCanvasUp(state, event.square, event.nowMs)
        is GestureEvent.OutsideTouch -> onOutsideTouch(state)
        is GestureEvent.Cancel -> onCancel(state, event.reason)
        is GestureEvent.WatchdogTick -> onWatchdogTick(state, event.nowMs)
    }

    private fun onPillDown(state: GestureState, nowMs: Long): GestureState = when (val phase = state.phase) {
        GesturePhase.Idle -> state.copy(
            phase = GesturePhase.HoldingPill(pillDownAtMs = nowMs),
            orphanTouchableSinceMs = null,
            lastCommittedArrow = null,
        )
        is GesturePhase.DrawLocked -> state.copy(
            orphanTouchableSinceMs = null,
            lastCommittedArrow = null,
        )
        is GesturePhase.HoldingPill -> state.copy(
            orphanTouchableSinceMs = null,
        )
        is GesturePhase.Drawing -> state.copy(
            phase = phase.copy(pillDown = true, lastEventAtMs = nowMs),
            orphanTouchableSinceMs = null,
        )
    }

    private fun onPillUp(state: GestureState, nowMs: Long): GestureState = when (val phase = state.phase) {
        GesturePhase.Idle -> state
        is GesturePhase.DrawLocked -> state
        is GesturePhase.HoldingPill -> state.copy(
            phase = GesturePhase.Idle,
            orphanTouchableSinceMs = null,
            lastCommittedArrow = null,
        )
        is GesturePhase.Drawing -> state.copy(
            phase = phase.copy(pillDown = false, lastEventAtMs = nowMs),
            orphanTouchableSinceMs = null,
        )
    }

    private fun onToggleDrawLock(state: GestureState, nowMs: Long): GestureState = when (state.phase) {
        is GesturePhase.DrawLocked -> state.copy(
            phase = GesturePhase.Idle,
            orphanTouchableSinceMs = null,
            lastCommittedArrow = null,
        )
        GesturePhase.Idle, is GesturePhase.HoldingPill -> state.copy(
            phase = GesturePhase.DrawLocked(lockedAtMs = nowMs),
            orphanTouchableSinceMs = null,
            lastCommittedArrow = null,
        )
        is GesturePhase.Drawing -> state.copy(
            phase = GesturePhase.Idle,
            orphanTouchableSinceMs = null,
            lastCommittedArrow = null,
        )
    }

    private fun onCanvasDown(state: GestureState, square: Square?, nowMs: Long): GestureState {
        if (square == null) return state
        return when (val phase = state.phase) {
            GesturePhase.Idle -> state
            is GesturePhase.HoldingPill -> state.copy(
                phase = GesturePhase.Drawing(
                    pillDown = true,
                    returnToLocked = false,
                    startSquare = square,
                    currentSquare = square,
                    lastEventAtMs = nowMs,
                ),
                orphanTouchableSinceMs = null,
                lastCommittedArrow = null,
            )
            is GesturePhase.DrawLocked -> state.copy(
                phase = GesturePhase.Drawing(
                    pillDown = false,
                    returnToLocked = true,
                    startSquare = square,
                    currentSquare = square,
                    lastEventAtMs = nowMs,
                ),
                orphanTouchableSinceMs = null,
                lastCommittedArrow = null,
            )
            is GesturePhase.Drawing -> state.copy(
                phase = phase.copy(lastEventAtMs = nowMs),
                orphanTouchableSinceMs = null,
            )
        }
    }

    private fun onCanvasMove(state: GestureState, square: Square?, nowMs: Long): GestureState {
        val phase = state.phase as? GesturePhase.Drawing ?: return state
        val nextSquare = square ?: phase.currentSquare
        return state.copy(
            phase = phase.copy(currentSquare = nextSquare, lastEventAtMs = nowMs),
            orphanTouchableSinceMs = null,
        )
    }

    private fun onCanvasUp(state: GestureState, square: Square?, nowMs: Long): GestureState {
        val phase = state.phase as? GesturePhase.Drawing ?: return state
        val endSquare = square ?: phase.currentSquare
        val nextArrows = state.arrowSet.toggle(phase.startSquare, endSquare)
        val committed = if (phase.startSquare != endSquare) Arrow(phase.startSquare, endSquare) else null
        val nextPhase = when {
            phase.returnToLocked -> GesturePhase.DrawLocked(lockedAtMs = nowMs)
            phase.pillDown -> GesturePhase.HoldingPill(pillDownAtMs = nowMs)
            else -> GesturePhase.Idle
        }
        return state.copy(
            phase = nextPhase,
            arrowSet = nextArrows,
            orphanTouchableSinceMs = null,
            lastCommittedArrow = committed,
        )
    }

    private fun onOutsideTouch(state: GestureState): GestureState {
        if (state.phase !is GesturePhase.Idle) return state
        if (!state.touchToClearEnabled) return state
        return state.copy(
            arrowSet = state.arrowSet.clear(),
            lastCommittedArrow = null,
        )
    }

    private fun onCancel(state: GestureState, reason: CancelReason): GestureState {
        val clearedArrows = if (reason == CancelReason.ROTATION) {
            state.arrowSet.clear()
        } else {
            state.arrowSet
        }
        return state.copy(
            phase = GesturePhase.Idle,
            arrowSet = clearedArrows,
            orphanTouchableSinceMs = null,
            lastCommittedArrow = null,
        )
    }

    private fun onWatchdogTick(state: GestureState, nowMs: Long): GestureState {
        if (state.isFingerDown) {
            return if (state.orphanTouchableSinceMs != null) {
                state.copy(orphanTouchableSinceMs = null)
            } else {
                state
            }
        }
        if (!state.canvasTouchable) {
            return state.copy(orphanTouchableSinceMs = null)
        }
        val started = state.orphanTouchableSinceMs
        if (started == null) {
            return state.copy(orphanTouchableSinceMs = nowMs)
        }
        return if (nowMs - started >= WATCHDOG_TIMEOUT_MS) {
            onCancel(state, CancelReason.WATCHDOG_TIMEOUT)
        } else {
            state
        }
    }
}
