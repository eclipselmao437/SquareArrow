package com.squarearrow.startup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoStartStateMachineTest {

    @Test
    fun missingOverlayShowsRestrictedHintOnlyOnApi33Plus() {
        val api31 = AutoStartStateMachine.evaluate(
            StartupInput(
                sdkInt = 31,
                hasOverlayPermission = false,
                hasNotificationPermission = true,
                notificationPermissionAlreadyRequested = false,
                currentVersionCode = 101,
                lastGestureCheckVersionCode = 0,
                gestureCheckSkippedThisSession = false,
            ),
        )
        assertEquals(StartupStep.NEED_OVERLAY_PERMISSION, api31.step)
        assertFalse(api31.showRestrictedSettingsHint)

        val api33 = AutoStartStateMachine.evaluate(
            StartupInput(
                sdkInt = 33,
                hasOverlayPermission = false,
                hasNotificationPermission = false,
                notificationPermissionAlreadyRequested = false,
                currentVersionCode = 101,
                lastGestureCheckVersionCode = 0,
                gestureCheckSkippedThisSession = false,
            ),
        )
        assertEquals(StartupStep.NEED_OVERLAY_PERMISSION, api33.step)
        assertTrue(api33.showRestrictedSettingsHint)
    }

    @Test
    fun deniedNotificationOnApi33PlusStillProceedsCleanly() {
        val prompt = AutoStartStateMachine.evaluate(
            StartupInput(
                sdkInt = 34,
                hasOverlayPermission = true,
                hasNotificationPermission = false,
                notificationPermissionAlreadyRequested = false,
                currentVersionCode = 101,
                lastGestureCheckVersionCode = 101,
                gestureCheckSkippedThisSession = false,
            ),
        )
        assertEquals(StartupStep.NEED_NOTIFICATION_PERMISSION, prompt.step)

        val afterDenied = AutoStartStateMachine.evaluate(
            StartupInput(
                sdkInt = 34,
                hasOverlayPermission = true,
                hasNotificationPermission = false,
                notificationPermissionAlreadyRequested = true,
                currentVersionCode = 101,
                lastGestureCheckVersionCode = 101,
                gestureCheckSkippedThisSession = false,
            ),
        )
        assertEquals(StartupStep.READY, afterDenied.step)
        assertTrue(afterDenied.notificationsDeniedContinueInApp)
    }

    @Test
    fun gestureCheckRunsOnFirstLaunchAndAfterUpdateAndIsSkippable() {
        val firstLaunch = AutoStartStateMachine.evaluate(
            StartupInput(
                sdkInt = 31,
                hasOverlayPermission = true,
                hasNotificationPermission = true,
                notificationPermissionAlreadyRequested = false,
                currentVersionCode = 101,
                lastGestureCheckVersionCode = 0,
                gestureCheckSkippedThisSession = false,
            ),
        )
        assertEquals(StartupStep.GESTURE_CHECK, firstLaunch.step)

        val skipped = AutoStartStateMachine.evaluate(
            StartupInput(
                sdkInt = 31,
                hasOverlayPermission = true,
                hasNotificationPermission = true,
                notificationPermissionAlreadyRequested = false,
                currentVersionCode = 101,
                lastGestureCheckVersionCode = 0,
                gestureCheckSkippedThisSession = true,
            ),
        )
        assertEquals(StartupStep.READY, skipped.step)

        val afterUpdate = AutoStartStateMachine.evaluate(
            StartupInput(
                sdkInt = 31,
                hasOverlayPermission = true,
                hasNotificationPermission = true,
                notificationPermissionAlreadyRequested = false,
                currentVersionCode = 102,
                lastGestureCheckVersionCode = 101,
                gestureCheckSkippedThisSession = false,
            ),
        )
        assertEquals(StartupStep.GESTURE_CHECK, afterUpdate.step)
    }
}
