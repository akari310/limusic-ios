package com.simohypers.limusic.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import com.simohypers.limusic.expect.ui.toReadableBitmap
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Desktop's artwork accent picker, ported from `ui/src/lib/artcolor.ts`.
 *
 * The pick is deliberately crude: the cover is read at 32x32, every pixel votes with
 * `saturation * (1 - |maxChannel - 0.65|)` into a 3-bit-per-channel bucket, and the bucket with the
 * highest summed score wins. Its mean colour comes back raw; [toArtworkAccent] bands it to the
 * brightness the mode needs, so one stored pick serves both light and dark and matches the desktop
 * app's accent instead of Material's HCT scheme.
 */

private const val PICK_SIZE = 32
private const val TARGET_DARK = 0.65
private const val TARGET_LIGHT = 0.39
private const val S_MIN = 0.45
private const val S_MAX = 0.85

/**
 * The winning colour of [image], or null for a cover with no colour worth taking (a greyscale cover
 * would otherwise have a hue invented for it out of JPEG noise). The image is box-averaged down to
 * 32x32 first, like the desktop draws the cover into a 32x32 canvas.
 */
fun pickArtworkColor(image: ImageBitmap): Color? {
    val width = image.width
    val height = image.height
    if (width <= 0 || height <= 0) return null
    val pixels = IntArray(width * height)
    image.toReadableBitmap(width, height).readPixels(pixels)

    val counts = IntArray(512)
    val sumR = LongArray(512)
    val sumG = LongArray(512)
    val sumB = LongArray(512)
    val scores = DoubleArray(512)
    val seen = BooleanArray(512)
    val order = IntArray(512)
    var orderSize = 0

    for (dy in 0 until PICK_SIZE) {
        val y0 = dy.toDouble() * height / PICK_SIZE
        val y1 = (dy + 1).toDouble() * height / PICK_SIZE
        val sy0 = floor(y0).toInt()
        val sy1 = min(height, ceil(y1).toInt())
        for (dx in 0 until PICK_SIZE) {
            val x0 = dx.toDouble() * width / PICK_SIZE
            val x1 = (dx + 1).toDouble() * width / PICK_SIZE
            val sx0 = floor(x0).toInt()
            val sx1 = min(width, ceil(x1).toInt())
            var r = 0.0
            var g = 0.0
            var b = 0.0
            var area = 0.0
            for (sy in sy0 until sy1) {
                val wy = min(y1, (sy + 1).toDouble()) - max(y0, sy.toDouble())
                if (wy <= 0.0) continue
                val row = sy * width
                for (sx in sx0 until sx1) {
                    val wx = min(x1, (sx + 1).toDouble()) - max(x0, sx.toDouble())
                    if (wx <= 0.0) continue
                    val p = pixels[row + sx]
                    val weight = wx * wy
                    r += ((p shr 16) and 0xFF) * weight
                    g += ((p shr 8) and 0xFF) * weight
                    b += (p and 0xFF) * weight
                    area += weight
                }
            }
            if (area <= 0.0) continue
            val cr = roundByte(r / area)
            val cg = roundByte(g / area)
            val cb = roundByte(b / area)
            val maxChannel = max(cr, max(cg, cb)) / 255.0
            val minChannel = min(cr, min(cg, cb)) / 255.0
            val saturation = if (maxChannel > 0.0) (maxChannel - minChannel) / maxChannel else 0.0
            val score = saturation * (1.0 - abs(maxChannel - 0.65))
            val key = ((cr shr 5) shl 6) or ((cg shr 5) shl 3) or (cb shr 5)
            if (!seen[key]) {
                seen[key] = true
                order[orderSize++] = key
            }
            counts[key]++
            sumR[key] += cr
            sumG[key] += cg
            sumB[key] += cb
            scores[key] += score
        }
    }

    var best = -1
    var bestScore = 0.0
    for (i in 0 until orderSize) {
        val key = order[i]
        if (best < 0 || scores[key] > bestScore) {
            best = key
            bestScore = scores[key]
        }
    }
    if (best < 0) return null
    val n = counts[best]
    val picked =
        (roundByte(sumR[best].toDouble() / n) shl 16) or
            (roundByte(sumG[best].toDouble() / n) shl 8) or
            roundByte(sumB[best].toDouble() / n)
    if (hsvOf(picked).saturation < 0.15) return null
    return Color(0xFF000000.toInt() or picked)
}

