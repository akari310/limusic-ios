package com.simohypers.limusic.ui.screen.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect

@Composable
actual fun FullScreenRotationImmersive(
    onLaunch: () -> Unit,
    onDispose: () -> Unit,
) {
    val dispose = onDispose
    DisposableEffect(Unit) {
        onLaunch()
        onDispose { dispose() }
    }
}
