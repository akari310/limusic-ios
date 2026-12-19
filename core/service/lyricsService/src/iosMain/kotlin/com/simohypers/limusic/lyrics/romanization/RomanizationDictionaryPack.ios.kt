package com.simohypers.limusic.lyrics.romanization

/**
 * iOS has no analyzer at all, so the dictionary pack reports itself ready and downloads are a
 * no-op; nothing upstream asks the user to fetch a pack that would never be used.
 */
actual object RomanizationDictionaryPack {
    actual fun configure(directoryPath: String) = Unit

    actual fun isReady(): Boolean = true

    actual suspend fun download(): Result<Unit> = Result.success(Unit)
}
