package com.simohypers.limusic.domain.data.entities

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.simohypers.limusic.domain.data.entities.DownloadState.STATE_NOT_DOWNLOADED
import com.simohypers.limusic.domain.data.type.RecentlyType
import com.simohypers.limusic.domain.extension.now
import kotlinx.datetime.LocalDateTime
import kotlin.math.abs

@Entity(tableName = "song")
data class SongEntity(
    @PrimaryKey(autoGenerate = false) val videoId: String = "",
    val albumId: String? = null,
    val albumName: String? = null,
    val artistId: List<String>? = null,
    val artistName: List<String>? = null,
    val duration: String,
    val durationSeconds: Int,
    val isAvailable: Boolean,
    val isExplicit: Boolean,
    val likeStatus: String,
    val thumbnails: String? = null,
    val title: String,
    val videoType: String,
    val category: String?,
    val resultType: String?,
    val liked: Boolean = false,
    val totalPlayTime: Long = 0,
    val downloadState: Int = STATE_NOT_DOWNLOADED,
    val favoriteAt: LocalDateTime? = now(),
    val downloadedAt: LocalDateTime? = now(),
    val inLibrary: LocalDateTime = now(),
    val canvasUrl: String? = null,
    val canvasThumbUrl: String? = null,
) : RecentlyType {
    override fun objectType(): RecentlyType.Type = RecentlyType.Type.SONG
}
/**
 * The same recording under another YouTube release (single, album, deluxe): same title, artists,
 * explicit flag and kind of upload, and a length within 2 s. One download serves both.
 */
fun SongEntity.isTwinOf(other: SongEntity): Boolean =
    videoId != other.videoId &&
        title.trim().equals(other.title.trim(), ignoreCase = true) &&
        artistKey().let { it.isNotEmpty() && it == other.artistKey() } &&
        isExplicit == other.isExplicit &&
        videoType == other.videoType &&
        durationSeconds > 0 &&
        abs(durationSeconds - other.durationSeconds) <= 2

private fun SongEntity.artistKey() = artistName.orEmpty().map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
