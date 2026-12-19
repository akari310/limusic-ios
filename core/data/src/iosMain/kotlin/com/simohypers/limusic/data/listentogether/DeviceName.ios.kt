@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.simohypers.limusic.data.listentogether

import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import platform.Foundation.NSProcessInfo
import platform.UIKit.UIDevice
import platform.posix.uname
import platform.posix.utsname

/**
 * The system's own device name: iDroid's UIKit reports the host Android ROM's model
 * (e.g. "POCO M6 Pro"); iOS 16+ hands third-party apps a generic "iPhone"/"iPad" instead of the
 * owner's name, so map the hardware identifier (hw.machine) to Apple's model name ("iPhone 12").
 */
actual fun deviceName(): String {
    val device = UIDevice.currentDevice
    val systemName = device.name.trim()
    val generic = systemName.isEmpty() || systemName == "iPhone" || systemName == "iPad" || systemName == "iPod touch"
    if (!generic) return systemName
    val machine = machineIdentifier()
    if (machine.startsWith("iPhone")) return iphoneMarketingName(machine) ?: machine
    return systemName.ifEmpty { device.model.trim().ifEmpty { "iPhone" } }
}

private fun machineIdentifier(): String =
    memScoped {
        val info = alloc<utsname>()
        if (uname(info.ptr) != 0) return@memScoped ""
        info.machine.toKString()
    }

/** hw.machine identifiers -> Apple's marketing names; unknown newer models fall back to the id. */
private fun iphoneMarketingName(machine: String): String? =
    when (machine) {
        "iPhone8,1" -> "iPhone 6s"
        "iPhone8,2" -> "iPhone 6s Plus"
        "iPhone8,4" -> "iPhone SE"
        "iPhone9,1", "iPhone9,3" -> "iPhone 7"
        "iPhone9,2", "iPhone9,4" -> "iPhone 7 Plus"
        "iPhone10,1", "iPhone10,4" -> "iPhone 8"
        "iPhone10,2", "iPhone10,5" -> "iPhone 8 Plus"
        "iPhone10,3", "iPhone10,6" -> "iPhone X"
        "iPhone11,2" -> "iPhone XS"
        "iPhone11,4", "iPhone11,6" -> "iPhone XS Max"
        "iPhone11,8" -> "iPhone XR"
        "iPhone12,1" -> "iPhone 11"
        "iPhone12,3" -> "iPhone 11 Pro"
        "iPhone12,5" -> "iPhone 11 Pro Max"
        "iPhone12,8" -> "iPhone SE (2nd generation)"
        "iPhone13,1" -> "iPhone 12 mini"
        "iPhone13,2" -> "iPhone 12"
        "iPhone13,3" -> "iPhone 12 Pro"
        "iPhone13,4" -> "iPhone 12 Pro Max"
        "iPhone14,2" -> "iPhone 13 Pro"
        "iPhone14,3" -> "iPhone 13 Pro Max"
        "iPhone14,4" -> "iPhone 13 mini"
        "iPhone14,5" -> "iPhone 13"
        "iPhone14,7" -> "iPhone 14"
        "iPhone14,8" -> "iPhone 14 Plus"
        "iPhone15,2" -> "iPhone 14 Pro"
        "iPhone15,3" -> "iPhone 14 Pro Max"
        "iPhone15,4" -> "iPhone 15"
        "iPhone15,5" -> "iPhone 15 Plus"
        "iPhone16,1" -> "iPhone 15 Pro"
        "iPhone16,2" -> "iPhone 15 Pro Max"
        "iPhone17,1" -> "iPhone 16 Pro"
        "iPhone17,2" -> "iPhone 16 Pro Max"
        "iPhone17,3" -> "iPhone 16"
        "iPhone17,4" -> "iPhone 16 Plus"
        "iPhone17,5" -> "iPhone 16e"
        else -> null
    }

actual fun elapsedRealtime(): Long = (NSProcessInfo.processInfo.systemUptime * 1000.0).toLong()
