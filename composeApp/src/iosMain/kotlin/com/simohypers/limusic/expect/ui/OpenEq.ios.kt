package com.simohypers.limusic.expect.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

@Composable
actual fun openEqResult(audioSessionId: Int): OpenEqLauncher =
    remember {
        object : OpenEqLauncher {
            override fun launch() {}
        }
    }
