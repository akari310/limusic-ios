package com.simohypers.limusic.expect.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import coil3.size.Size
import coil3.transform.Transformation
import com.simohypers.limusic.ui.screen.player.content.immersive.CoverPreBlur
import com.simohypers.limusic.ui.screen.player.content.immersive.CoverPreBlurSpec
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max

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
        // Coil hands transformations software bitmaps; a HARDWARE one could not be drawn below.
        val source = if (input.config == Bitmap.Config.HARDWARE) input.copy(Bitmap.Config.ARGB_8888, false) else input
        val width = spec.width
        val height = spec.height
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        drawCropped(canvas, source, paint)
        if (spec.mirrored) {
            // Upside down right below the picture, as a scaleY = -1 layer one picture lower draws it.
            canvas.save()
            canvas.translate(0f, 2f * spec.pictureHeight)
            canvas.scale(1f, -1f)
            drawCropped(canvas, source, paint)
            canvas.restore()
        }

        // ARGB_8888 is premultiplied R, G, B, A bytes in memory: read little-endian, alpha is the top byte.
        val buffer = ByteBuffer.allocate(width * height * 4).order(ByteOrder.LITTLE_ENDIAN)
        out.copyPixelsToBuffer(buffer)
        buffer.rewind()
        val pixels = IntArray(width * height)
        buffer.asIntBuffer().get(pixels)
        CoverPreBlur.render(pixels, width, height, spec)
        buffer.rewind()
        buffer.asIntBuffer().put(pixels)
        buffer.rewind()
        out.copyPixelsFromBuffer(buffer)
        // Uploads it to the GPU now, off the frame that first draws it.
        out.prepareToDraw()
        return out
    }

    // The picture cropped to fill (0, 0, pictureWidth, pictureHeight), centred: ContentScale.Crop.
    private fun drawCropped(
        canvas: Canvas,
        source: Bitmap,
        paint: Paint,
    ) {
        val pictureWidth = spec.pictureWidth
        val pictureHeight = spec.pictureHeight
        if (source.width <= 0 || source.height <= 0) return
        val scale = max(pictureWidth / source.width, pictureHeight / source.height)
        val matrix =
            Matrix().apply {
                setScale(scale, scale)
                postTranslate((pictureWidth - source.width * scale) / 2f, (pictureHeight - source.height * scale) / 2f)
            }
        canvas.save()
        canvas.clipRect(0f, 0f, pictureWidth, pictureHeight)
        canvas.drawBitmap(source, matrix, paint)
        canvas.restore()
    }
}
