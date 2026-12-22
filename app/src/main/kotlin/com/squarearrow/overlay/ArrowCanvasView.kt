package com.squarearrow.overlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import com.squarearrow.model.Arrow
import com.squarearrow.model.BoardGeometry
import com.squarearrow.model.Square
import com.squarearrow.settings.ArrowStyle
import com.squarearrow.ui.ArrowRenderer

/**
 * Draws crisp Chess.com-style arrows (including L-shaped knight arrows) over external apps
 * using the exact same [ArrowRenderer] as the in-app board. Compensates for any OEM status-bar
 * or display-cutout window offset via [getLocationOnScreen] so arrows align pixel-for-pixel.
 */
class ArrowCanvasView(
    context: Context,
    private val onCanvasMotion: (action: Int, square: Square?) -> Unit,
) : View(context) {

    private var geometry: BoardGeometry? = null
    private var arrows: List<Arrow> = emptyList()
    private var previewArrow: Arrow? = null
    private var arrowStyle: ArrowStyle = ArrowStyle()

    private val renderer = ArrowRenderer()
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val ringRect = RectF()
    private val windowLoc = IntArray(2)

    private var ringSquare: Square? = null
    private var ringProgress = 0f
    private var ringAnimator: ValueAnimator? = null

    fun setArrowStyle(style: ArrowStyle) {
        arrowStyle = style
        invalidate()
    }

    fun updateBoardGeometry(newGeometry: BoardGeometry) {
        geometry = newGeometry
        ringPaint.strokeWidth = (newGeometry.cellSize * 0.07f).coerceAtLeast(4f)
        invalidate()
    }

    /** Shows a glowing ring filling up around [square] while the user holds for [durationMs]. */
    fun startHoldRing(square: Square, durationMs: Long) {
        stopHoldRing()
        ringSquare = square
        ringProgress = 0f
        ringAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs.coerceAtLeast(1L)
            interpolator = LinearInterpolator()
            addUpdateListener {
                ringProgress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    fun stopHoldRing() {
        ringAnimator?.cancel()
        ringAnimator = null
        if (ringSquare != null) {
            ringSquare = null
            ringProgress = 0f
            invalidate()
        }
    }

    override fun onDetachedFromWindow() {
        ringAnimator?.cancel()
        ringAnimator = null
        super.onDetachedFromWindow()
    }

    fun render(newArrows: List<Arrow>, newPreview: Arrow?) {
        if (arrows == newArrows && previewArrow == newPreview) return
        arrows = newArrows
        previewArrow = newPreview
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val geom = geometry ?: return
        val (offsetX, offsetY) = computeAlignmentCompensation(geom)
        val needTranslate = offsetX != 0f || offsetY != 0f
        if (needTranslate) {
            canvas.save()
            canvas.translate(offsetX, offsetY)
        }
        for (arrow in arrows) {
            drawArrow(canvas, geom, arrow, isPreview = false)
        }
        previewArrow?.let { drawArrow(canvas, geom, it, isPreview = true) }
        drawHoldRing(canvas, geom)
        if (needTranslate) {
            canvas.restore()
        }
    }

    private fun drawHoldRing(canvas: Canvas, geom: BoardGeometry) {
        val square = ringSquare ?: return
        val (cx, cy) = geom.squareCenterLocal(square)
        val radius = geom.cellSize * 0.42f
        ringRect.set(cx - radius, cy - radius, cx + radius, cy + radius)
        ringPaint.color = arrowStyle.colorPreset.argb
        ringPaint.alpha = RING_ALPHA
        canvas.drawArc(ringRect, RING_START_ANGLE, 360f * ringProgress, false, ringPaint)
    }

    private fun drawArrow(
        canvas: Canvas,
        geom: BoardGeometry,
        arrow: Arrow,
        isPreview: Boolean,
    ) {
        val alphaMultiplier = if (isPreview) PREVIEW_ALPHA_SCALE else 1.0f
        val start = geom.squareCenterLocal(arrow.from)
        val end = geom.squareCenterLocal(arrow.to)
        val elbow = arrow.knightElbowSquare()
        if (elbow != null) {
            renderer.drawKnight(
                canvas = canvas,
                start = start,
                elbow = geom.squareCenterLocal(elbow),
                end = end,
                cellSize = geom.cellSize,
                style = arrowStyle,
                alphaMultiplier = alphaMultiplier,
            )
        } else {
            renderer.drawStraight(
                canvas = canvas,
                start = start,
                end = end,
                cellSize = geom.cellSize,
                style = arrowStyle,
                alphaMultiplier = alphaMultiplier,
            )
        }
    }

    /**
     * If the OS shifted this overlay window due to status bar or display cutout constraints,
     * returns the exact delta needed to keep drawing and touch mapping locked to [geom].
     */
    private fun computeAlignmentCompensation(geom: BoardGeometry): Pair<Float, Float> {
        if (!isAttachedToWindow) return 0f to 0f
        getLocationOnScreen(windowLoc)
        val dx = geom.left - windowLoc[0].toFloat()
        val dy = geom.top - windowLoc[1].toFloat()
        return dx to dy
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val geom = geometry ?: return false
        val (offsetX, offsetY) = computeAlignmentCompensation(geom)
        val square = geom.localPointToSquare(event.x - offsetX, event.y - offsetY)
        onCanvasMotion(event.actionMasked, square)
        return true
    }

    private companion object {
        const val RING_ALPHA = 235
        const val RING_START_ANGLE = -90f
        const val PREVIEW_ALPHA_SCALE = 0.72f
    }
}
