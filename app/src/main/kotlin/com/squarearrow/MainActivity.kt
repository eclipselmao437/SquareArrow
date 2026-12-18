package com.squarearrow

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import com.squarearrow.calibration.CalibrationActivity
import com.squarearrow.overlay.OverlayService
import com.squarearrow.settings.DiagnosticLog
import com.squarearrow.settings.SettingsStore
import com.squarearrow.startup.AutoStartStateMachine
import com.squarearrow.startup.StartupInput
import com.squarearrow.startup.StartupStep
import com.squarearrow.ui.BuiltInBoardView

class MainActivity : AppCompatActivity() {

    private lateinit var settingsStore: SettingsStore
    private lateinit var statusText: TextView
    private lateinit var bannerText: TextView
    private lateinit var openAppInfoButton: Button
    private lateinit var gestureStatusText: TextView
    private lateinit var builtInBoard: BuiltInBoardView
    private lateinit var toggleOverlayButton: Button
    private lateinit var skipGestureCheckButton: Button
    private lateinit var touchToClearSwitch: SwitchCompat

    private var notificationAlreadyRequested = false
    private var overlaySettingsOpenedOnce = false
    private var gestureCheckSkippedThisSession = false
    private var gestureCheckActive = false
    private var gestureArrowsDrawn = 0
    private var gestureTouchesLeaked = 0

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        notificationAlreadyRequested = true
        DiagnosticLog.i(TAG, "POST_NOTIFICATIONS result: granted=$granted")
        evaluateStartupFlow()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        settingsStore = SettingsStore(this)
        statusText = findViewById(R.id.statusText)
        bannerText = findViewById(R.id.bannerText)
        openAppInfoButton = findViewById(R.id.openAppInfoButton)
        gestureStatusText = findViewById(R.id.gestureStatusText)
        builtInBoard = findViewById(R.id.builtInBoard)
        toggleOverlayButton = findViewById(R.id.toggleOverlayButton)
        skipGestureCheckButton = findViewById(R.id.skipGestureCheckButton)
        touchToClearSwitch = findViewById(R.id.touchToClearSwitch)

