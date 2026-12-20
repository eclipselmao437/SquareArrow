package com.squarearrow.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View

/**
 * Floating draw handle ("the pill").
 * - Hold with one finger + drag with a second finger to draw while held.
 * - Quick-tap (< 240 ms without drawing) to toggle one-finger Draw Lock mode.
 * - Move Mode repositions the pill anywhere on screen.
 */
class PillHandleView(
    context: Context,
    private val onPillHoldChanged: (isDown: Boolean) -> Unit,
    private val onPillQuickTap: () -> Unit,
    private val onPillCancel: () -> Unit,
    private val onOutsideTouch: () -> Unit,
    private val onPillDragDelta: (dx: Float, dy: Float, finished: Boolean) -> Unit,
) : View(context) {

    var moveMode: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var drawLocked: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var drewDuringCurrentHold: Boolean = false

    private var isPressedState = false
    private var downAtMs = 0L
    private var lastRawX = 0f
    private var lastRawY = 0f

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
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
            moveMode -> Color.argb(235, 56, 189, 248)
            drawLocked -> Color.argb(240, 34, 197, 94)
            isPressedState -> Color.argb(240, 245, 158, 11)
            else -> Color.argb(225, 20, 27, 36)
        }
        borderPaint.color = when {
            moveMode -> Color.WHITE
            drawLocked -> Color.parseColor("#BBF7D0")
            isPressedState -> Color.parseColor("#FEF3C7")
            else -> Color.parseColor("#22C55E")
        }
        canvas.drawRoundRect(pillRect, radius, radius, bgPaint)
        canvas.drawRoundRect(pillRect, radius, radius, borderPaint)

        textPaint.color = if (drawLocked || isPressedState || moveMode) {
            Color.parseColor("#07130C")
        } else {
            Color.WHITE
        }
        textPaint.textSize = height * 0.34f
        val label = when {
            moveMode -> "MOVE"
            drawLocked -> "DRAW"
            isPressedState -> "DRAW"
            else -> "ARROWS"
        }
        val baseline = height / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(label, width / 2f, baseline, textPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean = when {
        event.actionMasked == MotionEvent.ACTION_OUTSIDE -> {
            onOutsideTouch()
            false
        }
        moveMode -> handleMoveTouch(event)
        else -> handlePillTouch(event)
    }

    private fun handlePillTouch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                isPressedState = true
                downAtMs = SystemClock.uptimeMillis()
                drewDuringCurrentHold = false
                invalidate()
                if (!drawLocked) {
                    onPillHoldChanged(true)
                }
            }
            MotionEvent.ACTION_UP -> {
                isPressedState = false
                val elapsed = SystemClock.uptimeMillis() - downAtMs
                invalidate()
                if (drawLocked) {
                    onPillQuickTap()
                } else if (!drewDuringCurrentHold && elapsed <= QUICK_TAP_MAX_MS) {
                    onPillQuickTap()
                } else {
                    onPillHoldChanged(false)
                }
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
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - lastRawX
                val dy = event.rawY - lastRawY
                lastRawX = event.rawX
                lastRawY = event.rawY
                onPillDragDelta(dx, dy, false)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                moveMode = false
                onPillDragDelta(0f, 0f, true)
            }
        }
        return true
    }

    companion object {
        private const val QUICK_TAP_MAX_MS = 260L
    }
}
