package com.simohypers.limusic.expect.ui

import androidx.compose.ui.graphics.ImageBitmap
import coil3.Image

expect fun ImageBitmap.toByteArray(): ByteArray?

/**
 * PNG rather than the JPEG [toByteArray] produces.
 *
 * The share card is mostly flat colour behind crisp text, which is the exact case JPEG handles
 * worst — its 8x8 blocks ring around every glyph edge, and at the sizes these cards get viewed
 * the artefacts are plainly visible. PNG also keeps the card's rounded corners transparent
 * instead of filling them black.
 */
expect fun ImageBitmap.toPngByteArray(): ByteArray?

expect fun Image.toImageBitmap(): ImageBitmap

/**
 * Software-readable [width]x[height] copy of this bitmap, for pixel work: the artwork picker reads
 * the cover at 32x32 and the immersive backdrop reads it at its mesh size.
 *
 * The two actuals resample the way their platform lets them: Android goes through
 * Bitmap.createScaledBitmap because Coil hands back HARDWARE bitmaps, which keep their pixels on
 * the GPU (reading them, or drawing them into a software canvas, throws); iOS reproduces Chrome's
 * GPU canvas downscale (mip level, pixel-centre 2-tap bilinear, binary16-truncated final lerp),
 * because desktop picks its artwork accent from a 32x32 `drawImage` and the picker has to land on
 * the same bytes.
 */
expect fun ImageBitmap.toReadableBitmap(
    width: Int,
    height: Int,
): ImageBitmap
