package com.squarearrow.overlay

import com.squarearrow.model.Arrow
import com.squarearrow.model.Square
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The three arrow techniques over an external app (Chess.com). Pill-hold works any time;
 * the two board gestures work inside Draw Mode, where the canvas catches touches.
 */
class DrawMethodsGestureTest {

    private val e2 = Square(4, 1)
    private val e4 = Square(4, 3)
    private val d2 = Square(3, 1)

    private fun step(state: GestureState, vararg events: GestureEvent): GestureState =
        events.fold(state) { acc, event -> GestureStateMachine.reduce(acc, event) }

    private fun drawMode(methods: DrawMethods): GestureState =
        step(GestureState(methods = methods), GestureEvent.ToggleDrawLock(0L))

    // ---- Method 1: pill hold ------------------------------------------------------------

    @Test
    fun pillHoldDrawsImmediatelyWithoutDrawMode() {
        var state = step(GestureState(), GestureEvent.PillDown(0L))
        assertTrue(state.canvasTouchable)
        state = step(state, GestureEvent.CanvasDown(e2, 10L), GestureEvent.CanvasMove(e4, 20L), GestureEvent.CanvasUp(e4, 30L))
        assertEquals(listOf(Arrow(e2, e4)), state.arrowSet.arrows)
        state = step(state, GestureEvent.PillUp(40L))
        assertFalse(state.canvasTouchable)
    }

    @Test
    fun pillHoldSwitchedOffKeepsBoardPassThrough() {
        val state = step(GestureState(methods = DrawMethods(pillHold = false)), GestureEvent.PillDown(0L))
        assertFalse(state.canvasTouchable)
    }

    // ---- Method 3: tap and hold on the board (inside Draw Mode) --------------------------

    @Test
    fun holdThenDragDrawsAnArrow() {
        val methods = DrawMethods(doubleTapDrag = false, longPressDrag = true, holdDelayMs = 300L)
        var state = step(drawMode(methods), GestureEvent.CanvasDown(e2, 1_000L))
        assertTrue(state.phase is GesturePhase.Pressing)
        assertEquals(1_300L, state.holdDeadlineMs)

        state = step(state, GestureEvent.HoldElapsed(1_300L))
        assertTrue(state.phase is GesturePhase.Drawing)

        state = step(state, GestureEvent.CanvasMove(e4, 1_400L), GestureEvent.CanvasUp(e4, 1_500L))
        assertEquals(listOf(Arrow(e2, e4)), state.arrowSet.arrows)
        assertTrue("Draw Mode stays on for the next arrow", state.isDrawLocked)
    }

    @Test
    fun draggingBeforeTheHoldDelayDrawsNothing() {
        val methods = DrawMethods(doubleTapDrag = false, longPressDrag = true, holdDelayMs = 300L)
        var state = step(drawMode(methods), GestureEvent.CanvasDown(e2, 1_000L), GestureEvent.CanvasMove(e4, 1_100L))
        assertTrue(state.phase is GesturePhase.DrawLocked)
        state = step(state, GestureEvent.CanvasUp(e4, 1_200L))
        assertTrue(state.arrowSet.isEmpty)
    }

    @Test
    fun holdTimerMissedStillPromotesOnTheNextMove() {
        val methods = DrawMethods(doubleTapDrag = false, longPressDrag = true, holdDelayMs = 300L)
        var state = step(drawMode(methods), GestureEvent.CanvasDown(e2, 1_000L), GestureEvent.CanvasMove(e4, 1_400L))
        assertEquals(Arrow(e2, e4), state.previewArrow)
        state = step(state, GestureEvent.CanvasUp(e4, 1_450L))
        assertEquals(1, state.arrowSet.arrows.size)
    }

    @Test
    fun holdWithoutMovingAndReleasingDrawsNothing() {
        val methods = DrawMethods(doubleTapDrag = false, longPressDrag = true, holdDelayMs = 300L)
        val state = step(
            drawMode(methods),
            GestureEvent.CanvasDown(e2, 0L),
            GestureEvent.HoldElapsed(300L),
            GestureEvent.CanvasUp(e2, 500L),
        )
        assertTrue(state.arrowSet.isEmpty)
        assertNull(state.lastCommittedArrow)
        assertTrue(state.isDrawLocked)
    }

    // ---- Method 2: double tap and drag (inside Draw Mode) --------------------------------

    @Test
    fun doubleTapThenDragDrawsAnArrow() {
        val methods = DrawMethods(doubleTapDrag = true, longPressDrag = false)
        var state = step(drawMode(methods), GestureEvent.CanvasDown(e2, 1_000L), GestureEvent.CanvasUp(e2, 1_060L))
        assertTrue(state.arrowSet.isEmpty)

        state = step(state, GestureEvent.CanvasDown(e2, 1_200L))
        assertTrue("Second tap starts the arrow", state.phase is GesturePhase.Drawing)

        state = step(state, GestureEvent.CanvasMove(e4, 1_260L), GestureEvent.CanvasUp(e4, 1_320L))
        assertEquals(listOf(Arrow(e2, e4)), state.arrowSet.arrows)
    }

