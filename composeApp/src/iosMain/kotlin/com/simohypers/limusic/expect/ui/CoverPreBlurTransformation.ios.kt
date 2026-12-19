package com.simohypers.limusic.expect.ui

import coil3.Bitmap
import coil3.size.Size
import coil3.transform.Transformation
import com.simohypers.limusic.ui.screen.player.content.immersive.CoverPreBlur
import com.simohypers.limusic.ui.screen.player.content.immersive.CoverPreBlurSpec
import kotlin.math.max
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ClipMode
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Image as SkiaImage

internal actual fun coverPreBlurTransformation(spec: CoverPreBlurSpec): Transformation = CoverPreBlurTransformation(spec)

// Coil's Transformation compares by cacheKey, so a fresh instance for the same spec is the same request.
private class CoverPreBlurTransformation(
    private val spec: CoverPreBlurSpec,
) : Transformation() {
    override val cacheKey: String = spec.cacheKey

    override suspend fun transform(
        input: Bitmap,
        size: Size,
    ): Bitmap {
        val width = spec.width
        val height = spec.height
        val info = ImageInfo(width, height, ColorType.N32, ColorAlphaType.PREMUL)
        val out = Bitmap()
        out.allocPixels(info)
        val canvas = Canvas(out)
        val source = SkiaImage.makeFromBitmap(input)
        drawCropped(canvas, source)
        if (spec.mirrored) {
            // Upside down right below the picture, as a scaleY = -1 layer one picture lower draws it.
            canvas.save()
            canvas.translate(0f, 2f * spec.pictureHeight)
            canvas.scale(1f, -1f)
            drawCropped(canvas, source)
            canvas.restore()
        }

        val bytes = out.readPixels(info, width * 4) ?: return out
        val pixels = IntArray(width * height)
        for (i in pixels.indices) {
            val o = i * 4
            val b = bytes[o].toInt() and 0xFF
            val g = bytes[o + 1].toInt() and 0xFF
            val r = bytes[o + 2].toInt() and 0xFF
            val a = bytes[o + 3].toInt() and 0xFF
            pixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
        }
        CoverPreBlur.render(pixels, width, height, spec)
        for (i in pixels.indices) {
            val v = pixels[i]
            val o = i * 4
            bytes[o] = v.toByte()
            bytes[o + 1] = (v ushr 8).toByte()
            bytes[o + 2] = (v ushr 16).toByte()
            bytes[o + 3] = (v ushr 24).toByte()
        }
        val result = Bitmap()
        result.installPixels(info, bytes, width * 4)
        return result
    }

    // The picture cropped to fill (0, 0, pictureWidth, pictureHeight), centred: ContentScale.Crop.
    private fun drawCropped(
        canvas: Canvas,
        source: SkiaImage,
    ) {
        val pictureWidth = spec.pictureWidth
        val pictureHeight = spec.pictureHeight
        val sourceWidth = source.width.toFloat()
        val sourceHeight = source.height.toFloat()
        if (sourceWidth <= 0f || sourceHeight <= 0f) return
        val scale = max(pictureWidth / sourceWidth, pictureHeight / sourceHeight)
        canvas.save()
        canvas.clipRect(Rect.makeLTRB(0f, 0f, pictureWidth, pictureHeight), ClipMode.INTERSECT, true)
        canvas.translate(
            (pictureWidth - sourceWidth * scale) / 2f,
            (pictureHeight - sourceHeight * scale) / 2f,
        )
        canvas.scale(scale, scale)
        canvas.drawImage(source, 0f, 0f, null)
        canvas.restore()
    }
}
