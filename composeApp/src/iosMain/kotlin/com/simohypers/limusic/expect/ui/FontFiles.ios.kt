package com.simohypers.limusic.expect.ui

import androidx.compose.ui.text.font.FontFamily

actual fun fileFontFamily(path: String): FontFamily? = null

actual suspend fun importFontFile(uri: String): String? = null

actual fun deleteFontFile(path: String) {
}
