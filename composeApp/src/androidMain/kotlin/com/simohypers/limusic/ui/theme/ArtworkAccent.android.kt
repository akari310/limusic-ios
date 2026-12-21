package com.simohypers.limusic.ui.theme

import androidx.compose.ui.graphics.ImageBitmap
import com.simohypers.limusic.expect.ui.toReadableBitmap

/** Android only has the one picker; [engine] is the iOS choice and is ignored here. */
internal actual suspend fun artworkPickerPixels(
    image: ImageBitmap,
    url: String,
    engine: AccentEngine,
): IntArray {
    val pixels = IntArray(PICK_SIZE * PICK_SIZE)
    image.toReadableBitmap(PICK_SIZE, PICK_SIZE).readPixels(pixels)
    return pixels
}
