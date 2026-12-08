package com.akash.pocketmind.featuremodels

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NotificationPermissionTest {
    @Test
    fun android13AndUp_withoutPermission_asks() {
        assertTrue(needsNotificationPermission(sdkInt = 33, granted = false))
        assertTrue(needsNotificationPermission(sdkInt = 34, granted = false))
    }

    @Test
    fun alreadyGranted_doesNotAsk() {
        assertFalse(needsNotificationPermission(sdkInt = 34, granted = true))
    }

    @Test
    fun beforeAndroid13_noRuntimePermission_doesNotAsk() {
        assertFalse(needsNotificationPermission(sdkInt = 32, granted = false))
    }
}
