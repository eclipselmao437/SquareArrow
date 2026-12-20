package com.squarearrow.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.squarearrow.chess.ChessBoard
import com.squarearrow.chess.ChessMove
import com.squarearrow.chess.PieceColor
import com.squarearrow.chess.PieceType
import com.squarearrow.model.Arrow
import com.squarearrow.model.ArrowSet
import com.squarearrow.model.Square
import com.squarearrow.settings.ArrowColorPreset
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * Interactive playable 8x8 chessboard with built-in support for:
 * - Tap-to-move pieces with legal move indicators and check highlights
 * - Glowing engine Best Move arrow
 * - User-drawn arrows (straight & L-shaped knight arrows) via:
 *   1) Double-Tap & Drag (keep finger down on 2nd tap and drag)
 *   2) Tap & Hold on Board (configurable 50ms..5000ms delay with haptic pulse)
 */
class PlayableChessBoardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var board: ChessBoard = ChessBoard()
    var flipped: Boolean = false
        set(value) {
            field = value
            invalidate()
        }
    var interactionEnabled: Boolean = true
    var doubleTapDragEnabled: Boolean = true
    var longPressBoardEnabled: Boolean = true
    var longPressDelayMs: Int = 350
    var userArrowColor: ArrowColorPreset = ArrowColorPreset.AMBER
        set(value) {
            field = value
            invalidate()
        }

    var onPlayerMove: ((ChessMove) -> Unit)? = null

    private var selectedSquare: Square? = null
    private var legalTargets: List<ChessMove> = emptyList()
    private var bestMoveArrow: Arrow? = null
    private var userArrows: ArrowSet = ArrowSet()
    private var previewArrow: Arrow? = null

    private var arrowDrawingActive = false
    private var arrowOriginSquare: Square? = null
    private var downSquare: Square? = null
    private var downX = 0f
    private var downY = 0f
    private var lastTapSquare: Square? = null
    private var lastTapUpMs = 0L

    private val handler = Handler(Looper.getMainLooper())
    private val longPressRunnable = Runnable {
        val origin = downSquare ?: return@Runnable
        arrowDrawingActive = true
        arrowOriginSquare = origin
        selectedSquare = null
        legalTargets = emptyList()
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        invalidate()
    }

    private val lightSqPaint = Paint().apply { color = Color.parseColor("#E8EDF2") }
    private val darkSqPaint = Paint().apply { color = Color.parseColor("#4E7D5B") }
    private val selectedPaint = Paint().apply { color = Color.argb(145, 245, 158, 11) }
    private val lastMovePaint = Paint().apply { color = Color.argb(115, 250, 204, 21) }
    private val checkPaint = Paint().apply { color = Color.argb(165, 239, 68, 68) }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(120, 15, 23, 42) }
    private val captureRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(150, 15, 23, 42)
        style = Paint.Style.STROKE
        strokeWidth = 7f
    }
    private val holdPulsePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(170, 245, 158, 11)
        style = Paint.Style.STROKE
        strokeWidth = 6f
    }
    private val coordPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFakeBoldText = true }
    private val pieceFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val pieceStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val arrowShaftPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val arrowHeadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val headPath = Path()
    private val knightPath = Path()

    fun setBestMoveArrow(arrow: Arrow?) {
        bestMoveArrow = arrow
        invalidate()
    }

    fun clearUserArrows() {
        userArrows = userArrows.clear()
        previewArrow = null
        invalidate()
    }

    fun clearSelection() {
        selectedSquare = null
        legalTargets = emptyList()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val side = if (h > 0) min(w, h) else w
        setMeasuredDimension(side, side)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cell = width / 8f
        if (cell <= 0f) return

        drawSquaresAndHighlights(canvas, cell)
        drawPieces(canvas, cell)
        bestMoveArrow?.let { drawArrow(canvas, cell, it, Color.argb(225, 34, 197, 94)) }
        for (a in userArrows.arrows) {
            drawArrow(canvas, cell, a, userArrowColor.argb)
        }
        previewArrow?.let {
            val base = userArrowColor.argb
            val previewColor = Color.argb(160, Color.red(base), Color.green(base), Color.blue(base))
            drawArrow(canvas, cell, it, previewColor)
        }
        if (arrowDrawingActive) {
            arrowOriginSquare?.let { origin ->
                val (cx, cy) = squareCenter(origin, cell)
                canvas.drawCircle(cx, cy, cell * 0.42f, holdPulsePaint)
            }
        }
    }

    private fun drawSquaresAndHighlights(canvas: Canvas, cell: Float) {
        val last = board.lastMove
        val checkKing = if (board.isKingInCheck(board.turn)) board.findKing(board.turn) else null
        coordPaint.textSize = cell * 0.2f

        for (r in 0..7) {
            for (f in 0..7) {
              drawSingleSquare(canvas, Square(f, r), cell, last, checkKing)
            }
        }

        for (m in legalTargets) {
            val (cx, cy) = squareCenter(m.to, cell)
            if (board.pieceAt(m.to) != null || m.isEnPassant) {
                canvas.drawCircle(cx, cy, cell * 0.42f, captureRingPaint)
            } else {
                canvas.drawCircle(cx, cy, cell * 0.16f, dotPaint)
            }
        }
    }

    private fun drawSingleSquare(canvas: Canvas, sq: Square, cell: Float, last: ChessMove?, checkKing: Square?) {
        val (col, row) = displayCoords(sq)
        val left = col * cell
        val top = row * cell
val isLight = (sq.file + sq.rank) % 2 == 0
                canvas.drawRect(left, top, left + cell, top + cell, if (isLight) lightSqPaint else darkSqPaint)
        if (last != null && (sq == last.from || sq == last.to)) {
            canvas.drawRect(left, top, left + cell, top + cell, lastMovePaint)
        }
        if (sq == selectedSquare) {
            canvas.drawRect(left, top, left + cell, top + cell, selectedPaint)
        }
        if (sq == checkKing) {
            canvas.drawRect(left, top, left + cell, top + cell, checkPaint)
        }
        if (col == 0) {
            coordPaint.color = if (isLight) darkSqPaint.color else lightSqPaint.color
            canvas.drawText("${8 - sq.rank}", left + cell * 0.08f, top + cell * 0.24f, coordPaint)
        }
        if (row == 7) {
            coordPaint.color = if (isLight) darkSqPaint.color else lightSqPaint.color
            canvas.drawText("${'a' + sq.file}", left + cell * 0.78f, top + cell * 0.93f, coordPaint)
        }
    }

    private fun drawPieces(canvas: Canvas, cell: Float) {
        pieceFillPaint.textSize = cell * 0.76f
        pieceStrokePaint.textSize = cell * 0.76f
        val baselineShift = -(pieceFillPaint.descent() + pieceFillPaint.ascent()) / 2f

        for (r in 0..7) {
            for (f in 0..7) {
                val piece = board.pieceAt(Square(f, r)) ?: continue
                val (cx, cy) = squareCenter(Square(f, r), cell)
                val glyph = pieceGlyph(piece.type)
                if (piece.color == PieceColor.WHITE) {
                    pieceStrokePaint.color = Color.parseColor("#0F172A")
                    pieceFillPaint.color = Color.WHITE
                } else {
                    pieceStrokePaint.color = Color.parseColor("#E2E8F0")
                    pieceFillPaint.color = Color.parseColor("#111827")
                }
                canvas.drawText(glyph, cx, cy + baselineShift, pieceStrokePaint)
                canvas.drawText(glyph, cx, cy + baselineShift, pieceFillPaint)
            }
        }
    }

    private fun drawArrow(canvas: Canvas, cell: Float, arrow: Arrow, color: Int) {
        arrowShaftPaint.color = color
        arrowHeadPaint.color = color
        arrowShaftPaint.strokeWidth = (cell * 0.2f).coerceAtLeast(6f)

        val start = squareCenter(arrow.from, cell)
        val end = squareCenter(arrow.to, cell)
        val headLen = cell * 0.4f
        val headHalfW = cell * 0.26f
        val elbow = arrow.knightElbowSquare()

        if (elbow != null) {
            val elbowPt = squareCenter(elbow, cell)
            val dx = end.first - elbowPt.first
            val dy = end.second - elbowPt.second
            val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()
            if (dist <= 1f) return
            val shaftEndX = end.first - (dx / dist) * (headLen * 0.7f)
            val shaftEndY = end.second - (dy / dist) * (headLen * 0.7f)
            knightPath.reset()
            knightPath.moveTo(start.first, start.second)
            knightPath.lineTo(elbowPt.first, elbowPt.second)
            knightPath.lineTo(shaftEndX, shaftEndY)
            canvas.drawPath(knightPath, arrowShaftPaint)
            drawHead(canvas, end, atan2(dy.toDouble(), dx.toDouble()).toFloat(), headLen, headHalfW)
        } else {
            val dx = end.first - start.first
            val dy = end.second - start.second
            val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()
            if (dist <= 1f) return
            val shaftEndX = end.first - (dx / dist) * (headLen * 0.7f)
            val shaftEndY = end.second - (dy / dist) * (headLen * 0.7f)
            canvas.drawLine(start.first, start.second, shaftEndX, shaftEndY, arrowShaftPaint)
            drawHead(canvas, end, atan2(dy.toDouble(), dx.toDouble()).toFloat(), headLen, headHalfW)
        }
    }

    private fun drawHead(
        canvas: Canvas,
        tip: Pair<Float, Float>,
        angle: Float,
        headLen: Float,
        headHalfW: Float,
    ) {
        val cosA = cos(angle.toDouble()).toFloat()
        val sinA = sin(angle.toDouble()).toFloat()
        val baseX = tip.first - cosA * headLen
        val baseY = tip.second - sinA * headLen
        headPath.reset()
        headPath.moveTo(tip.first, tip.second)
        headPath.lineTo(baseX - sinA * headHalfW, baseY + cosA * headHalfW)
        headPath.lineTo(baseX + sinA * headHalfW, baseY - cosA * headHalfW)
        headPath.close()
        canvas.drawPath(headPath, arrowHeadPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val sq = pointToSquare(event.x, event.y)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> handleDown(sq, event.x, event.y)
            MotionEvent.ACTION_MOVE -> handleMove(sq, event.x, event.y)
            MotionEvent.ACTION_UP -> handleUp(sq)
            MotionEvent.ACTION_CANCEL -> cancelGesture()
        }
        return true
    }

    private fun handleDown(sq: Square?, x: Float, y: Float) {
        handler.removeCallbacks(longPressRunnable)
        downSquare = sq
        downX = x
        downY = y
        arrowDrawingActive = false
        previewArrow = null
        if (sq == null) return

        val now = SystemClock.uptimeMillis()
        if (doubleTapDragEnabled && sq == lastTapSquare && now - lastTapUpMs <= DOUBLE_TAP_WINDOW_MS) {
            arrowDrawingActive = true
            arrowOriginSquare = sq
            selectedSquare = null
            legalTargets = emptyList()
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            invalidate()
            return
        }
        if (longPressBoardEnabled) {
            handler.postDelayed(longPressRunnable, longPressDelayMs.toLong())
        }
    }

    private fun handleMove(sq: Square?, x: Float, y: Float) {
        if (!arrowDrawingActive) {
            if (hypot((x - downX).toDouble(), (y - downY).toDouble()) > MOVE_SLOP_PX) {
                handler.removeCallbacks(longPressRunnable)
            }
            return
        }
        val origin = arrowOriginSquare ?: return
        previewArrow = if (sq != null && sq != origin) Arrow(origin, sq) else null
        invalidate()
    }

    private fun handleUp(sq: Square?) {
        handler.removeCallbacks(longPressRunnable)
        if (arrowDrawingActive) {
            val origin = arrowOriginSquare
            val target = sq ?: previewArrow?.to
            if (origin != null && target != null && origin != target) {
                userArrows = userArrows.toggle(origin, target)
            }
            arrowDrawingActive = false
            arrowOriginSquare = null
            previewArrow = null
            lastTapSquare = null
            invalidate()
            return
        }

        lastTapSquare = sq
        lastTapUpMs = SystemClock.uptimeMillis()
        if (interactionEnabled && sq != null) {
            handleSquareTapForMove(sq)
        }
    }

    private fun cancelGesture() {
        handler.removeCallbacks(longPressRunnable)
        arrowDrawingActive = false
        arrowOriginSquare = null
        previewArrow = null
        invalidate()
    }

    private fun handleSquareTapForMove(sq: Square) {
        val matchingMove = legalTargets.firstOrNull { it.to == sq }
        if (matchingMove != null) {
            selectedSquare = null
            legalTargets = emptyList()
            bestMoveArrow = null
            userArrows = userArrows.clear()
            invalidate()
            onPlayerMove?.invoke(matchingMove)
            return
        }

        val piece = board.pieceAt(sq)
        if (piece != null && piece.color == board.turn) {
            selectedSquare = sq
            legalTargets = board.legalMovesFrom(sq)
        } else {
            selectedSquare = null
            legalTargets = emptyList()
            if (userArrows.arrows.isNotEmpty()) {
                userArrows = userArrows.clear()
            }
        }
        invalidate()
    }

    private fun displayCoords(sq: Square): Pair<Int, Int> =
        if (flipped) (7 - sq.file) to (7 - sq.rank) else sq.file to sq.rank

    private fun squareCenter(sq: Square, cell: Float): Pair<Float, Float> {
        val (col, row) = displayCoords(sq)
        return (col + 0.5f) * cell to (row + 0.5f) * cell
    }

    private fun pointToSquare(x: Float, y: Float): Square? {
        val cell = width / 8f
        val inBounds = x in 0f..<width.toFloat() && y in 0f..<height.toFloat()
        if (cell <= 0f || !inBounds) return null
        val col = (x / cell).toInt().coerceIn(0, 7)
        val row = (y / cell).toInt().coerceIn(0, 7)
        val file = if (flipped) 7 - col else col
        val rank = if (flipped) 7 - row else row
        return Square.fromOrNull(file, rank)
    }

    private fun pieceGlyph(type: PieceType): String = when (type) {
        PieceType.KING -> "\u265A"
        PieceType.QUEEN -> "\u265B"
        PieceType.ROOK -> "\u265C"
        PieceType.BISHOP -> "\u265D"
        PieceType.KNIGHT -> "\u265E"
        PieceType.PAWN -> "\u265F"
    }

    companion object {
        private const val DOUBLE_TAP_WINDOW_MS = 340L
        private const val MOVE_SLOP_PX = 28.0
    }
}
