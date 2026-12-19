package com.simohypers.limusic.domain.data.model.browse.album

import com.simohypers.limusic.domain.data.model.browse.artist.ResultAlbum
import com.simohypers.limusic.domain.data.model.searchResult.songs.Artist
import com.simohypers.limusic.domain.data.model.searchResult.songs.Thumbnail

data class AlbumBrowse(
    val artists: List<Artist>,
    val audioPlaylistId: String,
    val description: String?,
    val duration: String?,
    val durationSeconds: Int,
    val thumbnails: List<Thumbnail>?,
    val title: String,
    val trackCount: Int,
    val tracks: List<Track>,
    val type: String,
    val year: String?,
    val shelves: List<Pair<String?, List<ResultAlbum>>> = emptyList(),
    /** Saved to the YouTube account's library; null when the page did not say. */
    val inLibrary: Boolean? = null,
    val artistThumbnail: String? = null,
)