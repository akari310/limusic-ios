package com.simohypers.limusic.media3.service.download

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.net.toUri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceInputStream
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import coil3.imageLoader
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import com.simohypers.limusic.common.AudioFiles
import com.simohypers.limusic.common.DownloadFolder
import com.simohypers.limusic.domain.data.entities.SongEntity
import com.simohypers.limusic.domain.repository.SongRepository
import com.simohypers.limusic.logger.Logger
import com.simohypers.limusic.media3.extension.isFullyCached
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream

/**
 * Keeps each download where downloads live: in the download cache, or as an audio file in the
 * folder the user picked, its only copy. Into a folder the downloaded bytes are remuxed without
 * re-encoding (Opus to .opus, AAC to .m4a) with title, artist, album and cover; between folders
 * and back into the cache the file is copied as it is. A copy is removed only once the new one is
 * whole, so a song is always in one place or the other.
 */
@UnstableApi
internal class AudioFileSaver(
    private val context: Context,
    private val downloadCache: Cache,
    private val songRepository: SongRepository,
) {
    private val lock = Mutex()
    private val work = context.cacheDir.resolve("audio_files")
    private val resolver = context.contentResolver

    /** Moves every download that isn't where downloads live, one at a time; stops after a few failures in a row. */
    suspend fun moveAll() {
        val folder = AudioFiles.folder.value
        if (folder == null && AudioFiles.files.value.isEmpty()) return
        val todo = songRepository.getDownloadedSongs().first().orEmpty().filter { needsMove(it.videoId, folder) }
        AudioFiles.remaining.value = todo.size
        var failed = 0
        try {
            for (song in todo) {
                if (move(song)) failed = 0 else if (++failed == 3) break
                AudioFiles.remaining.update { it - 1 }
            }
        } finally {
            AudioFiles.remaining.value = 0
        }
        releaseUnused()
    }

    /** Moves one download to where downloads live. False when it couldn't. */
    suspend fun move(song: SongEntity): Boolean =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val folder = AudioFiles.folder.value
                val id = song.videoId
                val file = AudioFiles.files.value[id]
                try {
                    when {
                        !needsMove(id, folder) -> Unit
                        folder == null -> toCache(id, file!!)
                        file == null -> fromCache(song, folder.toUri())
                        // Saved, and the app stopped before the cache copy went.
                        treeOf(file.uri) == folder.toUri() -> downloadCache.removeResource(id)
                        else -> toFolder(id, file, folder.toUri())
                    }
                    true
                } catch (e: Exception) {
                    Logger.w(TAG, "$id not moved: $e")
                    false
                } finally {
                    work.deleteRecursively()
                }
            }
        }

    /** A removed download's file goes with it. */
    suspend fun delete(id: String) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val file = AudioFiles.files.value[id] ?: return@withLock
                DownloadFolder.forget(listOf(id))
                runCatching { check(DocumentsContract.deleteDocument(resolver, file.uri.toUri())) }
                    .onFailure { Logger.w(TAG, "$id: file not deleted: $it") }
            }
        }

    /** Songs whose file is no longer in its folder. A folder that can't be read is left alone. */
    suspend fun gone(): List<String> =
        withContext(Dispatchers.IO) {
            AudioFiles.files.value.entries
                .groupBy { treeOf(it.value.uri) }
                .flatMap { (tree, songs) ->
                    val present =
                        runCatching { children(tree) }
                            .onFailure { Logger.w(TAG, "$tree unreadable: $it") }
                            .getOrNull() ?: return@flatMap emptyList()
                    songs.filter { DocumentsContract.getDocumentId(it.value.uri.toUri()) !in present }.map { it.key }
                }
        }

    private fun needsMove(
        id: String,
        folder: String?,
    ): Boolean {
        val file = AudioFiles.files.value[id]
        return when {
            folder == null -> file != null
            file == null -> downloadCache.isFullyCached(id, 0L)
            else -> treeOf(file.uri) != folder.toUri() || downloadCache.isFullyCached(id, 0L)
        }
    }

    private fun treeOf(document: String): Uri = document.toUri().let { DocumentsContract.buildTreeDocumentUri(it.authority, DocumentsContract.getTreeDocumentId(it)) }

    private fun children(tree: Uri): Set<String> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val cursor =
            resolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)
                ?: throw IOException("No answer listing $tree")
        return cursor.use { generateSequence { if (it.moveToNext()) it.getString(0) else null }.toSet() }
    }

    // A file of that name already there gets a new one from the provider, "name (1).opus": never overwritten.
    private fun create(
        tree: Uri,
        name: String,
        write: (OutputStream) -> Unit,
    ): Uri {
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        // octet-stream keeps the name as given; a real MIME type can make the provider add its own extension.
        val document =
            DocumentsContract.createDocument(resolver, parent, "application/octet-stream", name)
                ?: throw IOException("Couldn't create $name")
        try {
            (resolver.openOutputStream(document) ?: throw IOException("Couldn't open $name")).use(write)
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, document) }
            throw e
        }
        return document
    }

    private fun fromCache(
        song: SongEntity,
        tree: Uri,
    ) {
        val id = song.videoId
        work.mkdirs()
        val input = work.resolve("in")
        DataSourceInputStream(
            CacheDataSource.Factory().setCache(downloadCache).createDataSource(),
            DataSpec.Builder().setUri(id).setKey(id).build(),
        ).use { source -> input.outputStream().use { source.copyTo(it) } }
        val head = input.inputStream().use { stream -> ByteArray(8).also { stream.read(it) } }
        val ext =
            when {
                // Ogg: a file moved back into the cache.
                head.copyOf(4).contentEquals(WEBM) || head.copyOf(4).decodeToString() == "OggS" -> "opus"
                head.copyOfRange(4, 8).decodeToString() == "ftyp" -> "m4a"
                else -> throw IOException("neither WebM, Ogg nor MP4")
            }
        val name = AudioFiles.name(id, song.artistName.orEmpty().joinToString(", "), song.title, ext, AudioFiles.files.value.mapValues { it.value.name })
        val output = work.resolve("out.$ext")
        val cover = cover(song.thumbnails)
        val args =
            buildList {
                addAll(listOf("-y", "-i", input.path))
                if (cover != null && ext == "m4a") addAll(listOf("-i", cover.file.path))
                addAll(listOf("-map", "0:a", "-map_metadata", "-1"))
                if (cover != null && ext == "m4a") addAll(listOf("-map", "1:v", "-disposition:v:0", "attached_pic"))
                addAll(listOf("-c", "copy"))
                addAll(listOf("-metadata", "title=${song.title}"))
                song.artistName?.takeIf { it.isNotEmpty() }?.let { addAll(listOf("-metadata", "artist=${it.joinToString(", ")}")) }
                song.albumName?.takeIf { it.isNotBlank() }?.let { addAll(listOf("-metadata", "album=$it")) }
                if (cover != null && ext == "opus") {
                    addAll(listOf("-metadata", "METADATA_BLOCK_PICTURE=${DownloadFolder.opusCoverTag(cover.jpeg, cover.width, cover.height)}"))
                }
                add(output.path)
            }
        val session = FFmpegKit.executeWithArguments(args.toTypedArray())
        if (!ReturnCode.isSuccess(session.returnCode)) throw IOException("ffmpeg: ${session.output?.takeLast(400)}")
        val document = create(tree, name) { out -> output.inputStream().use { it.copyTo(out) } }
        record(id, AudioFiles.AudioFile(name, document.toString(), output.length()), document)
        downloadCache.removeResource(id)
    }

    private fun toFolder(
        id: String,
        file: AudioFiles.AudioFile,
        tree: Uri,
    ) {
        val old = file.uri.toUri()
        val document =
            create(tree, file.name) { out ->
                (resolver.openInputStream(old) ?: throw IOException("Couldn't open ${file.name}")).use { it.copyTo(out) }
            }
        record(id, file.copy(uri = document.toString()), document)
        runCatching { check(DocumentsContract.deleteDocument(resolver, old)) }.onFailure { Logger.w(TAG, "$id: old file not deleted: $it") }
    }

    // Unrecorded, the new file would be a stranger to the index and the retry would make another.
    private fun record(
        id: String,
        file: AudioFiles.AudioFile,
        document: Uri,
    ) {
        try {
            DownloadFolder.record(id, file)
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, document) }
            throw e
        }
    }

    private fun toCache(
        id: String,
        file: AudioFiles.AudioFile,
    ) {
        if (context.filesDir.usableSpace < file.bytes + SPARE_BYTES) throw IOException("No room in the app's storage")
        val old = file.uri.toUri()
        try {
            CacheWriter(
                CacheDataSource
                    .Factory()
                    .setCache(downloadCache)
                    .setUpstreamDataSourceFactory(DefaultDataSource.Factory(context))
                    .createDataSource(),
                DataSpec.Builder().setUri(old).setKey(id).build(),
                null,
                null,
            ).cache()
            // What playback and the launch check count as downloaded; short of it the file stays.
            if (!downloadCache.isFullyCached(id, 0L)) throw IOException("Copy of ${file.name} not whole")
        } catch (e: Exception) {
            downloadCache.removeResource(id)
            throw e
        }
        DownloadFolder.forget(listOf(id))
        runCatching { check(DocumentsContract.deleteDocument(resolver, old)) }.onFailure { Logger.w(TAG, "$id: file not deleted: $it") }
    }

    /** Lets go of folders no download lives in any more. Picked photos hold document, not tree, grants. */
    private fun releaseUnused() {
        val used = AudioFiles.files.value.values.map { treeOf(it.uri) }.toSet() + listOfNotNull(AudioFiles.folder.value?.toUri())
        resolver.persistedUriPermissions
            .filter { DocumentsContract.isTreeUri(it.uri) && it.uri !in used }
            .forEach {
                runCatching {
                    resolver.releasePersistableUriPermission(it.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                }
            }
    }

    private class Cover(
        val file: File,
        val jpeg: ByteArray,
        val width: Int,
        val height: Int,
    )

    /** The cover the download saved into the image cache, as a JPEG of at most [COVER_SIZE] pixels. */
    private fun cover(url: String?): Cover? {
        if (url.isNullOrEmpty()) return null
        val cache = context.imageLoader.diskCache ?: return null
        val bitmap =
            listOf(url, url.replace("maxresdefault", "hqdefault")).firstNotNullOfOrNull { key ->
                cache.openSnapshot(key)?.use { BitmapFactory.decodeFile(it.data.toString()) }
            } ?: return null
        val scale = minOf(1f, COVER_SIZE.toFloat() / maxOf(bitmap.width, bitmap.height))
        val sized = Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true)
        val jpeg = ByteArrayOutputStream().also { sized.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        val file = work.resolve("cover.jpg").apply { writeBytes(jpeg) }
        return Cover(file, jpeg, sized.width, sized.height)
    }

    private companion object {
        const val TAG = "AudioFiles"
        const val COVER_SIZE = 800
        const val SPARE_BYTES = 200L * 1024 * 1024
        val WEBM = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte())
    }
}
