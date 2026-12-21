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
 * mirrors Coil 3 `StaticImageDecoder` (API 29+) + `hwui/ImageDecoder.cpp` +
 * `SkAndroidCodec::computeSampleSize` + `SkSampledCodec::accountForNativeScaling`:
 * - `sampleSize = 2 / 4` (e.g. `544x544 -> 4 -> 136x136`) uses native `jpeg_idct_4x4` / `jpeg_idct_2x2`.
 * - Non-native `sampleSize > 1` (e.g. `400x225 -> 3 -> 133x75`) uses `SkSampledCodec` point sampling
 *   starting at `sampleSize / 2` over the full decoded image.
 * - Both paths scale to `Scale.FIT` and `112x112` via real Skia `FilterMode.LINEAR` (`BlendMode.SRC`)
 *   before feeding `com.materialkolor.ktx.themeColorOrNull()`.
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
            val scale =
                min(
                    ANDROID_PICK_SIZE.toDouble() / srcW,
                    ANDROID_PICK_SIZE.toDouble() / srcH,
                ).coerceAtMost(1.0)
            val targetW = (srcW * scale).roundToInt().coerceAtLeast(1)
            val targetH = (srcH * scale).roundToInt().coerceAtLeast(1)
            val sampleSize = minOf(srcW / targetW, srcH / targetH).coerceAtLeast(1)

            val nativeSample =
                when {
                    sampleSize == 2 || sampleSize == 4 -> sampleSize
                    sampleSize > 4 && sampleSize % 4 == 0 -> 4
                    sampleSize > 2 && sampleSize % 2 == 0 -> 2
                    else -> 1
                }
            val skipSample = sampleSize / nativeSample

            if (nativeSample == 2 || nativeSample == 4) {
                val decoded = runCatching { decodeJpegScaled(bytes, nativeSample) }.getOrNull()
                if (decoded != null) {
                    val preBmp =
                        if (skipSample > 1) {
                            skSampledArgb(decoded.pixels, decoded.width, decoded.height, skipSample)
                        } else {
                            readableBitmapFromArgb(decoded.pixels, decoded.width, decoded.height)
                        }
                    val fitted = skiaLinearScale(preBmp, targetW, targetH)
                    val final112 =
                        if (targetW == ANDROID_PICK_SIZE && targetH == ANDROID_PICK_SIZE) {
                            fitted
                        } else {
                            skiaLinearScale(fitted, ANDROID_PICK_SIZE, ANDROID_PICK_SIZE)
                        }
                    Logger.i("ArtworkAccent", "android-idct/$nativeSample${if (skipSample > 1) "*$skipSample" else ""} ${srcW}x${srcH}->${preBmp.width}x${preBmp.height}->${targetW}x${targetH}->112")
                    return@withContext final112.themeColorOrNull()
                }
            } else if (skipSample > 1 && image.width == srcW && image.height == srcH) {
                val full = IntArray(srcW * srcH)
                image.readPixels(full)
                val preBmp = skSampledArgb(full, srcW, srcH, skipSample)
                val fitted = skiaLinearScale(preBmp, targetW, targetH)
                val final112 =
                    if (targetW == ANDROID_PICK_SIZE && targetH == ANDROID_PICK_SIZE) {
                        fitted
                    } else {
                        skiaLinearScale(fitted, ANDROID_PICK_SIZE, ANDROID_PICK_SIZE)
                    }
                Logger.i("ArtworkAccent", "android-sample/$skipSample ${srcW}x${srcH}->${preBmp.width}x${preBmp.height}->${targetW}x${targetH}->112")
                return@withContext final112.themeColorOrNull()
            }
        }
        image.androidReadableBitmap(ANDROID_PICK_SIZE, ANDROID_PICK_SIZE).themeColorOrNull()
    }

/** Exact Skia `SkSampledCodec` + `SkSwizzler` point-sampling (`start = sample / 2`, `dim = src / sample`). */
private fun skSampledArgb(
    src: IntArray,
    sw: Int,
    sh: Int,
    sample: Int,
): ImageBitmap {
    val dw = if (sample > sw) 1 else sw / sample
    val dh = if (sample > sh) 1 else sh / sample
    val start = sample / 2
    val out = IntArray(dw * dh)
    var o = 0
    for (y in 0 until dh) {
        val sy = (start + y * sample).coerceIn(0, sh - 1) * sw
        for (x in 0 until dw) {
            val sx = (start + x * sample).coerceIn(0, sw - 1)
            out[o++] = src[sy + sx]
        }
    }
    return readableBitmapFromArgb(out, dw, dh)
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
