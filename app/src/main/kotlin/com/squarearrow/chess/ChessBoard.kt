package com.squarearrow.chess

import com.squarearrow.model.Square
import kotlin.math.abs

/**
 * Complete, 100% pure-Kotlin FIDE-rules chess board with full undo/takeback history.
 * Coordinate convention: file 0..7 = a..h, rank 0..7 = 8..1 (rank 0 is Black's back rank).
 */
class ChessBoard {

    private data class Snapshot(
        val board: Array<ChessPiece?>,
        val turn: PieceColor,
        val castleWK: Boolean,
        val castleWQ: Boolean,
        val castleBK: Boolean,
        val castleBQ: Boolean,
        val enPassant: Square?,
        val halfMoveClock: Int,
        val lastMove: ChessMove?,
        val lastSan: String?,
    )

    private val squares = arrayOfNulls<ChessPiece>(64)
    private val history = ArrayDeque<Snapshot>()

    var turn: PieceColor = PieceColor.WHITE
        private set
    var castleWK: Boolean = true
        private set
    var castleWQ: Boolean = true
        private set
    var castleBK: Boolean = true
        private set
    var castleBQ: Boolean = true
        private set
    var enPassantTarget: Square? = null
        private set
    var halfMoveClock: Int = 0
        private set
    var lastMove: ChessMove? = null
        private set
    var lastMoveSan: String? = null
        private set

    init {
        reset()
    }

    fun reset() {
        squares.fill(null)
        history.clear()
        val backRank = arrayOf(
            PieceType.ROOK,
            PieceType.KNIGHT,
            PieceType.BISHOP,
            PieceType.QUEEN,
            PieceType.KING,
            PieceType.BISHOP,
            PieceType.KNIGHT,
            PieceType.ROOK,
        )
        for (f in 0..7) {
            setPiece(Square(f, 0), ChessPiece(PieceColor.BLACK, backRank[f]))
            setPiece(Square(f, 1), ChessPiece(PieceColor.BLACK, PieceType.PAWN))
            setPiece(Square(f, 6), ChessPiece(PieceColor.WHITE, PieceType.PAWN))
            setPiece(Square(f, 7), ChessPiece(PieceColor.WHITE, backRank[f]))
        }
        turn = PieceColor.WHITE
        castleWK = true
        castleWQ = true
        castleBK = true
        castleBQ = true
        enPassantTarget = null
        halfMoveClock = 0
        lastMove = null
        lastMoveSan = null
    }

    fun copy(): ChessBoard {
        val clone = ChessBoard()
        squares.copyInto(clone.squares)
        clone.turn = turn
        clone.castleWK = castleWK
        clone.castleWQ = castleWQ
        clone.castleBK = castleBK
        clone.castleBQ = castleBQ
        clone.enPassantTarget = enPassantTarget
        clone.halfMoveClock = halfMoveClock
        clone.lastMove = lastMove
        clone.lastMoveSan = lastMoveSan
        return clone
    }

    fun pieceAt(square: Square): ChessPiece? = squares[square.rank * 8 + square.file]

    fun setPiece(square: Square, piece: ChessPiece?) {
        squares[square.rank * 8 + square.file] = piece
    }

    fun canUndo(): Boolean = history.isNotEmpty()

    fun moveCount(): Int = history.size

    fun undoMove(): Boolean {
        val snap = history.removeLastOrNull() ?: return false
        snap.board.copyInto(squares)
        turn = snap.turn
        castleWK = snap.castleWK
        castleWQ = snap.castleWQ
        castleBK = snap.castleBK
        castleBQ = snap.castleBQ
        enPassantTarget = snap.enPassant
        halfMoveClock = snap.halfMoveClock
        lastMove = snap.lastMove
        lastMoveSan = snap.lastSan
        return true
    }

    fun makeMove(move: ChessMove, recordHistory: Boolean = true): String {
        val san = if (recordHistory) formatSan(move) else move.uci()
        if (recordHistory) {
            history.addLast(
                Snapshot(
                    board = squares.copyOf(),
                    turn = turn,
                    castleWK = castleWK,
                    castleWQ = castleWQ,
                    castleBK = castleBK,
                    castleBQ = castleBQ,
                    enPassant = enPassantTarget,
                    halfMoveClock = halfMoveClock,
                    lastMove = lastMove,
                    lastSan = lastMoveSan,
                ),
            )
        }
        applyMoveUnchecked(move)
        lastMove = move
        lastMoveSan = san
        return san
    }

