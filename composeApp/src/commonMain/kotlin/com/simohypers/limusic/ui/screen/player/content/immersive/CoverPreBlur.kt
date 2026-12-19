package com.simohypers.limusic.ui.screen.player.content.immersive

import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * One pre-blurred copy of a cover, everything in the blurred bitmap's own (small) pixels: the
 * bitmap is [width]x[height]; the cover is cropped to fill [pictureWidth]x[pictureHeight] from its
 * top-left corner (ContentScale.Crop, centred), with, when [mirrored], an upside-down copy right
 * below it; the result is blurred by a Gaussian of [sigma] (edges clamped, or transparent beyond
 * them when [decal]) and then, when both are given, faded out by the Immersive fade mask from
 * opaque at [fadeOpaqueAt] to transparent at [fadeTransparentAt].
 */
internal data class CoverPreBlurSpec(
    val width: Int,
    val height: Int,
    val pictureWidth: Float,
    val pictureHeight: Float,
    val mirrored: Boolean,
    val sigma: Float,
    val decal: Boolean,
    val fadeTransparentAt: Float? = null,
    val fadeOpaqueAt: Float? = null,
) {
    /** Coil's memory-cache key for the blurred copy (with the url and the decode size, which Coil adds). */
    val cacheKey: String
        get() =
            "limusic.coverPreBlur.v1(${width}x$height,picture=${pictureWidth}x$pictureHeight,mirrored=$mirrored," +
                "sigma=$sigma,decal=$decal,fade=$fadeTransparentAt..$fadeOpaqueAt)"
}

/**
 * The CPU side of a pre-blurred cover: a Gaussian blur and the Immersive fade mask, on premultiplied
 * pixels packed one per Int with alpha in the top byte (the order of the other three bytes does not
 * matter, each is treated alike).
 *
 * The blur stands in for Modifier.blur, i.e. Android's RenderEffect.createBlurEffect, which turns its
 * radius into a Gaussian of sigma = 0.57735 * radius + 0.5 ([sigmaForRadius]). It is three passes of
 * an "extended" box filter (a box with fractional end taps, Gwosdek et al., 2011) per axis, sized so
 * the three passes together have exactly that sigma's variance: within a few hundredths of the true
 * Gaussian's weights, and linear in the number of pixels whatever the sigma.
 */
internal object CoverPreBlur {
    private const val PASSES = 3

    // The fade mask's own curve, as Modifier.immersiveFadeBetween draws it (ImmersiveShared).
    private const val FADE_STEPS = 24

    /** The Gaussian sigma Android's RenderEffect blur uses for [radius] (hwui Blur::convertRadiusToSigma). */
    fun sigmaForRadius(radius: Float): Float = if (radius > 0f) 0.57735f * radius + 0.5f else 0f

    /**
     * One extended box pass for [sigma]: taps of weight 1 out to the returned radius l on either
     * side, plus taps of the returned weight (in [0, 1)) one further out, so that [PASSES] such passes
     * have a variance of exactly sigma².
     */
    fun extendedBox(sigma: Float): Pair<Int, Float> {
        val variance = sigma.toDouble() * sigma / PASSES
        val l = floor(0.5 * sqrt(12.0 * variance + 1.0) - 0.5).toInt().coerceAtLeast(0)
        val outer = (2 * l + 1) * (variance - l * (l + 1) / 3.0) / (2.0 * ((l + 1.0) * (l + 1.0) - variance))
        return l to outer.toFloat().coerceIn(0f, 1f)
    }

    /** Blurs and fades [pixels] ([width]x[height]) in place as [spec] says. */
    fun render(
        pixels: IntArray,
        width: Int,
        height: Int,
        spec: CoverPreBlurSpec,
    ) {
        blur(pixels, width, height, spec.sigma, spec.decal)
        val transparentAt = spec.fadeTransparentAt
        val opaqueAt = spec.fadeOpaqueAt
        if (transparentAt != null && opaqueAt != null) fade(pixels, width, height, transparentAt, opaqueAt)
    }

