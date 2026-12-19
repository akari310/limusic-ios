@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.simohypers.limusic.expect

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.UIKit.UIImage
import platform.UIKit.UIImageWriteToSavedPhotosAlbum

actual suspend fun saveImageToDevice(
    bytes: ByteArray,
    fileName: String,
): Boolean =
    runCatching {
        val image = UIImage(data = bytes.toNSData())
        UIImageWriteToSavedPhotosAlbum(image, null, null, null)
        true
    }.getOrDefault(false)

actual suspend fun shareImage(
    bytes: ByteArray,
    fileName: String,
    chooserTitle: String,
    mimeType: String,
): Boolean =
    runCatching {
        val path = NSTemporaryDirectory() + fileName
        val data = bytes.toNSData()
        if (!data.writeToFile(path, atomically = true)) {
            false
        } else {
            presentActivity(listOf(NSURL.fileURLWithPath(path)))
            true
        }
    }.getOrDefault(false)

private fun ByteArray.toNSData(): NSData =
    if (isEmpty()) {
        NSData.dataWithBytes(null, 0uL)
    } else {
        usePinned { pinned -> NSData.dataWithBytes(pinned.addressOf(0), size.toULong()) }
    }
