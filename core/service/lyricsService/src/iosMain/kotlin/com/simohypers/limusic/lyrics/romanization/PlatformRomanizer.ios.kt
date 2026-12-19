package com.simohypers.limusic.lyrics.romanization

/**
 * iOS ships no Japanese analyzer or Chinese lexicon, so both scripts pass through untouched
 * (the same null contract the pipeline already handles as "show nothing extra").
 */
internal actual object PlatformRomanizer {
    actual fun japanese(line: String): String? = null

    actual fun chinese(line: String): String? = null
}
