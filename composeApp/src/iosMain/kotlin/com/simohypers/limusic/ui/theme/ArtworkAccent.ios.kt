package com.simohypers.limusic.ui.theme

import androidx.compose.ui.graphics.ImageBitmap
import com.simohypers.limusic.expect.ui.androidReadableBitmap
import com.simohypers.limusic.expect.ui.chromeReadableBitmap
import com.simohypers.limusic.expect.ui.jpegPickerPixels
import com.simohypers.limusic.ui.component.artworkTintHttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The picker's 32x32 input for an iOS cover, following the app [engine] names.
 *
 * [AccentEngine.ANDROID]: the cover scaled straight to 32x32 with the Android app's plain bilinear
 * resample, so iOS votes on the same pixels as Android.
 *
 * [AccentEngine.WINDOWS]: desktop's Chrome canvas. A JPEG cover's accent is read from its Y/Cb/Cr
 * planes (the way Chrome filters the planes it uploads a JPEG as); the cover's own bytes are
 * fetched only to spot the JPEG start marker. An RGBA cover falls back to Chrome's mip pipeline.
 */
internal actual suspend fun artworkPickerPixels(
    image: ImageBitmap,
    url: String,
    engine: AccentEngine,
): IntArray =
    when (engine) {
        AccentEngine.ANDROID -> androidPickerPixels(image)
        AccentEngine.WINDOWS -> windowsPickerPixels(image, url)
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
): IntArray {
    if (url.startsWith("http")) {
        val bytes =
            withTimeoutOrNull(4_000L) {
                runCatching { artworkTintHttpClient.get(url).bodyAsBytes() }.getOrNull()
            }
        if (bytes != null && bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()) {
            val width = image.width
            val height = image.height
            if (width > 0 && height > 0) {
                return withContext(Dispatchers.Default) {
                    val src = IntArray(width * height)
                    image.readPixels(src)
                    jpegPickerPixels(src, width, height)
                }
            }
        }
    }
    val pixels = IntArray(PICK_SIZE * PICK_SIZE)
    image.chromeReadableBitmap(PICK_SIZE, PICK_SIZE).readPixels(pixels)
    return pixels
}
