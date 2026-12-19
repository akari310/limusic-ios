package com.simohypers.limusic

import androidx.compose.ui.window.ComposeUIViewController
import platform.UIKit.UIViewController

fun MainViewController(): UIViewController {
    initIosApp()
    return ComposeUIViewController { App() }
}
