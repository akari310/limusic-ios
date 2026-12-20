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
 * Box-filter resample of this bitmap to [width]x[height]: each destination pixel is the mean of
 * the source pixels its area covers, per channel, truncated to whole bytes.
 *
 * Needed on Android because Coil hands back HARDWARE bitmaps, which keep their pixels on the GPU:
 * reading them, or drawing them into a software canvas, throws. The iOS actual also uses it for the
 * artwork picker, where desktop reads the cover through Chrome's canvas, which averages the source
 * under each destination pixel rather than point-sampling it.
 */
expect fun ImageBitmap.toReadableBitmap(
    width: Int,
    height: Int,
): ImageBitmap
