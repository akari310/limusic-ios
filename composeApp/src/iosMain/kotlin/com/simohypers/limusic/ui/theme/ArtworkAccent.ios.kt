package com.simohypers.limusic.ui.theme

import androidx.compose.ui.graphics.ImageBitmap
import com.simohypers.limusic.expect.ui.toReadableBitmap

/**
 * Same picker input as Android: the cover scaled straight to 32x32 with the platform's plain
 * bilinear resample, so both platforms vote on the same pixels.
 */
internal actual suspend fun artworkPickerPixels(
    image: ImageBitmap,
    url: String,
): IntArray {
    val pixels = IntArray(PICK_SIZE * PICK_SIZE)
    image.toReadableBitmap(PICK_SIZE, PICK_SIZE).readPixels(pixels)
    return pixels
}
