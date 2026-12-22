package com.squarearrow.chess

import com.squarearrow.model.Square
import java.util.Locale
import kotlin.random.Random

/**
 * 100% original, pure-Kotlin chess engine (zero GPLv3 / copyleft restrictions).
 * Uses alpha-beta pruning, quiescence capture search, MVV-LVA move ordering,
 * and piece-square positional tables.
 */
object ChessEngine {

    private const val INF = 100_000
    private const val MATE_SCORE = 50_000
    private const val DEFAULT_TIME_LIMIT_MS = 1_500L
    private const val NANOS_PER_MS = 1_000_000L
    private const val CLOCK_CHECK_MASK = 0xFF

    private val PAWN_PST = intArrayOf(
        0, 0, 0, 0, 0, 0, 0, 0,
        50, 50, 50, 50, 50, 50, 50, 50,
        10, 10, 20, 30, 30, 20, 10, 10,
        5, 5, 10, 27, 27, 10, 5, 5,
        0, 0, 0, 24, 24, 0, 0, 0,
        5, -5, -10, 0, 0, -10, -5, 5,
        5, 10, 10, -20, -20, 10, 10, 5,
        0, 0, 0, 0, 0, 0, 0, 0,
    )

    private val KNIGHT_PST = intArrayOf(
        -50, -40, -30, -30, -30, -30, -40, -50,
        -40, -20, 0, 5, 5, 0, -20, -40,
        -30, 5, 12, 16, 16, 12, 5, -30,
        -30, 5, 16, 22, 22, 16, 5, -30,
        -30, 5, 16, 22, 22, 16, 5, -30,
        -30, 5, 12, 16, 16, 12, 5, -30,
        -40, -20, 0, 5, 5, 0, -20, -40,
        -50, -40, -30, -30, -30, -30, -40, -50,
    )

    private val BISHOP_PST = intArrayOf(
        -20, -10, -10, -10, -10, -10, -10, -20,
        -10, 5, 0, 0, 0, 0, 5, -10,
        -10, 10, 10, 10, 10, 10, 10, -10,
        -10, 0, 12, 14, 14, 12, 0, -10,
        -10, 5, 10, 14, 14, 10, 5, -10,
        -10, 10, 10, 10, 10, 10, 10, -10,
        -10, 5, 0, 0, 0, 0, 5, -10,
        -20, -10, -10, -10, -10, -10, -10, -20,
    )

    private val ROOK_PST = intArrayOf(
        0, 0, 0, 5, 5, 0, 0, 0,
        5, 10, 10, 10, 10, 10, 10, 5,
        -5, 0, 0, 0, 0, 0, 0, -5,
        -5, 0, 0, 0, 0, 0, 0, -5,
        -5, 0, 0, 0, 0, 0, 0, -5,
        -5, 0, 0, 0, 0, 0, 0, -5,
        -5, 0, 0, 0, 0, 0, 0, -5,
        0, 0, 5, 10, 10, 5, 0, 0,
    )

    private val QUEEN_PST = intArrayOf(
        -20, -10, -10, -5, -5, -10, -10, -20,
        -10, 0, 5, 0, 0, 0, 0, -10,
        -10, 5, 5, 5, 5, 5, 0, -10,
        0, 0, 5, 5, 5, 5, 0, -5,
        -5, 0, 5, 5, 5, 5, 0, -5,
        -10, 0, 5, 5, 5, 5, 0, -10,
        -10, 0, 0, 0, 0, 0, 0, -10,
        -20, -10, -10, -5, -5, -10, -10, -20,
    )

    private val KING_PST = intArrayOf(
        -30, -40, -40, -50, -50, -40, -40, -30,
        -30, -40, -40, -50, -50, -40, -40, -30,
        -30, -40, -40, -50, -50, -40, -40, -30,
        -30, -40, -40, -50, -50, -40, -40, -30,
        -20, -30, -30, -40, -40, -30, -30, -20,
        -10, -20, -20, -20, -20, -20, -20, -10,
        20, 20, 0, 0, 0, 0, 20, 20,
        20, 30, 10, 0, 0, 10, 30, 20,
    )

    /** Thrown inside the search when the time budget runs out; never escapes [findBestMove]. */
    private class SearchTimeout : RuntimeException() {
        override fun fillInStackTrace(): Throwable = this
    }

    private class Deadline(private val atNanos: Long) {
        private var counter = 0

        /** Checking the clock on every node is slow, so only look every few hundred nodes. */
        fun check() {
            counter++
            if ((counter and CLOCK_CHECK_MASK) == 0 && System.nanoTime() >= atNanos) throw SearchTimeout()
        }
    }

    private class RootResult(val move: ChessMove, val score: Int)

    /**
     * Searches depth 1, 2, 3 ... up to the difficulty's depth, but never longer than [timeLimitMs]
     * (a slow phone gets a slightly shallower answer instead of a frozen screen). Depth 1 always
     * finishes, so a move is always returned when one exists.
     */
    fun findBestMove(
        board: ChessBoard,
        difficulty: AiDifficulty = AiDifficulty.TACTICAL,
        timeLimitMs: Long = DEFAULT_TIME_LIMIT_MS,
    ): BestMoveResult {
        val rootMoves = orderMoves(board, board.legalMoves())
        if (rootMoves.isEmpty()) {
            return BestMoveResult(
                move = null,
                scoreCp = evaluateWhitePov(board),
                san = "",
                explanation = "No legal moves remaining.",
            )
        }

        val deadline = Deadline(System.nanoTime() + timeLimitMs * NANOS_PER_MS)
        var results = searchRoot(board, rootMoves, depth = 1, deadline = null)
        for (depth in 2..difficulty.depth) {
            // Best move first makes the next, deeper pass prune much more.
            val ordered = results.sortedByDescending { it.score }.map { it.move }
            results = try {
                searchRoot(board, ordered, depth, deadline)
            } catch (ignored: SearchTimeout) {
                break
            }
        }
        return pickMove(board, results, difficulty)
    }

