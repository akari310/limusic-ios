@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.simohypers.limusic

import com.simohypers.limusic.common.AppVisible
import com.simohypers.limusic.domain.repository.DeviceLinkRepository
import com.simohypers.limusic.logger.Logger
import org.koin.mp.KoinPlatform.getKoin
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification

private var lifecycleInstalled = false
private val lifecycleObservers = mutableListOf<Any>()

/**
 * Android calls AppVisible + DeviceLinkRepository.setForeground from MainActivity.onStart/onStop;
 * iOS has no Activity, so follow UIKit's become-active / enter-background notifications instead.
 * Without this the device link socket never opens on launch because foreground stays false.
 */
fun installIosLifecycleHooks() {
    if (lifecycleInstalled) return
    lifecycleInstalled = true
    val deviceLink: DeviceLinkRepository = getKoin().get()
    fun update(foreground: Boolean) {
        AppVisible.state.value = foreground
        deviceLink.setForeground(foreground)
        Logger.i("Lifecycle", "foreground=$foreground")
    }
    update(true)
    val center = NSNotificationCenter.defaultCenter
    lifecycleObservers +=
        center.addObserverForName(
            name = UIApplicationDidBecomeActiveNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue,
        ) { update(true) }
    lifecycleObservers +=
        center.addObserverForName(
            name = UIApplicationDidEnterBackgroundNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue,
        ) { update(false) }
    bootLog("boot: lifecycle hooks installed")
}