    @Test
    fun slowSecondTapOrDifferentSquareDoesNotStartAnArrow() {
        val methods = DrawMethods(doubleTapDrag = true, longPressDrag = false)
        val firstTap = step(drawMode(methods), GestureEvent.CanvasDown(e2, 0L), GestureEvent.CanvasUp(e2, 50L))

        val tooSlow = step(firstTap, GestureEvent.CanvasDown(e2, 50L + GestureStateMachine.DOUBLE_TAP_WINDOW_MS + 1))
        assertTrue(tooSlow.phase is GesturePhase.Pressing)

        val otherSquare = step(firstTap, GestureEvent.CanvasDown(d2, 100L))
        assertTrue(otherSquare.phase is GesturePhase.Pressing)
    }

    @Test
    fun aPlainDragDoesNothingWhileABoardGestureIsRequired() {
        val methods = DrawMethods(doubleTapDrag = true, longPressDrag = false)
        val state = step(
            drawMode(methods),
            GestureEvent.CanvasDown(e2, 0L),
            GestureEvent.CanvasMove(e4, 40L),
            GestureEvent.CanvasUp(e4, 80L),
        )
        assertTrue(state.arrowSet.isEmpty)
    }

    // ---- Both on, both off ---------------------------------------------------------------

    @Test
    fun bothBoardGesturesOnAcceptEither() {
        val methods = DrawMethods(doubleTapDrag = true, longPressDrag = true, holdDelayMs = 300L)
        var state = step(
            drawMode(methods),
            GestureEvent.CanvasDown(e2, 0L),
            GestureEvent.HoldElapsed(300L),
            GestureEvent.CanvasMove(e4, 350L),
            GestureEvent.CanvasUp(e4, 400L),
        )
        assertEquals(1, state.arrowSet.arrows.size)

        state = step(
            state,
            GestureEvent.CanvasDown(d2, 1_000L),
            GestureEvent.CanvasUp(d2, 1_050L),
            GestureEvent.CanvasDown(d2, 1_150L),
            GestureEvent.CanvasMove(Square(3, 3), 1_200L),
            GestureEvent.CanvasUp(Square(3, 3), 1_250L),
        )
        assertEquals(2, state.arrowSet.arrows.size)
    }

    @Test
    fun bothBoardGesturesOffMeansPlainDragDrawsInDrawMode() {
        val methods = DrawMethods(doubleTapDrag = false, longPressDrag = false)
        assertTrue(methods.plainDragInLock)
        val state = step(
            drawMode(methods),
            GestureEvent.CanvasDown(e2, 0L),
            GestureEvent.CanvasMove(e4, 40L),
            GestureEvent.CanvasUp(e4, 80L),
        )
        assertEquals(listOf(Arrow(e2, e4)), state.arrowSet.arrows)
    }

    // ---- Never block the board -----------------------------------------------------------

    @Test
    fun drawModeSwitchesItselfOffAfterTwelveIdleSeconds() {
        var state = drawMode(DrawMethods())
        state = step(state, GestureEvent.WatchdogTick(GestureStateMachine.LOCK_IDLE_TIMEOUT_MS - 1))
        assertTrue(state.canvasTouchable)
        state = step(state, GestureEvent.WatchdogTick(GestureStateMachine.LOCK_IDLE_TIMEOUT_MS))
        assertFalse(state.canvasTouchable)
    }

    @Test
    fun activityInDrawModeRestartsTheIdleClock() {
        val methods = DrawMethods(doubleTapDrag = false, longPressDrag = false)
        var state = drawMode(methods)
        state = step(state, GestureEvent.CanvasDown(e2, 10_000L), GestureEvent.CanvasUp(e4, 10_100L))
        state = step(state, GestureEvent.WatchdogTick(12_500L))
        assertTrue("Clock restarts after the arrow", state.canvasTouchable)
    }

    @Test
    fun tappingThePillAgainLeavesDrawModeFromAnyPhase() {
        val methods = DrawMethods(doubleTapDrag = false, longPressDrag = true)
        val pressing = step(drawMode(methods), GestureEvent.CanvasDown(e2, 0L))
        assertTrue(pressing.phase is GesturePhase.Pressing)
        val off = step(pressing, GestureEvent.ToggleDrawLock(10L))
        assertFalse(off.canvasTouchable)
    }

    @Test
    fun changingMethodsLiveKeepsArrowsAndPhase() {
        var state = drawMode(DrawMethods())
        state = step(state, GestureEvent.SetMethods(DrawMethods(doubleTapDrag = false, longPressDrag = false)))
        assertTrue(state.isDrawLocked)
        assertTrue(state.methods.plainDragInLock)
    }

    @Test
    fun pillHintTellsTheUserHowToStartAnArrow() {
        assertEquals("HOLD / 2-TAP", DrawMethods().lockHint)
        assertEquals("HOLD+DRAG", DrawMethods(doubleTapDrag = false).lockHint)
        assertEquals("2-TAP+DRAG", DrawMethods(longPressDrag = false).lockHint)
        assertEquals("DRAG", DrawMethods(doubleTapDrag = false, longPressDrag = false).lockHint)
    }
}
