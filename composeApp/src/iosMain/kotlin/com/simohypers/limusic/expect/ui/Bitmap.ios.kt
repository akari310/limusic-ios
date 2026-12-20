package com.simohypers.limusic.expect.ui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import coil3.BitmapImage
import coil3.Image
import coil3.toBitmap
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Image as SkiaImage

actual fun ImageBitmap.toByteArray(): ByteArray? = encode(EncodedImageFormat.JPEG, 100)

actual fun ImageBitmap.toPngByteArray(): ByteArray? = encode(EncodedImageFormat.PNG, 100)

private fun ImageBitmap.encode(
    format: EncodedImageFormat,
    quality: Int,
): ByteArray? =
    runCatching {
        SkiaImage.makeFromBitmap(asSkiaBitmap()).encodeToData(format, quality)?.bytes
    }.getOrNull()

actual fun Image.toImageBitmap(): ImageBitmap =
    when (this) {
        is BitmapImage -> bitmap.asComposeImageBitmap()
        else -> toBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1)).asComposeImageBitmap()
    }

// Area-weighted box filter: each destination pixel is the mean of the source pixels under it.
// Desktop reads the cover through Chrome's canvas drawImage, which averages the source under each
// destination pixel. Point bilinear sampling (Skia's scaled draw or a hand-rolled bilinear) can be
// a byte per channel away, and on a near-black cover that decides whether the picker's dark bucket
// lands at #060605 (picked) or #060706 (under its 0.15 saturation cutoff). The filter is separable:
// the vertical pass averages whole rows into a float row, then the horizontal pass combines them.
actual fun ImageBitmap.toReadableBitmap(
    width: Int,
    height: Int,
): ImageBitmap {
    if (width <= 0 || height <= 0) return this
    if (this.width == width && this.height == height) return this
    val srcWidth = this.width
    val srcHeight = this.height
    val src = IntArray(srcWidth * srcHeight)
    readPixels(src)

    val xSpans = spanTable(srcWidth, width)
    val ySpans = spanTable(srcHeight, height)
    val row = DoubleArray(srcWidth * 3)
    val pixels = ByteArray(width * height * 4)
    var offset = 0
    for (y in 0 until height) {
        row.fill(0.0)
        val spanY = ySpans[y]
        for (k in spanY.weights.indices) {
            val weight = spanY.weights[k]
            if (weight == 0.0) continue
            var at = (spanY.start + k) * srcWidth
            for (x in 0 until srcWidth) {
                val p = src[at++]
                row[x * 3] += ((p ushr 16) and 0xFF) * weight
                row[x * 3 + 1] += ((p ushr 8) and 0xFF) * weight
                row[x * 3 + 2] += (p and 0xFF) * weight
            }
        }
        for (x in 0 until width) {
            val spanX = xSpans[x]
            var r = 0.0
            var g = 0.0
            var b = 0.0
            for (k in spanX.weights.indices) {
                val weight = spanX.weights[k]
                if (weight == 0.0) continue
                val base = (spanX.start + k) * 3
                r += row[base] * weight
                g += row[base + 1] * weight
                b += row[base + 2] * weight
            }
            pixels[offset++] = b.toInt().coerceIn(0, 255).toByte()
            pixels[offset++] = g.toInt().coerceIn(0, 255).toByte()
            pixels[offset++] = r.toInt().coerceIn(0, 255).toByte()
            pixels[offset++] = 0xFF.toByte()
        }
    }
    val out = Bitmap()
    out.installPixels(
        ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE, ColorSpace.sRGB),
        pixels,
        width * 4,
    )
    return out.asComposeImageBitmap()
}

/** The source pixels [dst] index [i] of [dst] covers, and the share of each in its mean. */
private class Span(
    val start: Int,
    val weights: DoubleArray,
)

private fun spanTable(
    src: Int,
    dst: Int,
): Array<Span> =
    Array(dst) { i ->
        val step = src.toDouble() / dst
        val from = i * step
        val to = (i + 1) * step
        val start = floor(from).toInt().coerceIn(0, src - 1)
        val end = (ceil(to).toInt() - 1).coerceIn(start, src - 1)
        val weights =
            DoubleArray(end - start + 1) { k ->
                val at = start + k
                val overlap = min(to, (at + 1).toDouble()) - max(from, at.toDouble())
                if (overlap > 0.0) overlap / step else 0.0
            }
        Span(start, weights)
    }
