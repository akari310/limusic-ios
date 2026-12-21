package com.simohypers.limusic.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import com.materialkolor.ktx.themeColorOrNull
import com.simohypers.limusic.expect.ui.androidReadableBitmap
import com.simohypers.limusic.expect.ui.chromeReadableBitmap
import com.simohypers.limusic.expect.ui.jpegPickerPixels
import com.simohypers.limusic.logger.Logger
import com.simohypers.limusic.ui.component.artworkTintHttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Official Android 1.2.0 picker (`SimoHypers/limusic-android` `PagerBlend.kt`):
 * plain 2-tap bilinear scale to 112x112, then `com.materialkolor.ktx.themeColorOrNull()`.
 */
internal actual fun androidThemeColor(image: ImageBitmap): Color? =
    image.androidReadableBitmap(ANDROID_PICK_SIZE, ANDROID_PICK_SIZE).themeColorOrNull()

/**
 * The picker's 32x32 input for an iOS cover, following the app [engine] names.
 *
 * [AccentEngine.WINDOWS]: desktop's Chrome canvas. A JPEG cover's accent is read from its Y/Cb/Cr
 * planes (the way Chrome filters the planes it uploads a JPEG as); bytes come from Coil's disk
 * cache first so there is no redundant fetch or timeout, falling back to HTTP only on a cache miss.
 * An RGBA cover falls back to Chrome's mip pipeline.
 */
internal actual suspend fun artworkPickerPixels(
    image: ImageBitmap,
    url: String,
    engine: AccentEngine,
    diskBytes: suspend () -> ByteArray?,
): IntArray =
    when (engine) {
        AccentEngine.ANDROID -> androidPickerPixels(image)
        AccentEngine.WINDOWS -> windowsPickerPixels(image, url, diskBytes)
    }

/** Plain bilinear to 32x32, the same pixels Android's Bitmap.createScaledBitmap produces. */
private fun androidPickerPixels(image: ImageBitmap): IntArray {
    val pixels = IntArray(PICK_SIZE * PICK_SIZE)
    image.androidReadableBitmap(PICK_SIZE, PICK_SIZE).readPixels(pixels)
    return pixels
}

/** Desktop's picker: JPEG covers through Y/Cb/Cr planes, everything else through Chrome's mip path. */
private suspend fun windowsPickerPixels(
    image: ImageBitmap,
    url: String,
    diskBytes: suspend () -> ByteArray?,
): IntArray {
    val cached = runCatching { diskBytes() }.getOrNull()
    val bytes =
        if (cached != null && cached.size >= 3) {
            cached
        } else if (url.startsWith("http")) {
            withTimeoutOrNull(8_000L) {
                runCatching { artworkTintHttpClient.get(url).bodyAsBytes() }.getOrNull()
            }
        } else {
            null
        }
    val srcTag =
        when {
            cached != null && cached.size >= 3 -> "cache"
            bytes != null -> "http"
            else -> "miss"
        }
    if (bytes != null && bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()) {
        val width = image.width
        val height = image.height
        if (width > 0 && height > 0) {
            Logger.i("ArtworkAccent", "jpeg planes ${width}x${height} bytes=$srcTag")
            return withContext(Dispatchers.Default) {
                val src = IntArray(width * height)
                image.readPixels(src)
                jpegPickerPixels(src, width, height)
            }
        }
    }
    Logger.i("ArtworkAccent", "chrome mip bytes=$srcTag isJpeg=false")
    val pixels = IntArray(PICK_SIZE * PICK_SIZE)
    image.chromeReadableBitmap(PICK_SIZE, PICK_SIZE).readPixels(pixels)
    return pixels
}