    /** One search run; holds the optional time budget so the recursion needs no extra parameters. */
    private class Search(private val deadline: Deadline?) {
        fun negamax(board: ChessBoard, depth: Int, alpha: Int, beta: Int, ply: Int): Int {
            deadline?.check()
            val moves = board.legalMoves()
            if (moves.isEmpty()) {
                return if (board.isKingInCheck(board.turn)) -MATE_SCORE + ply else 0
            }
            if (depth <= 0) {
                return quiescence(board, alpha, beta, qDepth = 2)
            }

            var a = alpha
            var best = -INF
            for (move in orderMoves(board, moves)) {
                val child = board.copy()
                child.makeMove(move, recordHistory = false)
                val score = -negamax(child, depth - 1, -beta, -a, ply + 1)
                if (score > best) best = score
                if (score > a) a = score
                if (a >= beta) break
            }
            return best
        }
    }

    private fun searchRoot(
        board: ChessBoard,
        moves: List<ChessMove>,
        depth: Int,
        deadline: Deadline?,
    ): List<RootResult> {
        val search = Search(deadline)
        return moves.map { move ->
            val child = board.copy()
            child.makeMove(move, recordHistory = false)
            RootResult(move, -search.negamax(child, depth - 1, -INF, INF, ply = 1))
        }
    }

    private fun pickMove(board: ChessBoard, results: List<RootResult>, difficulty: AiDifficulty): BestMoveResult {
        var best = results.first()
        var bestScore = -INF
        for (result in results) {
            val jitter = if (difficulty.randomnessCp > 0) {
                Random.nextInt(-difficulty.randomnessCp, difficulty.randomnessCp + 1)
            } else {
                0
            }
            val score = result.score + jitter
            if (score > bestScore) {
                bestScore = score
                best = result
            }
        }
        val sideSign = if (board.turn == PieceColor.WHITE) 1 else -1
        val whitePovCp = bestScore * sideSign
        val san = board.copy().makeMove(best.move, recordHistory = true)
        val explanation = MoveExplainer.explain(board, best.move, san, whitePovCp)
        return BestMoveResult(best.move, whitePovCp, san, explanation)
    }

    fun evaluateWhitePov(board: ChessBoard): Int {
        var score = 0
        for (r in 0..7) {
            for (f in 0..7) {
                val piece = board.pieceAt(Square(f, r)) ?: continue
                val pstIdx = if (piece.color == PieceColor.WHITE) r * 8 + f else (7 - r) * 8 + f
                val positional = when (piece.type) {
                    PieceType.PAWN -> PAWN_PST[pstIdx]
                    PieceType.KNIGHT -> KNIGHT_PST[pstIdx]
                    PieceType.BISHOP -> BISHOP_PST[pstIdx]
                    PieceType.ROOK -> ROOK_PST[pstIdx]
                    PieceType.QUEEN -> QUEEN_PST[pstIdx]
                    PieceType.KING -> KING_PST[pstIdx]
                }
                val total = piece.type.valueCp + positional
                score += if (piece.color == PieceColor.WHITE) total else -total
            }
        }
        return score
    }

    private fun quiescence(board: ChessBoard, alpha: Int, beta: Int, qDepth: Int): Int {
        val sideSign = if (board.turn == PieceColor.WHITE) 1 else -1
        val standPat = evaluateWhitePov(board) * sideSign
        if (standPat >= beta || qDepth <= 0) return standPat

        var a = maxOf(alpha, standPat)
        val captures = orderMoves(
            board,
            board.legalMoves().filter { board.pieceAt(it.to) != null || it.promotion != null },
        )
        for (move in captures) {
            val child = board.copy()
            child.makeMove(move, recordHistory = false)
            val score = -quiescence(child, -beta, -a, qDepth - 1)
            if (score >= beta) return beta
            if (score > a) a = score
        }
        return a
    }

    private fun orderMoves(board: ChessBoard, moves: List<ChessMove>): List<ChessMove> =
        moves.sortedByDescending { move ->
            val victim = board.pieceAt(move.to)?.type?.valueCp ?: 0
            val attacker = board.pieceAt(move.from)?.type?.valueCp ?: 100
            val promoBonus = if (move.promotion != null) 800 else 0
            val castleBonus = if (move.isCastleKingSide || move.isCastleQueenSide) 60 else 0
            (victim * 10 - attacker) + promoBonus + castleBonus
        }

    fun formatEval(whitePovCp: Int): String {
        if (whitePovCp >= MATE_SCORE - 100) return "+M"
        if (whitePovCp <= -MATE_SCORE + 100) return "-M"
        val pawns = whitePovCp / 100.0
        return if (pawns >= 0) {
            String.format(Locale.US, "+%.1f", pawns)
        } else {
            String.format(Locale.US, "%.1f", pawns)
        }
    }
}
