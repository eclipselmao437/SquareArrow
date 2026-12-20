package com.squarearrow.chess

import com.squarearrow.model.Square

enum class PieceColor {
    WHITE,
    BLACK;

    fun opposite(): PieceColor = if (this == WHITE) BLACK else WHITE
}

enum class PieceType(val valueCp: Int, val sanLetter: String) {
    PAWN(100, ""),
    KNIGHT(320, "N"),
    BISHOP(330, "B"),
    ROOK(500, "R"),
    QUEEN(900, "Q"),
    KING(20_000, "K"),
}

data class ChessPiece(
    val color: PieceColor,
    val type: PieceType,
)

data class ChessMove(
    val from: Square,
    val to: Square,
    val promotion: PieceType? = null,
    val isCastleKingSide: Boolean = false,
    val isCastleQueenSide: Boolean = false,
    val isEnPassant: Boolean = false,
) {
    fun uci(): String {
        val promo = when (promotion) {
            PieceType.QUEEN -> "q"
            PieceType.ROOK -> "r"
            PieceType.BISHOP -> "b"
            PieceType.KNIGHT -> "n"
            else -> ""
        }
        return "${from.toAlgebraic()}${to.toAlgebraic()}$promo"
    }
}

enum class GameStatus {
    IN_PROGRESS,
    CHECK,
    CHECKMATE_WHITE_WINS,
    CHECKMATE_BLACK_WINS,
    STALEMATE,
    DRAW_FIFTY_MOVE,
    DRAW_INSUFFICIENT_MATERIAL,
}

enum class AiDifficulty(val label: String, val depth: Int, val randomnessCp: Int) {
    CASUAL("Casual", depth = 1, randomnessCp = 120),
    CLUB("Club", depth = 2, randomnessCp = 45),
    TACTICAL("Tactical", depth = 3, randomnessCp = 10),
    MASTER("Master", depth = 4, randomnessCp = 0),
}

data class BestMoveResult(
    val move: ChessMove?,
    val scoreCp: Int,
    val san: String,
    val explanation: String,
)
