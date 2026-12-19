package com.simohypers.limusic.data.io

import okio.FileSystem
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask

/**
 * The iOS stand-in for Android's `filesDir`: the app's Documents container, which the Files app
 * can see when the host app exposes it.
 */
internal fun iosFilesDir(): String =
    (NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, true).firstOrNull() as? String)
        ?: NSHomeDirectory()

actual fun fileSystem(): FileSystem = FileSystem.SYSTEM

actual fun fileDir(): String = iosFilesDir()
