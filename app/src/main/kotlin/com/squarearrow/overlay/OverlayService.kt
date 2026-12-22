package com.squarearrow.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.hardware.input.InputManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.WindowInsets
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.squarearrow.MainActivity
import com.squarearrow.R
import com.squarearrow.model.Arrow
import com.squarearrow.model.BoardGeometry
import com.squarearrow.model.Square
import com.squarearrow.settings.DiagnosticLog
import com.squarearrow.settings.SettingsStore
import kotlin.math.min

/**
 * Foreground overlay service managing:
 * 1) Canvas window: exact board size & position, pass-through while idle, FLAG_SPLIT_TOUCH when active.
 * 2) Pill window: Hold + Quick-Tap Draw Lock + Double-Tap instant calibration + Move Mode.
 * 3) Two-stage floating calibration overlay via FloatingCalibrationController.
 */
class OverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var settingsStore: SettingsStore
    private lateinit var calibrationController: FloatingCalibrationController
    private val mainHandler = Handler(Looper.getMainLooper())

    private var canvasView: ArrowCanvasView? = null
    private var canvasParams: WindowManager.LayoutParams? = null
    private var pillView: PillHandleView? = null
    private var pillParams: WindowManager.LayoutParams? = null

    private var gestureState = GestureState()
    private var screenOffReceiverRegistered = false

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                DiagnosticLog.i(TAG, "Screen off — forcing pass-through")
                dispatchGesture(GestureEvent.Cancel(CancelReason.SCREEN_OFF, SystemClock.uptimeMillis()))
            }
        }
    }

    // Only runs while the canvas is catching touches, so an idle overlay costs no wake-ups.
    private val watchdogRunnable = object : Runnable {
        override fun run() {
            dispatchGesture(GestureEvent.WatchdogTick(SystemClock.uptimeMillis()))
            if (gestureState.canvasTouchable) {
                mainHandler.postDelayed(this, WATCHDOG_INTERVAL_MS)
            }
        }
    }

    private val holdElapsedRunnable = Runnable {
        dispatchGesture(GestureEvent.HoldElapsed(SystemClock.uptimeMillis()))
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WindowManager::class.java)
        settingsStore = SettingsStore(this)
        calibrationController = FloatingCalibrationController(
            context = this,
            windowManager = windowManager,
            settingsStore = settingsStore,
            onBoundsSaved = { left, top, size -> applyBoardBounds(left, top, size) },
        )
        isRunning = true
        ContextCompat.registerReceiver(
            this,
            screenOffReceiver,
            IntentFilter(Intent.ACTION_SCREEN_OFF),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        screenOffReceiverRegistered = true
        DiagnosticLog.i(TAG, "OverlayService created")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        handleControlAction(intent)?.let { return it }

        if (!Settings.canDrawOverlays(this)) {
            DiagnosticLog.i(TAG, "Overlay permission missing — stopping service")
            stopSelf()
            return START_NOT_STICKY
        }

        if (!startAsForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }
        val settings = settingsStore.load()
        gestureState = GestureState(
            touchToClearEnabled = settings.touchToClearEnabled,
            methods = settings.toDrawMethods(),
        )
        ensureWindowsAttached(
            boardLeft = settings.boardLeft,
            boardTop = settings.boardTop,
            boardSize = settings.boardSize,
            savedPillX = settings.pillX,
            savedPillY = settings.pillY,
        )
        canvasView?.setArrowColor(settings.arrowColorPreset)
        pillView?.lockHint = gestureState.methods.lockHint
        mainHandler.removeCallbacks(watchdogRunnable)
        return START_STICKY
    }

    private fun handleControlAction(intent: Intent?): Int? = when (intent?.action) {
        ACTION_STOP -> {
            stopSelf()
            START_NOT_STICKY
        }
        ACTION_MOVE_PILL -> {
            pillView?.moveMode = true
            START_STICKY
        }
        ACTION_START_CALIBRATION -> {
            if (Settings.canDrawOverlays(this) && startAsForeground()) {
                val switchFirst = intent.getBooleanExtra(EXTRA_START_IN_SWITCH_APP_MODE, false)
                calibrationController.show(startInSwitchAppMode = switchFirst)
            }
            START_STICKY
        }
        ACTION_UPDATE_SETTINGS -> {
            val settings = settingsStore.load()
            dispatchGesture(GestureEvent.SetTouchToClear(settings.touchToClearEnabled))
            dispatchGesture(GestureEvent.SetMethods(settings.toDrawMethods()))
            pillView?.lockHint = settings.toDrawMethods().lockHint
            canvasView?.setArrowColor(settings.arrowColorPreset)
            applyBoardBounds(settings.boardLeft, settings.boardTop, settings.boardSize)
            START_STICKY
        }
        ACTION_SET_BOARD_BOUNDS -> {
            val size = intent.getFloatExtra(EXTRA_BOARD_SIZE, 0f)
            if (size > 0f) {
                applyBoardBounds(
                    intent.getFloatExtra(EXTRA_BOARD_LEFT, 0f),
                    intent.getFloatExtra(EXTRA_BOARD_TOP, 240f),
                    size,
                )
            }
            START_STICKY
        }
        else -> null
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        dispatchGesture(GestureEvent.Cancel(CancelReason.ROTATION, SystemClock.uptimeMillis()))
        val view = pillView ?: return
        val params = pillParams ?: return
        val clamped = clampPillCoordinates(params.x, params.y, params.width, params.height)
        params.x = clamped.first
        params.y = clamped.second
        windowManager.updateViewLayout(view, params)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(watchdogRunnable)
        mainHandler.removeCallbacks(holdElapsedRunnable)
        dispatchGesture(GestureEvent.Cancel(CancelReason.SERVICE_RESTART, SystemClock.uptimeMillis()))
        calibrationController.dismiss()
        detachWindows()
        if (screenOffReceiverRegistered) {
            unregisterReceiver(screenOffReceiver)
            screenOffReceiverRegistered = false
        }
        isRunning = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * Returns false when Android refuses to start the foreground service (for example a sticky
     * restart from the background on Android 12+), so the caller can stop cleanly instead of crashing.
     */
    private fun startAsForeground(): Boolean {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notif_channel_name),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        return try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), serviceType)
            true
        } catch (e: IllegalStateException) {
            DiagnosticLog.i(TAG, "Foreground start refused: ${e.javaClass.simpleName}")
            false
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val calibrateIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, OverlayService::class.java).setAction(ACTION_START_CALIBRATION),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val movePillIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, OverlayService::class.java).setAction(ACTION_MOVE_PILL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this,
            3,
            Intent(this, OverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_arrow)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(getString(R.string.notif_text))
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(0, getString(R.string.notif_action_calibrate), calibrateIntent)
            .addAction(0, getString(R.string.notif_action_move_pill), movePillIntent)
            .addAction(0, getString(R.string.notif_action_stop), stopIntent)
            .build()
    }

    private fun ensureWindowsAttached(
        boardLeft: Float,
        boardTop: Float,
        boardSize: Float,
        savedPillX: Float,
        savedPillY: Float,
    ) {
        val (screenW, screenH) = screenDimensions()
        val resolvedSize = if (boardSize > 0f) boardSize else screenW.toFloat()
        val resolvedLeft = if (boardSize > 0f) boardLeft else 0f
        val resolvedTop = if (boardSize > 0f) boardTop else (screenH - resolvedSize) / 2f

        if (canvasView == null) {
            val view = ArrowCanvasView(this) { action, square ->
                handleCanvasMotion(action, square)
            }
            val params = WindowManager.LayoutParams(
                resolvedSize.toInt(),
                resolvedSize.toInt(),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                IDLE_CANVAS_FLAGS,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = resolvedLeft.toInt()
                y = resolvedTop.toInt()
                alpha = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    getSystemService(InputManager::class.java).maximumObscuringOpacityForTouch
                } else {
                    1.0f
                }
            }
            view.updateBoardGeometry(BoardGeometry(resolvedLeft, resolvedTop, resolvedSize))
            windowManager.addView(view, params)
            canvasView = view
            canvasParams = params
        } else {
            applyBoardBounds(resolvedLeft, resolvedTop, resolvedSize)
        }

        if (pillView == null) {
            attachPillWindow(resolvedLeft, resolvedTop, resolvedSize, savedPillX, savedPillY)
        }
    }

    private fun attachPillWindow(
        resolvedLeft: Float,
        resolvedTop: Float,
        resolvedSize: Float,
        savedPillX: Float,
        savedPillY: Float,
    ) {
        val density = resources.displayMetrics.density
        val pillW = (110 * density).toInt()
        val pillH = (44 * density).toInt()
        val defaultX = (resolvedLeft + resolvedSize / 2f - pillW / 2f).toInt()
        val defaultY = (resolvedTop + resolvedSize + 18 * density).toInt()
        val startX = if (savedPillX >= 0f) savedPillX.toInt() else defaultX
        val startY = if (savedPillY >= 0f) savedPillY.toInt() else defaultY

        val view = PillHandleView(
            context = this,
            onPillHoldChanged = { down ->
                val now = SystemClock.uptimeMillis()
                dispatchGesture(if (down) GestureEvent.PillDown(now) else GestureEvent.PillUp(now))
            },
            onPillQuickTap = {
                dispatchGesture(GestureEvent.ToggleDrawLock(SystemClock.uptimeMillis()))
            },
            onPillDoubleTap = {
                dispatchGesture(GestureEvent.Cancel(CancelReason.ACTION_CANCEL, SystemClock.uptimeMillis()))
                calibrationController.show(startInSwitchAppMode = false)
            },
            onPillCancel = {
                dispatchGesture(GestureEvent.Cancel(CancelReason.ACTION_CANCEL, SystemClock.uptimeMillis()))
            },
            onOutsideTouch = {
                dispatchGesture(GestureEvent.OutsideTouch(SystemClock.uptimeMillis()))
            },
            onPillDragDelta = { dx, dy, finished ->
                movePillBy(dx, dy, finished)
            },
        )
        val params = WindowManager.LayoutParams(
            pillW,
            pillH,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            PILL_FLAGS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            val clamped = clampPillCoordinates(startX, startY, pillW, pillH)
            x = clamped.first
            y = clamped.second
        }
        windowManager.addView(view, params)
        view.lockHint = gestureState.methods.lockHint
        pillView = view
        pillParams = params
    }

    private fun applyBoardBounds(left: Float, top: Float, size: Float) {
        if (size <= 0f) return
        val view = canvasView ?: return
        val params = canvasParams ?: return
        params.x = left.toInt()
        params.y = top.toInt()
        params.width = size.toInt()
        params.height = size.toInt()
        view.updateBoardGeometry(BoardGeometry(left, top, size))
        windowManager.updateViewLayout(view, params)
    }

    private fun movePillBy(dx: Float, dy: Float, finished: Boolean) {
        val view = pillView ?: return
        val params = pillParams ?: return
        val clamped = clampPillCoordinates(
            rawX = (params.x + dx).toInt(),
            rawY = (params.y + dy).toInt(),
            pillW = params.width,
            pillH = params.height,
        )
        params.x = clamped.first
        params.y = clamped.second
        windowManager.updateViewLayout(view, params)
        if (finished) {
            settingsStore.update { it.copy(pillX = params.x.toFloat(), pillY = params.y.toFloat()) }
        }
    }

    private fun clampPillCoordinates(
        rawX: Int,
        rawY: Int,
        pillW: Int,
        pillH: Int,
    ): Pair<Int, Int> {
        val (screenW, screenH) = screenDimensions()
        val minEdgeMargin = (24 * resources.displayMetrics.density).toInt()
        var insetLeft = minEdgeMargin
        var insetRight = minEdgeMargin
        var insetTop = minEdgeMargin
        var insetBottom = minEdgeMargin

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = windowManager.currentWindowMetrics
            val gestureInsets = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemGestures(),
            )
            insetLeft = maxOf(insetLeft, gestureInsets.left + 8)
            insetRight = maxOf(insetRight, gestureInsets.right + 8)
            insetTop = maxOf(insetTop, gestureInsets.top + 8)
            insetBottom = maxOf(insetBottom, gestureInsets.bottom + 8)
        }

        val maxX = (screenW - pillW - insetRight).coerceAtLeast(insetLeft)
        val maxY = (screenH - pillH - insetBottom).coerceAtLeast(insetTop)
        return rawX.coerceIn(insetLeft, maxX) to rawY.coerceIn(insetTop, maxY)
    }

    private fun handleCanvasMotion(action: Int, square: Square?) {
        if (action == MotionEvent.ACTION_DOWN) {
            pillView?.drewDuringCurrentHold = true
        }
        val now = SystemClock.uptimeMillis()
        val event = when (action) {
            MotionEvent.ACTION_DOWN -> GestureEvent.CanvasDown(square, now)
            MotionEvent.ACTION_MOVE -> GestureEvent.CanvasMove(square, now)
            MotionEvent.ACTION_UP -> GestureEvent.CanvasUp(square, now)
            MotionEvent.ACTION_CANCEL -> GestureEvent.Cancel(CancelReason.ACTION_CANCEL, now)
            else -> return
        }
        dispatchGesture(event)
    }

    private fun dispatchGesture(event: GestureEvent) {
        val prev = gestureState
        val next = GestureStateMachine.reduce(prev, event)
        gestureState = next

        if (prev.canvasTouchable != next.canvasTouchable) {
            val view = canvasView
            val params = canvasParams
            if (view != null && params != null) {
                params.flags = if (next.canvasTouchable) ACTIVE_CANVAS_FLAGS else IDLE_CANVAS_FLAGS
                windowManager.updateViewLayout(view, params)
            }
        }
        if (prev.isDrawLocked != next.isDrawLocked) {
            pillView?.drawLocked = next.isDrawLocked
        }
        if (!prev.canvasTouchable && next.canvasTouchable) {
            mainHandler.removeCallbacks(watchdogRunnable)
            mainHandler.postDelayed(watchdogRunnable, WATCHDOG_INTERVAL_MS)
        }
        syncHoldFeedback(prev, next)
        canvasView?.render(next.arrowSet.arrows, next.previewArrow)

        val committed = next.lastCommittedArrow
        if (committed != null && committed != prev.lastCommittedArrow) {
            DiagnosticLog.i(TAG, "Arrow drawn: ${committed.from.toAlgebraic()}->${committed.to.toAlgebraic()}")
            onArrowCommittedListener?.invoke(committed)
        }
    }

    /** Hold ring + timer while a finger waits to become an arrow, and a buzz when it does. */
    private fun syncHoldFeedback(prev: GestureState, next: GestureState) {
        val before = prev.phase as? GesturePhase.Pressing
        val after = next.phase as? GesturePhase.Pressing
        if (after != null && after != before) {
            if (next.holdDeadlineMs != null) {
                canvasView?.startHoldRing(after.startSquare, next.methods.holdDelayMs)
                mainHandler.removeCallbacks(holdElapsedRunnable)
                mainHandler.postDelayed(holdElapsedRunnable, next.methods.holdDelayMs)
            }
        } else if (after == null && before != null) {
            mainHandler.removeCallbacks(holdElapsedRunnable)
            canvasView?.stopHoldRing()
        }
        val startedDrawing = prev.phase !is GesturePhase.Drawing && next.phase is GesturePhase.Drawing
        if (startedDrawing && next.isDrawLocked && !next.methods.plainDragInLock) {
            canvasView?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    private fun screenDimensions(): Pair<Int, Int> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val dm = resources.displayMetrics
            dm.widthPixels to dm.heightPixels
        }

    private fun detachWindows() {
        canvasView?.let { runCatching { windowManager.removeViewImmediate(it) } }
        pillView?.let { runCatching { windowManager.removeViewImmediate(it) } }
        canvasView = null
        canvasParams = null
        pillView = null
        pillParams = null
    }

    companion object {
        private const val TAG = "OverlayService"
        private const val CHANNEL_ID = "squarearrow_overlay_channel"
        private const val NOTIFICATION_ID = 1001
        private const val WATCHDOG_INTERVAL_MS = 1_000L

        const val ACTION_START = "com.squarearrow.action.START"
        const val ACTION_STOP = "com.squarearrow.action.STOP"
        const val ACTION_MOVE_PILL = "com.squarearrow.action.MOVE_PILL"
        const val ACTION_START_CALIBRATION = "com.squarearrow.action.START_CALIBRATION"
        const val ACTION_UPDATE_SETTINGS = "com.squarearrow.action.UPDATE_SETTINGS"
        const val ACTION_SET_BOARD_BOUNDS = "com.squarearrow.action.SET_BOARD_BOUNDS"

        const val EXTRA_BOARD_LEFT = "extra_board_left"
        const val EXTRA_BOARD_TOP = "extra_board_top"
        const val EXTRA_BOARD_SIZE = "extra_board_size"
        const val EXTRA_START_IN_SWITCH_APP_MODE = "extra_start_in_switch_app_mode"

        const val IDLE_CANVAS_FLAGS =
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

        const val ACTIVE_CANVAS_FLAGS =
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_SPLIT_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

        const val PILL_FLAGS =
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_SPLIT_TOUCH or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        var onArrowCommittedListener: ((Arrow) -> Unit)? = null
    }
}
