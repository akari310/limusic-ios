package com.simohypers.limusic.expect.ui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import coil3.BitmapImage
import coil3.Image
import coil3.toBitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.SamplingMode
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

// Skia bitmaps are always CPU-readable, so the readable copy is just a scale into a new bitmap.
actual fun ImageBitmap.toReadableBitmap(
    width: Int,
    height: Int,
): ImageBitmap {
    if (width <= 0 || height <= 0) return this
    if (this.width == width && this.height == height) return this
    val source = asSkiaBitmap()
    val out = org.jetbrains.skia.Bitmap()
    out.allocPixels(
        org.jetbrains.skia.ImageInfo(
            width,
            height,
            org.jetbrains.skia.ColorType.N32,
            org.jetbrains.skia.ColorAlphaType.PREMUL,
        ),
    )
    val canvas = org.jetbrains.skia.Canvas(out)
    // Plain bilinear, as canvas drawImage and Android's createScaledBitmap do. Skia's default
    // sampling is nearest, which reads a downscaled cover as if it were a sample of single pixels.
    canvas.drawImageRect(
        SkiaImage.makeFromBitmap(source),
        org.jetbrains.skia.Rect.makeLTRB(0f, 0f, source.width.toFloat(), source.height.toFloat()),
        org.jetbrains.skia.Rect.makeLTRB(0f, 0f, width.toFloat(), height.toFloat()),
        SamplingMode.LINEAR,
        null,
        true,
    )
    return out.asComposeImageBitmap()
}
