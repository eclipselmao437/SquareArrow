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
 * Two-stage floating calibration overlay:
 * - Stage 1 (optional "Switch App" banner): compact top bar that does NOT block the screen so you
 *   can freely open Chess.com / Lichess / YouTube and get to your chessboard first.
 * - Stage 2 ("Align Grid"): full-screen 4-corner calibration grid with one-tap "Snap Full Width",
 *   "Switch App", "Cancel", and "Save".
 */
class FloatingCalibrationController(
    private val context: Context,
    private val windowManager: WindowManager,
    private val settingsStore: SettingsStore,
    private val onBoundsSaved: (left: Float, top: Float, size: Float) -> Unit,
) {
    private var overlayView: View? = null

    fun show(startInSwitchAppMode: Boolean = false) {
        if (startInSwitchAppMode) {
            showSwitchAppBanner()
        } else {
            showGridAligner()
        }
    }

    fun dismiss() {
        overlayView?.let { runCatching { windowManager.removeViewImmediate(it) } }
        overlayView = null
    }

    private fun showSwitchAppBanner() {
        dismiss()
        val density = context.resources.displayMetrics.density
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(242, 11, 18, 26))
            val padH = (16 * density).toInt()
            setPadding(padH, (36 * density).toInt(), padH, (12 * density).toInt())
        }
        val hint = TextView(context).apply {
            text = "Open Chess.com or Lichess to a live board, then tap Align Grid."
            setTextColor(Color.WHITE)
            textSize = 13f
        }
        val row = LinearLayout(context).apply {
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
        val alignBtn = Button(context).apply {
            text = "Align Grid Now"
            setBackgroundColor(Color.parseColor("#22C55E"))
            setTextColor(Color.parseColor("#07130C"))
            setOnClickListener { showGridAligner() }
        }
        row.addView(cancelBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(alignBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.4f))
        bar.addView(hint)
        bar.addView(row)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP
        }
        windowManager.addView(bar, params)
        overlayView = bar
    }

    private fun showGridAligner() {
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
            buildAlignTopBar(density, grid),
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

    private fun buildAlignTopBar(density: Float, grid: CalibrationGridView): LinearLayout {
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(240, 11, 15, 20))
            val padH = (14 * density).toInt()
            setPadding(padH, (38 * density).toInt(), padH, (10 * density).toInt())
        }
        val title = TextView(context).apply {
            text = "Drag corners or box over your chessboard, or tap Snap Width."
            setTextColor(Color.WHITE)
            textSize = 13f
        }
        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = (6 * density).toInt() }
        }
        val switchBtn = Button(context).apply {
            text = "Switch App"
            textSize = 12f
            setBackgroundColor(Color.parseColor("#1C2633"))
            setTextColor(Color.parseColor("#38BDF8"))
            setOnClickListener { showSwitchAppBanner() }
        }
        val snapBtn = Button(context).apply {
            text = "Snap Full Width"
            textSize = 12f
            setBackgroundColor(Color.parseColor("#1C2633"))
            setTextColor(Color.parseColor("#F59E0B"))
            setOnClickListener {
                val screenW = context.resources.displayMetrics.widthPixels.toFloat()
                val (_, curTop, _) = grid.currentBox()
                grid.setInitialBox(0f, curTop, screenW)
            }
        }
        topRow.addView(switchBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        topRow.addView(snapBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val bottomRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = (6 * density).toInt() }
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
        bottomRow.addView(cancelBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        bottomRow.addView(saveBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.3f))

        bar.addView(title)
        bar.addView(topRow)
        bar.addView(bottomRow)
        return bar
    }
}
