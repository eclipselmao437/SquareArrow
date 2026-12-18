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
 * Interactive drag-box calibration view with an 8x8 grid preview.
 * Drag inside the box to move it, or drag the bottom-right handle to resize the square.
 */
class CalibrationGridView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private enum class DragMode { NONE, MOVE, RESIZE }

    private val boxRect = RectF()
    private var dragMode = DragMode.NONE
    private var lastX = 0f
    private var lastY = 0f
    private var initialized = false

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFAB00")
        style = Paint.Style.STROKE
        strokeWidth = 6f
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(180, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFAB00")
        style = Paint.Style.FILL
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
            val size = min(w, h) * 0.85f
            val left = (w - size) / 2f
            val top = (h - size) / 2f
            boxRect.set(left, top, left + size, top + size)
            initialized = true
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (boxRect.width() <= 0f) return
        val cell = boxRect.width() / 8f
        for (i in 1 until 8) {
            val x = boxRect.left + i * cell
            val y = boxRect.top + i * cell
            canvas.drawLine(x, boxRect.top, x, boxRect.bottom, gridPaint)
            canvas.drawLine(boxRect.left, y, boxRect.right, y, gridPaint)
        }
        canvas.drawRect(boxRect, borderPaint)
        canvas.drawCircle(boxRect.right, boxRect.bottom, HANDLE_RADIUS_PX, handlePaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val distToCorner = hypot(
                    (event.x - boxRect.right).toDouble(),
                    (event.y - boxRect.bottom).toDouble(),
                ).toFloat()
                dragMode = when {
                    distToCorner <= HANDLE_HIT_PX -> DragMode.RESIZE
                    boxRect.contains(event.x, event.y) -> DragMode.MOVE
                    else -> DragMode.NONE
                }
                lastX = event.x
                lastY = event.y
                return dragMode != DragMode.NONE
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - lastX
                val dy = event.y - lastY
                lastX = event.x
                lastY = event.y
                when (dragMode) {
                    DragMode.MOVE -> moveBox(dx, dy)
                    DragMode.RESIZE -> resizeBox(dx, dy)
                    DragMode.NONE -> return false
                }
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

    private fun moveBox(dx: Float, dy: Float) {
        val size = boxRect.width()
        val newLeft = (boxRect.left + dx).coerceIn(0f, (width - size).coerceAtLeast(0f))
        val newTop = (boxRect.top + dy).coerceIn(0f, (height - size).coerceAtLeast(0f))
        boxRect.set(newLeft, newTop, newLeft + size, newTop + size)
    }

    private fun resizeBox(dx: Float, dy: Float) {
        val delta = (dx + dy) / 2f
        val maxSide = min(width - boxRect.left, height - boxRect.top).coerceAtLeast(MIN_BOX_SIZE_PX)
        val nextSize = (boxRect.width() + delta).coerceIn(MIN_BOX_SIZE_PX, maxSide)
        boxRect.set(boxRect.left, boxRect.top, boxRect.left + nextSize, boxRect.top + nextSize)
    }

    companion object {
        private const val HANDLE_RADIUS_PX = 24f
        private const val HANDLE_HIT_PX = 72f
        private const val MIN_BOX_SIZE_PX = 160f
    }
}
