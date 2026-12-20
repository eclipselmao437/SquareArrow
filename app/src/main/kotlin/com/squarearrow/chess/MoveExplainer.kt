package com.squarearrow.chess

import com.squarearrow.model.Square

/**
 * Generates plain-English tactical & positional explanations for any chess move.
 */
object MoveExplainer {

    private data class MoveContext(
        val before: ChessBoard,
        val after: ChessBoard,
        val move: ChessMove,
        val moving: ChessPiece,
        val captured: ChessPiece?,
        val statusAfter: GameStatus,
    )

    private val CENTER_SQUARES = setOf(
        Square(3, 3),
        Square(4, 3),
        Square(3, 4),
        Square(4, 4),
    )

    fun explain(
        before: ChessBoard,
        move: ChessMove,
        san: String,
        evalWhitePovCp: Int,
    ): String {
        val moving = before.pieceAt(move.from) ?: return "$san played."
        val captured = before.pieceAt(move.to)
        val after = before.copy().apply { makeMove(move, recordHistory = false) }
        val ctx = MoveContext(before, after, move, moving, captured, after.status())

        val reasons = mutableListOf<String>()
        appendTacticalReasons(ctx, reasons)
        appendPositionalReasons(move, moving, reasons)

        val summary = if (reasons.isEmpty()) {
            "Improves piece activity and keeps your position solid."
        } else {
            reasons.take(2).joinToString(" ")
        }
        val evalText = ChessEngine.formatEval(evalWhitePovCp)
        return "$san ($evalText) — $summary"
    }

    private fun appendTacticalReasons(ctx: MoveContext, reasons: MutableList<String>) {
        if (ctx.statusAfter == GameStatus.CHECKMATE_WHITE_WINS ||
            ctx.statusAfter == GameStatus.CHECKMATE_BLACK_WINS
        ) {
            reasons.add("Delivers checkmate and wins the game immediately!")
            return
        }
        val captured = ctx.captured
        if (captured != null) {
            val victimName = captured.type.name.lowercase().replaceFirstChar { it.uppercase() }
            val wasDefended = ctx.before.isSquareAttackedBy(ctx.move.to, captured.color)
            if (!wasDefended) {
                reasons.add("Wins the undefended $victimName on ${ctx.move.to.toAlgebraic()}.")
            } else if (captured.type.valueCp > ctx.moving.type.valueCp) {
                reasons.add("Wins material by capturing the higher-value $victimName on ${ctx.move.to.toAlgebraic()}.")
            } else {
                reasons.add("Captures the $victimName on ${ctx.move.to.toAlgebraic()} to open lines.")
            }
        } else if (ctx.move.isEnPassant) {
            reasons.add("Captures en passant on ${ctx.move.to.toAlgebraic()}.")
        }
        if (ctx.move.promotion != null) {
            reasons.add("Promotes the pawn into a ${ctx.move.promotion.name.lowercase()}!")
        }
        if (ctx.statusAfter == GameStatus.CHECK) {
            reasons.add("Gives check, forcing the opponent's king to respond.")
        }
        val forkedTargets = countAttackedHighValueTargets(ctx.after, ctx.move.to, ctx.moving.color)
        if (forkedTargets >= 2) {
            reasons.add("Creates a tactical fork attacking $forkedTargets valuable pieces at once!")
        }
    }

    private fun appendPositionalReasons(
        move: ChessMove,
        moving: ChessPiece,
        reasons: MutableList<String>,
    ) {
        if (move.isCastleKingSide) {
            reasons.add("Castles kingside to tuck the King safely behind pawns and activate the Rook.")
        } else if (move.isCastleQueenSide) {
            reasons.add("Castles queenside to safeguard the King and bring the Rook to the center.")
        }
        if (move.to in CENTER_SQUARES) {
            reasons.add("Controls the central square ${move.to.toAlgebraic()}.")
        }
        val homeRank = if (moving.color == PieceColor.WHITE) 7 else 0
        if ((moving.type == PieceType.KNIGHT || moving.type == PieceType.BISHOP) &&
            move.from.rank == homeRank &&
            move.to.rank != homeRank
        ) {
            reasons.add("Develops the ${moving.type.name.lowercase()} off the back rank into active play.")
        }
    }

    private fun countAttackedHighValueTargets(
        after: ChessBoard,
        fromSquare: Square,
        moverColor: PieceColor,
    ): Int {
        val opp = moverColor.opposite()
        val temp = after.copy()
        val moves = temp.legalMoves(moverColor).filter { it.from == fromSquare }
        return moves.count { m ->
            val target = after.pieceAt(m.to)
            target != null && target.color == opp && target.type.valueCp >= PieceType.ROOK.valueCp
        }
    }
}
