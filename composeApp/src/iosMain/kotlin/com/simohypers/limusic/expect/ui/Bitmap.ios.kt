package com.simohypers.limusic.expect.ui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import coil3.BitmapImage
import coil3.Image
import coil3.toBitmap
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.ImageInfo
import kotlin.math.floor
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

// Bilinear at destination pixel centres, truncated per channel the way Chrome's canvas downscale
// is. Skia's own scaled draw rounds each tap up on ARM, and on a near-black cover that bias is
// enough to move the picker's dark-bucket mean from #060605 to #060706, under its 0.15 cutoff.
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

    val x0 = IntArray(width)
    val x1 = IntArray(width)
    val xFraction = DoubleArray(width)
    val stepX = srcWidth.toDouble() / width
    for (x in 0 until width) {
        val at = (x + 0.5) * stepX - 0.5
        val base = floor(at).toInt()
        x0[x] = base.coerceIn(0, srcWidth - 1)
        x1[x] = (base + 1).coerceIn(0, srcWidth - 1)
        xFraction[x] = at - base
    }
    val y0 = IntArray(height)
    val y1 = IntArray(height)
    val yFraction = DoubleArray(height)
    val stepY = srcHeight.toDouble() / height
    for (y in 0 until height) {
        val at = (y + 0.5) * stepY - 0.5
        val base = floor(at).toInt()
        y0[y] = base.coerceIn(0, srcHeight - 1)
        y1[y] = (base + 1).coerceIn(0, srcHeight - 1)
        yFraction[y] = at - base
    }

    val pixels = ByteArray(width * height * 4)
    var offset = 0
    for (y in 0 until height) {
        val row0 = y0[y] * srcWidth
        val row1 = y1[y] * srcWidth
        val fy = yFraction[y]
        val gy = 1.0 - fy
        for (x in 0 until width) {
            val fx = xFraction[x]
            val gx = 1.0 - fx
            val p00 = src[row0 + x0[x]]
            val p10 = src[row0 + x1[x]]
            val p01 = src[row1 + x0[x]]
            val p11 = src[row1 + x1[x]]
            pixels[offset++] = interpolate(p00, p10, p01, p11, 0, gx, fx, gy, fy).toByte()
            pixels[offset++] = interpolate(p00, p10, p01, p11, 8, gx, fx, gy, fy).toByte()
            pixels[offset++] = interpolate(p00, p10, p01, p11, 16, gx, fx, gy, fy).toByte()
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

private fun interpolate(
    p00: Int,
    p10: Int,
    p01: Int,
    p11: Int,
    shift: Int,
    gx: Double,
    fx: Double,
    gy: Double,
    fy: Double,
): Int {
    val top = ((p00 ushr shift) and 0xFF) * gx + ((p10 ushr shift) and 0xFF) * fx
    val bottom = ((p01 ushr shift) and 0xFF) * gx + ((p11 ushr shift) and 0xFF) * fx
    return floor(top * gy + bottom * fy).toInt().coerceIn(0, 255)
}
