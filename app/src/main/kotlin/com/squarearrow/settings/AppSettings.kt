package com.squarearrow.settings

enum class ArrowColorPreset(val key: String, val label: String, val argb: Int) {
    AMBER("AMBER", "Gold", 0xE0F59E0B.toInt()),
    EMERALD("EMERALD", "Emerald", 0xE022C55E.toInt()),
    CYAN("CYAN", "Cyan", 0xE038BDF8.toInt()),
    CRIMSON("CRIMSON", "Crimson", 0xE0EF4444.toInt());

    companion object {
        fun fromKey(key: String?): ArrowColorPreset =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: AMBER
    }
}

data class AppSettings(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val touchToClearEnabled: Boolean = true,
    val oneArrowMode: Boolean = false,
    val lastGestureCheckVersionCode: Int = 0,
    val boardLeft: Float = 0f,
    val boardTop: Float = 240f,
    val boardSize: Float = 0f,
    val pillX: Float = -1f,
    val pillY: Float = -1f,
    val preferredChessPackage: String = "",
    val pillHoldEnabled: Boolean = true,
    val doubleTapDragEnabled: Boolean = true,
    val longPressBoardEnabled: Boolean = true,
    val longPressDelayMs: Int = DEFAULT_LONG_PRESS_MS,
    val arrowColorKey: String = ArrowColorPreset.AMBER.key,
) {
    val hasManualBoard: Boolean
        get() = boardSize > 0f

    val arrowColorPreset: ArrowColorPreset
        get() = ArrowColorPreset.fromKey(arrowColorKey)

    companion object {
        const val CURRENT_SCHEMA_VERSION = 2
        const val MIN_LONG_PRESS_MS = 50
        const val MAX_LONG_PRESS_MS = 5000
        const val DEFAULT_LONG_PRESS_MS = 350

        const val KEY_SCHEMA_VERSION = "schema_version"
        const val KEY_TOUCH_TO_CLEAR = "touch_to_clear"
        const val KEY_ONE_ARROW_MODE = "one_arrow_mode"
        const val KEY_LAST_GESTURE_CHECK_VERSION = "last_gesture_check_version"
        const val KEY_BOARD_LEFT = "board_left"
        const val KEY_BOARD_TOP = "board_top"
        const val KEY_BOARD_SIZE = "board_size"
        const val KEY_PILL_X = "pill_x"
        const val KEY_PILL_Y = "pill_y"
        const val KEY_PREFERRED_CHESS_PACKAGE = "preferred_chess_package"
        const val KEY_PILL_HOLD_ENABLED = "pill_hold_enabled"
        const val KEY_DOUBLE_TAP_DRAG_ENABLED = "double_tap_drag_enabled"
        const val KEY_LONG_PRESS_BOARD_ENABLED = "long_press_board_enabled"
        const val KEY_LONG_PRESS_DELAY_MS = "long_press_delay_ms"
        const val KEY_ARROW_COLOR_KEY = "arrow_color_key"
    }
}

/**
 * Pure-Kotlin settings migration so upgrades never lose user preferences.
 */
