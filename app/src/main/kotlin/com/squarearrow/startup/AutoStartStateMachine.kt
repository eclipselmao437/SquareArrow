package com.squarearrow.startup

/**
 * Pure-Kotlin state machine for SquareArrow's automatic start flow (M0 scope).
 * M1 will insert CaptureConsent and SelfCheck between notifications and gesture check.
 */
enum class StartupStep {
    NEED_OVERLAY_PERMISSION,
    NEED_NOTIFICATION_PERMISSION,
    GESTURE_CHECK,
    READY,
}

data class StartupInput(
    val sdkInt: Int,
    val hasOverlayPermission: Boolean,
    val hasNotificationPermission: Boolean,
    val notificationPermissionAlreadyRequested: Boolean,
    val currentVersionCode: Int,
    val lastGestureCheckVersionCode: Int,
    val gestureCheckSkippedThisSession: Boolean,
)

data class StartupDecision(
    val step: StartupStep,
    val showRestrictedSettingsHint: Boolean,
    val notificationsDeniedContinueInApp: Boolean,
)

object AutoStartStateMachine {
    private const val API_TIRAMISU = 33

    fun evaluate(input: StartupInput): StartupDecision {
        if (!input.hasOverlayPermission) {
            return StartupDecision(
                step = StartupStep.NEED_OVERLAY_PERMISSION,
                showRestrictedSettingsHint = input.sdkInt >= API_TIRAMISU,
                notificationsDeniedContinueInApp = false,
            )
        }

        val needsNotificationPrompt = input.sdkInt >= API_TIRAMISU &&
            !input.hasNotificationPermission &&
            !input.notificationPermissionAlreadyRequested

        if (needsNotificationPrompt) {
            return StartupDecision(
                step = StartupStep.NEED_NOTIFICATION_PERMISSION,
                showRestrictedSettingsHint = false,
                notificationsDeniedContinueInApp = false,
            )
        }

        val notificationsDenied = input.sdkInt >= API_TIRAMISU && !input.hasNotificationPermission
        val needsGestureCheck = !input.gestureCheckSkippedThisSession &&
            input.lastGestureCheckVersionCode < input.currentVersionCode

        return StartupDecision(
            step = if (needsGestureCheck) StartupStep.GESTURE_CHECK else StartupStep.READY,
            showRestrictedSettingsHint = false,
            notificationsDeniedContinueInApp = notificationsDenied,
        )
    }
}