    fun legalMoves(forColor: PieceColor = turn): List<ChessMove> {
        val pseudo = mutableListOf<ChessMove>()
        for (rank in 0..7) {
            for (file in 0..7) {
                val sq = Square(file, rank)
                val piece = pieceAt(sq) ?: continue
                if (piece.color != forColor) continue
                generatePieceMoves(sq, piece, pseudo)
            }
        }
        return pseudo.filter { move ->
            val test = copy()
            test.applyMoveUnchecked(move)
            !test.isKingInCheck(forColor)
        }
    }

    fun legalMovesFrom(from: Square): List<ChessMove> =
        legalMoves(turn).filter { it.from == from }

    fun isKingInCheck(color: PieceColor): Boolean {
        val kingSq = findKing(color) ?: return false
        return isSquareAttackedBy(kingSq, color.opposite())
    }

    fun findKing(color: PieceColor): Square? {
        for (r in 0..7) {
            for (f in 0..7) {
                val p = squares[r * 8 + f]
                if (p != null && p.color == color && p.type == PieceType.KING) {
                    return Square(f, r)
                }
            }
        }
        return null
    }

    fun status(): GameStatus {
        val moves = legalMoves(turn)
        val inCheck = isKingInCheck(turn)
        return when {
            moves.isEmpty() && inCheck -> if (turn == PieceColor.WHITE) {
                GameStatus.CHECKMATE_BLACK_WINS
            } else {
                GameStatus.CHECKMATE_WHITE_WINS
            }
            moves.isEmpty() -> GameStatus.STALEMATE
            halfMoveClock >= 100 -> GameStatus.DRAW_FIFTY_MOVE
            hasInsufficientMaterial() -> GameStatus.DRAW_INSUFFICIENT_MATERIAL
            inCheck -> GameStatus.CHECK
            else -> GameStatus.IN_PROGRESS
        }
    }

    fun isSquareAttackedBy(target: Square, attacker: PieceColor): Boolean {
        val pawnSourceRank = if (attacker == PieceColor.WHITE) target.rank + 1 else target.rank - 1
        for (df in intArrayOf(-1, 1)) {
            val sq = Square.fromOrNull(target.file + df, pawnSourceRank)
            val p = sq?.let { pieceAt(it) }
            if (p != null && p.color == attacker && p.type == PieceType.PAWN) return true
        }
        for (d in KNIGHT_DELTAS) {
            val sq = Square.fromOrNull(target.file + d[0], target.rank + d[1])
            val p = sq?.let { pieceAt(it) }
            if (p != null && p.color == attacker && p.type == PieceType.KNIGHT) return true
        }
        for (d in KING_DELTAS) {
            val sq = Square.fromOrNull(target.file + d[0], target.rank + d[1])
            val p = sq?.let { pieceAt(it) }
            if (p != null && p.color == attacker && p.type == PieceType.KING) return true
        }
        return isAttackedAlongRays(target, attacker, ORTHO_DIRS, PieceType.ROOK) ||
            isAttackedAlongRays(target, attacker, DIAG_DIRS, PieceType.BISHOP)
    }

    private fun isAttackedAlongRays(
        target: Square,
        attacker: PieceColor,
        dirs: Array<IntArray>,
        primaryType: PieceType,
    ): Boolean {
        for (d in dirs) {
            var f = target.file + d[0]
            var r = target.rank + d[1]
            while (f in 0..7 && r in 0..7) {
                val p = squares[r * 8 + f]
                if (p != null) {
                    if (p.color == attacker && (p.type == primaryType || p.type == PieceType.QUEEN)) {
                        return true
                    }
                    break
                }
                f += d[0]
                r += d[1]
            }
        }
        return false
    }

