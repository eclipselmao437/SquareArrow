package com.squarearrow.settings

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
) {
    val hasManualBoard: Boolean
        get() = boardSize > 0f

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1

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
