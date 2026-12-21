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

// The accent picker follows the Android app, not desktop: Android's artworkPickerPixels calls
// Bitmap.createScaledBitmap(readable, 32, 32, filter = true), which is Skia's plain 2-tap bilinear
// sample (pixel-centre, edges clamped) with no mip level. Scaling the cover the same way here keeps
// iOS voting on the same 32x32 pixels as Android, so one picker serves both platforms.
actual fun ImageBitmap.toReadableBitmap(
    width: Int,
    height: Int,
): ImageBitmap {
    if (width <= 0 || height <= 0) return this
    if (this.width == width && this.height == height) return this
    val sw = this.width
    val sh = this.height
    val src = IntArray(sw * sh)
    readPixels(src)
    val pixels = bilinearScaled(src, sw, sh, width, height)
    val out = Bitmap()
    out.installPixels(
        ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE, ColorSpace.sRGB),
        pixels,
        width * 4,
    )
    return out.asComposeImageBitmap()
}

/** Pixel-centre taps for one axis: source size [n] to [d], exact rationals over [den]. */
private class BilinearTap(
    val i0: Int,
    val i1: Int,
    val rem: Long,
    val den: Long,
)

private fun bilinearTaps(
    n: Int,
    d: Int,
): Array<BilinearTap> {
    val den = 2L * d
    return Array(d) { o ->
        val num = (2L * o + 1) * n - d
        when {
            num <= 0L -> BilinearTap(0, 0, 0L, den)
            num >= (n - 1) * den -> BilinearTap(n - 1, n - 1, 0L, den)
            else -> {
                val i0 = (num / den).toInt()
                BilinearTap(i0, minOf(i0 + 1, n - 1), num - i0 * den, den)
            }
        }
    }
}

private fun channel(
    pixel: Int,
    shift: Int,
): Long = ((pixel ushr shift) and 0xFF).toLong()

/** Plain bilinear from [sw]x[sh] ARGB to [dw]x[dh], rounded half up; output bytes are BGRA. */
private fun bilinearScaled(
    src: IntArray,
    sw: Int,
    sh: Int,
    dw: Int,
    dh: Int,
): ByteArray {
    val xt = bilinearTaps(sw, dw)
    val yt = bilinearTaps(sh, dh)
    val out = ByteArray(dw * dh * 4)
    var o = 0
    for (y in 0 until dh) {
        val ty = yt[y]
        val r0 = ty.i0 * sw
        val r1 = ty.i1 * sw
        val wy0 = ty.den - ty.rem
        val wy1 = ty.rem
        for (x in 0 until dw) {
            val tx = xt[x]
            val c0 = tx.i0
            val c1 = tx.i1
            val wx0 = tx.den - tx.rem
            val wx1 = tx.rem
            val p00 = src[r0 + c0]
            val p01 = src[r0 + c1]
            val p10 = src[r1 + c0]
            val p11 = src[r1 + c1]
            val den = tx.den * ty.den
            out[o++] = scaledChannel(p00, p01, p10, p11, wx0, wx1, wy0, wy1, den, 0)
            out[o++] = scaledChannel(p00, p01, p10, p11, wx0, wx1, wy0, wy1, den, 8)
            out[o++] = scaledChannel(p00, p01, p10, p11, wx0, wx1, wy0, wy1, den, 16)
            out[o++] = 0xFF.toByte()
        }
    }
    return out
}

private fun scaledChannel(
    p00: Int,
    p01: Int,
    p10: Int,
    p11: Int,
    wx0: Long,
    wx1: Long,
    wy0: Long,
    wy1: Long,
    den: Long,
    shift: Int,
): Byte {
    val top = channel(p00, shift) * wx0 + channel(p01, shift) * wx1
    val bottom = channel(p10, shift) * wx0 + channel(p11, shift) * wx1
    val num = top * wy0 + bottom * wy1
    return ((2L * num + den) / (2L * den)).toInt().coerceIn(0, 255).toByte()
}