    private fun applyMoveUnchecked(move: ChessMove) {
        val moving = pieceAt(move.from) ?: return
        val captured = pieceAt(move.to)

        setPiece(move.from, null)
        val placed = if (move.promotion != null) ChessPiece(moving.color, move.promotion) else moving
        setPiece(move.to, placed)

        if (move.isEnPassant) {
            setPiece(Square(move.to.file, move.from.rank), null)
        }
        if (move.isCastleKingSide) {
            val r = move.from.rank
            setPiece(Square(5, r), pieceAt(Square(7, r)))
            setPiece(Square(7, r), null)
        } else if (move.isCastleQueenSide) {
            val r = move.from.rank
            setPiece(Square(3, r), pieceAt(Square(0, r)))
            setPiece(Square(0, r), null)
        }

        updateCastlingRights(move, moving)
        enPassantTarget = if (moving.type == PieceType.PAWN && abs(move.to.rank - move.from.rank) == 2) {
            Square(move.from.file, (move.from.rank + move.to.rank) / 2)
        } else {
            null
        }
        halfMoveClock = if (moving.type == PieceType.PAWN || captured != null || move.isEnPassant) {
            0
        } else {
            halfMoveClock + 1
        }
        turn = turn.opposite()
    }

    private fun updateCastlingRights(move: ChessMove, moving: ChessPiece) {
        if (moving.type == PieceType.KING) {
            if (moving.color == PieceColor.WHITE) {
                castleWK = false
                castleWQ = false
            } else {
                castleBK = false
                castleBQ = false
            }
        }
        if (move.from == Square(0, 7) || move.to == Square(0, 7)) castleWQ = false
        if (move.from == Square(7, 7) || move.to == Square(7, 7)) castleWK = false
        if (move.from == Square(0, 0) || move.to == Square(0, 0)) castleBQ = false
        if (move.from == Square(7, 0) || move.to == Square(7, 0)) castleBK = false
    }

    private fun generatePieceMoves(from: Square, piece: ChessPiece, out: MutableList<ChessMove>) {
        when (piece.type) {
            PieceType.PAWN -> generatePawnMoves(from, piece.color, out)
            PieceType.KNIGHT -> generateStepMoves(from, piece.color, KNIGHT_DELTAS, out)
            PieceType.BISHOP -> generateRayMoves(from, piece.color, DIAG_DIRS, out)
            PieceType.ROOK -> generateRayMoves(from, piece.color, ORTHO_DIRS, out)
            PieceType.QUEEN -> {
                generateRayMoves(from, piece.color, ORTHO_DIRS, out)
                generateRayMoves(from, piece.color, DIAG_DIRS, out)
            }
            PieceType.KING -> {
                generateStepMoves(from, piece.color, KING_DELTAS, out)
                generateCastleMoves(from, piece.color, out)
            }
        }
    }

    private fun generatePawnMoves(from: Square, color: PieceColor, out: MutableList<ChessMove>) {
        val dir = if (color == PieceColor.WHITE) -1 else 1
        val startRank = if (color == PieceColor.WHITE) 6 else 1
        val promoRank = if (color == PieceColor.WHITE) 0 else 7

        val oneStep = Square.fromOrNull(from.file, from.rank + dir)
        if (oneStep != null && pieceAt(oneStep) == null) {
            addPawnMove(from, oneStep, promoRank, out)
            if (from.rank == startRank) {
                val twoStep = Square.fromOrNull(from.file, from.rank + 2 * dir)
                if (twoStep != null && pieceAt(twoStep) == null) {
                    out.add(ChessMove(from, twoStep))
                }
            }
        }
        for (df in intArrayOf(-1, 1)) {
            val diag = Square.fromOrNull(from.file + df, from.rank + dir) ?: continue
            val target = pieceAt(diag)
            if (target != null && target.color != color) {
                addPawnMove(from, diag, promoRank, out)
            } else if (diag == enPassantTarget) {
                out.add(ChessMove(from, diag, isEnPassant = true))
            }
        }
    }

    private fun addPawnMove(from: Square, to: Square, promoRank: Int, out: MutableList<ChessMove>) {
        if (to.rank == promoRank) {
            out.add(ChessMove(from, to, promotion = PieceType.QUEEN))
            out.add(ChessMove(from, to, promotion = PieceType.KNIGHT))
        } else {
            out.add(ChessMove(from, to))
        }
    }

    private fun generateStepMoves(
        from: Square,
        color: PieceColor,
        deltas: Array<IntArray>,
        out: MutableList<ChessMove>,
    ) {
        for (d in deltas) {
            val to = Square.fromOrNull(from.file + d[0], from.rank + d[1]) ?: continue
            val occupant = pieceAt(to)
            if (occupant == null || occupant.color != color) {
                out.add(ChessMove(from, to))
            }
        }
    }

