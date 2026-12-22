package com.squarearrow.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsMigrationTest {

    @Test
    fun migratesLegacyV0SettingsToCurrentSchema() {
        val legacyRaw = mapOf<String, Any?>(
            "clear_on_tap" to false,
            AppSettings.KEY_BOARD_LEFT to 24f,
            AppSettings.KEY_BOARD_TOP to 320f,
            AppSettings.KEY_BOARD_SIZE to 960f,
        )
        val migrated = SettingsMigration.migrate(legacyRaw)
        assertEquals(AppSettings.CURRENT_SCHEMA_VERSION, migrated.schemaVersion)
        assertFalse(migrated.touchToClearEnabled)
        assertEquals(24f, migrated.boardLeft, 0.001f)
        assertEquals(320f, migrated.boardTop, 0.001f)
        assertEquals(960f, migrated.boardSize, 0.001f)
        assertEquals(AppSettings.DEFAULT_ARROW_WIDTH_PERCENT, migrated.arrowWidthPercent)
        assertEquals(AppSettings.DEFAULT_ARROW_OPACITY_PERCENT, migrated.arrowOpacityPercent)
        assertEquals(AppSettings.DEFAULT_ARROW_HEAD_SIZE_PERCENT, migrated.arrowHeadSizePercent)
    }

    @Test
    fun clampsOutOfRangeArrowStyleValuesSafely() {
        val raw = mapOf<String, Any?>(
            AppSettings.KEY_ARROW_WIDTH_PERCENT to 999,
            AppSettings.KEY_ARROW_OPACITY_PERCENT to 5,
            AppSettings.KEY_ARROW_HEAD_SIZE_PERCENT to 10,
        )
        val migrated = SettingsMigration.migrate(raw)
        assertEquals(AppSettings.MAX_ARROW_WIDTH_PERCENT, migrated.arrowWidthPercent)
        assertEquals(AppSettings.MIN_ARROW_OPACITY_PERCENT, migrated.arrowOpacityPercent)
        assertEquals(AppSettings.MIN_ARROW_HEAD_SIZE_PERCENT, migrated.arrowHeadSizePercent)
    }

    @Test
    fun roundTripPreservesAllSettingsAcrossUpgrade() {
        val original = AppSettings(
            schemaVersion = AppSettings.CURRENT_SCHEMA_VERSION,
            touchToClearEnabled = false,
            oneArrowMode = true,
            lastGestureCheckVersionCode = 105,
            boardLeft = 10f,
            boardTop = 280f,
            boardSize = 1060f,
            pillX = 480f,
            pillY = 1400f,
            preferredChessPackage = "com.chess",
            arrowColorKey = ArrowColorPreset.CYAN.key,
            arrowWidthPercent = 135,
            arrowOpacityPercent = 70,
            arrowHeadSizePercent = 120,
        )
        val restored = SettingsMigration.migrate(SettingsMigration.toMap(original))
        assertEquals(original, restored)
        assertTrue(restored.hasManualBoard)
    }
}
