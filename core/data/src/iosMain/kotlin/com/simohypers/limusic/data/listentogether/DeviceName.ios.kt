package com.simohypers.limusic.data.listentogether

import platform.Foundation.NSProcessInfo
import platform.UIKit.UIDevice

actual fun deviceName(): String = UIDevice.currentDevice.name.trim().ifEmpty { UIDevice.currentDevice.model }

actual fun elapsedRealtime(): Long = (NSProcessInfo.processInfo.systemUptime * 1000.0).toLong()
