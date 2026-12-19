package com.simohypers.limusic.common

import kotlinx.coroutines.flow.MutableStateFlow

/** Downloads kept as audio files other apps can play, in a folder the user picked. */
object AudioFiles {
    /** The picked folder (a document tree uri), null while downloads stay in the app's storage. */
    val folder = MutableStateFlow<String?>(null)

    /** Downloads the running pass still has to move. */
    val remaining = MutableStateFlow(0)

    /** Video id to the file the song is kept as, its only copy. Filled at launch, before anything reads it. */
    val files = MutableStateFlow<Map<String, AudioFile>>(emptyMap())

    /** [uri] is the file's document uri. */
    data class AudioFile(
        val name: String,
        val uri: String,
        val bytes: Long,
    )

    fun bytes(): Long = files.value.values.sumOf { it.bytes }

    /**
     * The file a song is saved as: "Artist - Title.ext", with the video id added when another song
     * in [saved] (video id to file name) already holds that name.
     */
    fun name(
        videoId: String,
        artist: String,
        title: String,
        ext: String,
        saved: Map<String, String>,
    ): String {
        val base = fit(listOf(artist, title).map(::clean).filter { it.isNotEmpty() }.joinToString(" - ").ifEmpty { videoId })
        val plain = "$base.$ext"
        return if (saved.any { (id, name) -> name == plain && id != videoId }) "$base [$videoId].$ext" else plain
    }

    // Characters FAT and ext4 refuse, and a trailing dot Windows drops.
    private fun clean(part: String) = part.replace(Regex("""[\\/:*?"<>|\x00-\x1F]"""), "_").trim().trimEnd('.')

    // File names stop at 255 bytes; leaves room for the id and the extension.
    private fun fit(base: String): String {
        var fitted = base
        while (fitted.encodeToByteArray().size > 200) fitted = fitted.dropLast(1)
        return fitted.trim()
    }
}
