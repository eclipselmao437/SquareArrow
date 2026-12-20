package com.squarearrow.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.squarearrow.R
import com.squarearrow.calibration.CalibrationGridView
import com.squarearrow.settings.DiagnosticLog
import com.squarearrow.settings.SettingsStore

/**
 * Displays a floating 4-corner calibration overlay directly on top of external chess apps
 * (Chess.com, Lichess, YouTube) so users can align the exact board bounds without leaving the app.
 */
class FloatingCalibrationController(
    private val context: Context,
    private val windowManager: WindowManager,
    private val settingsStore: SettingsStore,
    private val onBoundsSaved: (left: Float, top: Float, size: Float) -> Unit,
) {
    private var overlayView: View? = null

    fun show() {
        dismiss()
        val density = context.resources.displayMetrics.density
        val settings = settingsStore.load()
        val root = FrameLayout(context)
        val grid = CalibrationGridView(context)
        if (settings.hasManualBoard) {
            grid.setInitialBox(settings.boardLeft, settings.boardTop, settings.boardSize)
        }
        root.addView(
            grid,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        root.addView(
            buildTopBar(density, grid),
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP,
            ),
        )

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        )
        windowManager.addView(root, params)
        overlayView = root
    }

    fun dismiss() {
        overlayView?.let { runCatching { windowManager.removeViewImmediate(it) } }
        overlayView = null
    }

    private fun buildTopBar(density: Float, grid: CalibrationGridView): LinearLayout {
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(235, 11, 15, 20))
            val padH = (16 * density).toInt()
            setPadding(padH, (40 * density).toInt(), padH, (12 * density).toInt())
        }
        val title = TextView(context).apply {
            text = context.getString(R.string.calibration_instructions)
            setTextColor(Color.WHITE)
            textSize = 14f
        }
        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = (8 * density).toInt() }
        }
        val cancelBtn = Button(context).apply {
            text = context.getString(R.string.btn_cancel)
            setBackgroundColor(Color.parseColor("#1C2633"))
            setTextColor(Color.WHITE)
            setOnClickListener { dismiss() }
        }
        val saveBtn = Button(context).apply {
            text = context.getString(R.string.btn_save_calibration)
            setBackgroundColor(Color.parseColor("#22C55E"))
            setTextColor(Color.parseColor("#07130C"))
            setOnClickListener {
                val (left, top, size) = grid.currentBox()
                settingsStore.update { it.copy(boardLeft = left, boardTop = top, boardSize = size) }
                onBoundsSaved(left, top, size)
                DiagnosticLog.i("FloatingCalib", "Saved bounds: left=$left top=$top size=$size")
                dismiss()
            }
        }
        btnRow.addView(cancelBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        btnRow.addView(saveBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(title)
        bar.addView(btnRow)
        return bar
    }
}
