package com.simohypers.limusic.data.io

import com.simohypers.limusic.logger.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path.Companion.toPath
import platform.Foundation.NSURL

private const val TAG = "LocalImage"

private fun uriToLocalPath(uri: String): String? =
    when {
        uri.startsWith("file://") -> NSURL.URLWithString(uri)?.path ?: uri.removePrefix("file://")
        uri.startsWith("file:") -> uri.removePrefix("file:")
        else -> uri
    }

actual suspend fun readLocalImageBytes(uri: String): ByteArray? =
    withContext(Dispatchers.Default) {
        runCatching {
            val path = uriToLocalPath(uri) ?: error("Unsupported uri: $uri")
            FileSystem.SYSTEM.read(path.toPath()) { readByteArray() }
        }.onFailure {
            Logger.w(TAG, "Could not read $uri: ${it.message}")
        }.getOrNull()
    }

actual fun localImageExists(uri: String): Boolean =
    !uri.startsWith("file:") || runCatching {
        val path = uriToLocalPath(uri) ?: return@runCatching false
        FileSystem.SYSTEM.exists(path.toPath())
    }.getOrDefault(false)
