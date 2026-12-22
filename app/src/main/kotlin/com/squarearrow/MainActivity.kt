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
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.squarearrow.overlay.OverlayService
import com.squarearrow.settings.AppSettings
import com.squarearrow.settings.ArrowColorPreset
import com.squarearrow.settings.BoardThemePreset
import com.squarearrow.settings.DiagnosticLog
import com.squarearrow.settings.SettingsStore
import com.squarearrow.startup.AutoStartStateMachine
import com.squarearrow.startup.StartupInput
import com.squarearrow.startup.StartupStep
import com.squarearrow.ui.BuiltInBoardView
import com.squarearrow.ui.PlayTabController
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var settingsStore: SettingsStore
    private lateinit var playController: PlayTabController

    private lateinit var statusText: TextView
    private lateinit var bannerText: TextView
    private lateinit var openAppInfoButton: Button
    private lateinit var gestureStatusText: TextView
    private lateinit var builtInBoard: BuiltInBoardView
    private lateinit var toggleOverlayButton: Button
    private lateinit var skipGestureCheckButton: Button
    private lateinit var touchToClearSwitch: SwitchCompat

    private lateinit var tabPlayContainer: View
    private lateinit var tabOverlayContainer: View
    private lateinit var tabControlsContainer: View

    private lateinit var methodPillSwitch: SwitchCompat
    private lateinit var methodDoubleTapSwitch: SwitchCompat
    private lateinit var methodLongPressSwitch: SwitchCompat
    private lateinit var holdDelaySeekBar: SeekBar
    private lateinit var holdDelayValueText: TextView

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
        playController = PlayTabController(this).also { it.bind() }
        bindViews()
        setupBottomNav()
        setupOverlayControls()
        setupGestureControls()
    }

    override fun onResume() {
        super.onResume()
        syncControlsFromSettings()
        evaluateStartupFlow()
    }

    override fun onDestroy() {
        OverlayService.onArrowCommittedListener = null
        playController.shutdown()
        super.onDestroy()
    }

    private fun bindViews() {
        statusText = findViewById(R.id.statusText)
        bannerText = findViewById(R.id.bannerText)
        openAppInfoButton = findViewById(R.id.openAppInfoButton)
        gestureStatusText = findViewById(R.id.gestureStatusText)
        builtInBoard = findViewById(R.id.builtInBoard)
        toggleOverlayButton = findViewById(R.id.toggleOverlayButton)
        skipGestureCheckButton = findViewById(R.id.skipGestureCheckButton)
        touchToClearSwitch = findViewById(R.id.touchToClearSwitch)

        tabPlayContainer = findViewById(R.id.tabPlayContainer)
        tabOverlayContainer = findViewById(R.id.tabOverlayContainer)
        tabControlsContainer = findViewById(R.id.tabControlsContainer)

        methodPillSwitch = findViewById(R.id.methodPillSwitch)
        methodDoubleTapSwitch = findViewById(R.id.methodDoubleTapSwitch)
        methodLongPressSwitch = findViewById(R.id.methodLongPressSwitch)
        holdDelaySeekBar = findViewById(R.id.holdDelaySeekBar)
        holdDelayValueText = findViewById(R.id.holdDelayValueText)
    }

    private fun setupBottomNav() {
        val nav = findViewById<BottomNavigationView>(R.id.bottomNav)
        nav.setOnItemSelectedListener { item ->
            val target = when (item.itemId) {
                R.id.nav_play -> tabPlayContainer
                R.id.nav_overlay -> tabOverlayContainer
                else -> tabControlsContainer
            }
            listOf(tabPlayContainer, tabOverlayContainer, tabControlsContainer).forEach { view ->
                if (view == target) {
                    view.alpha = 0f
                    view.visibility = View.VISIBLE
                    view.animate().alpha(1f).setDuration(TAB_FADE_MS).start()
                } else {
                    view.visibility = View.GONE
                }
            }
            if (item.itemId == R.id.nav_overlay && gestureCheckActive) {
                builtInBoard.post { builtInBoard.emitScreenBounds() }
            }
            true
        }
    }

    private fun setupOverlayControls() {
        openAppInfoButton.setOnClickListener {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")),
            )
        }
        toggleOverlayButton.setOnClickListener {
            if (OverlayService.isRunning) {
                startService(Intent(this, OverlayService::class.java).setAction(OverlayService.ACTION_STOP))
            } else {
                startOverlayService()
            }
            updateServiceButtons()
        }
        findViewById<Button>(R.id.calibrateButton).setOnClickListener { launchCalibrationFlow() }
        findViewById<Button>(R.id.movePillButton).setOnClickListener {
            if (OverlayService.isRunning) {
                startService(Intent(this, OverlayService::class.java).setAction(OverlayService.ACTION_MOVE_PILL))
            }
        }
        skipGestureCheckButton.setOnClickListener {
            gestureCheckSkippedThisSession = true
            gestureCheckActive = false
            settingsStore.update { it.copy(lastGestureCheckVersionCode = BuildConfig.VERSION_CODE) }
            evaluateStartupFlow()
        }
        touchToClearSwitch.setOnCheckedChangeListener { _, isChecked ->
            settingsStore.update { it.copy(touchToClearEnabled = isChecked) }
            notifyOverlaySettingsChanged()
        }
        builtInBoard.onBoardTouchLeaked = {
            if (gestureCheckActive) {
                gestureTouchesLeaked++
                updateGestureCheckStatus()
            }
        }
        builtInBoard.onScreenBoundsChanged = { left, top, size ->
            if (gestureCheckActive && OverlayService.isRunning) {
                startService(
                    Intent(this, OverlayService::class.java).apply {
                        action = OverlayService.ACTION_SET_BOARD_BOUNDS
                        putExtra(OverlayService.EXTRA_BOARD_LEFT, left)
                        putExtra(OverlayService.EXTRA_BOARD_TOP, top)
                        putExtra(OverlayService.EXTRA_BOARD_SIZE, size)
                    },
                )
            }
        }
    }

    private fun launchCalibrationFlow() {
        if (!Settings.canDrawOverlays(this)) return
        ContextCompat.startForegroundService(
            this,
            Intent(this, OverlayService::class.java).apply {
                action = OverlayService.ACTION_START_CALIBRATION
                putExtra(OverlayService.EXTRA_START_IN_SWITCH_APP_MODE, true)
            },
        )
        val chessIntent = packageManager.getLaunchIntentForPackage("com.chess")
            ?: packageManager.getLaunchIntentForPackage("org.lichess.mobileapp")
        if (chessIntent != null) {
            chessIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(chessIntent)
        } else {
            moveTaskToBack(true)
        }
    }

    private fun setupGestureControls() {
        methodPillSwitch.setOnCheckedChangeListener { _, checked ->
            settingsStore.update { it.copy(pillHoldEnabled = checked) }
            notifyOverlaySettingsChanged()
        }
        methodDoubleTapSwitch.setOnCheckedChangeListener { _, checked ->
            settingsStore.update { it.copy(doubleTapDragEnabled = checked) }
            playController.playableBoard.doubleTapDragEnabled = checked
            notifyOverlaySettingsChanged()
        }
        methodLongPressSwitch.setOnCheckedChangeListener { _, checked ->
            settingsStore.update { it.copy(longPressBoardEnabled = checked) }
            playController.playableBoard.longPressBoardEnabled = checked
            notifyOverlaySettingsChanged()
        }
        holdDelaySeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val delayMs = (AppSettings.MIN_LONG_PRESS_MS + progress * HOLD_STEP_MS)
                    .coerceIn(AppSettings.MIN_LONG_PRESS_MS, AppSettings.MAX_LONG_PRESS_MS)
                holdDelayValueText.text = formatDelay(delayMs)
                if (fromUser) {
                    playController.playableBoard.longPressDelayMs = delayMs
                    settingsStore.update { it.copy(longPressDelayMs = delayMs) }
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = notifyOverlaySettingsChanged()
        })

        val themeButtons = listOf(
            R.id.themeEmeraldBtn to BoardThemePreset.EMERALD,
            R.id.themeWalnutBtn to BoardThemePreset.WALNUT,
            R.id.themeCyberBtn to BoardThemePreset.CYBER,
            R.id.themeObsidianBtn to BoardThemePreset.OBSIDIAN,
        )
        for ((id, preset) in themeButtons) {
            findViewById<Button>(id).setOnClickListener {
                settingsStore.update { it.copy(boardThemeKey = preset.key) }
                playController.playableBoard.boardTheme = preset
                updateThemeHighlights(preset)
            }
        }

        val colorButtons = listOf(
            R.id.colorAmberBtn to ArrowColorPreset.AMBER,
            R.id.colorEmeraldBtn to ArrowColorPreset.EMERALD,
            R.id.colorCyanBtn to ArrowColorPreset.CYAN,
            R.id.colorCrimsonBtn to ArrowColorPreset.CRIMSON,
        )
        for ((id, preset) in colorButtons) {
            findViewById<Button>(id).setOnClickListener {
                settingsStore.update { it.copy(arrowColorKey = preset.key) }
                playController.playableBoard.userArrowColor = preset
                updateColorHighlights(preset)
                notifyOverlaySettingsChanged()
            }
        }

        findViewById<Button>(R.id.shareLogButton).setOnClickListener {
            DiagnosticLog.share(this)
        }
    }

    private fun syncControlsFromSettings() {
        val settings = settingsStore.load()
        touchToClearSwitch.isChecked = settings.touchToClearEnabled
        methodPillSwitch.isChecked = settings.pillHoldEnabled
        methodDoubleTapSwitch.isChecked = settings.doubleTapDragEnabled
        methodLongPressSwitch.isChecked = settings.longPressBoardEnabled
        playController.playableBoard.doubleTapDragEnabled = settings.doubleTapDragEnabled
        playController.playableBoard.longPressBoardEnabled = settings.longPressBoardEnabled
        playController.playableBoard.longPressDelayMs = settings.longPressDelayMs
        playController.playableBoard.userArrowColor = settings.arrowColorPreset
        playController.playableBoard.boardTheme = settings.boardThemePreset

        val progress = ((settings.longPressDelayMs - AppSettings.MIN_LONG_PRESS_MS) / HOLD_STEP_MS)
            .coerceIn(0, holdDelaySeekBar.max)
        holdDelaySeekBar.progress = progress
        holdDelayValueText.text = formatDelay(settings.longPressDelayMs)
        updateThemeHighlights(settings.boardThemePreset)
        updateColorHighlights(settings.arrowColorPreset)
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
            StartupStep.NEED_OVERLAY_PERMISSION -> handleMissingOverlayPermission(decision.showRestrictedSettingsHint)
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
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
    }

    private fun showNotificationNoteIfNeeded(notificationsDenied: Boolean) {
        bannerText.visibility = if (notificationsDenied) View.VISIBLE else View.GONE
        if (notificationsDenied) {
            bannerText.text = getString(R.string.notifications_denied_note)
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
            "Gesture check finished: $gestureArrowsDrawn arrows drawn, $gestureTouchesLeaked touch(es) leaked."
        } else {
            "Gesture check passed: $gestureArrowsDrawn/5 arrows drawn with 0 leaked touches!"
        }
    }

    private fun updateGestureCheckStatus() {
        gestureStatusText.text =
            "${getString(R.string.gesture_check_instructions)}\n" +
            "Arrows: $gestureArrowsDrawn/$GESTURE_CHECK_TARGET • Leaked touches: $gestureTouchesLeaked"
    }

    private fun updateThemeHighlights(selected: BoardThemePreset) {
        val map = listOf(
            R.id.themeEmeraldBtn to BoardThemePreset.EMERALD,
            R.id.themeWalnutBtn to BoardThemePreset.WALNUT,
            R.id.themeCyberBtn to BoardThemePreset.CYBER,
            R.id.themeObsidianBtn to BoardThemePreset.OBSIDIAN,
        )
        for ((id, preset) in map) {
            findViewById<Button>(id).alpha = if (preset == selected) 1.0f else 0.55f
        }
    }

    private fun updateColorHighlights(selected: ArrowColorPreset) {
        val map = listOf(
            R.id.colorAmberBtn to ArrowColorPreset.AMBER,
            R.id.colorEmeraldBtn to ArrowColorPreset.EMERALD,
            R.id.colorCyanBtn to ArrowColorPreset.CYAN,
            R.id.colorCrimsonBtn to ArrowColorPreset.CRIMSON,
        )
        for ((id, preset) in map) {
            findViewById<Button>(id).alpha = if (preset == selected) 1.0f else 0.55f
        }
    }

    private fun notifyOverlaySettingsChanged() {
        if (OverlayService.isRunning) {
            startService(Intent(this, OverlayService::class.java).setAction(OverlayService.ACTION_UPDATE_SETTINGS))
        }
    }

    private fun startOverlayService() {
        if (!Settings.canDrawOverlays(this)) return
        ContextCompat.startForegroundService(
            this,
            Intent(this, OverlayService::class.java).setAction(OverlayService.ACTION_START),
        )
        updateServiceButtons()
    }

    private fun updateServiceButtons() {
        val running = OverlayService.isRunning
        statusText.text = getString(if (running) R.string.status_ready else R.string.status_idle)
        toggleOverlayButton.text = getString(
            if (running) R.string.btn_stop_overlay else R.string.btn_start_overlay,
        )
    }

    private fun formatDelay(ms: Int): String =
        if (ms >= 1000) String.format(Locale.US, "%.2f s", ms / 1000.0) else "$ms ms"

    companion object {
        private const val TAG = "MainActivity"
        private const val GESTURE_CHECK_TARGET = 5
        private const val HOLD_STEP_MS = 50
        private const val TAB_FADE_MS = 160L
    }
}
