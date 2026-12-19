package com.simohypers.limusic.ui.screen.player.content.immersive

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CoverPreBlurTest {
    private fun opaque(
        r: Int,
        g: Int,
        b: Int,
    ): Int = (0xFF shl 24) or (b shl 16) or (g shl 8) or r

    @Test
    fun sigmaFollowsAndroidsRadiusConversion() {
        assertEquals(0f, CoverPreBlur.sigmaForRadius(0f))
        assertEquals(0.57735f * 26.25f + 0.5f, CoverPreBlur.sigmaForRadius(26.25f))
    }

    @Test
    fun threeExtendedBoxesHaveTheGaussiansVariance() {
        for (sigma in listOf(0.8f, 2f, 6.3f, 9.6f, 15.65f, 40f)) {
            val (l, outer) = CoverPreBlur.extendedBox(sigma)
            assertTrue(outer in 0f..1f, "outer weight $outer for sigma $sigma")
            val weight = 2 * l + 1 + 2 * outer
            val variance = (l * (l + 1) * (2 * l + 1) / 3.0 + 2 * outer * (l + 1.0) * (l + 1.0)) / weight
            val total = 3 * variance
            assertTrue(abs(total - sigma * sigma) < 1e-3 * sigma * sigma, "variance $total for sigma $sigma")
        }
    }

    @Test
    fun aFlatPictureStaysFlatWithClampedEdges() {
        val pixel = opaque(200, 120, 40)
        val pixels = IntArray(30 * 20) { pixel }
        CoverPreBlur.blur(pixels, 30, 20, sigma = 6f, decal = false)
        assertTrue(pixels.all { it == pixel })
    }

    @Test
    fun decalEdgesFadeToTransparent() {
        val width = 120
        val height = 120
        val pixels = IntArray(width * height) { opaque(255, 255, 255) }
        CoverPreBlur.blur(pixels, width, height, sigma = 5f, decal = true)
        val centre = pixels[(height / 2) * width + width / 2] ushr 24
        val edge = pixels[(height / 2) * width] ushr 24
        val corner = pixels[0] ushr 24
        assertEquals(255, centre)
        assertTrue(edge in 110..145, "edge alpha $edge")
        assertTrue(corner < edge, "corner alpha $corner")
    }

    @Test
    fun anImpulseSpreadsSymmetrically() {
        val size = 41
        val pixels = IntArray(size * size) { opaque(0, 0, 0) }
        pixels[20 * size + 20] = opaque(255, 255, 255)
        CoverPreBlur.blur(pixels, size, size, sigma = 1.5f, decal = false)
        val red = { x: Int, y: Int -> pixels[y * size + x] and 0xFF }
        assertTrue(red(20, 20) > red(21, 20))
        assertTrue(red(21, 20) > red(22, 20))
        // Equal but for a float rounding either side of a half.
        assertTrue(abs(red(19, 20) - red(21, 20)) <= 1)
        assertTrue(abs(red(20, 19) - red(20, 21)) <= 1)
        assertTrue(abs(red(21, 20) - red(20, 21)) <= 1)
    }

    @Test
    fun theFadeMatchesTheMasksEndsAndMiddle() {
        // Transparent at 100, opaque at 20, as the cover's fades run (bottom up).
        assertEquals(0f, CoverPreBlur.fadeAlpha(120f, transparentAt = 100f, opaqueAt = 20f))
        assertEquals(1f, CoverPreBlur.fadeAlpha(10f, transparentAt = 100f, opaqueAt = 20f))
        assertEquals(0.5f, CoverPreBlur.fadeAlpha(60f, transparentAt = 100f, opaqueAt = 20f), 1e-5f)
    }

    @Test
    fun aFadedRowIsScaledInEveryChannel() {
        val pixels = IntArray(4 * 4) { opaque(200, 100, 50) }
        CoverPreBlur.fade(pixels, 4, 4, transparentAt = 0f, opaqueAt = 4f)
        val top = pixels[0]
        val bottom = pixels[12]
        assertTrue((top ushr 24) < (bottom ushr 24))
        assertTrue((top and 0xFF) <= (top ushr 24))
    }
}
