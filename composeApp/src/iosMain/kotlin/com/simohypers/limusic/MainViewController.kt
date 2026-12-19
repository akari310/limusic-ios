package com.simohypers.limusic

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.window.ComposeUIViewController
import com.simohypers.limusic.viewModel.IosLanguageOverride
import platform.UIKit.UIViewController

fun MainViewController(): UIViewController {
    bootLog("stage 4: MainViewController enter")
    initIosApp()
    runCatching { installIosLifecycleHooks() }
        .onFailure { bootLog("lifecycle hooks failed: " + it.stackTraceToString()) }
    bootLog("stage 5: creating ComposeUIViewController")
    val controller =
        ComposeUIViewController {
            val languageEpoch by IosLanguageOverride.epoch.collectAsState()
            key(languageEpoch) {
                LaunchedEffect(Unit) { bootLog("stage 6: first composition + effect ran") }
                App()
            }
        }
    bootLog("stage 5 ok: ComposeUIViewController created")
    return controller
}
