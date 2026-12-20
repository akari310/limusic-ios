package com.simohypers.limusic.expect.ui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import coil3.BitmapImage
import coil3.Image
import coil3.toBitmap
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.sqrt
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
// artwork picker reads a cover, in two stages:
//
// 1. SoftwareImageDecodeCache picks the nearest mip-level decode size (ceil-halved on each axis),
//    then scales the decoded cover to it with Skia's medium sampling: SkMipmap chooses a HQ mip
//    level by geometric mean scale (levelNum = floor(-log2(scale) - 0.5 + 0.5)), and the raster
//    pipeline samples that mip with exact-rational bilinear, rounding half up. The HQ mips are
//    Skia's integer kernels: 2x2 box on even axes, 1-2-1 on odd ones, truncating.
// 2. The cached decode is drawn to the 32x32 canvas with low filtering, which is Skia's legacy
//    4-bit bilinear. Its source coordinates come from SkMatrix's float32 inverse scale stepped in
//    16.16 fixed point, so the 1/16 weights are floor() of bits 12..15 of that fixed value (the
//    float32 reciprocal matters: 32/60 inverts to 1.87499988, not 1.875, and shifts weights on
//    exact 1/16 boundaries). Horizontal and vertical passes stay in 16-bit lanes and truncate once
//    after the joint >> 8, as in S32_alpha_D32_filter_DX.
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

    val level = mipLevelForSize(sw, sh, width, height)
    val pixels: ByteArray
    if (level == 0) {
        pixels = legacyDraw(src, sw, sh, width, height)
    } else {
        val dw = axisMipSize(sw, level)
        val dh = axisMipSize(sh, level)
        val scale = sqrt((dw.toDouble() / sw) * (dh.toDouble() / sh))
        val mipNum = floor(max(-log2(scale) - 0.5, 0.0) + 0.5).toInt()
        // SkMipmapAccessor picks getLevel(mipNum - 1), i.e. mipNum HQ halvings.
        var base = src
        var bw = sw
        var bh = sh
        var halvings = mipNum
        while (halvings > 0 && bw >= 2 && bh >= 2) {
            base = halvePixels(base, bw, bh)
            bw /= 2
            bh /= 2
            halvings--
        }
        val decoded = sampleHighPrecision(base, bw, bh, dw, dh)
        pixels = legacyDraw(decoded, dw, dh, width, height)
    }
    val out = Bitmap()
    out.installPixels(
        ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE, ColorSpace.sRGB),
        pixels,
        width * 4,
    )
    return out.asComposeImageBitmap()
}

/** cc::MipMapUtil::GetLevelForSize: smallest level whose next mip is smaller than the target. */
private fun mipLevelForSize(
    w: Int,
    h: Int,
    tw: Int,
    th: Int,
): Int {
    var level = 0
    while (true) {
        if (axisMipSize(w, level + 1) < tw || axisMipSize(h, level + 1) < th) return level
        if (axisMipSize(w, level) == 1 && axisMipSize(h, level) == 1) return level
        level++
    }
}

/** cc::ScaleAxisToMipLevel: ceil(axis / 2^level), at least 1. */
private fun axisMipSize(
    base: Int,
    level: Int,
): Int = if (level == 0) base else max(1, (base + (1 shl level) - 1) shr level)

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

private class HighTap(
    val i0: Int,
    val i1: Int,
    val w0: Long,
    val w1: Long,
)

/** Pixel-centre taps for the raster pipeline's high precision bilinear, exact rational weights. */
private fun highTaps(
    n: Int,
    d: Int,
): Array<HighTap> {
    val den = 2 * d
    return Array(d) { o ->
        val num = (2 * o + 1) * n - d
        when {
            num <= 0 -> HighTap(0, 0, den.toLong(), 0)
            num >= (n - 1) * den -> HighTap(n - 1, n - 1, den.toLong(), 0)
            else -> {
                val i0 = num / den
                val rem = num - i0 * den
                HighTap(i0, minOf(i0 + 1, n - 1), (den - rem).toLong(), rem.toLong())
            }
        }
    }
}

