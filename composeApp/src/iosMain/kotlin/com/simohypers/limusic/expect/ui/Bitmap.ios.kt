package com.simohypers.limusic.expect.ui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import coil3.BitmapImage
import coil3.Image
import coil3.toBitmap
import kotlin.math.floor
import kotlin.math.max
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.BlendMode
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Image as SkiaImage
import com.simohypers.limusic.ui.theme.AccentEngine
import com.simohypers.limusic.ui.theme.activeAccentEngine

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

// Two resamplers, picked by the user's accent engine:
//
// - Android (default): Bitmap.createScaledBitmap(readable, 32, 32, filter = true), a plain 2-tap
//   pixel-centre bilinear sample with no mip level. Scaling the cover the same way keeps iOS voting
//   on the same 32x32 pixels as the Android app, so one picker serves both platforms.
// - Windows: what desktop's Chrome GPU canvas does for `drawImage(img, 0, 0, 32, 32)`. Pinned
//   against Edge's GPU canvas (ANGLE D3D11) with synthetic probes; byte-exact on 544/120/68/34px
//   covers. Kept so the PC-parity picker can be selected without carrying a second build.
actual fun ImageBitmap.toReadableBitmap(
    width: Int,
    height: Int,
): ImageBitmap =
    when (activeAccentEngine) {
        AccentEngine.WINDOWS -> chromeReadableBitmap(width, height)
        AccentEngine.ANDROID -> androidReadableBitmap(width, height)
    }

/** Android's `Bitmap.createScaledBitmap(..., filter = true)`: plain 2-tap bilinear, pixel-centre, no mip. */
internal fun ImageBitmap.androidReadableBitmap(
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
    return readableBitmap(width, height, pixels)
}

// What Chrome's GPU canvas does for desktop's `drawImage(img, 0, 0, 32, 32)`, which is how the
// artwork picker reads a cover:
//
// 1. A mip level is picked by halving while `ceil(axis / 2^(level + 1))` stays at or above the
//    target (Chrome's MipMapUtil::GetLevelForSize): 544 -> 34, 120 -> 60, 68 -> 34, 34 -> 34.
// 2. The cover is scaled to the mip with a pixel-centre 2-tap bilinear, rounded half up to 8 bits.
//    (544 -> 34 samples the two centre pixels of each 16px span, not the average of the span.)
// 3. The mip is scaled to the target with the same bilinear in normalised [0,1] space and the
//    result truncated toward zero to binary16 before being rounded to a byte: the GPU's lerp
//    intermediate is a 16-bit float, and its truncation is worth about one byte step on 5% of
//    values. Dropping it is what put a near-black cover's bucket mean a byte off.
//
// Skia's software mip pipeline (HQ halving + 4-bit legacy bilinear) resampled differently and
// flipped those covers across the picker's saturation cutoff.
internal fun ImageBitmap.chromeReadableBitmap(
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
    val mw = axisMipSize(sw, level)
    val mh = axisMipSize(sh, level)
    val sampled = if (level > 0) mipPixels(src, sw, sh, mw, mh) else src
    val pixels = scalePixels(sampled, mw, mh, width, height)
    return readableBitmap(width, height, pixels)
}

