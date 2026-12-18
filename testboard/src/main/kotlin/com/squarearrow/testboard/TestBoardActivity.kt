package com.squarearrow.testboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.min

/**
 * Standalone fake chess app used for testing overlay alignment and touch pass-through.
 * Draws a crisp 8x8 board and logs every touch event that reaches the board.
 */
class TestBoardActivity : AppCompatActivity() {

    private lateinit var touchStatusView: TextView
    private var touchCount = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#1A1A1A"))
        }

        touchStatusView = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 14f
            setPadding(24, 24, 24, 24)
            text = "TestBoard ready — touches: 0"
        }

        val boardView = FakeChessBoardView(this) { action, x, y, file, rank ->
            if (action == MotionEvent.ACTION_DOWN) {
                touchCount++
            }
            val msg = "TOUCH action=$action x=${x.toInt()} y=${y.toInt()} sq=($file,$rank) total=$touchCount"
            Log.i(TAG, msg)
            touchStatusView.text = msg
        }

        root.addView(boardView)
        root.addView(touchStatusView)
        setContentView(root)
    }

    companion object {
        private const val TAG = "SquareArrowTestBoard"
    }
}

private class FakeChessBoardView(
    context: Context,
    private val onBoardTouch: (action: Int, x: Float, y: Float, file: Int, rank: Int) -> Unit,
) : View(context) {

    private val lightPaint = Paint().apply { color = Color.parseColor("#EEEED2") }
    private val darkPaint = Paint().apply { color = Color.parseColor("#769656") }
    private val boardRect = RectF()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val size = min(w, h).toFloat()
        val left = (w - size) / 2f
        val top = (h - size) / 2f
        boardRect.set(left, top, left + size, top + size)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cell = boardRect.width() / 8f
        if (cell <= 0f) return
        for (row in 0 until 8) {
            for (col in 0 until 8) {
                val paint = if ((row + col) % 2 == 0) lightPaint else darkPaint
                val l = boardRect.left + col * cell
                val t = boardRect.top + row * cell
                canvas.drawRect(l, t, l + cell, t + cell, paint)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!boardRect.contains(event.x, event.y)) return false
        val cell = boardRect.width() / 8f
        val file = ((event.x - boardRect.left) / cell).toInt().coerceIn(0, 7)
        val rank = (7 - ((event.y - boardRect.top) / cell).toInt()).coerceIn(0, 7)
        onBoardTouch(event.actionMasked, event.x, event.y, file, rank)
        return true
    }
}
