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
 * - Quick-tap to toggle Draw Mode (glows emerald and shows how to start an arrow).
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

    /** Short text shown while Draw Mode is on, telling the user how to start an arrow. */
    var lockHint: String = "DRAW ON"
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

        bgPaint.color = backgroundColor()
        borderPaint.color = borderColor()
        if (drawLocked || isPressedState) {
            glowPaint.color = if (drawLocked) COLOR_GLOW_LOCKED else COLOR_GLOW_PRESSED
            canvas.drawRoundRect(pillRect, radius, radius, glowPaint)
        }
        canvas.drawRoundRect(pillRect, radius, radius, bgPaint)
        canvas.drawRoundRect(pillRect, radius, radius, borderPaint)

        textPaint.color = if (drawLocked || isPressedState || moveMode) COLOR_TEXT_DARK else Color.WHITE
        val label = currentLabel()
        textPaint.textSize = height * 0.32f
        val maxTextWidth = pillRect.width() - 2 * pad - radius * 0.4f
        val measured = textPaint.measureText(label)
        if (measured > maxTextWidth) {
            textPaint.textSize *= maxTextWidth / measured
        }
        val baseline = height / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(label, width / 2f, baseline, textPaint)
    }

    private fun backgroundColor(): Int = when {
        moveMode -> COLOR_BG_MOVE
        drawLocked -> COLOR_BG_LOCKED
        isPressedState -> COLOR_BG_PRESSED
        else -> COLOR_BG_IDLE
    }

    private fun borderColor(): Int = when {
        moveMode -> Color.WHITE
        drawLocked -> COLOR_BORDER_LOCKED
        isPressedState -> COLOR_BORDER_PRESSED
        else -> COLOR_BORDER_IDLE
    }

    private fun currentLabel(): String = when {
        moveMode -> "MOVE"
        drawLocked -> lockHint
        isPressedState -> "DRAW"
        else -> "ARROWS"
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

        // Parsed once instead of on every frame.
        private val COLOR_BG_MOVE = Color.argb(240, 56, 189, 248)
        private val COLOR_BG_LOCKED = Color.argb(245, 34, 197, 94)
        private val COLOR_BG_PRESSED = Color.argb(245, 245, 158, 11)
        private val COLOR_BG_IDLE = Color.argb(232, 17, 25, 35)
        private val COLOR_BORDER_LOCKED = Color.parseColor("#DCFCE7")
        private val COLOR_BORDER_PRESSED = Color.parseColor("#FEF3C7")
        private val COLOR_BORDER_IDLE = Color.parseColor("#22C55E")
        private val COLOR_GLOW_LOCKED = Color.argb(90, 34, 197, 94)
        private val COLOR_GLOW_PRESSED = Color.argb(95, 245, 158, 11)
        private val COLOR_TEXT_DARK = Color.parseColor("#07130C")
    }
}