private fun readableBitmap(
    width: Int,
    height: Int,
    pixels: ByteArray,
): ImageBitmap {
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

/** Pixel-centre taps for one axis: source size [n] to [d], in exact rationals over [den]. */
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

private val CHANNEL_SHIFTS = intArrayOf(16, 8, 0)

/** Android's stage: plain bilinear from [sw]x[sh] ARGB to [dw]x[dh], rounded half up; BGRA bytes. */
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

/** Chrome stage 1: bilinear down to the mip in 8-bit ARGB, rounded half up per channel. */
private fun mipPixels(
    src: IntArray,
    sw: Int,
    sh: Int,
    mw: Int,
    mh: Int,
): IntArray {
    val xt = bilinearTaps(sw, mw)
    val yt = bilinearTaps(sh, mh)
    val out = IntArray(mw * mh)
    for (y in 0 until mh) {
        val ty = yt[y]
        val r0 = ty.i0 * sw
        val r1 = ty.i1 * sw
        val wy0 = ty.den - ty.rem
        val wy1 = ty.rem
        for (x in 0 until mw) {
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
            var argb = 0xFF shl 24
            for (shift in CHANNEL_SHIFTS) {
                val top = channel(p00, shift) * wx0 + channel(p01, shift) * wx1
                val bottom = channel(p10, shift) * wx0 + channel(p11, shift) * wx1
                val num = top * wy0 + bottom * wy1
                val v = ((2L * num + den) / (2L * den)).toInt().coerceIn(0, 255)
                argb = argb or (v shl shift)
            }
            out[y * mw + x] = argb
        }
    }
    return out
}

/** Chrome stage 2: bilinear from the mip to the target, the lerp held to binary16 and truncated; BGRA bytes. */
private fun scalePixels(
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
            out[o++] = outputChannel(p00, p01, p10, p11, wx0, wx1, wy0, wy1, den, 0)
            out[o++] = outputChannel(p00, p01, p10, p11, wx0, wx1, wy0, wy1, den, 8)
            out[o++] = outputChannel(p00, p01, p10, p11, wx0, wx1, wy0, wy1, den, 16)
            out[o++] = 0xFF.toByte()
        }
    }
    return out
}

private fun outputChannel(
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
    val normalized = (num.toDouble() / den.toDouble()) / 255.0
    val half = truncateToHalf(normalized)
    return floor(half * 255.0 + 0.5).toInt().coerceIn(0, 255).toByte()
}

/**
 * [x] (0..1) rounded toward zero to binary16: 10 mantissa bits, and steps of 2^-24 below the
 * smallest normal 2^-14. Exactly what casting to float16 and stepping down when it rounded up does.
 */
private fun truncateToHalf(x: Double): Double {
    if (x <= 0.0) return 0.0
    val exponent = ((x.toRawBits() ushr 52) and 0x7FFL).toInt() - 1023
    val quantumExponent = if (exponent < -14) -24 else exponent - 10
    val quantum = Double.fromBits((quantumExponent + 1023).toLong() shl 52)
    return floor(x / quantum) * quantum
}

/** The artwork picker's target: 32x32, the size desktop's canvas `drawImage` reads. */
private const val PICK_SIZE = 32

/**
 * The accent picker's 32x32 pixels for a cover that arrived as JPEG, from its decoded [src] ARGB
 * pixels at [width] x [height]. The Windows engine's picker; kept verbatim from the pre-Android iOS
 * build so the PC-parity mode lands on the same bytes as before.
 *
 * Chrome hands an RGBA cover to the canvas as an RGBA texture (the path [chromeReadableBitmap]
 * models), but a JPEG is uploaded as Y/Cb/Cr planes and filtered per plane. So the colour is
 * recovered back into Y/Cb/Cr, each plane is scaled to the mip the same pixel-centre way (rounded
 * half up), and Y/Cb/Cr -> RGB runs at the mip size (normalised, binary16-truncated, rounded half
 * up) before the mip is scaled to 32x32 with the same binary16-truncated last lerp as
 * [scalePixels]. Pinned against Edge's GPU canvas on 231 sampled covers: 163 picks match the GPU
 * byte for byte and the rest stay within one byte of the bucket mean, where filtering RGB instead
 * put a near-black cover's bucket mean under the picker's saturation cutoff.
 */
