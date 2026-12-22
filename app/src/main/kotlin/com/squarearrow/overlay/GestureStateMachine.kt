package com.squarearrow.overlay

import com.squarearrow.model.Arrow
import com.squarearrow.model.ArrowSet
import com.squarearrow.model.Square
import com.squarearrow.settings.AppSettings

enum class CancelReason {
    ACTION_CANCEL,
    SCREEN_OFF,
    SERVICE_RESTART,
    ROTATION,
    WATCHDOG_TIMEOUT,
}

/**
 * Which arrow-drawing techniques are switched on.
 *
 * Android only lets an overlay see touches that land on the overlay's own window, and without an
 * Accessibility Service (which Google Play does not allow for this kind of app) the overlay has to
 * stay pass-through while you play. So the two board gestures work inside **Draw Mode**
 * (tap the pill once, or hold it) and the pill-hold technique works anywhere.
 */
data class DrawMethods(
    val pillHold: Boolean = true,
    val doubleTapDrag: Boolean = true,
    val longPressDrag: Boolean = true,
    val holdDelayMs: Long = DEFAULT_HOLD_DELAY_MS,
) {
    /** When neither board gesture is switched on, a plain drag draws while Draw Mode is on. */
    val plainDragInLock: Boolean
        get() = !doubleTapDrag && !longPressDrag

    /** Short text for the pill while Draw Mode is on, telling the user how to start an arrow. */
    val lockHint: String
        get() = when {
            longPressDrag && doubleTapDrag -> "HOLD / 2-TAP"
            longPressDrag -> "HOLD+DRAG"
            doubleTapDrag -> "2-TAP+DRAG"
            else -> "DRAG"
        }

    companion object {
        const val DEFAULT_HOLD_DELAY_MS = 350L
    }
}

fun AppSettings.toDrawMethods(): DrawMethods = DrawMethods(
    pillHold = pillHoldEnabled,
    doubleTapDrag = doubleTapDragEnabled,
    longPressDrag = longPressBoardEnabled,
    holdDelayMs = longPressDelayMs.toLong(),
)

sealed interface GesturePhase {
    data object Idle : GesturePhase

    data class HoldingPill(
        val pillDownAtMs: Long,
    ) : GesturePhase

    /**
     * Draw Mode: the canvas catches touches over the board. Toggled by quick-tapping the pill.
     * [lastTapSquare] / [lastTapUpMs] remember a finished tap so a second tap can start a
     * double-tap-and-drag arrow.
     */
    data class DrawLocked(
        val lockedAtMs: Long,
        val lastTapSquare: Square? = null,
        val lastTapUpMs: Long = 0L,
    ) : GesturePhase

