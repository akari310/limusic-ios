package com.simohypers.limusic.data.io

import android.content.Context
import android.net.Uri
import com.simohypers.limusic.logger.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.mp.KoinPlatform.getKoin
import java.io.File
import java.net.URI

actual suspend fun readLocalImageBytes(uri: String): ByteArray? =
    withContext(Dispatchers.IO) {
        runCatching {
            val context = getKoin().get<Context>()
            context.contentResolver.openInputStream(Uri.parse(uri))?.use { it.readBytes() }
        }.onFailure {
            Logger.w("LocalImage", "Could not read $uri: ${it.message}")
        }.getOrNull()
    }

actual fun localImageExists(uri: String): Boolean = !uri.startsWith("file:") || runCatching { File(URI(uri)).isFile }.getOrDefault(false)
