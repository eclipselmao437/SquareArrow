package com.squarearrow.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.min

/**
 * Built-in 8x8 chessboard used for the M0 gesture check and self-check preview.
 * Reports its exact on-screen rectangle and counts any touch that reaches the board.
 */
class BuiltInBoardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val lightPaint = Paint().apply { color = Color.parseColor("#EEEED2") }
    private val darkPaint = Paint().apply { color = Color.parseColor("#769656") }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#455A64")
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }

    private val localBoardRect = RectF()
    private val locationOnScreen = IntArray(2)

    var onBoardTouchLeaked: (() -> Unit)? = null
    var onScreenBoundsChanged: ((left: Float, top: Float, size: Float) -> Unit)? = null

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val size = min(w, h).toFloat()
        val left = (w - size) / 2f
        val top = (h - size) / 2f
        localBoardRect.set(left, top, left + size, top + size)
        post { emitScreenBounds() }
    }

    fun emitScreenBounds() {
        val size = localBoardRect.width()
        if (size <= 0f) return
        getLocationOnScreen(locationOnScreen)
        val screenLeft = locationOnScreen[0] + localBoardRect.left
        val screenTop = locationOnScreen[1] + localBoardRect.top
        onScreenBoundsChanged?.invoke(screenLeft, screenTop, size)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cell = localBoardRect.width() / 8f
        if (cell <= 0f) return
        for (row in 0 until 8) {
            for (col in 0 until 8) {
                val paint = if ((row + col) % 2 == 0) lightPaint else darkPaint
                val l = localBoardRect.left + col * cell
                val t = localBoardRect.top + row * cell
                canvas.drawRect(l, t, l + cell, t + cell, paint)
            }
        }
        canvas.drawRect(localBoardRect, borderPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && localBoardRect.contains(event.x, event.y)) {
            onBoardTouchLeaked?.invoke()
            return true
        }
        return super.onTouchEvent(event)
    }
}
