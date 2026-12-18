package com.squarearrow.calibration

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import androidx.appcompat.app.AppCompatActivity
import com.squarearrow.R
import com.squarearrow.overlay.OverlayService
import com.squarearrow.settings.DiagnosticLog
import com.squarearrow.settings.SettingsStore

class CalibrationActivity : AppCompatActivity() {

    private lateinit var settingsStore: SettingsStore
    private lateinit var gridView: CalibrationGridView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_calibration)

        settingsStore = SettingsStore(this)
        gridView = findViewById(R.id.calibrationGridView)

        val current = settingsStore.load()
        if (current.hasManualBoard) {
            gridView.setInitialBox(current.boardLeft, current.boardTop, current.boardSize)
        }

        findViewById<Button>(R.id.cancelCalibrationButton).setOnClickListener {
            finish()
        }

        findViewById<Button>(R.id.saveCalibrationButton).setOnClickListener {
            val (left, top, size) = gridView.currentBox()
            settingsStore.update {
                it.copy(boardLeft = left, boardTop = top, boardSize = size)
            }
            DiagnosticLog.i(TAG, "Manual calibration saved: left=$left top=$top size=$size")
            if (OverlayService.isRunning) {
                val updateIntent = Intent(this, OverlayService::class.java).apply {
                    action = OverlayService.ACTION_SET_BOARD_BOUNDS
                    putExtra(OverlayService.EXTRA_BOARD_LEFT, left)
                    putExtra(OverlayService.EXTRA_BOARD_TOP, top)
                    putExtra(OverlayService.EXTRA_BOARD_SIZE, size)
                }
                startService(updateIntent)
            }
            finish()
        }
    }

    companion object {
        private const val TAG = "CalibrationActivity"
    }
}
