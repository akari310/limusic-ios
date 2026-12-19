package com.simohypers.limusic

import platform.UIKit.UIDevice

actual fun getPlatform(): Platform = Platform.iOS

actual fun deviceSummary(): String {
    val device = UIDevice.currentDevice
    return "${device.model}, ${device.systemName} ${device.systemVersion}"
}
