package com.simohypers.limusic.expect.ui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import coil3.BitmapImage
import coil3.Image
import coil3.toBitmap
import kotlin.math.floor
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

// What Chrome's canvas does for desktop's `drawImage(img, 0, 0, 32, 32)`, which is how the
// artwork picker reads a cover: halve with Skia's mipmap kernels while a half still covers the
// destination, then bilinear-sample the rest. The halving is Skia's HQ downsampler, integer and
// lossy on purpose: even sides are a 2x2 average, an odd axis adds a 1-2-1 tap and an extra shift,
// all truncating. A straight area box filter rounds a near-black cover's bucket mean a byte away
// from Chrome (#060605 olive where desktop picks #050605 green), which flips the whole accent.
actual fun ImageBitmap.toReadableBitmap(
    width: Int,
    height: Int,
): ImageBitmap {
    if (width <= 0 || height <= 0) return this
    if (this.width == width && this.height == height) return this
    var srcWidth = this.width
    var srcHeight = this.height
    var src = IntArray(srcWidth * srcHeight)
    readPixels(src)
    while (srcWidth / 2 >= width && srcHeight / 2 >= height) {
        src = halvePixels(src, srcWidth, srcHeight)
        srcWidth /= 2
        srcHeight /= 2
    }
    val pixels = bilinearPixels(src, srcWidth, srcHeight, width, height)
    val out = Bitmap()
    out.installPixels(
        ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE, ColorSpace.sRGB),
        pixels,
        width * 4,
    )
    return out.asComposeImageBitmap()
}

/** One Skia mipmap level down: Skia's HQDownSampler 8888 kernels (2x2 box, 1-2-1 on an odd axis), truncating. */
private fun halvePixels(
    src: IntArray,
    w: Int,
    h: Int,
): IntArray {
    val dw = w / 2
    val dh = h / 2
    val oddW = (w and 1) == 1
    val oddH = (h and 1) == 1
    val out = IntArray(dw * dh)
    for (y in 0 until dh) {
        val r0 = 2 * y * w
        val r1 = r0 + w
        val r2 = r1 + w
        for (x in 0 until dw) {
            val c0 = 2 * x
            val c1 = c0 + 1
            val c2 = c0 + 2
            val p00 = src[r0 + c0]
            val p01 = src[r0 + c1]
            val p10 = src[r1 + c0]
            val p11 = src[r1 + c1]
            out[y * dw + x] =
                when {
                    !oddW && !oddH ->
                        pack(
                            (((p00 ushr 16) and 0xFF) + ((p01 ushr 16) and 0xFF) + ((p10 ushr 16) and 0xFF) + ((p11 ushr 16) and 0xFF)) shr 2,
                            (((p00 ushr 8) and 0xFF) + ((p01 ushr 8) and 0xFF) + ((p10 ushr 8) and 0xFF) + ((p11 ushr 8) and 0xFF)) shr 2,
                            ((p00 and 0xFF) + (p01 and 0xFF) + (p10 and 0xFF) + (p11 and 0xFF)) shr 2,
                        )
                    !oddW -> {
                        // 2_3: rows weighted 1-2-1 across 2y, 2y+1, 2y+2; the two columns summed.
                        val p20 = src[r2 + c0]
                        val p21 = src[r2 + c1]
                        pack(
                            (row121((p00 ushr 16) and 0xFF, (p10 ushr 16) and 0xFF, (p20 ushr 16) and 0xFF) +
                                row121((p01 ushr 16) and 0xFF, (p11 ushr 16) and 0xFF, (p21 ushr 16) and 0xFF)) shr 3,
                            (row121((p00 ushr 8) and 0xFF, (p10 ushr 8) and 0xFF, (p20 ushr 8) and 0xFF) +
                                row121((p01 ushr 8) and 0xFF, (p11 ushr 8) and 0xFF, (p21 ushr 8) and 0xFF)) shr 3,
                            (row121(p00 and 0xFF, p10 and 0xFF, p20 and 0xFF) +
                                row121(p01 and 0xFF, p11 and 0xFF, p21 and 0xFF)) shr 3,
                        )
                    }
                    !oddH -> {
                        // 3_2: 1-2-1 across the three columns, summed over the two rows, >> 3.
                        val p02 = src[r0 + c2]
                        val p12 = src[r1 + c2]
                        pack(
                            (row121((p00 ushr 16) and 0xFF, (p01 ushr 16) and 0xFF, (p02 ushr 16) and 0xFF) +
                                row121((p10 ushr 16) and 0xFF, (p11 ushr 16) and 0xFF, (p12 ushr 16) and 0xFF)) shr 3,
                            (row121((p00 ushr 8) and 0xFF, (p01 ushr 8) and 0xFF, (p02 ushr 8) and 0xFF) +
                                row121((p10 ushr 8) and 0xFF, (p11 ushr 8) and 0xFF, (p12 ushr 8) and 0xFF)) shr 3,
                            (row121(p00 and 0xFF, p01 and 0xFF, p02 and 0xFF) +
                                row121(p10 and 0xFF, p11 and 0xFF, p12 and 0xFF)) shr 3,
                        )
                    }
                    else -> {
                        // 3_3: both axes 1-2-1, >> 4.
                        val p02 = src[r0 + c2]
                        val p12 = src[r1 + c2]
                        val p20 = src[r2 + c0]
                        val p21 = src[r2 + c1]
                        val p22 = src[r2 + c2]
                        pack(
                            (band(p00, p01, p02, 16) + 2 * band(p10, p11, p12, 16) + band(p20, p21, p22, 16)) shr 4,
                            (band(p00, p01, p02, 8) + 2 * band(p10, p11, p12, 8) + band(p20, p21, p22, 8)) shr 4,
                            (band(p00, p01, p02, 0) + 2 * band(p10, p11, p12, 0) + band(p20, p21, p22, 0)) shr 4,
                        )
                    }
                }
        }
    }
    return out
}

