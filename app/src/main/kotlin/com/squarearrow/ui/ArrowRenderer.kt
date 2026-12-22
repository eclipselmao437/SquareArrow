package com.squarearrow.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import com.squarearrow.settings.ArrowStyle
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

data class ArrowDrawSpec(
    val cellSize: Float,
    val style: ArrowStyle,
    val alphaMultiplier: Float = 1f,
    val colorOverride: Int? = null,
)

/**
 * Shared, Chess.com-style arrow renderer used identically by the in-app board,
 * the floating overlay canvas, and the Controls live preview.
 *
 * Uses a single alpha layer per arrow so the shaft and arrowhead composite as one
 * crisp uniform shape with zero double-alpha overlap seams and zero muddy shadow bleed.
 */
class ArrowRenderer {

    private val shaftPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.BUTT
        strokeJoin = Paint.Join.ROUND
    }

    private val tailCapPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val headPath = Path()
    private val knightPath = Path()

    fun drawStraight(
        canvas: Canvas,
        start: Pair<Float, Float>,
        end: Pair<Float, Float>,
        spec: ArrowDrawSpec,
    ) {
        val dx = end.first - start.first
        val dy = end.second - start.second
        val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()
        if (dist <= 1f || spec.cellSize <= 0f) return

        val strokeWidth = computeStrokeWidth(spec.cellSize, spec.style)
        val headLength = computeHeadLength(spec.cellSize, spec.style)
        val headHalfWidth = computeHeadHalfWidth(spec.cellSize, spec.style, strokeWidth)

        val ux = dx / dist
        val uy = dy / dist
        val shaftEndX = end.first - ux * (headLength * HEAD_JOIN_FACTOR)
        val shaftEndY = end.second - uy * (headLength * HEAD_JOIN_FACTOR)
        val angle = atan2(dy.toDouble(), dx.toDouble()).toFloat()

        val opaqueColor = toOpaqueRgb(spec.colorOverride ?: spec.style.colorPreset.argb)
        val finalAlpha = computeFinalAlpha(spec.style, spec.alphaMultiplier)
        val pad = max(strokeWidth, headHalfWidth * 2f) + 8f
        val saveCount = canvas.saveLayerAlpha(
            min(start.first, end.first) - pad,
            min(start.second, end.second) - pad,
            max(start.first, end.first) + pad,
            max(start.second, end.second) + pad,
            finalAlpha,
        )
        applyOpaqueColor(opaqueColor, strokeWidth)
        canvas.drawCircle(start.first, start.second, strokeWidth / 2f, tailCapPaint)
        canvas.drawLine(start.first, start.second, shaftEndX, shaftEndY, shaftPaint)
        drawHead(canvas, end, angle, headLength, headHalfWidth)
        canvas.restoreToCount(saveCount)
    }

    fun drawKnight(
        canvas: Canvas,
        start: Pair<Float, Float>,
        elbow: Pair<Float, Float>,
        end: Pair<Float, Float>,
        spec: ArrowDrawSpec,
    ) {
        val dx = end.first - elbow.first
        val dy = end.second - elbow.second
        val legDist = hypot(dx.toDouble(), dy.toDouble()).toFloat()
        if (legDist <= 1f || spec.cellSize <= 0f) return

        val strokeWidth = computeStrokeWidth(spec.cellSize, spec.style)
        val headLength = computeHeadLength(spec.cellSize, spec.style)
        val headHalfWidth = computeHeadHalfWidth(spec.cellSize, spec.style, strokeWidth)

        val ux = dx / legDist
        val uy = dy / legDist
        val shaftEndX = end.first - ux * (headLength * HEAD_JOIN_FACTOR)
        val shaftEndY = end.second - uy * (headLength * HEAD_JOIN_FACTOR)
        val angle = atan2(dy.toDouble(), dx.toDouble()).toFloat()

        val opaqueColor = toOpaqueRgb(spec.colorOverride ?: spec.style.colorPreset.argb)
        val finalAlpha = computeFinalAlpha(spec.style, spec.alphaMultiplier)
        val pad = max(strokeWidth, headHalfWidth * 2f) + 8f
        val minX = min(start.first, min(elbow.first, end.first)) - pad
        val minY = min(start.second, min(elbow.second, end.second)) - pad
        val maxX = max(start.first, max(elbow.first, end.first)) + pad
        val maxY = max(start.second, max(elbow.second, end.second)) + pad

        val saveCount = canvas.saveLayerAlpha(minX, minY, maxX, maxY, finalAlpha)
        applyOpaqueColor(opaqueColor, strokeWidth)
        canvas.drawCircle(start.first, start.second, strokeWidth / 2f, tailCapPaint)
        knightPath.reset()
        knightPath.moveTo(start.first, start.second)
        knightPath.lineTo(elbow.first, elbow.second)
        knightPath.lineTo(shaftEndX, shaftEndY)
        canvas.drawPath(knightPath, shaftPaint)
        drawHead(canvas, end, angle, headLength, headHalfWidth)
        canvas.restoreToCount(saveCount)
    }

    private fun applyOpaqueColor(opaqueColor: Int, strokeWidth: Float) {
        shaftPaint.color = opaqueColor
        shaftPaint.strokeWidth = strokeWidth
        tailCapPaint.color = opaqueColor
        headPaint.color = opaqueColor
    }

    private fun drawHead(
        canvas: Canvas,
        tip: Pair<Float, Float>,
        angleRad: Float,
        headLength: Float,
        headHalfWidth: Float,
    ) {
        val cosA = cos(angleRad.toDouble()).toFloat()
        val sinA = sin(angleRad.toDouble()).toFloat()
        val baseX = tip.first - cosA * headLength
        val baseY = tip.second - sinA * headLength
        val leftX = baseX - sinA * headHalfWidth
        val leftY = baseY + cosA * headHalfWidth
        val rightX = baseX + sinA * headHalfWidth
        val rightY = baseY - cosA * headHalfWidth

        headPath.reset()
        headPath.moveTo(tip.first, tip.second)
        headPath.lineTo(leftX, leftY)
        headPath.lineTo(rightX, rightY)
        headPath.close()
        canvas.drawPath(headPath, headPaint)
    }

    private fun computeStrokeWidth(cellSize: Float, style: ArrowStyle): Float =
        (cellSize * BASE_SHAFT_RATIO * style.widthScale).coerceAtLeast(MIN_STROKE_PX)

    private fun computeHeadLength(cellSize: Float, style: ArrowStyle): Float =
        (cellSize * BASE_HEAD_LEN_RATIO * style.headScale).coerceAtLeast(MIN_HEAD_LEN_PX)

    private fun computeHeadHalfWidth(cellSize: Float, style: ArrowStyle, strokeWidth: Float): Float =
        max(cellSize * BASE_HEAD_HALF_W_RATIO * style.headScale, strokeWidth * 0.78f)

    private fun computeFinalAlpha(style: ArrowStyle, alphaMultiplier: Float): Int =
        (255f * style.opacityFraction * alphaMultiplier).toInt().coerceIn(25, 255)

    private fun toOpaqueRgb(argb: Int): Int = Color.rgb(Color.red(argb), Color.green(argb), Color.blue(argb))

    private companion object {
        const val BASE_SHAFT_RATIO = 0.21f
        const val BASE_HEAD_LEN_RATIO = 0.43f
        const val BASE_HEAD_HALF_W_RATIO = 0.28f
        const val HEAD_JOIN_FACTOR = 0.85f
        const val MIN_STROKE_PX = 4f
        const val MIN_HEAD_LEN_PX = 10f
    }
}
