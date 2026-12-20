package com.squarearrow.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.squarearrow.chess.ChessBoard
import com.squarearrow.chess.ChessMove
import com.squarearrow.chess.PieceColor
import com.squarearrow.chess.PieceType
import com.squarearrow.model.Arrow
import com.squarearrow.model.ArrowSet
import com.squarearrow.model.Square
import com.squarearrow.settings.ArrowColorPreset
import com.squarearrow.settings.BoardThemePreset
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * Interactive textured 8x8 chessboard with:
 * - 4 rich procedural themes (Tournament Emerald, Royal Wood, Cyber Neon, Obsidian Gold)
 * - Smooth animated piece glides & glowing hold-to-draw progress ring
 * - Glowing engine Best Move arrow + user-drawn straight & L-shaped knight arrows
 * - Native Double-Tap & Drag and Tap & Hold (50ms..5000ms) arrow drawing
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
    var boardTheme: BoardThemePreset = BoardThemePreset.EMERALD
        set(value) {
            field = value
            lightSqPaint.color = value.lightColor
            darkSqPaint.color = value.darkColor
            texturePaint.color = value.textureTint
            borderPaint.color = value.borderColor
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

    private var holdProgress = 0f
    private var holdAnimator: ValueAnimator? = null
    private var animMove: ChessMove? = null
    private var animProgress = 1f

    private val handler = Handler(Looper.getMainLooper())
    private val longPressRunnable = Runnable {
        val origin = downSquare ?: return@Runnable
        arrowDrawingActive = true
        arrowOriginSquare = origin
        holdProgress = 0f
        selectedSquare = null
        legalTargets = emptyList()
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        invalidate()
    }

    private val lightSqPaint = Paint().apply { color = boardTheme.lightColor }
    private val darkSqPaint = Paint().apply { color = boardTheme.darkColor }
    private val texturePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = boardTheme.textureTint
        strokeWidth = 2f
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = boardTheme.borderColor
        style = Paint.Style.STROKE
        strokeWidth = 5f
    }
    private val selectedPaint = Paint().apply { color = Color.argb(145, 245, 158, 11) }
    private val lastMovePaint = Paint().apply { color = Color.argb(115, 250, 204, 21) }
    private val checkPaint = Paint().apply { color = Color.argb(165, 239, 68, 68) }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(135, 15, 23, 42) }
    private val captureRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(165, 15, 23, 42)
        style = Paint.Style.STROKE
        strokeWidth = 7f
    }
    private val holdPulsePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(210, 245, 158, 11)
        style = Paint.Style.STROKE
        strokeWidth = 6f
    }
    private val coordPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFakeBoldText = true }
    private val pieceFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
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
    private val arcRect = RectF()

    fun animateLastMove(move: ChessMove) {
        animMove = move
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 170L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                animProgress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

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
        bestMoveArrow?.let { drawArrow(canvas, cell, it, Color.argb(230, 34, 197, 94)) }
        for (a in userArrows.arrows) {
            drawArrow(canvas, cell, a, userArrowColor.argb)
        }
        previewArrow?.let {
            val base = userArrowColor.argb
            drawArrow(canvas, cell, it, Color.argb(170, Color.red(base), Color.green(base), Color.blue(base)))
        }
        drawHoldIndicators(canvas, cell)
        canvas.drawRect(2f, 2f, width - 2f, height - 2f, borderPaint)
    }

    private fun drawHoldIndicators(canvas: Canvas, cell: Float) {
        if (arrowDrawingActive) {
            arrowOriginSquare?.let { origin ->
                val (cx, cy) = squareCenter(origin, cell)
                canvas.drawCircle(cx, cy, cell * 0.42f, holdPulsePaint)
            }
        } else if (holdProgress > 0.02f) {
            downSquare?.let { sq ->
                val (cx, cy) = squareCenter(sq, cell)
                val r = cell * 0.40f
                arcRect.set(cx - r, cy - r, cx + r, cy + r)
                canvas.drawArc(arcRect, -90f, 360f * holdProgress, false, holdPulsePaint)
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

    private fun drawSingleSquare(
        canvas: Canvas,
        sq: Square,
        cell: Float,
        last: ChessMove?,
        checkKing: Square?,
    ) {
        val col = if (flipped) 7 - sq.file else sq.file
        val row = if (flipped) 7 - sq.rank else sq.rank
        val left = col * cell
        val top = row * cell
        val isLight = (sq.file + sq.rank) % 2 == 0
        canvas.drawRect(left, top, left + cell, top + cell, if (isLight) lightSqPaint else darkSqPaint)
        drawSquareTexture(canvas, left, top, cell, isLight)

        if (last != null && (sq == last.from || sq == last.to)) {
            canvas.drawRect(left, top, left + cell, top + cell, lastMovePaint)
        }
        if (sq == selectedSquare) {
            canvas.drawRect(left, top, left + cell, top + cell, selectedPaint)
        }
        if (sq == checkKing) {
            canvas.drawRect(left, top, left + cell, top + cell, checkPaint)
        }
        val labelColor = if (isLight) darkSqPaint.color else lightSqPaint.color
        if (col == 0) {
            coordPaint.color = labelColor
            canvas.drawText("${8 - sq.rank}", left + cell * 0.08f, top + cell * 0.24f, coordPaint)
        }
        if (row == 7) {
            coordPaint.color = labelColor
            canvas.drawText("${'a' + sq.file}", left + cell * 0.78f, top + cell * 0.93f, coordPaint)
        }
    }

    private fun drawSquareTexture(canvas: Canvas, left: Float, top: Float, cell: Float, isLight: Boolean) {
        when (boardTheme) {
            BoardThemePreset.WALNUT -> {
                for (i in 1..3) {
                    val y = top + cell * (i * 0.25f)
                    canvas.drawLine(left, y, left + cell, y + 2f, texturePaint)
                }
            }
            BoardThemePreset.CYBER -> {
                canvas.drawLine(left, top, left + cell, top, texturePaint)
                canvas.drawLine(left, top, left, top + cell, texturePaint)
            }
            BoardThemePreset.OBSIDIAN -> {
                if (!isLight) {
                    canvas.drawLine(left, top + cell, left + cell, top, texturePaint)
                }
            }
            BoardThemePreset.EMERALD -> {
                if (!isLight) {
                    canvas.drawLine(left + cell * 0.15f, top + cell * 0.85f, left + cell * 0.85f, top + cell * 0.15f, texturePaint)
                }
            }
        }
    }

    private fun drawPieces(canvas: Canvas, cell: Float) {
        pieceFillPaint.textSize = cell * 0.76f
        pieceStrokePaint.textSize = cell * 0.76f
        val baselineShift = -(pieceFillPaint.descent() + pieceFillPaint.ascent()) / 2f

        for (r in 0..7) {
            for (f in 0..7) {
                val sq = Square(f, r)
                val piece = board.pieceAt(sq) ?: continue
                var (cx, cy) = squareCenter(sq, cell)
                val activeAnim = animMove
                if (activeAnim != null && animProgress < 1f && sq == activeAnim.to) {
                    val (sx, sy) = squareCenter(activeAnim.from, cell)
                    cx = sx + (cx - sx) * animProgress
                    cy = sy + (cy - sy) * animProgress
                }
                val glyph = PIECE_GLYPHS[piece.type].orEmpty()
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
        stopHoldTimer()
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
            holdAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = longPressDelayMs.toLong()
                addUpdateListener {
                    holdProgress = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }
    }

    private fun handleMove(sq: Square?, x: Float, y: Float) {
        if (!arrowDrawingActive) {
            if (hypot((x - downX).toDouble(), (y - downY).toDouble()) > MOVE_SLOP_PX) {
                stopHoldTimer()
            }
            return
        }
        val origin = arrowOriginSquare ?: return
        previewArrow = if (sq != null && sq != origin) Arrow(origin, sq) else null
        invalidate()
    }

    private fun handleUp(sq: Square?) {
        stopHoldTimer()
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
        stopHoldTimer()
        arrowDrawingActive = false
        arrowOriginSquare = null
        previewArrow = null
        invalidate()
    }

    private fun stopHoldTimer() {
        handler.removeCallbacks(longPressRunnable)
        holdAnimator?.cancel()
        holdAnimator = null
        holdProgress = 0f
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

    private fun squareCenter(sq: Square, cell: Float): Pair<Float, Float> {
        val col = if (flipped) 7 - sq.file else sq.file
        val row = if (flipped) 7 - sq.rank else sq.rank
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

    companion object {
        private const val DOUBLE_TAP_WINDOW_MS = 340L
        private const val MOVE_SLOP_PX = 28.0
        private val PIECE_GLYPHS = mapOf(
            PieceType.KING to "\u265A",
            PieceType.QUEEN to "\u265B",
            PieceType.ROOK to "\u265C",
            PieceType.BISHOP to "\u265D",
            PieceType.KNIGHT to "\u265E",
            PieceType.PAWN to "\u265F",
        )
    }
}
