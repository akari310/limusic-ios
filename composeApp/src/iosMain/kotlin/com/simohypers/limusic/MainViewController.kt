package com.simohypers.limusic

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.window.ComposeUIViewController
import platform.UIKit.UIViewController

fun MainViewController(): UIViewController {
    bootLog("stage 4: MainViewController enter")
    initIosApp()
    bootLog("stage 5: creating ComposeUIViewController")
    val controller =
        ComposeUIViewController {
            LaunchedEffect(Unit) { bootLog("stage 6: first composition + effect ran") }
            App()
        }
    bootLog("stage 5 ok: ComposeUIViewController created")
    return controller
}
