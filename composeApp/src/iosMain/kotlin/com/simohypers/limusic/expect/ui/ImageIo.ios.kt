package com.simohypers.limusic.expect.ui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.simohypers.limusic.common.ioDispatcher
import com.simohypers.limusic.logger.Logger
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path.Companion.toPath
import org.jetbrains.skia.Image as SkiaImage
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask

private const val TAG = "ImageIo"
private const val COVER_DIR = "playlist_covers"

private fun documentsDir(): String =
    (NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, true).firstOrNull() as? String)
        ?: NSHomeDirectory()

actual fun decodeImageBitmap(bytes: ByteArray): ImageBitmap? =
    runCatching { SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap() }
        .onFailure { Logger.w(TAG, "Could not decode image: ${it.message}") }
        .getOrNull()

actual suspend fun persistPickedImage(
    bytes: ByteArray,
    fileName: String,
): String? =
    withContext(ioDispatcher) {
        runCatching {
            val dir = documentsDir().toPath() / COVER_DIR
            FileSystem.SYSTEM.createDirectories(dir)
            val file = dir / fileName
            FileSystem.SYSTEM.write(file) { write(bytes) }
            "file://${file}"
        }.onFailure { Logger.w(TAG, "Could not persist image: ${it.message}") }.getOrNull()
    }
