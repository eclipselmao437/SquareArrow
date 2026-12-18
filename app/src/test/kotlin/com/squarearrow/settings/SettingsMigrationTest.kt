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
        )
        val restored = SettingsMigration.migrate(SettingsMigration.toMap(original))
        assertEquals(original, restored)
        assertTrue(restored.hasManualBoard)
    }
}