/**
 * [color] pulled to the brightness the mode needs, as desktop's `toAccent` does: HSV hue is kept,
 * saturation stays inside [S_MIN]..[S_MAX] (giving up more only when the hue is too dark to reach
 * the target at full value), and value is set so perceived brightness lands on the target.
 */
fun toArtworkAccent(
    color: Color,
    dark: Boolean,
): Color {
    val hsv = hsvOf(color.toArgb() and 0xFFFFFF)
    val target = if (dark) TARGET_DARK else TARGET_LIGHT

    fun brightnessAt(
        s: Double,
        v: Double,
    ): Double {
        val c = rgbOf(hsv.hue, s, v)
        return brightness((c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF)
    }

    var s = min(S_MAX, max(S_MIN, hsv.saturation))
    if (brightnessAt(s, 1.0) < target) {
        // Too dark to reach even at full value. s=0 is white, always bright enough, so bisect for
        // the most colour that still lands on the target.
        var lo = 0.0
        var hi = s
        repeat(12) {
            val mid = (lo + hi) / 2
            if (brightnessAt(mid, 1.0) < target) hi = mid else lo = mid
        }
        s = lo
    }
    // Brightness is linear in value at a fixed hue and saturation, so the rest is one division.
    val full = brightnessAt(s, 1.0)
    val v = if (full != 0.0) min(1.0, target / full) else 1.0
    return Color(0xFF000000.toInt() or rgbOf(hsv.hue, s, v))
}

/** The picked colour's HSV hue in degrees (desktop's `--art-h`), used to tint the fills. */
fun artworkHue(color: Color): Double = hsvOf(color.toArgb() and 0xFFFFFF).hue

private data class Hsv(
    val hue: Double,
    val saturation: Double,
    val value: Double,
)

private fun hsvOf(rgb: Int): Hsv {
    val r = ((rgb shr 16) and 0xFF) / 255.0
    val g = ((rgb shr 8) and 0xFF) / 255.0
    val b = (rgb and 0xFF) / 255.0
    val hi = max(r, max(g, b))
    val lo = min(r, min(g, b))
    val d = hi - lo
    var h = 0.0
    if (d != 0.0) {
        h =
            when (hi) {
                r -> ((g - b) / d) % 6.0
                g -> (b - r) / d + 2.0
                else -> (r - g) / d + 4.0
            }
        h = (h * 60.0 + 360.0) % 360.0
    }
    return Hsv(h, if (hi > 0.0) d / hi else 0.0, hi)
}

/** Packed 0xRRGGBB from HSV (CSS Color 4's HSV->RGB, one channel function). */
private fun rgbOf(
    h: Double,
    s: Double,
    v: Double,
): Int {
    val sat = min(1.0, max(0.0, s))
    val value = min(1.0, max(0.0, v))
    fun channel(n: Int): Int {
        val k = (n + h / 60.0) % 6.0
        val factor = max(0.0, min(k, min(4.0 - k, 1.0)))
        return roundByte(255.0 * value * (1.0 - sat * factor))
    }
    return (channel(5) shl 16) or (channel(3) shl 8) or channel(1)
}

/** Perceived brightness (HSP), 0..1, as desktop's `color.ts` `brightness`. */
private fun brightness(
    r: Int,
    g: Int,
    b: Int,
): Double = sqrt(0.299 * r * r + 0.587 * g * g + 0.114 * b * b) / 255.0

private fun roundByte(x: Double): Int = floor(x + 0.5).toInt().coerceIn(0, 255)
