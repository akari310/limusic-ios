package com.simohypers.limusic.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import com.materialkolor.hct.Hct
import com.simohypers.limusic.expect.ui.toReadableBitmap
import com.simohypers.limusic.logger.Logger
import kotlin.math.abs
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
 *
 * The 32x32 input is where the platforms differ: [artworkPickerPixels] takes an [AccentEngine],
 * Android's plain bilinear resample by default (the Android app's picker) or desktop Chrome's
 * pipeline for the Windows engine.
 */

internal const val PICK_SIZE = 32
internal const val ANDROID_PICK_SIZE = 112
private const val TARGET_DARK = 0.65
private const val TARGET_LIGHT = 0.39
private const val S_MIN = 0.45
private const val S_MAX = 0.85
private val WIN_WH_REGEX = Regex("=w\\d+-h\\d+")
private val WIN_S_REGEX = Regex("=s\\d+")

/**
 * Verbatim port of `SimoHypers/limusic/ui/src/lib/thumb.ts` `thumb(url, 120)`:
 * rewrites Google image size suffixes (`=w544-h544`, `=s576`) to 120px and leaves `i.ytimg.com`
 * untouched so the Windows engine feeds desktop's exact bytes into its picker.
 */
internal fun windowsThumbUrl(url: String): String =
    when {
        WIN_WH_REGEX.containsMatchIn(url) -> url.replaceFirst(WIN_WH_REGEX, "=w120-h120")
        WIN_S_REGEX.containsMatchIn(url) -> url.replaceFirst(WIN_S_REGEX, "=s120")
        else -> url
    }

/**
 * The winning colour of [image], or null for a cover with no colour worth taking (a greyscale cover
 * would otherwise have a hue invented for it out of JPEG noise).
 *
 * The cover is scaled straight to 32x32 with the platform's [toReadableBitmap] before the votes
 * are counted: Android's `Bitmap.createScaledBitmap(..., filter = true)` plain bilinear resample,
 * which iOS mirrors in its default [AccentEngine.ANDROID] engine.
 */
fun pickArtworkColor(image: ImageBitmap): Color? {
    if (image.width <= 0 || image.height <= 0) return null
    val pixels = IntArray(PICK_SIZE * PICK_SIZE)
    image.toReadableBitmap(PICK_SIZE, PICK_SIZE).readPixels(pixels)
    return pickArtworkColor(pixels)
}

/**
 * Official Android 1.2.0's cover colour picker (`SimoHypers/limusic-android` `PagerBlend.kt`):
 * plain bilinear resample to 112x112 fed to `com.materialkolor.ktx.themeColorOrNull()`.
 */
internal expect suspend fun androidThemeColor(
    image: ImageBitmap,
    url: String,
    diskBytes: suspend () -> ByteArray? = { null },
): Color?

/**
 * Official Android 1.2.0's artwork accent curve (`Theme.kt`): HCT chroma floor 30, tone 70 dark / 40 light.
 */
internal fun androidArtworkAccent(
    color: Color,
    dark: Boolean,
): Color {
    val hct = Hct.fromInt(color.toArgb())
    return Color(Hct.from(hct.hue, max(hct.chroma, 30.0), if (dark) 70.0 else 40.0).toInt())
}

/**
 * The 32x32 ARGB pixels desktop's accent picker votes on for the cover at [url], decoded as [image].
 * On iOS this reads cached JPEG bytes from Coil's disk cache (falling back to HTTP only on a miss)
 * and runs Chrome's Y/Cb/Cr plane mip pipeline.
 */
internal expect suspend fun artworkPickerPixels(
    image: ImageBitmap,
    url: String,
    engine: AccentEngine,
    diskBytes: suspend () -> ByteArray? = { null },
): IntArray

/** [pickArtworkColor] over the 32x32 ARGB [pixels] desktop's picker would see. */
internal fun pickArtworkColor(pixels: IntArray): Color? {
    val counts = IntArray(512)
    val sumR = LongArray(512)
    val sumG = LongArray(512)
    val sumB = LongArray(512)
    val scores = DoubleArray(512)
    val seen = BooleanArray(512)
    val order = IntArray(512)
    var orderSize = 0

    for (p in pixels) {
        if (((p ushr 24) and 0xFF) < 128) continue
        val cr = (p shr 16) and 0xFF
        val cg = (p shr 8) and 0xFF
        val cb = p and 0xFF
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
    val sat = hsvOf(picked).saturation
    Logger.i("ArtworkAccent", "raw=#${picked.toString(16).padStart(6, '0')} sat=${(sat * 1000).toInt() / 1000.0}")
    if (sat < 0.15) return null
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
