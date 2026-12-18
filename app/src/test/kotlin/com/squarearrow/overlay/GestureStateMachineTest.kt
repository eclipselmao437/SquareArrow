package com.squarearrow.overlay

import com.squarearrow.model.Arrow
import com.squarearrow.model.Square
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureStateMachineTest {

    private val e2 = Square(4, 1)
    private val e4 = Square(4, 3)
    private val d2 = Square(3, 1)
    private val d4 = Square(3, 3)

    @Test
    fun tapOnPillDoesNothingAndReturnsToPassThrough() {
        var state = GestureState()
        state = GestureStateMachine.reduce(state, GestureEvent.PillDown(100L))
        assertTrue(state.canvasTouchable)

        state = GestureStateMachine.reduce(state, GestureEvent.PillUp(180L))
        assertFalse(state.canvasTouchable)
        assertTrue(state.arrowSet.isEmpty)
    }

    @Test
    fun outsideTouchClearsWhileIdleButIsIgnoredWhileHoldingOrDrawing() {
        var state = GestureState()
        // Draw one arrow first
        state = GestureStateMachine.reduce(state, GestureEvent.PillDown(0L))
        state = GestureStateMachine.reduce(state, GestureEvent.CanvasDown(e2, 50L))
        state = GestureStateMachine.reduce(state, GestureEvent.CanvasUp(e4, 150L))
        state = GestureStateMachine.reduce(state, GestureEvent.PillUp(200L))
        assertEquals(1, state.arrowSet.arrows.size)

        // Hold pill: outside touch must be ignored
        state = GestureStateMachine.reduce(state, GestureEvent.PillDown(300L))
        state = GestureStateMachine.reduce(state, GestureEvent.OutsideTouch(310L))
        assertEquals(1, state.arrowSet.arrows.size)

        // Drawing: outside touch must be ignored
        state = GestureStateMachine.reduce(state, GestureEvent.CanvasDown(d2, 350L))
        state = GestureStateMachine.reduce(state, GestureEvent.OutsideTouch(360L))
        assertEquals(1, state.arrowSet.arrows.size)
        state = GestureStateMachine.reduce(state, GestureEvent.CanvasUp(d4, 400L))
        state = GestureStateMachine.reduce(state, GestureEvent.PillUp(450L))
        assertEquals(2, state.arrowSet.arrows.size)

        // Idle + touchToClear disabled: outside touch does not clear
        state = GestureStateMachine.reduce(state, GestureEvent.SetTouchToClear(false))
        state = GestureStateMachine.reduce(state, GestureEvent.OutsideTouch(500L))
        assertEquals(2, state.arrowSet.arrows.size)

        // Idle + touchToClear enabled: outside touch clears all arrows
        state = GestureStateMachine.reduce(state, GestureEvent.SetTouchToClear(true))
        state = GestureStateMachine.reduce(state, GestureEvent.OutsideTouch(600L))
        assertTrue(state.arrowSet.isEmpty)
    }

    @Test
    fun holdPastEightSecondsNeverCancelsWhileFingerIsDown() {
        var state = GestureState()
        state = GestureStateMachine.reduce(state, GestureEvent.PillDown(0L))
        // Advance 20 seconds while holding pill
        state = GestureStateMachine.reduce(state, GestureEvent.WatchdogTick(10_000L))
        state = GestureStateMachine.reduce(state, GestureEvent.WatchdogTick(20_000L))
        assertTrue(state.canvasTouchable)

        // Start drawing and hold for another 15 seconds
        state = GestureStateMachine.reduce(state, GestureEvent.CanvasDown(e2, 20_100L))
        state = GestureStateMachine.reduce(state, GestureEvent.WatchdogTick(35_100L))
        assertTrue(state.canvasTouchable)
        assertTrue(state.phase is GesturePhase.Drawing)

        // Completing the arrow still works cleanly
        state = GestureStateMachine.reduce(state, GestureEvent.CanvasUp(e4, 35_200L))
        assertEquals(listOf(Arrow(e2, e4)), state.arrowSet.arrows)
    }

    @Test
    fun pillLiftedBeforeDrawingFingerFinishesArrowThenPassesThrough() {
        var state = GestureState()
        state = GestureStateMachine.reduce(state, GestureEvent.PillDown(0L))
        state = GestureStateMachine.reduce(state, GestureEvent.CanvasDown(e2, 50L))
        state = GestureStateMachine.reduce(state, GestureEvent.CanvasMove(e4, 80L))

        // Lift pill first
        state = GestureStateMachine.reduce(state, GestureEvent.PillUp(100L))
        assertTrue(state.canvasTouchable)
        assertEquals(Arrow(e2, e4), state.previewArrow)

        // Finish drawing finger -> arrow commits and canvas immediately returns to pass-through
        state = GestureStateMachine.reduce(state, GestureEvent.CanvasUp(e4, 150L))
        assertFalse(state.canvasTouchable)
        assertNull(state.previewArrow)
        assertEquals(listOf(Arrow(e2, e4)), state.arrowSet.arrows)
    }

    @Test
    fun everyCancelPathReturnsToPassThroughAndRotationClearsArrows() {
        for (reason in CancelReason.entries) {
            var state = GestureState()
            state = GestureStateMachine.reduce(state, GestureEvent.PillDown(0L))
            state = GestureStateMachine.reduce(state, GestureEvent.CanvasDown(e2, 50L))
            state = GestureStateMachine.reduce(state, GestureEvent.CanvasUp(e4, 100L))
            // Start a second drag so canvas is active when cancelled
            state = GestureStateMachine.reduce(state, GestureEvent.CanvasDown(d2, 120L))
            assertTrue(state.canvasTouchable)

            state = GestureStateMachine.reduce(state, GestureEvent.Cancel(reason, 200L))
            assertFalse("Canvas must be pass-through after $reason", state.canvasTouchable)
            assertEquals(GesturePhase.Idle, state.phase)
            if (reason == CancelReason.ROTATION) {
                assertTrue("Rotation must clear arrows", state.arrowSet.isEmpty)
            } else {
                assertEquals(1, state.arrowSet.arrows.size)
            }
        }
    }
}