    private fun generateRayMoves(
        from: Square,
        color: PieceColor,
        dirs: Array<IntArray>,
        out: MutableList<ChessMove>,
    ) {
        for (d in dirs) {
            var f = from.file + d[0]
            var r = from.rank + d[1]
            while (f in 0..7 && r in 0..7) {
                val to = Square(f, r)
                val occupant = pieceAt(to)
                if (occupant == null) {
                    out.add(ChessMove(from, to))
                } else {
                    if (occupant.color != color) out.add(ChessMove(from, to))
                    break
                }
                f += d[0]
                r += d[1]
            }
        }
    }

    private fun generateCastleMoves(from: Square, color: PieceColor, out: MutableList<ChessMove>) {
        val rank = if (color == PieceColor.WHITE) 7 else 0
        if (from != Square(4, rank) || isKingInCheck(color)) return
        val opp = color.opposite()
        val canK = if (color == PieceColor.WHITE) castleWK else castleBK
        val canQ = if (color == PieceColor.WHITE) castleWQ else castleBQ

        if (canK &&
            pieceAt(Square(5, rank)) == null &&
            pieceAt(Square(6, rank)) == null &&
            !isSquareAttackedBy(Square(5, rank), opp) &&
            !isSquareAttackedBy(Square(6, rank), opp)
        ) {
            out.add(ChessMove(from, Square(6, rank), isCastleKingSide = true))
        }
        if (canQ &&
            pieceAt(Square(1, rank)) == null &&
            pieceAt(Square(2, rank)) == null &&
            pieceAt(Square(3, rank)) == null &&
            !isSquareAttackedBy(Square(3, rank), opp) &&
            !isSquareAttackedBy(Square(2, rank), opp)
        ) {
            out.add(ChessMove(from, Square(2, rank), isCastleQueenSide = true))
        }
    }

    private fun hasInsufficientMaterial(): Boolean {
        val minors = mutableListOf<PieceType>()
        for (p in squares) {
            if (p == null || p.type == PieceType.KING) continue
            if (p.type == PieceType.PAWN || p.type == PieceType.ROOK || p.type == PieceType.QUEEN) {
                return false
            }
            minors.add(p.type)
        }
        return minors.size <= 1
    }

    private fun formatSan(move: ChessMove): String {
        val piece = pieceAt(move.from) ?: return move.uci()
        val base = when {
            move.isCastleKingSide -> "O-O"
            move.isCastleQueenSide -> "O-O-O"
            else -> {
                val isCapture = pieceAt(move.to) != null || move.isEnPassant
                val prefix = if (piece.type == PieceType.PAWN && isCapture) {
                    ('a' + move.from.file).toString()
                } else {
                    piece.type.sanLetter
                }
                val captureMark = if (isCapture) "x" else ""
                val promoMark = move.promotion?.let { "=${it.sanLetter}" }.orEmpty()
                "$prefix$captureMark${move.to.toAlgebraic()}$promoMark"
            }
        }
        val after = copy().apply { applyMoveUnchecked(move) }
        val suffix = when (after.status()) {
            GameStatus.CHECKMATE_WHITE_WINS, GameStatus.CHECKMATE_BLACK_WINS -> "#"
            GameStatus.CHECK -> "+"
            else -> ""
        }
        return "$base$suffix"
    }

    companion object {
        private val KNIGHT_DELTAS = arrayOf(
            intArrayOf(-2, -1),
            intArrayOf(-2, 1),
            intArrayOf(-1, -2),
            intArrayOf(-1, 2),
            intArrayOf(1, -2),
            intArrayOf(1, 2),
            intArrayOf(2, -1),
            intArrayOf(2, 1),
        )
        private val KING_DELTAS = arrayOf(
            intArrayOf(-1, -1),
            intArrayOf(0, -1),
            intArrayOf(1, -1),
            intArrayOf(-1, 0),
            intArrayOf(1, 0),
            intArrayOf(-1, 1),
            intArrayOf(0, 1),
            intArrayOf(1, 1),
        )
        private val ORTHO_DIRS = arrayOf(
            intArrayOf(0, -1),
            intArrayOf(0, 1),
            intArrayOf(-1, 0),
            intArrayOf(1, 0),
        )
        private val DIAG_DIRS = arrayOf(
            intArrayOf(-1, -1),
            intArrayOf(1, -1),
            intArrayOf(-1, 1),
            intArrayOf(1, 1),
        )
    }
}
