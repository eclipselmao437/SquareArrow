package com.squarearrow.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View
import com.squarearrow.model.Arrow
import com.squarearrow.model.BoardGeometry
import com.squarearrow.model.Square
import com.squarearrow.settings.ArrowColorPreset
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private data class ArrowMetrics(
    val headLength: Float,
    val headHalfWidth: Float,
    val shadowOffset: Float,
)

/**
 * Draws smooth, anti-aliased PC-style chess arrows (including L-shaped knight arrows)
 * with a soft shadow. Performs zero drawing work when idle.
 */
class ArrowCanvasView(
    context: Context,
    private val onCanvasMotion: (action: Int, square: Square?) -> Unit,
) : View(context) {

    private var geometry: BoardGeometry? = null
    private var arrows: List<Arrow> = emptyList()
    private var previewArrow: Arrow? = null
    private var baseColor: Int = ArrowColorPreset.AMBER.argb

    private val shaftPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = baseColor
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = baseColor
        style = Paint.Style.FILL
    }

    private val shadowShaftPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(95, 0, 0, 0)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val shadowHeadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(95, 0, 0, 0)
        style = Paint.Style.FILL
    }

    private val headPath = Path()
    private val knightPath = Path()

    fun setArrowColor(preset: ArrowColorPreset) {
        baseColor = preset.argb
        shaftPaint.color = baseColor
        headPaint.color = baseColor
        invalidate()
    }

    fun updateBoardGeometry(newGeometry: BoardGeometry) {
        geometry = newGeometry
        val strokeWidth = (newGeometry.cellSize * 0.22f).coerceAtLeast(6f)
        shaftPaint.strokeWidth = strokeWidth
        shadowShaftPaint.strokeWidth = strokeWidth * 1.15f
        invalidate()
    }

    fun render(newArrows: List<Arrow>, newPreview: Arrow?) {
        if (arrows == newArrows && previewArrow == newPreview) return
        arrows = newArrows
        previewArrow = newPreview
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (arrows.isEmpty() && previewArrow == null) return
        val geom = geometry ?: return
        for (arrow in arrows) {
            drawArrow(canvas, geom, arrow, isPreview = false)
        }
        previewArrow?.let { drawArrow(canvas, geom, it, isPreview = true) }
    }

    private fun drawArrow(
        canvas: Canvas,
        geom: BoardGeometry,
        arrow: Arrow,
        isPreview: Boolean,
    ) {
        val alphaScale = if (isPreview) 0.72f else 1.0f
        shaftPaint.color = baseColor
        headPaint.color = baseColor
        shaftPaint.alpha = (220 * alphaScale).toInt()
        headPaint.alpha = (232 * alphaScale).toInt()
        shadowShaftPaint.alpha = (85 * alphaScale).toInt()
        shadowHeadPaint.alpha = (85 * alphaScale).toInt()

        val start = geom.squareCenterLocal(arrow.from)
        val end = geom.squareCenterLocal(arrow.to)
        val metrics = ArrowMetrics(
            headLength = geom.cellSize * 0.42f,
            headHalfWidth = geom.cellSize * 0.28f,
            shadowOffset = (geom.cellSize * 0.04f).coerceAtLeast(2f),
        )

        val elbow = arrow.knightElbowSquare()
        if (elbow != null) {
            drawKnightArrow(canvas, start, geom.squareCenterLocal(elbow), end, metrics)
        } else {
            drawStraightArrow(canvas, start, end, metrics)
        }
    }

    private fun drawStraightArrow(
        canvas: Canvas,
        start: Pair<Float, Float>,
        end: Pair<Float, Float>,
        metrics: ArrowMetrics,
    ) {
        val dx = end.first - start.first
        val dy = end.second - start.second
        val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()
        if (dist <= 1f) return

        val ux = dx / dist
        val uy = dy / dist
        val shaftEndX = end.first - ux * (metrics.headLength * 0.72f)
        val shaftEndY = end.second - uy * (metrics.headLength * 0.72f)
        val angle = atan2(dy.toDouble(), dx.toDouble()).toFloat()
        val off = metrics.shadowOffset

        canvas.drawLine(
            start.first + off,
            start.second + off,
            shaftEndX + off,
            shaftEndY + off,
            shadowShaftPaint,
        )
        drawArrowHead(canvas, (end.first + off) to (end.second + off), angle, metrics, shadowHeadPaint)

        canvas.drawLine(start.first, start.second, shaftEndX, shaftEndY, shaftPaint)
        drawArrowHead(canvas, end, angle, metrics, headPaint)
    }

    private fun drawKnightArrow(
        canvas: Canvas,
        start: Pair<Float, Float>,
        elbow: Pair<Float, Float>,
        end: Pair<Float, Float>,
        metrics: ArrowMetrics,
    ) {
        val dx = end.first - elbow.first
        val dy = end.second - elbow.second
        val legDist = hypot(dx.toDouble(), dy.toDouble()).toFloat()
        if (legDist <= 1f) return

        val ux = dx / legDist
        val uy = dy / legDist
        val shaftEndX = end.first - ux * (metrics.headLength * 0.72f)
        val shaftEndY = end.second - uy * (metrics.headLength * 0.72f)
        val angle = atan2(dy.toDouble(), dx.toDouble()).toFloat()
        val off = metrics.shadowOffset

        knightPath.reset()
        knightPath.moveTo(start.first + off, start.second + off)
        knightPath.lineTo(elbow.first + off, elbow.second + off)
        knightPath.lineTo(shaftEndX + off, shaftEndY + off)
        canvas.drawPath(knightPath, shadowShaftPaint)
        drawArrowHead(canvas, (end.first + off) to (end.second + off), angle, metrics, shadowHeadPaint)

        knightPath.reset()
        knightPath.moveTo(start.first, start.second)
        knightPath.lineTo(elbow.first, elbow.second)
        knightPath.lineTo(shaftEndX, shaftEndY)
        canvas.drawPath(knightPath, shaftPaint)
        drawArrowHead(canvas, end, angle, metrics, headPaint)
    }

    private fun drawArrowHead(
        canvas: Canvas,
        tip: Pair<Float, Float>,
        angleRad: Float,
        metrics: ArrowMetrics,
        paint: Paint,
    ) {
        val cosA = cos(angleRad.toDouble()).toFloat()
        val sinA = sin(angleRad.toDouble()).toFloat()
        val baseX = tip.first - cosA * metrics.headLength
        val baseY = tip.second - sinA * metrics.headLength
        val leftX = baseX - sinA * metrics.headHalfWidth
        val leftY = baseY + cosA * metrics.headHalfWidth
        val rightX = baseX + sinA * metrics.headHalfWidth
        val rightY = baseY - cosA * metrics.headHalfWidth

        headPath.reset()
        headPath.moveTo(tip.first, tip.second)
        headPath.lineTo(leftX, leftY)
        headPath.lineTo(rightX, rightY)
        headPath.close()
        canvas.drawPath(headPath, paint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val geom = geometry ?: return false
        val square = geom.localPointToSquare(event.x, event.y)
        onCanvasMotion(event.actionMasked, square)
        return true
    }
}