    /** Finger is down in Draw Mode but has not yet become an arrow (waiting for the hold delay). */
    data class Pressing(
        val startSquare: Square,
        val downAtMs: Long,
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
    data class HoldElapsed(val nowMs: Long) : GestureEvent
    data class OutsideTouch(val nowMs: Long) : GestureEvent
    data class Cancel(val reason: CancelReason, val nowMs: Long) : GestureEvent
    data class WatchdogTick(val nowMs: Long) : GestureEvent
    data class SetTouchToClear(val enabled: Boolean) : GestureEvent
    data class SetMethods(val methods: DrawMethods) : GestureEvent
}

data class GestureState(
    val phase: GesturePhase = GesturePhase.Idle,
    val arrowSet: ArrowSet = ArrowSet(),
    val touchToClearEnabled: Boolean = true,
    val methods: DrawMethods = DrawMethods(),
    val lastCommittedArrow: Arrow? = null,
) {
    /** Canvas catches touches only while holding the pill, in Draw Mode, or finishing a draw. */
    val canvasTouchable: Boolean
        get() = phase !is GesturePhase.Idle

    val isDrawLocked: Boolean
        get() = when (val p = phase) {
            is GesturePhase.DrawLocked, is GesturePhase.Pressing -> true
            is GesturePhase.Drawing -> p.returnToLocked
            else -> false
        }

    /** Time (uptime ms) when a held finger becomes an arrow, or null when nothing is waiting. */
    val holdDeadlineMs: Long?
        get() {
            val pressing = phase as? GesturePhase.Pressing ?: return null
            return if (methods.longPressDrag) pressing.downAtMs + methods.holdDelayMs else null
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
    /** Draw Mode switches itself off after this long without a touch, so the board is never stuck. */
    const val LOCK_IDLE_TIMEOUT_MS: Long = 12_000L
    const val DOUBLE_TAP_WINDOW_MS: Long = 340L

    fun reduce(state: GestureState, event: GestureEvent): GestureState = when (event) {
        is GestureEvent.SetTouchToClear -> state.copy(touchToClearEnabled = event.enabled)
        is GestureEvent.SetMethods -> state.copy(methods = event.methods)
        is GestureEvent.PillDown -> onPillDown(state, event.nowMs)
        is GestureEvent.PillUp -> onPillUp(state, event.nowMs)
        is GestureEvent.ToggleDrawLock -> onToggleDrawLock(state, event.nowMs)
        is GestureEvent.CanvasDown -> CanvasGestures.onCanvasDown(state, event.square, event.nowMs)
        is GestureEvent.CanvasMove -> CanvasGestures.onCanvasMove(state, event.square, event.nowMs)
        is GestureEvent.CanvasUp -> CanvasGestures.onCanvasUp(state, event.square, event.nowMs)
        is GestureEvent.HoldElapsed -> CanvasGestures.onHoldElapsed(state, event.nowMs)
        is GestureEvent.OutsideTouch -> onOutsideTouch(state)
        is GestureEvent.Cancel -> onCancel(state, event.reason)
        is GestureEvent.WatchdogTick -> onWatchdogTick(state, event.nowMs)
    }

    private fun onPillDown(state: GestureState, nowMs: Long): GestureState {
        if (!state.methods.pillHold) return state
        return when (val phase = state.phase) {
            GesturePhase.Idle -> state.copy(
                phase = GesturePhase.HoldingPill(pillDownAtMs = nowMs),
                lastCommittedArrow = null,
            )
            is GesturePhase.Drawing -> state.copy(phase = phase.copy(pillDown = true, lastEventAtMs = nowMs))
            else -> state
        }
    }

    private fun onPillUp(state: GestureState, nowMs: Long): GestureState = when (val phase = state.phase) {
        is GesturePhase.HoldingPill -> state.copy(phase = GesturePhase.Idle, lastCommittedArrow = null)
        is GesturePhase.Drawing -> state.copy(phase = phase.copy(pillDown = false, lastEventAtMs = nowMs))
        else -> state
    }

    private fun onToggleDrawLock(state: GestureState, nowMs: Long): GestureState = when (state.phase) {
        GesturePhase.Idle, is GesturePhase.HoldingPill -> state.copy(
            phase = GesturePhase.DrawLocked(lockedAtMs = nowMs),
            lastCommittedArrow = null,
        )
        is GesturePhase.DrawLocked, is GesturePhase.Pressing, is GesturePhase.Drawing -> state.copy(
            phase = GesturePhase.Idle,
            lastCommittedArrow = null,
        )
    }

    private fun onOutsideTouch(state: GestureState): GestureState {
        if (state.phase !is GesturePhase.Idle) return state
        if (!state.touchToClearEnabled) return state
        return state.copy(arrowSet = state.arrowSet.clear(), lastCommittedArrow = null)
    }

    private fun onCancel(state: GestureState, reason: CancelReason): GestureState {
        val clearedArrows = if (reason == CancelReason.ROTATION) state.arrowSet.clear() else state.arrowSet
        return state.copy(phase = GesturePhase.Idle, arrowSet = clearedArrows, lastCommittedArrow = null)
    }

    private fun onWatchdogTick(state: GestureState, nowMs: Long): GestureState {
        val phase = state.phase as? GesturePhase.DrawLocked ?: return state
        return if (nowMs - phase.lockedAtMs >= LOCK_IDLE_TIMEOUT_MS) {
            onCancel(state, CancelReason.WATCHDOG_TIMEOUT)
        } else {
            state
        }
    }
}

/**
 * Finger-on-board gestures: pill-hold drawing, and the hold / double-tap techniques inside Draw Mode.
 */
internal object CanvasGestures {
    fun onCanvasDown(state: GestureState, square: Square?, nowMs: Long): GestureState {
        if (square == null) return state
        return when (val phase = state.phase) {
            is GesturePhase.HoldingPill -> state.copy(
                phase = startDrawing(square, nowMs, pillDown = true, returnToLocked = false),
                lastCommittedArrow = null,
            )
            is GesturePhase.DrawLocked -> state.copy(
                phase = lockedFingerDown(state.methods, phase, square, nowMs),
                lastCommittedArrow = null,
            )
            is GesturePhase.Drawing -> state.copy(phase = phase.copy(lastEventAtMs = nowMs))
            else -> state
        }
    }

    private fun lockedFingerDown(
        methods: DrawMethods,
        phase: GesturePhase.DrawLocked,
        square: Square,
        nowMs: Long,
    ): GesturePhase {
        val isSecondTap = methods.doubleTapDrag &&
            phase.lastTapSquare == square &&
            nowMs - phase.lastTapUpMs <= GestureStateMachine.DOUBLE_TAP_WINDOW_MS
        return if (methods.plainDragInLock || isSecondTap) {
            startDrawing(square, nowMs, pillDown = false, returnToLocked = true)
        } else {
            GesturePhase.Pressing(startSquare = square, downAtMs = nowMs)
        }
    }

    private fun startDrawing(square: Square, nowMs: Long, pillDown: Boolean, returnToLocked: Boolean) =
        GesturePhase.Drawing(
            pillDown = pillDown,
            returnToLocked = returnToLocked,
            startSquare = square,
            currentSquare = square,
            lastEventAtMs = nowMs,
        )

    fun onCanvasMove(state: GestureState, square: Square?, nowMs: Long): GestureState =
        when (val phase = state.phase) {
            is GesturePhase.Drawing -> state.copy(
                phase = phase.copy(currentSquare = square ?: phase.currentSquare, lastEventAtMs = nowMs),
            )
            is GesturePhase.Pressing -> when {
                isHoldDue(state.methods, phase, nowMs) -> state.copy(
                    phase = startDrawing(phase.startSquare, nowMs, pillDown = false, returnToLocked = true)
                        .copy(currentSquare = square ?: phase.startSquare),
                )
                square != null && square != phase.startSquare -> state.copy(
                    phase = GesturePhase.DrawLocked(lockedAtMs = nowMs),
                )
                else -> state
            }
            else -> state
        }

    fun onHoldElapsed(state: GestureState, nowMs: Long): GestureState {
        val phase = state.phase as? GesturePhase.Pressing ?: return state
        if (!isHoldDue(state.methods, phase, nowMs)) return state
        return state.copy(phase = startDrawing(phase.startSquare, nowMs, pillDown = false, returnToLocked = true))
    }

    private fun isHoldDue(methods: DrawMethods, phase: GesturePhase.Pressing, nowMs: Long): Boolean =
        methods.longPressDrag && nowMs - phase.downAtMs >= methods.holdDelayMs

    fun onCanvasUp(state: GestureState, square: Square?, nowMs: Long): GestureState =
        when (val phase = state.phase) {
            is GesturePhase.Drawing -> finishDrawing(state, phase, square, nowMs)
            is GesturePhase.Pressing -> {
                val wasTap = square == null || square == phase.startSquare
                val rememberTap = wasTap && state.methods.doubleTapDrag && !isHoldDue(state.methods, phase, nowMs)
                state.copy(
                    phase = GesturePhase.DrawLocked(
                        lockedAtMs = nowMs,
                        lastTapSquare = if (rememberTap) phase.startSquare else null,
                        lastTapUpMs = nowMs,
                    ),
                )
            }
            else -> state
        }

    private fun finishDrawing(
        state: GestureState,
        phase: GesturePhase.Drawing,
        square: Square?,
        nowMs: Long,
    ): GestureState {
        val endSquare = square ?: phase.currentSquare
        val nextArrows = state.arrowSet.toggle(phase.startSquare, endSquare)
        val committed = if (phase.startSquare != endSquare) Arrow(phase.startSquare, endSquare) else null
        val nextPhase = when {
            phase.returnToLocked -> GesturePhase.DrawLocked(lockedAtMs = nowMs)
            phase.pillDown -> GesturePhase.HoldingPill(pillDownAtMs = nowMs)
            else -> GesturePhase.Idle
        }
        return state.copy(phase = nextPhase, arrowSet = nextArrows, lastCommittedArrow = committed)
    }
}
