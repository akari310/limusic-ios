@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.simohypers.limusic.extension

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import com.simohypers.limusic.domain.data.model.ui.ScreenSizeInfo
import kotlinx.cinterop.useContents

@Composable
actual fun getScreenSizeInfo(): ScreenSizeInfo {
    val screen = platform.UIKit.UIScreen.mainScreen
    val scale = screen.scale
    return screen.nativeBounds.useContents {
        val wpx = size.width.toInt()
        val hpx = size.height.toInt()
        ScreenSizeInfo(
            hDP = (hpx / scale).toInt(),
            wDP = (wpx / scale).toInt(),
            hPX = hpx,
            wPX = wpx,
        )
    }
}

@Composable
actual fun KeepScreenOn() {
    DisposableEffect(Unit) {
        platform.UIKit.UIApplication.sharedApplication.idleTimerDisabled = true
        onDispose {
            platform.UIKit.UIApplication.sharedApplication.idleTimerDisabled = false
        }
    }
}

@Composable
actual fun rememberIsInPipMode(): Boolean = false
