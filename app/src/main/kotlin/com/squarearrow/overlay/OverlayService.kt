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
 * Foreground overlay service managing the two overlay windows:
 * 1) Canvas window: exact board size & position, pass-through while idle.
 * 2) Pill window: small draw handle placed below the board, clamped outside system gesture insets.
 */
class OverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var settingsStore: SettingsStore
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
                dispatchGesture(GestureEvent.Cancel(CancelReason.SCREEN_OFF, nowMs()))
            }
        }
    }

    private val watchdogRunnable = object : Runnable {
        override fun run() {
            dispatchGesture(GestureEvent.WatchdogTick(nowMs()))
            mainHandler.postDelayed(this, WATCHDOG_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WindowManager::class.java)
        settingsStore = SettingsStore(this)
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
        when (intent?.action) {
            ACTION_STOP -> {
                DiagnosticLog.i(TAG, "Stop requested")
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_MOVE_PILL -> {
                pillView?.moveMode = true
                DiagnosticLog.i(TAG, "Move pill mode enabled")
                return START_STICKY
            }
            ACTION_UPDATE_SETTINGS -> {
                val settings = settingsStore.load()
                dispatchGesture(GestureEvent.SetTouchToClear(settings.touchToClearEnabled))
                applyBoardBounds(
                    left = settings.boardLeft,
                    top = settings.boardTop,
                    size = settings.boardSize,
                )
                return START_STICKY
            }
            ACTION_SET_BOARD_BOUNDS -> {
                val left = intent.getFloatExtra(EXTRA_BOARD_LEFT, 0f)
                val top = intent.getFloatExtra(EXTRA_BOARD_TOP, 240f)
                val size = intent.getFloatExtra(EXTRA_BOARD_SIZE, 0f)
                if (size > 0f) {
                    applyBoardBounds(left, top, size)
                }
                return START_STICKY
            }
        }

        if (!Settings.canDrawOverlays(this)) {
            DiagnosticLog.i(TAG, "Overlay permission missing — stopping service")
            stopSelf()
            return START_NOT_STICKY
        }

        startAsForeground()
        val settings = settingsStore.load()
        gestureState = GestureState(touchToClearEnabled = settings.touchToClearEnabled)
        ensureWindowsAttached(
            boardLeft = settings.boardLeft,
            boardTop = settings.boardTop,
            boardSize = settings.boardSize,
            savedPillX = settings.pillX,
            savedPillY = settings.pillY,
        )
        mainHandler.removeCallbacks(watchdogRunnable)
        mainHandler.postDelayed(watchdogRunnable, WATCHDOG_INTERVAL_MS)
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        DiagnosticLog.i(TAG, "Configuration changed — clearing arrows and forcing pass-through")
        dispatchGesture(GestureEvent.Cancel(CancelReason.ROTATION, nowMs()))
        clampAndUpdatePillPosition()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(watchdogRunnable)
        dispatchGesture(GestureEvent.Cancel(CancelReason.SERVICE_RESTART, nowMs()))
        detachWindows()
        if (screenOffReceiverRegistered) {
            unregisterReceiver(screenOffReceiver)
            screenOffReceiverRegistered = false
        }
        isRunning = false
        DiagnosticLog.i(TAG, "OverlayService destroyed")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startAsForeground() {
        ensureNotificationChannel()
        val notification = buildNotification()
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceType)
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        )
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val movePillIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, OverlayService::class.java).setAction(ACTION_MOVE_PILL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, OverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_edit)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(getString(R.string.notif_text))
            .setContentIntent(openIntent)
            .setOngoing(true)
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
        val resolvedSize = if (boardSize > 0f) boardSize else (min(screenW, screenH) * 0.9f)
        val resolvedLeft = if (boardSize > 0f) boardLeft else (screenW - resolvedSize) / 2f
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
                alpha = resolvedOverlayAlpha()
            }
            view.updateBoardGeometry(BoardGeometry(resolvedLeft, resolvedTop, resolvedSize))
            windowManager.addView(view, params)
            canvasView = view
            canvasParams = params
        } else {
            applyBoardBounds(resolvedLeft, resolvedTop, resolvedSize)
        }

        if (pillView == null) {
            val density = resources.displayMetrics.density
            val pillW = (92 * density).toInt()
            val pillH = (44 * density).toInt()
            val defaultX = (resolvedLeft + resolvedSize / 2f - pillW / 2f).toInt()
            val defaultY = (resolvedTop + resolvedSize + 16 * density).toInt()
            val startX = if (savedPillX >= 0f) savedPillX.toInt() else defaultX
            val startY = if (savedPillY >= 0f) savedPillY.toInt() else defaultY

            val view = PillHandleView(
                context = this,
                onPillHoldChanged = { down ->
                    dispatchGesture(
                        if (down) GestureEvent.PillDown(nowMs()) else GestureEvent.PillUp(nowMs()),
                    )
                },
                onPillCancel = {
                    dispatchGesture(GestureEvent.Cancel(CancelReason.ACTION_CANCEL, nowMs()))
                },
                onOutsideTouch = {
                    dispatchGesture(GestureEvent.OutsideTouch(nowMs()))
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
            pillView = view
            pillParams = params
        }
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
            settingsStore.update {
                it.copy(pillX = params.x.toFloat(), pillY = params.y.toFloat())
            }
            DiagnosticLog.i(TAG, "Pill moved to (${params.x}, ${params.y})")
        }
    }

    private fun clampAndUpdatePillPosition() {
        val view = pillView ?: return
        val params = pillParams ?: return
        val clamped = clampPillCoordinates(params.x, params.y, params.width, params.height)
        params.x = clamped.first
        params.y = clamped.second
        windowManager.updateViewLayout(view, params)
    }

    /**
     * Never dock the pill to a screen edge; clamp outside system gesture insets.
     */
    private fun clampPillCoordinates(
        rawX: Int,
        rawY: Int,
        pillW: Int,
        pillH: Int,
    ): Pair<Int, Int> {
        val (screenW, screenH) = screenDimensions()
        val minEdgeMargin = (28 * resources.displayMetrics.density).toInt()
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
        val event = when (action) {
            MotionEvent.ACTION_DOWN -> GestureEvent.CanvasDown(square, nowMs())
            MotionEvent.ACTION_MOVE -> GestureEvent.CanvasMove(square, nowMs())
            MotionEvent.ACTION_UP -> GestureEvent.CanvasUp(square, nowMs())
            MotionEvent.ACTION_CANCEL -> GestureEvent.Cancel(CancelReason.ACTION_CANCEL, nowMs())
            else -> return
        }
        dispatchGesture(event)
    }

    private fun dispatchGesture(event: GestureEvent) {
        val prev = gestureState
        val next = GestureStateMachine.reduce(prev, event)
        gestureState = next

        if (prev.canvasTouchable != next.canvasTouchable) {
            updateCanvasTouchability(next.canvasTouchable)
        }
        canvasView?.render(next.arrowSet.arrows, next.previewArrow)

        val committed = next.lastCommittedArrow
        if (committed != null && committed != prev.lastCommittedArrow) {
            DiagnosticLog.i(TAG, "Arrow drawn: ${committed.from.toAlgebraic()}->${committed.to.toAlgebraic()}")
            onArrowCommittedListener?.invoke(committed)
        }
    }

    private fun updateCanvasTouchability(touchable: Boolean) {
        val view = canvasView ?: return
        val params = canvasParams ?: return
        params.flags = if (touchable) ACTIVE_CANVAS_FLAGS else IDLE_CANVAS_FLAGS
        windowManager.updateViewLayout(view, params)
    }

    private fun resolvedOverlayAlpha(): Float {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val inputManager = getSystemService(InputManager::class.java)
            return inputManager.maximumObscuringOpacityForTouch
        }
        return 1.0f
    }

    private fun screenDimensions(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val dm = resources.displayMetrics
            dm.widthPixels to dm.heightPixels
        }
    }

    private fun detachWindows() {
        canvasView?.let { runCatching { windowManager.removeViewImmediate(it) } }
        pillView?.let { runCatching { windowManager.removeViewImmediate(it) } }
        canvasView = null
        canvasParams = null
        pillView = null
        pillParams = null
    }

    private fun nowMs(): Long = SystemClock.uptimeMillis()

    companion object {
        private const val TAG = "OverlayService"
        private const val CHANNEL_ID = "squarearrow_overlay_channel"
        private const val NOTIFICATION_ID = 1001
        private const val WATCHDOG_INTERVAL_MS = 1_000L

        const val ACTION_START = "com.squarearrow.action.START"
        const val ACTION_STOP = "com.squarearrow.action.STOP"
        const val ACTION_MOVE_PILL = "com.squarearrow.action.MOVE_PILL"
        const val ACTION_UPDATE_SETTINGS = "com.squarearrow.action.UPDATE_SETTINGS"
        const val ACTION_SET_BOARD_BOUNDS = "com.squarearrow.action.SET_BOARD_BOUNDS"

        const val EXTRA_BOARD_LEFT = "extra_board_left"
        const val EXTRA_BOARD_TOP = "extra_board_top"
        const val EXTRA_BOARD_SIZE = "extra_board_size"

        const val IDLE_CANVAS_FLAGS =
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

        const val ACTIVE_CANVAS_FLAGS =
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

        const val PILL_FLAGS =
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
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
