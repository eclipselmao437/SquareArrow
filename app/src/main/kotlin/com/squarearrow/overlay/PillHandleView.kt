package com.squarearrow.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View

/**
 * Tactile floating draw handle ("the pill") with spring scale animation:
 * - Hold + drag 2nd finger to draw while held.
 * - Quick-tap to toggle one-finger Draw Lock mode (glows emerald).
 * - Double-tap the pill to open Floating Calibration right over your current chess app.
 */
class PillHandleView(
    context: Context,
    private val onPillHoldChanged: (isDown: Boolean) -> Unit,
    private val onPillQuickTap: () -> Unit,
    private val onPillDoubleTap: () -> Unit = {},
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
    private var lastQuickTapMs = 0L
    private var lastRawX = 0f
    private var lastRawY = 0f

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 7f
    }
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
        val pad = 5f
        pillRect.set(pad, pad, width - pad, height - pad)
        val radius = pillRect.height() / 2f

        bgPaint.color = when {
            moveMode -> Color.argb(240, 56, 189, 248)
            drawLocked -> Color.argb(245, 34, 197, 94)
            isPressedState -> Color.argb(245, 245, 158, 11)
            else -> Color.argb(232, 17, 25, 35)
        }
        borderPaint.color = when {
            moveMode -> Color.WHITE
            drawLocked -> Color.parseColor("#DCFCE7")
            isPressedState -> Color.parseColor("#FEF3C7")
            else -> Color.parseColor("#22C55E")
        }
        if (drawLocked || isPressedState) {
            glowPaint.color = if (drawLocked) Color.argb(90, 34, 197, 94) else Color.argb(95, 245, 158, 11)
            canvas.drawRoundRect(pillRect, radius, radius, glowPaint)
        }
        canvas.drawRoundRect(pillRect, radius, radius, bgPaint)
        canvas.drawRoundRect(pillRect, radius, radius, borderPaint)

        textPaint.color = if (drawLocked || isPressedState || moveMode) {
            Color.parseColor("#07130C")
        } else {
            Color.WHITE
        }
        textPaint.textSize = height * 0.32f
        val label = when {
            moveMode -> "MOVE"
            drawLocked -> "DRAW ON"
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
                animate().scaleX(0.93f).scaleY(0.93f).setDuration(80).start()
                invalidate()
                if (!drawLocked) {
                    onPillHoldChanged(true)
                }
            }
            MotionEvent.ACTION_UP -> {
                isPressedState = false
                val now = SystemClock.uptimeMillis()
                val elapsed = now - downAtMs
                animate().scaleX(1f).scaleY(1f).setDuration(110).start()
                invalidate()
                if (!drewDuringCurrentHold && elapsed <= QUICK_TAP_MAX_MS) {
                    if (now - lastQuickTapMs <= DOUBLE_TAP_WINDOW_MS) {
                        lastQuickTapMs = 0L
                        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        onPillDoubleTap()
                    } else {
                        lastQuickTapMs = now
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        onPillQuickTap()
                    }
                } else if (!drawLocked) {
                    onPillHoldChanged(false)
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                isPressedState = false
                animate().scaleX(1f).scaleY(1f).setDuration(90).start()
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
        private const val DOUBLE_TAP_WINDOW_MS = 380L
    }
}
