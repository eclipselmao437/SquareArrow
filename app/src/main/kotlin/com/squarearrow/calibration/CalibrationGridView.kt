package com.squarearrow.calibration

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot
import kotlin.math.min

/**
 * Interactive drag-box calibration view with an 8x8 grid preview and 4 corner resize handles.
 * Drag inside the box to move it, or drag any of the 4 corner handles to resize the square.
 */
class CalibrationGridView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private enum class DragMode { NONE, MOVE, RESIZE_TL, RESIZE_TR, RESIZE_BL, RESIZE_BR }

    private val boxRect = RectF()
    private var dragMode = DragMode.NONE
    private var lastX = 0f
    private var lastY = 0f
    private var initialized = false

    private val dimPaint = Paint().apply {
        color = Color.argb(120, 7, 11, 16)
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#22C55E")
        style = Paint.Style.STROKE
        strokeWidth = 6f
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(170, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val handleFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F59E0B")
        style = Paint.Style.FILL
    }
    private val handleStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }

    fun setInitialBox(left: Float, top: Float, size: Float) {
        if (size > 0f) {
            boxRect.set(left, top, left + size, top + size)
            initialized = true
            invalidate()
        }
    }

    fun currentBox(): Triple<Float, Float, Float> = Triple(boxRect.left, boxRect.top, boxRect.width())

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (!initialized && w > 0 && h > 0) {
            val size = min(w, h) * 0.92f
            val left = (w - size) / 2f
            val top = (h - size) / 2f
            boxRect.set(left, top, left + size, top + size)
            initialized = true
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (boxRect.width() <= 0f) return

        // Dim outside the board box so the underlying chessboard pops clearly
        canvas.drawRect(0f, 0f, width.toFloat(), boxRect.top, dimPaint)
        canvas.drawRect(0f, boxRect.bottom, width.toFloat(), height.toFloat(), dimPaint)
        canvas.drawRect(0f, boxRect.top, boxRect.left, boxRect.bottom, dimPaint)
        canvas.drawRect(boxRect.right, boxRect.top, width.toFloat(), boxRect.bottom, dimPaint)

        val cell = boxRect.width() / 8f
        for (i in 1 until 8) {
            val x = boxRect.left + i * cell
            val y = boxRect.top + i * cell
            canvas.drawLine(x, boxRect.top, x, boxRect.bottom, gridPaint)
            canvas.drawLine(boxRect.left, y, boxRect.right, y, gridPaint)
        }
        canvas.drawRect(boxRect, borderPaint)

        val corners = arrayOf(
            boxRect.left to boxRect.top,
            boxRect.right to boxRect.top,
            boxRect.left to boxRect.bottom,
            boxRect.right to boxRect.bottom,
        )
        for ((cx, cy) in corners) {
            canvas.drawCircle(cx, cy, HANDLE_RADIUS_PX, handleFillPaint)
            canvas.drawCircle(cx, cy, HANDLE_RADIUS_PX, handleStrokePaint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragMode = hitTest(event.x, event.y)
                lastX = event.x
                lastY = event.y
                return dragMode != DragMode.NONE
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - lastX
                val dy = event.y - lastY
                lastX = event.x
                lastY = event.y
                applyDrag(dx, dy)
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragMode = DragMode.NONE
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun hitTest(x: Float, y: Float): DragMode = when {
        dist(x, y, boxRect.left, boxRect.top) <= HANDLE_HIT_PX -> DragMode.RESIZE_TL
        dist(x, y, boxRect.right, boxRect.top) <= HANDLE_HIT_PX -> DragMode.RESIZE_TR
        dist(x, y, boxRect.left, boxRect.bottom) <= HANDLE_HIT_PX -> DragMode.RESIZE_BL
        dist(x, y, boxRect.right, boxRect.bottom) <= HANDLE_HIT_PX -> DragMode.RESIZE_BR
        boxRect.contains(x, y) -> DragMode.MOVE
        else -> DragMode.NONE
    }

    private fun applyDrag(dx: Float, dy: Float) {
        when (dragMode) {
            DragMode.MOVE -> moveBox(dx, dy)
            DragMode.RESIZE_BR -> resizeFromBottomRight((dx + dy) / 2f)
            DragMode.RESIZE_TL -> resizeFromTopLeft((-dx - dy) / 2f)
            DragMode.RESIZE_TR -> resizeFromTopRight((dx - dy) / 2f)
            DragMode.RESIZE_BL -> resizeFromBottomLeft((-dx + dy) / 2f)
            DragMode.NONE -> Unit
        }
    }

    private fun moveBox(dx: Float, dy: Float) {
        val size = boxRect.width()
        val newLeft = (boxRect.left + dx).coerceIn(0f, (width - size).coerceAtLeast(0f))
        val newTop = (boxRect.top + dy).coerceIn(0f, (height - size).coerceAtLeast(0f))
        boxRect.set(newLeft, newTop, newLeft + size, newTop + size)
    }

    private fun resizeFromBottomRight(delta: Float) {
        val maxSide = min(width - boxRect.left, height - boxRect.top).coerceAtLeast(MIN_BOX_SIZE_PX)
        val next = (boxRect.width() + delta).coerceIn(MIN_BOX_SIZE_PX, maxSide)
        boxRect.set(boxRect.left, boxRect.top, boxRect.left + next, boxRect.top + next)
    }

    private fun resizeFromTopLeft(delta: Float) {
        val anchorR = boxRect.right
        val anchorB = boxRect.bottom
        val maxSide = min(anchorR, anchorB).coerceAtLeast(MIN_BOX_SIZE_PX)
        val next = (boxRect.width() + delta).coerceIn(MIN_BOX_SIZE_PX, maxSide)
        boxRect.set(anchorR - next, anchorB - next, anchorR, anchorB)
    }

    private fun resizeFromTopRight(delta: Float) {
        val anchorL = boxRect.left
        val anchorB = boxRect.bottom
        val maxSide = min(width - anchorL, anchorB).coerceAtLeast(MIN_BOX_SIZE_PX)
        val next = (boxRect.width() + delta).coerceIn(MIN_BOX_SIZE_PX, maxSide)
        boxRect.set(anchorL, anchorB - next, anchorL + next, anchorB)
    }

    private fun resizeFromBottomLeft(delta: Float) {
        val anchorR = boxRect.right
        val anchorT = boxRect.top
        val maxSide = min(anchorR, height - anchorT).coerceAtLeast(MIN_BOX_SIZE_PX)
        val next = (boxRect.width() + delta).coerceIn(MIN_BOX_SIZE_PX, maxSide)
        boxRect.set(anchorR - next, anchorT, anchorR, anchorT + next)
    }

    private fun dist(x1: Float, y1: Float, x2: Float, y2: Float): Float =
        hypot((x1 - x2).toDouble(), (y1 - y2).toDouble()).toFloat()

    companion object {
        private const val HANDLE_RADIUS_PX = 24f
        private const val HANDLE_HIT_PX = 76f
        private const val MIN_BOX_SIZE_PX = 160f
    }
}
