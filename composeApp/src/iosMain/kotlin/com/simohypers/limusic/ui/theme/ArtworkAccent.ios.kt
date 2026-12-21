package com.simohypers.limusic.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import com.materialkolor.ktx.themeColorOrNull
import com.simohypers.limusic.expect.ui.androidReadableBitmap
import com.simohypers.limusic.expect.ui.decodeJpegScaled
import com.simohypers.limusic.expect.ui.peekJpegHeader
import com.simohypers.limusic.expect.ui.readableBitmapFromArgb
import com.simohypers.limusic.expect.ui.skiaLinearScale
import com.simohypers.limusic.expect.ui.windowsCpuMip32
import com.simohypers.limusic.logger.Logger
import com.simohypers.limusic.ui.component.artworkTintHttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Official Android 1.2.0 picker (`SimoHypers/limusic-android` `PagerBlend.kt`):
 * mirrors Coil 3 `StaticImageDecoder` / `BitmapFactoryDecoder` (`computeSampleSize` -> `jpeg_idct_4x4` / `jpeg_idct_2x2`
 * -> real Skia `SkSamplingOptions(FilterMode.LINEAR, MipmapMode.NONE)` to `Scale.FIT` -> `Bitmap.createScaledBitmap(112, 112, true)`)
 * before feeding `com.materialkolor.ktx.themeColorOrNull()`.
 */
internal actual suspend fun androidThemeColor(
    image: ImageBitmap,
    url: String,
    diskBytes: suspend () -> ByteArray?,
): Color? =
    withContext(Dispatchers.Default) {
        val bytes = runCatching { diskBytes() }.getOrNull()
        val header = bytes?.let { peekJpegHeader(it) }
        if (bytes != null && header != null) {
            val (srcW, srcH, _) = header
            val sampleW = (srcW / ANDROID_PICK_SIZE).takeHighestOneBit()
            val sampleH = (srcH / ANDROID_PICK_SIZE).takeHighestOneBit()
            val inSampleSize = maxOf(sampleW, sampleH).coerceAtLeast(1)
            if (inSampleSize == 2 || inSampleSize == 4) {
                val decoded = runCatching { decodeJpegScaled(bytes, inSampleSize) }.getOrNull()
                if (decoded != null) {
                    val scale =
                        min(
                            ANDROID_PICK_SIZE.toDouble() / decoded.width,
                            ANDROID_PICK_SIZE.toDouble() / decoded.height,
                        ).coerceAtMost(1.0)
                    val fitW = (decoded.width * scale).roundToInt().coerceAtLeast(1)
                    val fitH = (decoded.height * scale).roundToInt().coerceAtLeast(1)
                    val srcBmp = readableBitmapFromArgb(decoded.pixels, decoded.width, decoded.height)
                    val fitted = skiaLinearScale(srcBmp, fitW, fitH)
                    val final112 =
                        if (fitW == ANDROID_PICK_SIZE && fitH == ANDROID_PICK_SIZE) {
                            fitted
                        } else {
                            skiaLinearScale(fitted, ANDROID_PICK_SIZE, ANDROID_PICK_SIZE)
                        }
                    Logger.i("ArtworkAccent", "android-idct/$inSampleSize ${srcW}x${srcH}->${decoded.width}x${decoded.height}->${fitW}x${fitH}->112")
                    return@withContext final112.themeColorOrNull()
                }
            }
        }
        image.androidReadableBitmap(ANDROID_PICK_SIZE, ANDROID_PICK_SIZE).themeColorOrNull()
    }

/**
 * The picker's 32x32 input for an iOS cover, following the app [engine] names.
 *
 * [AccentEngine.WINDOWS]: exact replica of `SimoHypers/limusic/ui/src/lib/artcolor.ts`
 * (`getContext('2d', { willReadFrequently: true }).drawImage(img, 0, 0, 32, 32)`):
 * - For `4:4:4` `120x120` JPEGs (`yt3` covers), Chromium's `libjpeg-turbo` runs `jpeg_idct_4x4`
 *   straight to `60x60`, then Skia's `S32_opaque_D32_filter_DX` scales `60x60 -> 32x32`.
 * - For `4:2:0` covers (`i.ytimg.com` `400x225` / `480x360` / `320x180`), Skia runs
 *   `SkMipmapHQDownSampler` + `ceil` bilinear + `S32_opaque_D32_filter_DX`.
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

/** Desktop's picker: exact CPU Skia + `jpeg_idct_4x4` for `4:4:4` `120x120` JPEGs. */
private suspend fun windowsPickerPixels(
    image: ImageBitmap,
    url: String,
    diskBytes: suspend () -> ByteArray?,
): IntArray =
    withContext(Dispatchers.Default) {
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
        val header = bytes?.let { peekJpegHeader(it) }
        if (bytes != null && header != null) {
            val (jw, jh, is444) = header
            // Verified against live Edge (willReadFrequently: true): 4:4:4 120x120 triggers
            // libjpeg-turbo's jpeg_idct_4x4 (1/2 DCT scaling straight to 60x60).
            if (is444 && jw / 2 >= PICK_SIZE && jh / 2 >= PICK_SIZE && jw <= 240 && jh <= 240) {
                val decoded = runCatching { decodeJpegScaled(bytes, 2) }.getOrNull()
                if (decoded != null) {
                    Logger.i("ArtworkAccent", "win-cpu-idct4 ${jw}x${jh}->${decoded.width}x${decoded.height} bytes=$srcTag")
                    return@withContext windowsCpuMip32(decoded.pixels, decoded.width, decoded.height, alreadyHalfIdct = true)
                }
            }
        }
        val width = image.width
        val height = image.height
        Logger.i("ArtworkAccent", "win-cpu-mip ${width}x${height} bytes=$srcTag")
        val src = IntArray(width * height)
        image.readPixels(src)
        windowsCpuMip32(src, width, height, alreadyHalfIdct = false)
    }