        setupControls()
    }

    override fun onResume() {
        super.onResume()
        syncControlsFromSettings()
        evaluateStartupFlow()
    }

    override fun onDestroy() {
        OverlayService.onArrowCommittedListener = null
        super.onDestroy()
    }

    private fun setupControls() {
        openAppInfoButton.setOnClickListener {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageName"),
            )
            startActivity(intent)
        }

        toggleOverlayButton.setOnClickListener {
            if (OverlayService.isRunning) {
                stopOverlayService()
            } else {
                startOverlayService()
            }
            updateServiceButtons()
        }

        findViewById<Button>(R.id.calibrateButton).setOnClickListener {
            startActivity(Intent(this, CalibrationActivity::class.java))
        }

        findViewById<Button>(R.id.movePillButton).setOnClickListener {
            if (OverlayService.isRunning) {
                startService(
                    Intent(this, OverlayService::class.java).setAction(OverlayService.ACTION_MOVE_PILL),
                )
            }
        }

        skipGestureCheckButton.setOnClickListener {
            gestureCheckSkippedThisSession = true
            gestureCheckActive = false
            settingsStore.update { it.copy(lastGestureCheckVersionCode = BuildConfig.VERSION_CODE) }
            DiagnosticLog.i(TAG, "Gesture check skipped by user")
            evaluateStartupFlow()
        }

        touchToClearSwitch.setOnCheckedChangeListener { _, isChecked ->
            settingsStore.update { it.copy(touchToClearEnabled = isChecked) }
            if (OverlayService.isRunning) {
                startService(
                    Intent(this, OverlayService::class.java).setAction(OverlayService.ACTION_UPDATE_SETTINGS),
                )
            }
        }

        findViewById<Button>(R.id.shareLogButton).setOnClickListener {
            DiagnosticLog.share(this)
        }

        builtInBoard.onBoardTouchLeaked = {
            if (gestureCheckActive) {
                gestureTouchesLeaked++
                DiagnosticLog.i(TAG, "Gesture check: touch leaked to board (leaks=$gestureTouchesLeaked)")
                updateGestureCheckStatus()
            }
        }

        builtInBoard.onScreenBoundsChanged = { left, top, size ->
            if (gestureCheckActive && OverlayService.isRunning) {
                sendBoardBoundsToService(left, top, size)
            }
        }
    }

    private fun syncControlsFromSettings() {
        val settings = settingsStore.load()
        touchToClearSwitch.isChecked = settings.touchToClearEnabled
        updateServiceButtons()
    }

    private fun evaluateStartupFlow() {
        val settings = settingsStore.load()
        val hasOverlay = Settings.canDrawOverlays(this)
        val hasNotif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        val decision = AutoStartStateMachine.evaluate(
            StartupInput(
                sdkInt = Build.VERSION.SDK_INT,
                hasOverlayPermission = hasOverlay,
                hasNotificationPermission = hasNotif,
                notificationPermissionAlreadyRequested = notificationAlreadyRequested,
                currentVersionCode = BuildConfig.VERSION_CODE,
                lastGestureCheckVersionCode = settings.lastGestureCheckVersionCode,
                gestureCheckSkippedThisSession = gestureCheckSkippedThisSession,
            ),
        )

        when (decision.step) {
            StartupStep.NEED_OVERLAY_PERMISSION -> handleMissingOverlayPermission(
                showRestrictedHint = decision.showRestrictedSettingsHint,
            )
            StartupStep.NEED_NOTIFICATION_PERMISSION -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            StartupStep.GESTURE_CHECK -> {
                showNotificationNoteIfNeeded(decision.notificationsDeniedContinueInApp)
                openAppInfoButton.visibility = View.GONE
                startOverlayService()
                beginGestureCheck()
            }
            StartupStep.READY -> {
                showNotificationNoteIfNeeded(decision.notificationsDeniedContinueInApp)
                openAppInfoButton.visibility = View.GONE
                skipGestureCheckButton.visibility = View.GONE
                gestureCheckActive = false
                OverlayService.onArrowCommittedListener = null
                startOverlayService()
                updateServiceButtons()
            }
        }
    }

    private fun handleMissingOverlayPermission(showRestrictedHint: Boolean) {
        bannerText.visibility = View.VISIBLE
        bannerText.text = if (showRestrictedHint) {
            "${getString(R.string.overlay_permission_reason)}\n\n${getString(R.string.restricted_settings_hint)}"
        } else {
            getString(R.string.overlay_permission_reason)
        }
        openAppInfoButton.visibility = if (showRestrictedHint) View.VISIBLE else View.GONE

        if (!overlaySettingsOpenedOnce) {
            overlaySettingsOpenedOnce = true
            DiagnosticLog.i(TAG, "Opening overlay permission settings automatically")
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName"),
            )
            startActivity(intent)
        }
    }

    private fun showNotificationNoteIfNeeded(notificationsDenied: Boolean) {
        if (notificationsDenied) {
            bannerText.visibility = View.VISIBLE
            bannerText.text = getString(R.string.notifications_denied_note)
        } else {
            bannerText.visibility = View.GONE
        }
    }

    private fun beginGestureCheck() {
        gestureCheckActive = true
        skipGestureCheckButton.visibility = View.VISIBLE
        builtInBoard.emitScreenBounds()
        updateGestureCheckStatus()

        OverlayService.onArrowCommittedListener = {
            if (gestureCheckActive) {
                runOnUiThread {
                    gestureArrowsDrawn++
                    DiagnosticLog.i(
                        TAG,
                        "Gesture check progress: arrows=$gestureArrowsDrawn/$GESTURE_CHECK_TARGET leaks=$gestureTouchesLeaked",
                    )
                    if (gestureArrowsDrawn >= GESTURE_CHECK_TARGET) {
                        finishGestureCheck()
                    } else {
                        updateGestureCheckStatus()
                    }
                }
            }
        }
    }

    private fun finishGestureCheck() {
        gestureCheckActive = false
        OverlayService.onArrowCommittedListener = null
        val hadLeak = gestureTouchesLeaked > 0
        settingsStore.update {
            it.copy(
                lastGestureCheckVersionCode = BuildConfig.VERSION_CODE,
                oneArrowMode = if (hadLeak) true else it.oneArrowMode,
            )
        }
        skipGestureCheckButton.visibility = View.GONE
        gestureStatusText.text = if (hadLeak) {
            "Gesture check finished: $gestureArrowsDrawn arrows drawn, $gestureTouchesLeaked touch(es) leaked. " +
                "Defaulted to one-arrow mode for safety."
        } else {
            "Gesture check passed: $gestureArrowsDrawn/5 arrows reached the canvas with 0 leaked touches."
        }
        DiagnosticLog.i(TAG, gestureStatusText.text.toString())
    }

    private fun updateGestureCheckStatus() {
        gestureStatusText.text =
            "${getString(R.string.gesture_check_instructions)}\n" +
            "Arrows: $gestureArrowsDrawn/$GESTURE_CHECK_TARGET • Leaked touches: $gestureTouchesLeaked"
    }

    private fun startOverlayService() {
        if (!Settings.canDrawOverlays(this)) return
        val intent = Intent(this, OverlayService::class.java).setAction(OverlayService.ACTION_START)
        ContextCompat.startForegroundService(this, intent)
        updateServiceButtons()
    }

    private fun stopOverlayService() {
        startService(Intent(this, OverlayService::class.java).setAction(OverlayService.ACTION_STOP))
        updateServiceButtons()
    }

    private fun sendBoardBoundsToService(left: Float, top: Float, size: Float) {
        val intent = Intent(this, OverlayService::class.java).apply {
            action = OverlayService.ACTION_SET_BOARD_BOUNDS
            putExtra(OverlayService.EXTRA_BOARD_LEFT, left)
            putExtra(OverlayService.EXTRA_BOARD_TOP, top)
            putExtra(OverlayService.EXTRA_BOARD_SIZE, size)
        }
        startService(intent)
    }

    private fun updateServiceButtons() {
        val running = OverlayService.isRunning
        statusText.text = getString(if (running) R.string.status_ready else R.string.status_idle)
        toggleOverlayButton.text = getString(
            if (running) R.string.btn_stop_overlay else R.string.btn_start_overlay,
        )
    }

    companion object {
        private const val TAG = "MainActivity"
        private const val GESTURE_CHECK_TARGET = 5
    }
}
