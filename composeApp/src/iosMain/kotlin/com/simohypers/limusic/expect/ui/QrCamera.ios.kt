package com.simohypers.limusic.expect.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier

@Composable
actual fun QrCameraPreview(
    onSighting: (QrSighting) -> Unit,
    onTrouble: (CameraTrouble) -> Unit,
    modifier: Modifier,
) {
    val currentOnTrouble = rememberUpdatedState(onTrouble)
    LaunchedEffect(Unit) {
        currentOnTrouble.value(CameraTrouble.None)
    }
    Box(modifier = modifier)
}

@Composable
actual fun rememberCameraPermission(onResult: (granted: Boolean, blocked: Boolean) -> Unit): CameraPermission {
    val current = rememberUpdatedState(onResult)
    return remember {
        object : CameraPermission {
            override val granted: Boolean get() = false
            override val hasCamera: Boolean get() = false
            override fun request() {
                current.value(false, false)
            }

            override fun openSettings() {
            }
        }
    }
}

@Composable
actual fun CameraDialogWindow() {
}
