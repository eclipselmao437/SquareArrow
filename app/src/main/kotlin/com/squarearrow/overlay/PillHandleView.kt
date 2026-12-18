package com.squarearrow.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View

/**
 * Small floating draw handle ("the pill").
 * Supports Hold Mode (hold to enable drawing on canvas) and Move Mode (reposition pill),
 * and forwards ACTION_OUTSIDE for touch-to-clear.
 */
class PillHandleView(
    context: Context,
    private val onPillHoldChanged: (isDown: Boolean) -> Unit,
    private val onPillCancel: () -> Unit,
    private val onOutsideTouch: () -> Unit,
    private val onPillDragDelta: (dx: Float, dy: Float, finished: Boolean) -> Unit,
) : View(context) {

    var moveMode: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    private var isPressedState = false
    private var lastRawX = 0f
    private var lastRawY = 0f

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = Color.WHITE
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val pillRect = RectF()

    override fun onDraw(canvas: Canvas) {
        val pad = 4f
        pillRect.set(pad, pad, width - pad, height - pad)
        val radius = pillRect.height() / 2f

        bgPaint.color = when {
            moveMode -> Color.argb(230, 33, 150, 243)
            isPressedState -> Color.argb(235, 255, 170, 0)
            else -> Color.argb(210, 38, 50, 56)
        }
        canvas.drawRoundRect(pillRect, radius, radius, bgPaint)
        canvas.drawRoundRect(pillRect, radius, radius, borderPaint)

        textPaint.textSize = height * 0.34f
        val label = if (moveMode) "MOVE" else "HOLD"
        val baseline = height / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(label, width / 2f, baseline, textPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        return when {
            event.actionMasked == MotionEvent.ACTION_OUTSIDE -> {
                onOutsideTouch()
                false
            }
            moveMode -> handleMoveTouch(event)
            else -> handleHoldTouch(event)
        }
    }

    private fun handleHoldTouch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                isPressedState = true
                invalidate()
                onPillHoldChanged(true)
            }
            MotionEvent.ACTION_UP -> {
                isPressedState = false
                invalidate()
                onPillHoldChanged(false)
            }
            MotionEvent.ACTION_CANCEL -> {
                isPressedState = false
                invalidate()
                onPillCancel()
            }
        }
        return true
    }

    private fun handleMoveTouch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastRawX = event.rawX
                lastRawY = event.rawY
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - lastRawX
                val dy = event.rawY - lastRawY
                lastRawX = event.rawX
                lastRawY = event.rawY
                onPillDragDelta(dx, dy, false)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                moveMode = false
                onPillDragDelta(0f, 0f, true)
                return true
            }
        }
        return true
    }
}
