package com.simohypers.limusic.expect.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState

@Composable
actual fun rememberNotificationPermission(onResult: (granted: Boolean) -> Unit): NotificationPermission {
    val current = rememberUpdatedState(onResult)
    return remember {
        object : NotificationPermission {
            override val granted: Boolean get() = true

            override fun request() {
                current.value(true)
            }
        }
    }
}
