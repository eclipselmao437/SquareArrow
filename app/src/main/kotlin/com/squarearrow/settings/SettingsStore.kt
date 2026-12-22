package com.squarearrow.settings

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import com.squarearrow.BuildConfig
import java.io.File

object DiagnosticLog {
    val buffer = DiagnosticLogBuffer(maxEntries = 300)

    fun i(tag: String, message: String) {
        buffer.record(tag, message)
    }

    fun share(context: Context) {
        val logDir = File(context.cacheDir, "logs").apply { mkdirs() }
        val logFile = File(logDir, "squarearrow-diagnostic.txt")
        val header = buildString {
            appendLine("SquareArrow Diagnostic Log")
            appendLine("Version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Android SDK: ${Build.VERSION.SDK_INT} (${Build.VERSION.RELEASE})")
            appendLine("---")
        }
        logFile.writeText(header + buffer.dump())

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            logFile,
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "SquareArrow Diagnostic Log")
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(shareIntent, "Share diagnostic log"))
    }
}

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): AppSettings {
        val migrated = SettingsMigration.migrate(prefs.all)
        val storedVersion = prefs.getInt(AppSettings.KEY_SCHEMA_VERSION, 0)
        if (storedVersion < AppSettings.CURRENT_SCHEMA_VERSION) {
            save(migrated)
        }
        return migrated
    }

    fun save(settings: AppSettings) {
        prefs.edit()
            .putInt(AppSettings.KEY_SCHEMA_VERSION, settings.schemaVersion)
            .putBoolean(AppSettings.KEY_TOUCH_TO_CLEAR, settings.touchToClearEnabled)
            .putBoolean(AppSettings.KEY_ONE_ARROW_MODE, settings.oneArrowMode)
            .putInt(AppSettings.KEY_LAST_GESTURE_CHECK_VERSION, settings.lastGestureCheckVersionCode)
            .putFloat(AppSettings.KEY_BOARD_LEFT, settings.boardLeft)
            .putFloat(AppSettings.KEY_BOARD_TOP, settings.boardTop)
            .putFloat(AppSettings.KEY_BOARD_SIZE, settings.boardSize)
            .putFloat(AppSettings.KEY_PILL_X, settings.pillX)
            .putFloat(AppSettings.KEY_PILL_Y, settings.pillY)
            .putString(AppSettings.KEY_PREFERRED_CHESS_PACKAGE, settings.preferredChessPackage)
            .putBoolean(AppSettings.KEY_PILL_HOLD_ENABLED, settings.pillHoldEnabled)
            .putBoolean(AppSettings.KEY_DOUBLE_TAP_DRAG_ENABLED, settings.doubleTapDragEnabled)
            .putBoolean(AppSettings.KEY_LONG_PRESS_BOARD_ENABLED, settings.longPressBoardEnabled)
            .putInt(
                AppSettings.KEY_LONG_PRESS_DELAY_MS,
                settings.longPressDelayMs.coerceIn(AppSettings.MIN_LONG_PRESS_MS, AppSettings.MAX_LONG_PRESS_MS),
            )
            .putString(AppSettings.KEY_ARROW_COLOR_KEY, settings.arrowColorKey)
            .putInt(
                AppSettings.KEY_ARROW_WIDTH_PERCENT,
                settings.arrowWidthPercent.coerceIn(
                    AppSettings.MIN_ARROW_WIDTH_PERCENT,
                    AppSettings.MAX_ARROW_WIDTH_PERCENT,
                ),
            )
            .putInt(
                AppSettings.KEY_ARROW_OPACITY_PERCENT,
                settings.arrowOpacityPercent.coerceIn(
                    AppSettings.MIN_ARROW_OPACITY_PERCENT,
                    AppSettings.MAX_ARROW_OPACITY_PERCENT,
                ),
            )
            .putInt(
                AppSettings.KEY_ARROW_HEAD_SIZE_PERCENT,
                settings.arrowHeadSizePercent.coerceIn(
                    AppSettings.MIN_ARROW_HEAD_SIZE_PERCENT,
                    AppSettings.MAX_ARROW_HEAD_SIZE_PERCENT,
                ),
            )
            .putString(AppSettings.KEY_BOARD_THEME_KEY, settings.boardThemeKey)
            .apply()
    }

    fun update(transform: (AppSettings) -> AppSettings): AppSettings {
        val updated = transform(load())
        save(updated)
        return updated
    }

    companion object {
        private const val PREFS_NAME = "squarearrow_settings"
    }
}
