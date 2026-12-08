package com.akash.pocketmind.featuremodels

import androidx.compose.runtime.Composable

@Composable
actual fun rememberNotificationPermissionRequest(): (then: () -> Unit) -> Unit = { then -> then() }
