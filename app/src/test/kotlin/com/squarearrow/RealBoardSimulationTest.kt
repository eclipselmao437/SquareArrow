package com.squarearrow

import com.squarearrow.model.Arrow
import com.squarearrow.model.BoardGeometry
import com.squarearrow.model.Square
import com.squarearrow.overlay.DrawMethods
import com.squarearrow.overlay.GestureEvent
import com.squarearrow.overlay.GestureState
import com.squarearrow.overlay.GestureStateMachine
import com.squarearrow.settings.AppSettings
import com.squarearrow.settings.BoardThemePreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Simulates real Samsung Galaxy A21s (720x1600) Chess.com portrait board coordinates,
 * Draw Lock arrow drawing, L-shaped knight arrows, and BoardThemePreset settings.
 */
class RealBoardSimulationTest {

    // Portrait Chess.com board on 720x1600 display: full width (left=0, size=720), vertically centered around y=440
    private val galaxyA21sBoard = BoardGeometry(left = 0f, top = 440f, size = 720f)

    @Test
    fun `galaxy A21s full-width portrait board maps corners and center accurately`() {
        assertEquals(90f, galaxyA21sBoard.cellSize, 0.01f)
        assertEquals(Square(0, 7), galaxyA21sBoard.localPointToSquare(45f, 45f)) // a8
        assertEquals(Square(7, 0), galaxyA21sBoard.localPointToSquare(675f, 675f)) // h1
        assertEquals(Square(4, 1), galaxyA21sBoard.localPointToSquare(405f, 585f)) // e2
        assertEquals(Square(4, 3), galaxyA21sBoard.localPointToSquare(405f, 405f)) // e4
    }

    @Test
    fun `draw lock enables multi-arrow session including L-shaped knight arrow over real board`() {
        // Plain drag in Draw Mode: both board gestures switched off.
        var state = GestureState(
            touchToClearEnabled = true,
            methods = DrawMethods(doubleTapDrag = false, longPressDrag = false),
        )
        assertFalse(state.canvasTouchable)

        // Quick-tap floating pill -> enters Draw Lock
        state = GestureStateMachine.reduce(state, GestureEvent.ToggleDrawLock(100L))
        assertTrue(state.isDrawLocked)
        assertTrue(state.canvasTouchable)

        // Draw straight arrow e2 -> e4
        val e2 = galaxyA21sBoard.localPointToSquare(405f, 585f)
        val e4 = galaxyA21sBoard.localPointToSquare(405f, 405f)
        state = GestureStateMachine.reduce(state, GestureEvent.CanvasDown(e2, 200L))
        state = GestureStateMachine.reduce(state, GestureEvent.CanvasMove(e4, 250L))
        state = GestureStateMachine.reduce(state, GestureEvent.CanvasUp(e4, 300L))
        assertEquals(1, state.arrowSet.arrows.size)
        assertEquals(Arrow(Square(4, 1), Square(4, 3)), state.arrowSet.arrows.first())

        // Draw knight arrow g1 -> f3 (long leg first elbow = g3)
        val g1 = galaxyA21sBoard.localPointToSquare(585f, 675f)
        val f3 = galaxyA21sBoard.localPointToSquare(495f, 495f)
        state = GestureStateMachine.reduce(state, GestureEvent.CanvasDown(g1, 400L))
        state = GestureStateMachine.reduce(state, GestureEvent.CanvasMove(f3, 450L))
        state = GestureStateMachine.reduce(state, GestureEvent.CanvasUp(f3, 500L))
        assertEquals(2, state.arrowSet.arrows.size)
        val knightArrow = state.arrowSet.arrows[1]
        assertTrue(knightArrow.isKnightMove)
        assertEquals(Square(6, 2), knightArrow.knightElbowSquare())

        // Quick-tap pill again -> exits Draw Lock back to pass-through while keeping arrows visible
        state = GestureStateMachine.reduce(state, GestureEvent.ToggleDrawLock(600L))
        assertFalse(state.isDrawLocked)
        assertFalse(state.canvasTouchable)
        assertEquals(2, state.arrowSet.arrows.size)
    }

    @Test
    fun `board themes and hold activation bounds resolve cleanly`() {
        for (preset in BoardThemePreset.entries) {
            assertEquals(preset, BoardThemePreset.fromKey(preset.key))
        }
        assertEquals(BoardThemePreset.EMERALD, BoardThemePreset.fromKey("unknown_theme"))
        assertEquals(50, AppSettings.MIN_LONG_PRESS_MS)
        assertEquals(5000, AppSettings.MAX_LONG_PRESS_MS)
        assertNotNull(Square.fromOrNull(4, 3))
    }
}
