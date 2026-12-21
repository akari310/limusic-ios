package com.simohypers.limusic.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import com.materialkolor.ktx.themeColorOrNull
import com.simohypers.limusic.expect.ui.toReadableBitmap

/** Official Android 1.2.0 picker: `Bitmap.createScaledBitmap(..., 112, 112, true).themeColorOrNull()`. */
internal actual suspend fun androidThemeColor(
    image: ImageBitmap,
    url: String,
    diskBytes: suspend () -> ByteArray?,
): Color? = image.toReadableBitmap(ANDROID_PICK_SIZE, ANDROID_PICK_SIZE).themeColorOrNull()

/** Android only has the one picker; [engine] is the iOS choice and is ignored here. */
internal actual suspend fun artworkPickerPixels(
    image: ImageBitmap,
    url: String,
    engine: AccentEngine,
    diskBytes: suspend () -> ByteArray?,
): IntArray {
    val pixels = IntArray(PICK_SIZE * PICK_SIZE)
    image.toReadableBitmap(PICK_SIZE, PICK_SIZE).readPixels(pixels)
    return pixels
}