object SettingsMigration {
    fun migrate(raw: Map<String, Any?>): AppSettings {
        val version = (raw[AppSettings.KEY_SCHEMA_VERSION] as? Number)?.toInt() ?: 0
        val touchToClear = (raw[AppSettings.KEY_TOUCH_TO_CLEAR] as? Boolean)
            ?: (raw["clear_on_tap"] as? Boolean)
            ?: true
        val oneArrow = (raw[AppSettings.KEY_ONE_ARROW_MODE] as? Boolean) ?: false
        val gestureVersion = (raw[AppSettings.KEY_LAST_GESTURE_CHECK_VERSION] as? Number)?.toInt() ?: 0
        val boardLeft = (raw[AppSettings.KEY_BOARD_LEFT] as? Number)?.toFloat() ?: 0f
        val boardTop = (raw[AppSettings.KEY_BOARD_TOP] as? Number)?.toFloat() ?: 240f
        val boardSize = (raw[AppSettings.KEY_BOARD_SIZE] as? Number)?.toFloat()?.coerceAtLeast(0f) ?: 0f
        val pillX = (raw[AppSettings.KEY_PILL_X] as? Number)?.toFloat() ?: -1f
        val pillY = (raw[AppSettings.KEY_PILL_Y] as? Number)?.toFloat() ?: -1f
        val preferredPkg = (raw[AppSettings.KEY_PREFERRED_CHESS_PACKAGE] as? String).orEmpty()
        val pillHold = (raw[AppSettings.KEY_PILL_HOLD_ENABLED] as? Boolean) ?: true
        val doubleTapDrag = (raw[AppSettings.KEY_DOUBLE_TAP_DRAG_ENABLED] as? Boolean) ?: true
        val longPressBoard = (raw[AppSettings.KEY_LONG_PRESS_BOARD_ENABLED] as? Boolean) ?: true
        val rawDelay = (raw[AppSettings.KEY_LONG_PRESS_DELAY_MS] as? Number)?.toInt()
            ?: AppSettings.DEFAULT_LONG_PRESS_MS
        val delayMs = rawDelay.coerceIn(AppSettings.MIN_LONG_PRESS_MS, AppSettings.MAX_LONG_PRESS_MS)
        val colorKey = ArrowColorPreset.fromKey(raw[AppSettings.KEY_ARROW_COLOR_KEY] as? String).key

        val targetVersion = maxOf(version, AppSettings.CURRENT_SCHEMA_VERSION)
        return AppSettings(
            schemaVersion = targetVersion,
            touchToClearEnabled = touchToClear,
            oneArrowMode = oneArrow,
            lastGestureCheckVersionCode = gestureVersion,
            boardLeft = boardLeft,
            boardTop = boardTop,
            boardSize = boardSize,
            pillX = pillX,
            pillY = pillY,
            preferredChessPackage = preferredPkg,
            pillHoldEnabled = pillHold,
            doubleTapDragEnabled = doubleTapDrag,
            longPressBoardEnabled = longPressBoard,
            longPressDelayMs = delayMs,
            arrowColorKey = colorKey,
        )
    }

    fun toMap(settings: AppSettings): Map<String, Any> = mapOf(
        AppSettings.KEY_SCHEMA_VERSION to settings.schemaVersion,
        AppSettings.KEY_TOUCH_TO_CLEAR to settings.touchToClearEnabled,
        AppSettings.KEY_ONE_ARROW_MODE to settings.oneArrowMode,
        AppSettings.KEY_LAST_GESTURE_CHECK_VERSION to settings.lastGestureCheckVersionCode,
        AppSettings.KEY_BOARD_LEFT to settings.boardLeft,
        AppSettings.KEY_BOARD_TOP to settings.boardTop,
        AppSettings.KEY_BOARD_SIZE to settings.boardSize,
        AppSettings.KEY_PILL_X to settings.pillX,
        AppSettings.KEY_PILL_Y to settings.pillY,
        AppSettings.KEY_PREFERRED_CHESS_PACKAGE to settings.preferredChessPackage,
        AppSettings.KEY_PILL_HOLD_ENABLED to settings.pillHoldEnabled,
        AppSettings.KEY_DOUBLE_TAP_DRAG_ENABLED to settings.doubleTapDragEnabled,
        AppSettings.KEY_LONG_PRESS_BOARD_ENABLED to settings.longPressBoardEnabled,
        AppSettings.KEY_LONG_PRESS_DELAY_MS to settings.longPressDelayMs,
        AppSettings.KEY_ARROW_COLOR_KEY to settings.arrowColorKey,
    )
}

/**
 * In-memory, frame-free ring buffer for "Share diagnostic log".
 */
class DiagnosticLogBuffer(
    private val maxEntries: Int = 200,
) {
    private val entries = ArrayDeque<String>()

    @Synchronized
    fun record(tag: String, message: String) {
        if (entries.size >= maxEntries) {
            entries.removeFirst()
        }
        entries.addLast("[$tag] $message")
    }

    @Synchronized
    fun dump(): String = entries.joinToString(separator = "\n")
}
