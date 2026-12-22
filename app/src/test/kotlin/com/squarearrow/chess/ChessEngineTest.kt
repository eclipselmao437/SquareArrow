package com.squarearrow.chess

import com.squarearrow.model.Square
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChessEngineTest {

    @Test
    fun startingPositionHas20LegalMoves() {
        val board = ChessBoard()
        assertEquals(20, board.legalMoves().size)
        assertEquals(GameStatus.IN_PROGRESS, board.status())
    }

    @Test
    fun foolsMateIsDetectedAsCheckmate() {
        val board = ChessBoard()
        // 1. f3 e5 2. g4 Qh4#
        board.makeMove(ChessMove(Square(5, 6), Square(5, 5)))
        board.makeMove(ChessMove(Square(4, 1), Square(4, 3)))
        board.makeMove(ChessMove(Square(6, 6), Square(6, 4)))
        val san = board.makeMove(ChessMove(Square(3, 0), Square(7, 4)))

        assertTrue(san.endsWith("#"))
        assertEquals(GameStatus.CHECKMATE_BLACK_WINS, board.status())
        assertTrue(board.legalMoves().isEmpty())
    }

    @Test
    fun takebackRestoresExactPreviousBoardState() {
        val board = ChessBoard()
        val e2e4 = ChessMove(Square(4, 6), Square(4, 4))
        board.makeMove(e2e4)
        assertEquals(PieceColor.BLACK, board.turn)
        assertNotNull(board.pieceAt(Square(4, 4)))

        assertTrue(board.undoMove())
        assertEquals(PieceColor.WHITE, board.turn)
        assertEquals(PieceType.PAWN, board.pieceAt(Square(4, 6))?.type)
        assertFalse(board.canUndo())
    }

    @Test
    fun engineCapturesUndefendedQueenAndExplainsMove() {
        val board = ChessBoard()
        // Clear board to White King e1, White Rook e2, Black King a8, undefended Black Queen e7
        for (r in 0..7) {
            for (f in 0..7) {
                board.setPiece(Square(f, r), null)
            }
        }
        board.setPiece(Square(4, 7), ChessPiece(PieceColor.WHITE, PieceType.KING))
        board.setPiece(Square(4, 6), ChessPiece(PieceColor.WHITE, PieceType.ROOK))
        board.setPiece(Square(0, 0), ChessPiece(PieceColor.BLACK, PieceType.KING))
        board.setPiece(Square(4, 1), ChessPiece(PieceColor.BLACK, PieceType.QUEEN))

        val best = ChessEngine.findBestMove(board, AiDifficulty.CLUB)
        assertNotNull(best.move)
        assertEquals(Square(4, 6), best.move?.from)
        assertEquals(Square(4, 1), best.move?.to)
        assertTrue(best.explanation.contains("Queen", ignoreCase = true))
    }

    @Test
    fun zeroTimeBudgetStillReturnsALegalMove() {
        val board = ChessBoard()
        val best = ChessEngine.findBestMove(board, AiDifficulty.MASTER, timeLimitMs = 0L)
        val move = best.move
        assertNotNull(move)
        assertTrue(board.legalMoves().any { it.from == move?.from && it.to == move?.to })
    }

    @Test
    fun searchFindsMateInOneAtEveryDifficulty() {
        for (difficulty in AiDifficulty.entries) {
            val board = ChessBoard()
            // 1. f3 e5 2. g4 -> Black to play Qh4#
            board.makeMove(ChessMove(Square(5, 6), Square(5, 5)))
            board.makeMove(ChessMove(Square(4, 1), Square(4, 3)))
            board.makeMove(ChessMove(Square(6, 6), Square(6, 4)))
            val best = ChessEngine.findBestMove(board, difficulty)
            assertEquals("Qh4# expected at ${difficulty.label}", Square(7, 4), best.move?.to)
        }
    }
}