internal fun jpegPickerPixels(
    src: IntArray,
    width: Int,
    height: Int,
): IntArray {
    val n = width * height
    val yPlane = IntArray(n)
    val cbPlane = IntArray(n)
    val crPlane = IntArray(n)
    for (i in 0 until n) {
        val p = src[i]
        val r = ((p shr 16) and 0xFF).toDouble()
        val g = ((p shr 8) and 0xFF).toDouble()
        val b = (p and 0xFF).toDouble()
        yPlane[i] = floor(0.299 * r + 0.587 * g + 0.114 * b + 0.5).toInt().coerceIn(0, 255)
        cbPlane[i] = floor(-0.168736 * r - 0.331264 * g + 0.5 * b + 128.5).toInt().coerceIn(0, 255)
        crPlane[i] = floor(0.5 * r - 0.418688 * g - 0.081312 * b + 128.5).toInt().coerceIn(0, 255)
    }
    val level = mipLevelForSize(width, height, PICK_SIZE, PICK_SIZE)
    val mw = axisMipSize(width, level)
    val mh = axisMipSize(height, level)
    val py = if (level > 0) planeMip(yPlane, width, height, mw, mh) else yPlane
    val pcb = if (level > 0) planeMip(cbPlane, width, height, mw, mh) else cbPlane
    val pcr = if (level > 0) planeMip(crPlane, width, height, mw, mh) else crPlane
    val rgb = IntArray(mw * mh)
    for (i in 0 until mw * mh) {
        val y = py[i] / 255.0
        val cb = (pcb[i] - 128.0) / 255.0
        val cr = (pcr[i] - 128.0) / 255.0
        val r = byteOf(truncateToHalf(max(0.0, y + 1.402 * cr)))
        val g = byteOf(truncateToHalf(max(0.0, y - 0.344136 * cb - 0.714136 * cr)))
        val b = byteOf(truncateToHalf(max(0.0, y + 1.772 * cb)))
        rgb[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
    return pickerStage2(rgb, mw, mh)
}

/** Stage 1 on one 8-bit plane: pixel-centre bilinear to [mw] x [mh], rounded half up. */
private fun planeMip(
    src: IntArray,
    sw: Int,
    sh: Int,
    mw: Int,
    mh: Int,
): IntArray {
    val xt = bilinearTaps(sw, mw)
    val yt = bilinearTaps(sh, mh)
    val out = IntArray(mw * mh)
    for (y in 0 until mh) {
        val ty = yt[y]
        val r0 = ty.i0 * sw
        val r1 = ty.i1 * sw
        val wy0 = ty.den - ty.rem
        val wy1 = ty.rem
        for (x in 0 until mw) {
            val tx = xt[x]
            val c0 = tx.i0
            val c1 = tx.i1
            val wx0 = tx.den - tx.rem
            val wx1 = tx.rem
            val top = src[r0 + c0].toLong() * wx0 + src[r0 + c1].toLong() * wx1
            val bottom = src[r1 + c0].toLong() * wx0 + src[r1 + c1].toLong() * wx1
            val num = top * wy0 + bottom * wy1
            val den = tx.den * ty.den
            out[y * mw + x] = ((2L * num + den) / (2L * den)).toInt().coerceIn(0, 255)
        }
    }
    return out
}

/** Stage 2 from packed ARGB mip pixels to 32x32 packed ARGB, the lerp held to binary16. */
private fun pickerStage2(
    src: IntArray,
    sw: Int,
    sh: Int,
): IntArray {
    val xt = bilinearTaps(sw, PICK_SIZE)
    val yt = bilinearTaps(sh, PICK_SIZE)
    val out = IntArray(PICK_SIZE * PICK_SIZE)
    var o = 0
    for (y in 0 until PICK_SIZE) {
        val ty = yt[y]
        val r0 = ty.i0 * sw
        val r1 = ty.i1 * sw
        val wy0 = ty.den - ty.rem
        val wy1 = ty.rem
        for (x in 0 until PICK_SIZE) {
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
            val r = outputChannel(p00, p01, p10, p11, wx0, wx1, wy0, wy1, den, 16).toInt() and 0xFF
            val g = outputChannel(p00, p01, p10, p11, wx0, wx1, wy0, wy1, den, 8).toInt() and 0xFF
            val b = outputChannel(p00, p01, p10, p11, wx0, wx1, wy0, wy1, den, 0).toInt() and 0xFF
            out[o++] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }
    return out
}

private fun byteOf(half: Double): Int = floor(half * 255.0 + 0.5).toInt().coerceIn(0, 255)

/** Wraps packed 0xFFRRGGBB [pixels] at [width] x [height] into an sRGB Compose [ImageBitmap]. */
internal fun readableBitmapFromArgb(
    pixels: IntArray,
    width: Int,
    height: Int,
): ImageBitmap {
    val bytes = ByteArray(width * height * 4)
    var o = 0
    for (p in pixels) {
        bytes[o++] = (p and 0xFF).toByte()
        bytes[o++] = ((p ushr 8) and 0xFF).toByte()
        bytes[o++] = ((p ushr 16) and 0xFF).toByte()
        bytes[o++] = 0xFF.toByte()
    }
    return readableBitmap(width, height, bytes)
}

/** Plain 2-tap pixel-centre bilinear on packed 0xFFRRGGBB pixels, returning packed 0xFFRRGGBB. */
internal fun bilinearScaleArgb(
    src: IntArray,
    sw: Int,
    sh: Int,
    dw: Int,
    dh: Int,
): IntArray {
    if (sw == dw && sh == dh) return src
    val xt = bilinearTaps(sw, dw)
    val yt = bilinearTaps(sh, dh)
    val out = IntArray(dw * dh)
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
            val r = scaledChannelInt(p00, p01, p10, p11, wx0, wx1, wy0, wy1, den, 16)
            val g = scaledChannelInt(p00, p01, p10, p11, wx0, wx1, wy0, wy1, den, 8)
            val b = scaledChannelInt(p00, p01, p10, p11, wx0, wx1, wy0, wy1, den, 0)
            out[o++] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }
    return out
}

private fun scaledChannelInt(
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
): Int {
    val top = channel(p00, shift) * wx0 + channel(p01, shift) * wx1
    val bottom = channel(p10, shift) * wx0 + channel(p11, shift) * wx1
    val num = top * wy0 + bottom * wy1
    return ((2L * num + den) / (2L * den)).toInt().coerceIn(0, 255)
}

/**
 * Exact replica of Chromium's `getContext('2d', { willReadFrequently: true }).drawImage(img, 0, 0, 32, 32)`
 * (what `SimoHypers/limusic/ui/src/lib/artcolor.ts` actually executes on Windows):
 *
 * 1. If the cover wasn't already half-scaled by `jpeg_idct_4x4`, run `(lv - 1)` steps of
 *    `SkMipmapHQDownSampler` (`floor/2`, trunc: `2x2 >> 2`, `2x3`/`3x2` 1-2-1 `>> 3`, `3x3 >> 4`).
 * 2. Step to `ceil(w / 2^lv) x ceil(h / 2^lv)` (`2x2 >> 2` trunc when exact 2x2, else float64
 *    bilinear round-half-up).
 * 3. Final draw to `32x32` with Skia's `S32_opaque_D32_filter_DX`: `inv = 1f / (32f / mipDim)`,
 *    `fx = floor(((o + 0.5f) * inv - 0.5f) * 65536.0)`, 4-bit subpixel `(fx >> 12) & 0xF`, `>> 8`.
 */
internal fun windowsCpuMip32(
    src: IntArray,
    sw: Int,
    sh: Int,
    alreadyHalfIdct: Boolean = false,
): IntArray {
    if (sw <= 0 || sh <= 0) return IntArray(PICK_SIZE * PICK_SIZE)
    if (alreadyHalfIdct) return skiaBilinear4Bit(src, sw, sh, PICK_SIZE, PICK_SIZE)
    val lv = mipLevelForSize(sw, sh, PICK_SIZE, PICK_SIZE)
    if (lv == 0) return skiaBilinear4Bit(src, sw, sh, PICK_SIZE, PICK_SIZE)

    var cur = src
    var cw = sw
    var ch = sh
    repeat(lv - 1) {
        val (next, nw, nh) = skMipmapHqHalve(cur, cw, ch)
        cur = next
        cw = nw
        ch = nh
    }
    val tw = axisMipSize(sw, lv)
    val th = axisMipSize(sh, lv)
    if (tw * 2 == cw && th * 2 == ch) {
        val (next, nw, nh) = skMipmapHqHalve(cur, cw, ch)
        cur = next
        cw = nw
        ch = nh
    } else {
        cur = bilinearScaleArgb(cur, cw, ch, tw, th)
        cw = tw
        ch = th
    }
    return skiaBilinear4Bit(cur, cw, ch, PICK_SIZE, PICK_SIZE)
}

/** `SkMipmapHQDownSampler::buildLevel` for 8888 pixels (2x2/2x3/3x2/3x3, truncating right shift). */
private fun skMipmapHqHalve(
    src: IntArray,
    sw: Int,
    sh: Int,
): Triple<IntArray, Int, Int> {
    val nw = max(1, sw shr 1)
    val nh = max(1, sh shr 1)
    val out = IntArray(nw * nh)
    val oddW = (sw and 1) != 0 && sw > 1
    val oddH = (sh and 1) != 0 && sh > 1
    fun r(p: Int) = (p ushr 16) and 0xFF
    fun g(p: Int) = (p ushr 8) and 0xFF
    fun b(p: Int) = p and 0xFF
    for (y in 0 until nh) {
        val y0 = y * 2 * sw
        val y1 = if (sh > 1) y0 + sw else y0
        val y2 = if (oddH) y1 + sw else y1
        val oy = y * nw
        for (x in 0 until nw) {
            val x0 = x * 2
            val x1 = if (sw > 1) x0 + 1 else x0
            val x2 = if (oddW) x1 + 1 else x1
            val rr: Int
            val gg: Int
            val bb: Int
            when {
                !oddW && !oddH -> {
                    val p00 = src[y0 + x0]
                    val p01 = src[y0 + x1]
                    val p10 = src[y1 + x0]
                    val p11 = src[y1 + x1]
                    rr = (r(p00) + r(p01) + r(p10) + r(p11)) shr 2
                    gg = (g(p00) + g(p01) + g(p10) + g(p11)) shr 2
                    bb = (b(p00) + b(p01) + b(p10) + b(p11)) shr 2
                }
                !oddW && oddH -> {
                    val p00 = src[y0 + x0]
                    val p01 = src[y0 + x1]
                    val p10 = src[y1 + x0]
                    val p11 = src[y1 + x1]
                    val p20 = src[y2 + x0]
                    val p21 = src[y2 + x1]
                    rr = (r(p00) + r(p01) + (r(p10) + r(p11)) * 2 + r(p20) + r(p21)) shr 3
                    gg = (g(p00) + g(p01) + (g(p10) + g(p11)) * 2 + g(p20) + g(p21)) shr 3
                    bb = (b(p00) + b(p01) + (b(p10) + b(p11)) * 2 + b(p20) + b(p21)) shr 3
                }
                oddW && !oddH -> {
                    val p00 = src[y0 + x0]
                    val p01 = src[y0 + x1]
                    val p02 = src[y0 + x2]
                    val p10 = src[y1 + x0]
                    val p11 = src[y1 + x1]
                    val p12 = src[y1 + x2]
                    rr = (r(p00) + r(p10) + (r(p01) + r(p11)) * 2 + r(p02) + r(p12)) shr 3
                    gg = (g(p00) + g(p10) + (g(p01) + g(p11)) * 2 + g(p02) + g(p12)) shr 3
                    bb = (b(p00) + b(p10) + (b(p01) + b(p11)) * 2 + b(p02) + b(p12)) shr 3
                }
                else -> {
                    val p00 = src[y0 + x0]
                    val p01 = src[y0 + x1]
                    val p02 = src[y0 + x2]
                    val p10 = src[y1 + x0]
                    val p11 = src[y1 + x1]
                    val p12 = src[y1 + x2]
                    val p20 = src[y2 + x0]
                    val p21 = src[y2 + x1]
                    val p22 = src[y2 + x2]
                    rr = (r(p00) + 2 * r(p01) + r(p02) + 2 * r(p10) + 4 * r(p11) + 2 * r(p12) + r(p20) + 2 * r(p21) + r(p22)) shr 4
                    gg = (g(p00) + 2 * g(p01) + g(p02) + 2 * g(p10) + 4 * g(p11) + 2 * g(p12) + g(p20) + 2 * g(p21) + g(p22)) shr 4
                    bb = (b(p00) + 2 * b(p01) + b(p02) + 2 * b(p10) + 4 * b(p11) + 2 * b(p12) + b(p20) + 2 * b(p21) + b(p22)) shr 4
                }
            }
            out[oy + x] = (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bb
        }
    }
    return Triple(out, nw, nh)
}

/**
 * Exact Android 16 Skia `SkCanvas::drawImageRect(..., SkSamplingOptions(SkFilterMode::kLinear, SkMipmapMode::kNone))`
 * scale used by `hwui/ImageDecoder.cpp` and `Bitmap.createScaledBitmap(..., filter = true)`.
 */
internal fun skiaLinearScale(
    src: ImageBitmap,
    dw: Int,
    dh: Int,
): ImageBitmap {
    if (src.width == dw && src.height == dh) return src
    val out = Bitmap()
    out.allocPixels(ImageInfo(dw, dh, ColorType.BGRA_8888, ColorAlphaType.OPAQUE, ColorSpace.sRGB))
    val img = SkiaImage.makeFromBitmap(src.asSkiaBitmap())
    val srcRect = Rect.makeXYWH(0f, 0f, src.width.toFloat(), src.height.toFloat())
    val dstRect = Rect.makeXYWH(0f, 0f, dw.toFloat(), dh.toFloat())
    val paint = Paint().apply { blendMode = BlendMode.SRC }
    val canvas = Canvas(out)
    canvas.drawImageRect(img, srcRect, dstRect, FilterMipmap(FilterMode.LINEAR, MipmapMode.NONE), paint, false)
    out.setImmutable()
    return out.asComposeImageBitmap()
}

/** Skia `S32_opaque_D32_filter_DX` 4-bit bilinear scaling using IEEE-754 float32 `invScale`. */
internal fun skiaBilinear4Bit(
    src: IntArray,
    sw: Int,
    sh: Int,
    dw: Int,
    dh: Int,
): IntArray {
    if (sw == dw && sh == dh) return src
    val x0 = IntArray(dw)
    val x1 = IntArray(dw)
    val sx = IntArray(dw)
    val y0 = IntArray(dh)
    val y1 = IntArray(dh)
    val sy = IntArray(dh)
    fillSkiaAxisF32(sw, dw, x0, x1, sx)
    fillSkiaAxisF32(sh, dh, y0, y1, sy)
    val out = IntArray(dw * dh)
    var o = 0
    for (y in 0 until dh) {
        val r0 = y0[y] * sw
        val r1 = y1[y] * sw
        val wy1 = sy[y]
        val wy0 = 16 - wy1
        for (x in 0 until dw) {
            val c0 = x0[x]
            val c1 = x1[x]
            val wx1 = sx[x]
            val wx0 = 16 - wx1
            val p00 = src[r0 + c0]
            val p01 = src[r0 + c1]
            val p10 = src[r1 + c0]
            val p11 = src[r1 + c1]
            val r = ((((p00 ushr 16) and 0xFF) * wx0 + ((p01 ushr 16) and 0xFF) * wx1) * wy0 + (((p10 ushr 16) and 0xFF) * wx0 + ((p11 ushr 16) and 0xFF) * wx1) * wy1) shr 8
            val g = ((((p00 ushr 8) and 0xFF) * wx0 + ((p01 ushr 8) and 0xFF) * wx1) * wy0 + (((p10 ushr 8) and 0xFF) * wx0 + ((p11 ushr 8) and 0xFF) * wx1) * wy1) shr 8
            val b = (((p00 and 0xFF) * wx0 + (p01 and 0xFF) * wx1) * wy0 + ((p10 and 0xFF) * wx0 + (p11 and 0xFF) * wx1) * wy1) shr 8
            out[o++] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }
    return out
}

private fun fillSkiaAxisF32(
    n: Int,
    d: Int,
    i0: IntArray,
    i1: IntArray,
    sub: IntArray,
) {
    val inv = 1.0f / (d.toFloat() / n.toFloat())
    val maxFx = (n - 1) shl 16
    for (o in 0 until d) {
        val pos = (o.toFloat() + 0.5f) * inv - 0.5f
        val fx = floor(pos.toDouble() * 65536.0).toInt()
        when {
            fx <= 0 -> {
                i0[o] = 0
                i1[o] = 0
                sub[o] = 0
            }
            fx >= maxFx -> {
                i0[o] = n - 1
                i1[o] = n - 1
                sub[o] = 0
            }
            else -> {
                val base = fx shr 16
                i0[o] = base
                i1[o] = minOf(base + 1, n - 1)
                sub[o] = (fx shr 12) and 0xF
            }
        }
    }
}