    /**
     * A Gaussian blur of [sigma] pixels, in place. Beyond the edges the picture is its edge pixels
     * repeated (TileMode.Clamp, BlurredEdgeTreatment.Rectangle) or, when [decal], transparent
     * (TileMode.Decal, BlurredEdgeTreatment.Unbounded).
     */
    fun blur(
        pixels: IntArray,
        width: Int,
        height: Int,
        sigma: Float,
        decal: Boolean,
    ) {
        if (sigma <= 0f || width <= 0 || height <= 0) return
        val (l, outer) = extendedBox(sigma)
        if (l == 0 && outer == 0f) return
        // Each pass reaches l + 1 further; a line padded by all of it is blurred as if it went on
        // forever, so no pass needs to know where the picture ended.
        val reach = PASSES * (l + 1)
        // An opaque picture with clamped edges stays opaque: its alpha needs no blur.
        val opaque = !decal && pixels.all { it ushr 24 == 0xFF }
        val shifts = if (opaque) intArrayOf(0, 8, 16) else intArrayOf(0, 8, 16, 24)
        val plane = FloatArray(width * height)
        val lineLength = maxOf(width, height) + 2 * reach
        val lineA = FloatArray(lineLength)
        val lineB = FloatArray(lineLength)
        for (shift in shifts) {
            for (i in plane.indices) plane[i] = ((pixels[i] ushr shift) and 0xFF).toFloat()
            val rowLength = width + 2 * reach
            for (y in 0 until height) {
                val base = y * width
                for (i in 0 until rowLength) {
                    val x = i - reach
                    lineA[i] =
                        when {
                            x in 0 until width -> plane[base + x]
                            decal -> 0f
                            else -> plane[base + x.coerceIn(0, width - 1)]
                        }
                }
                val blurred = blurLine(lineA, lineB, rowLength, l, outer)
                for (x in 0 until width) plane[base + x] = blurred[x + reach]
            }
            val columnLength = height + 2 * reach
            for (x in 0 until width) {
                for (i in 0 until columnLength) {
                    val y = i - reach
                    lineA[i] =
                        when {
                            y in 0 until height -> plane[y * width + x]
                            decal -> 0f
                            else -> plane[y.coerceIn(0, height - 1) * width + x]
                        }
                }
                val blurred = blurLine(lineA, lineB, columnLength, l, outer)
                for (y in 0 until height) plane[y * width + x] = blurred[y + reach]
            }
            val keep = (0xFF shl shift).inv()
            for (i in plane.indices) {
                val value = plane[i].roundToInt().coerceIn(0, 255)
                pixels[i] = (pixels[i] and keep) or (value shl shift)
            }
        }
        // Premultiplied: rounding must not leave a colour above its pixel's alpha.
        if (!opaque) {
            for (i in pixels.indices) {
                val p = pixels[i]
                val a = p ushr 24
                if (a == 0xFF) continue
                val c0 = minOf(p and 0xFF, a)
                val c1 = minOf((p ushr 8) and 0xFF, a)
                val c2 = minOf((p ushr 16) and 0xFF, a)
                pixels[i] = (a shl 24) or (c2 shl 16) or (c1 shl 8) or c0
            }
        }
    }

    /**
     * Multiplies [pixels] by the Immersive fade mask, row by row: transparent at [transparentAt] and
     * beyond it, opaque at [opaqueAt] and beyond it (pixel centres, as a gradient is sampled).
     */
    fun fade(
        pixels: IntArray,
        width: Int,
        height: Int,
        transparentAt: Float,
        opaqueAt: Float,
    ) {
        for (y in 0 until height) {
            val m = fadeAlpha(y + 0.5f, transparentAt, opaqueAt)
            if (m >= 1f) continue
            val base = y * width
            for (x in 0 until width) {
                val p = pixels[base + x]
                val a = ((p ushr 24) * m).roundToInt()
                val c2 = (((p ushr 16) and 0xFF) * m).roundToInt()
                val c1 = (((p ushr 8) and 0xFF) * m).roundToInt()
                val c0 = ((p and 0xFF) * m).roundToInt()
                pixels[base + x] = (a shl 24) or (c2 shl 16) or (c1 shl 8) or c0
            }
        }
    }

    /**
     * The mask's alpha at [y]: Modifier.immersiveFadeBetween's vertical gradient, which runs from
     * [transparentAt] to [opaqueAt] through 25 stops on a smoothstep and holds its end colours beyond.
     */
    fun fadeAlpha(
        y: Float,
        transparentAt: Float,
        opaqueAt: Float,
    ): Float {
        val span = opaqueAt - transparentAt
        val t =
            if (span == 0f) {
                if (y < opaqueAt) 0f else 1f
            } else {
                ((y - transparentAt) / span).coerceIn(0f, 1f)
            }
        val position = t * FADE_STEPS
        val k = floor(position).toInt().coerceIn(0, FADE_STEPS - 1)
        val from = smoothstep(k / FADE_STEPS.toFloat())
        val to = smoothstep((k + 1) / FADE_STEPS.toFloat())
        return from + (to - from) * (position - k)
    }

    private fun smoothstep(t: Float): Float = t * t * (3f - 2f * t)

    // PASSES extended box passes over the first [length] values of [a]; [b] is scratch. Returns
    // whichever of the two holds the result. Reads past the ends repeat the end values, which on a
    // line padded by the passes' whole reach is exact for the unpadded middle.
    private fun blurLine(
        a: FloatArray,
        b: FloatArray,
        length: Int,
        l: Int,
        outer: Float,
    ): FloatArray {
        var from = a
        var to = b
        repeat(PASSES) {
            boxPass(from, to, length, l, outer)
            val swap = from
            from = to
            to = swap
        }
        return from
    }

    private fun boxPass(
        src: FloatArray,
        dst: FloatArray,
        length: Int,
        l: Int,
        outer: Float,
    ) {
        val last = length - 1
        val norm = 1f / (2 * l + 1 + 2 * outer)
        var sum = 0f
        for (k in -l..l) sum += src[k.coerceIn(0, last)]
        for (i in 0 until length) {
            val ahead = src[(i + l + 1).coerceIn(0, last)]
            val behind = src[(i - l - 1).coerceIn(0, last)]
            dst[i] = (sum + outer * (ahead + behind)) * norm
            sum += ahead - src[(i - l).coerceIn(0, last)]
        }
    }
}
