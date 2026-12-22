package com.squarearrow.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import com.squarearrow.settings.ArrowStyle
import com.squarearrow.settings.BoardThemePreset

/**
 * Compact live preview of a straight arrow and a knight arrow over a 6x2 chessboard strip,
 * updating in real time as the user adjusts arrow color, width, opacity, and tip size.
 */
class ArrowPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var arrowStyle: ArrowStyle = ArrowStyle()
        set(value) {
            field = value
            invalidate()
        }

    var boardTheme: BoardThemePreset = BoardThemePreset.EMERALD
        set(value) {
            field = value
            lightPaint.color = value.lightColor
            darkPaint.color = value.darkColor
            borderPaint.color = value.borderColor
            invalidate()
        }

    private val renderer = ArrowRenderer()
    private val lightPaint = Paint().apply { color = boardTheme.lightColor }
    private val darkPaint = Paint().apply { color = boardTheme.darkColor }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = boardTheme.borderColor
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        val cols = 6
        val rows = 2
        val cell = minOf(width / cols.toFloat(), height / rows.toFloat())
        val boardW = cell * cols
        val boardH = cell * rows
        val originX = (width - boardW) / 2f
        val originY = (height - boardH) / 2f

        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val paint = if ((r + c) % 2 == 0) lightPaint else darkPaint
                val l = originX + c * cell
                val t = originY + r * cell
                canvas.drawRect(l, t, l + cell, t + cell, paint)
            }
        }
        canvas.drawRect(originX + 1.5f, originY + 1.5f, originX + boardW - 1.5f, originY + boardH - 1.5f, borderPaint)

        // Straight diagonal arrow on left half: (col 0, row 1) -> (col 2, row 0)
        val sStart = (originX + 0.5f * cell) to (originY + 1.5f * cell)
        val sEnd = (originX + 2.5f * cell) to (originY + 0.5f * cell)
        val spec = ArrowDrawSpec(cellSize = cell, style = arrowStyle)
        renderer.drawStraight(canvas, sStart, sEnd, spec)

        // L-shaped knight arrow on right half: (col 3, row 1) -> elbow (col 5, row 1) -> (col 5, row 0)
        val kStart = (originX + 3.5f * cell) to (originY + 1.5f * cell)
        val kElbow = (originX + 5.5f * cell) to (originY + 1.5f * cell)
        val kEnd = (originX + 5.5f * cell) to (originY + 0.5f * cell)
        renderer.drawKnight(canvas, kStart, kElbow, kEnd, spec)
    }
}