/** SkImageShader bilinear sample (both axes jointly, round half up per channel) into ARGB pixels. */
private fun sampleHighPrecision(
    src: IntArray,
    sw: Int,
    sh: Int,
    dw: Int,
    dh: Int,
): IntArray {
    if (sw == dw && sh == dh) return src.copyOf()
    val xt = highTaps(sw, dw)
    val yt = highTaps(sh, dh)
    val den = 4L * dw * dh
    val out = IntArray(dw * dh)
    for (y in 0 until dh) {
        val ty = yt[y]
        val r0 = ty.i0 * sw
        val r1 = ty.i1 * sw
        for (x in 0 until dw) {
            val tx = xt[x]
            var rgb = 0
            for (shift in CHANNEL_SHIFTS) {
                val a = (src[r0 + tx.i0] ushr shift) and 0xFF
                val b = (src[r0 + tx.i1] ushr shift) and 0xFF
                val c = (src[r1 + tx.i0] ushr shift) and 0xFF
                val d = (src[r1 + tx.i1] ushr shift) and 0xFF
                val top = a.toLong() * tx.w0 + b.toLong() * tx.w1
                val bottom = c.toLong() * tx.w0 + d.toLong() * tx.w1
                val num = top * ty.w0 + bottom * ty.w1
                val v = ((2L * num + den) / (2L * den)).toInt().coerceIn(0, 255)
                rgb = rgb or (v shl shift)
            }
            out[y * dw + x] = (0xFF shl 24) or rgb
        }
    }
    return out
}

private val CHANNEL_SHIFTS = intArrayOf(16, 8, 0)

private class LegacyTap(
    val x0: Int,
    val x1: Int,
    val w: Int,
)

/** Skia legacy 4-bit taps: float32 inverse scale stepped in 16.16 fixed point, weight = bits 12..15. */
private fun legacyTaps(
    n: Int,
    d: Int,
): Array<LegacyTap> {
    val inv = 1.0f / (d.toFloat() / n.toFloat())
    val maxIndex = n - 1
    val half = 1L shl 31
    return Array(d) { o ->
        val pt = (o + 0.5f) * inv
        val fx = (pt * 4294967296.0f).toLong() - half
        val f = (fx shr 16).toInt()
        val hiRaw = f shr 16
        LegacyTap(hiRaw.coerceIn(0, maxIndex), (hiRaw + 1).coerceIn(0, maxIndex), (f shr 12) and 0xF)
    }
}

/** Low-filter draw: Skia legacy bilinear, joint 16-bit x/y lerp truncated once by >> 8; BGRA bytes. */
private fun legacyDraw(
    src: IntArray,
    sw: Int,
    sh: Int,
    dw: Int,
    dh: Int,
): ByteArray {
    val xt = legacyTaps(sw, dw)
    val yt = legacyTaps(sh, dh)
    val out = ByteArray(dw * dh * 4)
    var o = 0
    for (y in 0 until dh) {
        val ty = yt[y]
        val r0 = ty.x0 * sw
        val r1 = ty.x1 * sw
        val wy = ty.w
        for (x in 0 until dw) {
            val tx = xt[x]
            val wx = tx.w
            val p00 = src[r0 + tx.x0]
            val p01 = src[r0 + tx.x1]
            val p10 = src[r1 + tx.x0]
            val p11 = src[r1 + tx.x1]
            out[o++] = legacyChannel(p00, p01, p10, p11, wx, wy, 0).toByte()
            out[o++] = legacyChannel(p00, p01, p10, p11, wx, wy, 8).toByte()
            out[o++] = legacyChannel(p00, p01, p10, p11, wx, wy, 16).toByte()
            out[o++] = 0xFF.toByte()
        }
    }
    return out
}

private fun legacyChannel(
    p00: Int,
    p01: Int,
    p10: Int,
    p11: Int,
    wx: Int,
    wy: Int,
    shift: Int,
): Int {
    val c00 = (p00 ushr shift) and 0xFF
    val c01 = (p01 ushr shift) and 0xFF
    val c10 = (p10 ushr shift) and 0xFF
    val c11 = (p11 ushr shift) and 0xFF
    val h0 = c00 * (16 - wx) + c01 * wx
    val h1 = c10 * (16 - wx) + c11 * wx
    return (h0 * (16 - wy) + h1 * wy) shr 8
}
