package com.simohypers.limusic.viewModel

import com.eygraber.uri.Uri
import com.simohypers.limusic.common.ioDispatcher
import com.simohypers.limusic.domain.repository.CacheRepository
import com.simohypers.limusic.domain.repository.CommonRepository
import com.simohypers.limusic.logger.Logger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path.Companion.toPath
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSLocale
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDefaults
import platform.Foundation.NSUserDomainMask
import platform.Foundation.preferredLanguages

private fun documentsDir(): String =
    (NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, true).firstOrNull() as? String)
        ?: NSHomeDirectory()

private fun percentDecodePath(s: String): String {
    if ('%' !in s) return s
    val out = ArrayList<Byte>(s.length)
    var i = 0
    while (i < s.length) {
        val c = s[i]
        if (c == '%' && i + 2 < s.length) {
            val v = s.substring(i + 1, i + 3).toIntOrNull(16)
            if (v != null) {
                out.add(v.toByte())
                i += 3
                continue
            }
        }
        out.add(c.code.toByte())
        i++
    }
    return out.toByteArray().decodeToString()
}

private fun filePathOf(uri: Uri): String {
    val raw = uri.toString()
    val path =
        when {
            raw.startsWith("file://") -> raw.removePrefix("file://")
            raw.startsWith("file:") -> raw.removePrefix("file:")
            else -> raw
        }
    return percentDecodePath(path)
}

actual suspend fun calculateDataFraction(cacheRepository: CacheRepository): SettingsStorageSectionFraction? = null

actual fun pickAudioFilesNative(uri: String?) {
    // Downloads always live in the app container on iOS; nothing to move.
}

actual fun audioFilesFolderName(uri: String): String =
    filePathOf(Uri.parse(uri)).trimEnd('/').substringAfterLast('/').ifEmpty { "Limusic" }

actual suspend fun restoreNative(
    commonRepository: CommonRepository,
    uri: Uri,
    getData: () -> Unit,
) {
    Logger.w("BackupRestore", "Restore is not wired on iOS yet: $uri")
}

actual suspend fun readPickedFile(uri: Uri): ByteArray =
    withContext(ioDispatcher) {
        val path = filePathOf(uri).toPath()
        FileSystem.SYSTEM.read(path) { readByteArray() }
    }

actual suspend fun backupNative(
    commonRepository: CommonRepository,
    uri: Uri,
    backupDownloaded: Boolean,
) {
    Logger.w("BackupRestore", "Backup is not wired on iOS yet: $uri")
}

actual fun getPackageName(): String = "com.simohypers.limusic"

actual fun getFileDir(): String = documentsDir()

/**
 * Compose resources pick localized strings through NSLocale.preferredLanguages, which on iOS
 * reads the app's AppleLanguages default. Write the chosen language there and bump [epoch] so the
 * Compose root rebuilds against the new locale.
 */
internal object IosLanguageOverride {
    private val _epoch = MutableStateFlow(0)
    val epoch: StateFlow<Int> = _epoch

    fun apply(code: String) {
        val defaults = NSUserDefaults.standardUserDefaults
        defaults.setObject(listOf(code), forKey = "AppleLanguages")
        defaults.synchronize()
        Logger.i("Language", "override $code, preferred=${NSLocale.preferredLanguages}")
        _epoch.value = _epoch.value + 1
    }
}

actual fun changeLanguageNative(code: String) {
    IosLanguageOverride.apply(code)
}
