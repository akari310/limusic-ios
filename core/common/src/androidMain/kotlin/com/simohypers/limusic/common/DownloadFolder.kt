package com.simohypers.limusic.common

import android.content.Context
import android.content.SharedPreferences
import android.util.AtomicFile
import kotlinx.coroutines.flow.update
import java.io.File
import java.nio.ByteBuffer
import java.util.Base64

/**
 * Where downloads live: the app's own storage (the download cache) or a folder the user picked,
 * as audio files. The pick is a folder on this phone, so it sits in shared preferences, out of
 * DataStore and the backup zip. The index, files/audio_files.tsv, lists each song kept as a file:
 * a line per save, and a bare video id when the song's file is gone. Later lines win; a tail with
 * no newline was cut short by a crash and is dropped. [DownloadTwins] sit in their own shared
 * preferences: they point at downloads on this phone, like the index.
 */
object DownloadFolder {
    private lateinit var index: File
    private lateinit var twins: SharedPreferences

    private fun prefs(context: Context) = context.getSharedPreferences("download_folder", Context.MODE_PRIVATE)

    /** Fills [AudioFiles] from disk. Call once, at launch, before anything reads it. */
    @Synchronized
    fun load(context: Context) {
        index = context.filesDir.resolve("audio_files.tsv")
        twins = context.getSharedPreferences("download_twins", Context.MODE_PRIVATE)
        DownloadTwins.map.value = twins.all.mapNotNull { (id, copy) -> (copy as? String)?.let { id to it } }.toMap()
        AudioFiles.folder.value = prefs(context).getString("audio_files", null)
        val atomic = AtomicFile(index)
        // readFully gets the last whole index back if a compaction was cut off.
        val text = runCatching { atomic.readFully().decodeToString() }.getOrDefault("")
        val files = parse(text)
        AudioFiles.files.value = files
        val whole = files.entries.joinToString("") { (id, file) -> line(id, file) }
        // Rewritten when it holds anything more: forgotten songs, or a cut tail the next append would
        // join. Only tidying: on a failure the old index stays.
        if (text != whole) {
            runCatching {
                val out = atomic.startWrite()
                try {
                    out.write(whole.encodeToByteArray())
                    atomic.finishWrite(out)
                } catch (e: Exception) {
                    atomic.failWrite(out)
                }
            }
        }
    }

    internal fun parse(text: String): Map<String, AudioFiles.AudioFile> {
        val files = LinkedHashMap<String, AudioFiles.AudioFile>()
        text.substringBeforeLast('\n', "").lineSequence().filter { it.isNotEmpty() }.forEach { line ->
            val parts = line.split('\t')
            when (parts.size) {
                4 -> files[parts[0]] = AudioFiles.AudioFile(parts[1], parts[2], parts[3].toLongOrNull() ?: 0L)
                1 -> files.remove(parts[0])
            }
        }
        return files
    }

    /** Downloads go into the folder at [uri] from now on, or back into the app's storage with null. */
    fun pick(
        context: Context,
        uri: String?,
    ) {
        prefs(context).edit().putString("audio_files", uri).commit()
        AudioFiles.folder.value = uri
    }

    @Synchronized
    fun record(
        videoId: String,
        file: AudioFiles.AudioFile,
    ) {
        index.appendText(line(videoId, file))
        AudioFiles.files.update { it + (videoId to file) }
    }

    @Synchronized
    fun forget(videoIds: Collection<String>) {
        index.appendText(videoIds.joinToString("") { "$it\n" })
        AudioFiles.files.update { it - videoIds.toSet() }
    }

    /** Each twin (video id) now plays its copy's download (video id). */
    @Synchronized
    fun twin(pairs: Map<String, String>) {
        if (pairs.isEmpty()) return
        twins.edit().apply { pairs.forEach { (id, copy) -> putString(id, copy) } }.commit()
        DownloadTwins.map.update { it + pairs }
    }

    @Synchronized
    fun untwin(videoIds: Collection<String>) {
        if (videoIds.isEmpty()) return
        twins.edit().apply { videoIds.forEach { remove(it) } }.commit()
        DownloadTwins.map.update { it - videoIds.toSet() }
    }

    // File names can't hold a tab or a newline (AudioFiles.name), and a uri is percent-encoded.
    private fun line(
        videoId: String,
        file: AudioFiles.AudioFile,
    ) = "$videoId\t${file.name}\t${file.uri}\t${file.bytes}\n"

    /**
     * An Ogg file's cover: a FLAC picture block in a METADATA_BLOCK_PICTURE comment, base64.
     * The bundled ffmpeg 6.0 can't attach a picture to Ogg itself.
     */
    fun opusCoverTag(
        jpeg: ByteArray,
        width: Int,
        height: Int,
    ): String {
        val mime = "image/jpeg".toByteArray()
        val block =
            ByteBuffer
                .allocate(32 + mime.size + jpeg.size)
                .putInt(3) // front cover
                .putInt(mime.size)
                .put(mime)
                .putInt(0) // no description
                .putInt(width)
                .putInt(height)
                .putInt(24)
                .putInt(0)
                .putInt(jpeg.size)
                .put(jpeg)
        return Base64.getEncoder().encodeToString(block.array())
    }
}