private fun row121(
    a: Int,
    b: Int,
    c: Int,
): Int = a + 2 * b + c

/** One channel of three pixels; [shift] selects R (16), G (8) or B (0). */
private fun band(
    a: Int,
    b: Int,
    c: Int,
    shift: Int,
): Int = row121((a ushr shift) and 0xFF, (b ushr shift) and 0xFF, (c ushr shift) and 0xFF)

private fun pack(
    r: Int,
    g: Int,
    b: Int,
): Int = (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

/** Bilinear sample of [src] at pixel centres into a BGRA_8888 [dw]x[dh] buffer, bytes rounded. */
private fun bilinearPixels(
    src: IntArray,
    sw: Int,
    sh: Int,
    dw: Int,
    dh: Int,
): ByteArray {
    val x0s = IntArray(dw)
    val x1s = IntArray(dw)
    val fxs = DoubleArray(dw)
    for (x in 0 until dw) {
        val at = (x + 0.5) * sw / dw - 0.5
        val i = floor(at).toInt()
        x0s[x] = i.coerceIn(0, sw - 1)
        x1s[x] = (i + 1).coerceIn(0, sw - 1)
        fxs[x] = at - i
    }
    val out = ByteArray(dw * dh * 4)
    var o = 0
    for (y in 0 until dh) {
        val at = (y + 0.5) * sh / dh - 0.5
        val iy = floor(at).toInt()
        val fy = at - iy
        val row0 = iy.coerceIn(0, sh - 1) * sw
        val row1 = (iy + 1).coerceIn(0, sh - 1) * sw
        for (x in 0 until dw) {
            val fx = fxs[x]
            val p00 = src[row0 + x0s[x]]
            val p01 = src[row0 + x1s[x]]
            val p10 = src[row1 + x0s[x]]
            val p11 = src[row1 + x1s[x]]
            val r = bil((p00 ushr 16) and 0xFF, (p01 ushr 16) and 0xFF, (p10 ushr 16) and 0xFF, (p11 ushr 16) and 0xFF, fx, fy)
            val g = bil((p00 ushr 8) and 0xFF, (p01 ushr 8) and 0xFF, (p10 ushr 8) and 0xFF, (p11 ushr 8) and 0xFF, fx, fy)
            val b = bil(p00 and 0xFF, p01 and 0xFF, p10 and 0xFF, p11 and 0xFF, fx, fy)
            out[o++] = b.toByte()
            out[o++] = g.toByte()
            out[o++] = r.toByte()
            out[o++] = 0xFF.toByte()
        }
    }
    return out
}

private fun bil(
    c00: Int,
    c01: Int,
    c10: Int,
    c11: Int,
    fx: Double,
    fy: Double,
): Int {
    val top = c00 + (c01 - c00) * fx
    val bottom = c10 + (c11 - c10) * fx
    return floor(top + (bottom - top) * fy + 0.5).toInt().coerceIn(0, 255)
}
