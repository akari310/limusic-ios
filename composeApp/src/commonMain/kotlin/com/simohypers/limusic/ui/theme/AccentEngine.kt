package com.simohypers.limusic.ui.theme

import kotlin.concurrent.Volatile

/**
 * Which app's cover accent picker iOS reproduces.
 *
 * Android (the default) matches the Android app's `Bitmap.createScaledBitmap(..., filter = true)`
 * plain bilinear resample, so accent fixes there port straight across. Windows keeps the
 * desktop-parity picker iOS shipped before (Chrome's GPU canvas: mip levels, Y/Cb/Cr JPEG planes,
 * binary16 lerp). The choice only changes the iOS actuals; Android always picks the Android way.
 */
enum class AccentEngine(
    val label: String,
) {
    ANDROID("Android"),
    WINDOWS("Windows"),
    ;

    companion object {
        val DEFAULT = ANDROID

        /** Stored as the enum name ("ANDROID"/"WINDOWS"); anything else falls back to [DEFAULT]. */
        fun fromStored(value: String?): AccentEngine = entries.firstOrNull { it.name == value } ?: DEFAULT
    }
}

/**
 * The engine the shared resampler (`ImageBitmap.toReadableBitmap`) uses. The accent picker takes
 * its engine as an argument; this mirror covers callers that only have the shared resampler, like
 * the immersive backdrop. AppTheme keeps it in step with the stored setting.
 */
@Volatile
var activeAccentEngine: AccentEngine = AccentEngine.DEFAULT
