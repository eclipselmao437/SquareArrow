package com.squarearrow.ui

import android.app.Activity
import android.widget.Button
import android.widget.TextView
import com.squarearrow.R
import com.squarearrow.chess.AiDifficulty
import com.squarearrow.chess.ChessBoard
import com.squarearrow.chess.ChessEngine
import com.squarearrow.chess.ChessMove
import com.squarearrow.chess.GameStatus
import com.squarearrow.chess.MoveExplainer
import com.squarearrow.chess.PieceColor
import com.squarearrow.model.Arrow
import com.squarearrow.settings.DiagnosticLog
import java.util.concurrent.Executors

/**
 * Manages the built-in Play vs Engine tab: piece moves with glide animation, AI replies,
 * Best Move arrows, Takeback, Flip, New Game, and plain-English Move Explanations.
 */
class PlayTabController(
    private val activity: Activity,
) {
    val playableBoard: PlayableChessBoardView = activity.findViewById(R.id.playableBoard)

    private val turnStatusText: TextView = activity.findViewById(R.id.turnStatusText)
    private val evalBadgeText: TextView = activity.findViewById(R.id.evalBadgeText)
    private val moveExplanationText: TextView = activity.findViewById(R.id.moveExplanationText)

    private val chessBoard = ChessBoard()
    private val engineExecutor = Executors.newSingleThreadExecutor()
    private var aiDifficulty = AiDifficulty.CLUB
    private var engineBusy = false

    fun bind() {
        playableBoard.board = chessBoard
        playableBoard.onPlayerMove = { move -> handlePlayerMove(move) }

        val levelButtons = listOf(
            R.id.levelCasualBtn to AiDifficulty.CASUAL,
            R.id.levelClubBtn to AiDifficulty.CLUB,
            R.id.levelTacticalBtn to AiDifficulty.TACTICAL,
            R.id.levelMasterBtn to AiDifficulty.MASTER,
        )
        for ((id, diff) in levelButtons) {
            activity.findViewById<Button>(id).setOnClickListener {
                aiDifficulty = diff
                updateDifficultyHighlights()
                turnStatusText.text = "AI: ${diff.label} • ${turnLabel()}"
            }
        }
        updateDifficultyHighlights()

        activity.findViewById<Button>(R.id.bestMoveButton).setOnClickListener { requestBestMove() }
        activity.findViewById<Button>(R.id.takebackButton).setOnClickListener { performTakeback() }
        activity.findViewById<Button>(R.id.flipBoardButton).setOnClickListener {
            playableBoard.flipped = !playableBoard.flipped
        }
        activity.findViewById<Button>(R.id.clearArrowsButton).setOnClickListener {
            playableBoard.clearUserArrows()
            playableBoard.setBestMoveArrow(null)
        }
        activity.findViewById<Button>(R.id.newGameButton).setOnClickListener { startNewGame() }
    }

    fun shutdown() {
        engineExecutor.shutdownNow()
    }

    private fun startNewGame() {
        chessBoard.reset()
        playableBoard.clearSelection()
        playableBoard.clearUserArrows()
        playableBoard.setBestMoveArrow(null)
        playableBoard.interactionEnabled = true
        engineBusy = false
        turnStatusText.text = "White to move"
        evalBadgeText.text = "+0.0"
        moveExplanationText.text = activity.getString(R.string.engine_ready_hint)
        playableBoard.invalidate()
    }

    private fun handlePlayerMove(move: ChessMove) {
        if (engineBusy) return
        val before = chessBoard.copy()
        val san = chessBoard.makeMove(move, recordHistory = true)
        playableBoard.animateLastMove(move)
        val evalCp = ChessEngine.evaluateWhitePov(chessBoard)
        evalBadgeText.text = ChessEngine.formatEval(evalCp)
        moveExplanationText.text = "You played ${MoveExplainer.explain(before, move, san, evalCp)}"

        val status = chessBoard.status()
        if (isTerminalStatus(status)) {
            turnStatusText.text = statusLabel(status)
            return
        }

        engineBusy = true
        playableBoard.interactionEnabled = false
        turnStatusText.text = "Engine (${aiDifficulty.label}) thinking..."
        val snapshot = chessBoard.copy()
        engineExecutor.execute {
            val result = ChessEngine.findBestMove(snapshot, aiDifficulty)
            activity.runOnUiThread {
                if (result.move != null && chessBoard.turn == snapshot.turn) {
                    val aiSan = chessBoard.makeMove(result.move, recordHistory = true)
                    playableBoard.setBestMoveArrow(null)
                    playableBoard.animateLastMove(result.move)
                    evalBadgeText.text = ChessEngine.formatEval(result.scoreCp)
                    moveExplanationText.text = "Engine played ${result.explanation}"
                    DiagnosticLog.i("PlayTab", "AI move: $aiSan (${result.scoreCp}cp)")
                }
                engineBusy = false
                playableBoard.interactionEnabled = true
                turnStatusText.text = statusLabel(chessBoard.status())
            }
        }
    }

    private fun requestBestMove() {
        if (engineBusy || isTerminalStatus(chessBoard.status())) return
        engineBusy = true
        turnStatusText.text = "Analyzing best move..."
        val snapshot = chessBoard.copy()
        engineExecutor.execute {
            val result = ChessEngine.findBestMove(snapshot, AiDifficulty.TACTICAL)
            activity.runOnUiThread {
                engineBusy = false
                turnStatusText.text = statusLabel(chessBoard.status())
                evalBadgeText.text = ChessEngine.formatEval(result.scoreCp)
                result.move?.let { best ->
                    playableBoard.setBestMoveArrow(Arrow(best.from, best.to))
                    moveExplanationText.text = "Best Move: ${result.explanation}"
                }
            }
        }
    }

    private fun performTakeback() {
        if (engineBusy || !chessBoard.canUndo()) return
        chessBoard.undoMove()
        if (chessBoard.turn == PieceColor.BLACK && chessBoard.canUndo()) {
            chessBoard.undoMove()
        }
        playableBoard.clearSelection()
        playableBoard.setBestMoveArrow(null)
        playableBoard.invalidate()
        val evalCp = ChessEngine.evaluateWhitePov(chessBoard)
        evalBadgeText.text = ChessEngine.formatEval(evalCp)
        turnStatusText.text = statusLabel(chessBoard.status())
        moveExplanationText.text = "Move taken back. Your turn to try a stronger line."
    }

    private fun updateDifficultyHighlights() {
        val map = listOf(
            R.id.levelCasualBtn to AiDifficulty.CASUAL,
            R.id.levelClubBtn to AiDifficulty.CLUB,
            R.id.levelTacticalBtn to AiDifficulty.TACTICAL,
            R.id.levelMasterBtn to AiDifficulty.MASTER,
        )
        for ((id, diff) in map) {
            activity.findViewById<Button>(id).alpha = if (diff == aiDifficulty) 1.0f else 0.55f
        }
    }

    private fun turnLabel(): String =
        if (chessBoard.turn == PieceColor.WHITE) "White to move" else "Black to move"

    private fun isTerminalStatus(status: GameStatus): Boolean =
        status != GameStatus.IN_PROGRESS && status != GameStatus.CHECK

    private fun statusLabel(status: GameStatus): String = when (status) {
        GameStatus.IN_PROGRESS -> turnLabel()
        GameStatus.CHECK -> "${turnLabel()} (Check!)"
        GameStatus.CHECKMATE_WHITE_WINS -> "Checkmate! White wins"
        GameStatus.CHECKMATE_BLACK_WINS -> "Checkmate! Black wins"
        GameStatus.STALEMATE -> "Draw by stalemate"
        GameStatus.DRAW_FIFTY_MOVE -> "Draw (50-move rule)"
        GameStatus.DRAW_INSUFFICIENT_MATERIAL -> "Draw (insufficient material)"
    }
}
