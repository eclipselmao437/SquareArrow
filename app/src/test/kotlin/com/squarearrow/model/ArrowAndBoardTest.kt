package com.squarearrow.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ArrowAndBoardTest {

    @Test
    fun allSquarePairsAndEveryKnightMoveAreClassifiedAccurately() {
        val squares = Square.allSquares()
        assertEquals(64, squares.size)

        var distinctPairs = 0
        var knightMoves = 0

        for (from in squares) {
            for (to in squares) {
                if (from == to) continue
                distinctPairs++
                val arrow = Arrow(from, to)
                val df = abs(to.file - from.file)
                val dr = abs(to.rank - from.rank)
                val expectedKnight = (df == 1 && dr == 2) || (df == 2 && dr == 1)

                assertEquals(expectedKnight, arrow.isKnightMove)
                if (expectedKnight) {
                    knightMoves++
                    val elbow = arrow.knightElbowSquare()
                    assertNotNull(elbow)
                    assertTrue(elbow != from && elbow != to)
                } else {
                    assertNull(arrow.knightElbowSquare())
                }
            }
        }

        assertEquals(64 * 63, distinctPairs)
        // Standard 8x8 chessboard has exactly 336 directed knight moves.
        assertEquals(336, knightMoves)
    }

    @Test
    fun redrawingSameArrowDeletesItAndSameSquareIsIgnored() {
        val e2 = Square(4, 1)
        val e4 = Square(4, 3)
        val g1 = Square(6, 0)
        val f3 = Square(5, 2)

        var set = ArrowSet()
        set = set.toggle(e2, e2)
        assertTrue(set.isEmpty)

        set = set.toggle(e2, e4)
        assertEquals(listOf(Arrow(e2, e4)), set.arrows)

        set = set.toggle(g1, f3)
        assertEquals(2, set.arrows.size)

        // Redrawing e2 -> e4 deletes only e2 -> e4.
        set = set.toggle(e2, e4)
        assertEquals(listOf(Arrow(g1, f3)), set.arrows)
        assertFalse(Arrow(e2, e4) in set.arrows)
    }

    @Test
    fun boardGeometryMapsAll64SquaresRoundTrip() {
        val geometry = BoardGeometry(left = 0f, top = 200f, size = 800f)
        for (square in Square.allSquares()) {
            val (cx, cy) = geometry.squareCenterLocal(square)
            assertEquals(square, geometry.localPointToSquare(cx, cy))
        }
        assertNull(geometry.localPointToSquare(-1f, 50f))
        assertNull(geometry.localPointToSquare(800f, 50f))
    }
}
