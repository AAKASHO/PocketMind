package com.akash.pocketmind.featuremodels

import androidx.compose.runtime.Composable

/** Android 13 (API 33) added a runtime permission for notifications (POST_NOTIFICATIONS). */
fun needsNotificationPermission(sdkInt: Int, granted: Boolean): Boolean = sdkInt >= 33 && !granted

/**
 * Returns a function that asks for permission to show the download-progress notification, then
 * runs [then] whatever the answer: downloads work without it, only the notification is hidden.
 * Android 13+: system permission dialog (Android stops showing it after the user declines twice).
 * iOS: background URLSession downloads need no notification, so it just runs [then].
 */
@Composable
expect fun rememberNotificationPermissionRequest(): (then: () -> Unit) -> Unit
