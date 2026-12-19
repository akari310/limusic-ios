package com.simohypers.limusic.domain.repository

import com.simohypers.limusic.domain.data.entities.ArtistEntity
import com.simohypers.limusic.domain.data.entities.PlaylistEntity
import com.simohypers.limusic.domain.data.entities.SongEntity
import com.simohypers.limusic.domain.data.entities.YourYouTubePlaylistList
import com.simohypers.limusic.domain.data.model.browse.playlist.PlaylistBrowse
import com.simohypers.limusic.domain.data.model.searchResult.playlists.PlaylistsResult
import com.simohypers.limusic.domain.data.type.PlaylistType
import com.simohypers.limusic.domain.utils.PlaylistSort
import com.simohypers.limusic.domain.utils.Resource
import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.LocalDateTime

interface PlaylistRepository {
    fun getAllPlaylists(limit: Int): Flow<List<PlaylistEntity>>

    fun getPlaylist(id: String): Flow<PlaylistEntity?>

    fun getLikedPlaylists(): Flow<List<PlaylistEntity>>

    suspend fun insertPlaylist(playlistEntity: PlaylistEntity)

    suspend fun insertAndReplacePlaylist(playlistEntity: PlaylistEntity)

    suspend fun insertRadioPlaylist(playlistEntity: PlaylistEntity)

    /** Save to library: on YouTube Music too while signed in, for Sync while signed out. False when YouTube refused. */
    suspend fun updatePlaylistLiked(
        playlistId: String,
        likeStatus: Int,
    ): Boolean

    /** Signed in, copy what the playlist page says about the account's library onto the local row. */
    suspend fun mirrorPlaylistSaved(
        playlistId: String,
        saved: Boolean,
    )

    suspend fun updatePlaylistInLibrary(
        inLibrary: LocalDateTime,
        playlistId: String,
    )

    suspend fun updatePlaylistDownloadState(
        playlistId: String,
        downloadState: Int,
    )

    /** Rewrites a stored playlist's cover, title, author and description from a fresh browse. */
    suspend fun refreshPlaylistInfo(browse: PlaylistBrowse)

    fun getAllDownloadedPlaylist(): Flow<List<PlaylistType>>

    fun getRadio(
        radioId: String,
        defaultDescription: String,
        radioString: String,
        viewString: String,
        originalTrack: SongEntity? = null,
        artist: ArtistEntity? = null,
    ): Flow<Resource<Pair<PlaylistBrowse, String?>>>

    fun getRDATRadioData(
        radioId: String,
        viewString: String,
    ): Flow<Resource<Pair<PlaylistBrowse, String?>>>

    fun getFullPlaylistData(
        playlistId: String,
        viewString: String,
    ): Flow<Resource<PlaylistBrowse>>

    /** [sort] asks YouTube for that order; null gets the order the account already has it in. */
    fun getPlaylistData(
        playlistId: String,
        viewString: String,
        sort: PlaylistSort? = null,
        desc: Boolean = false,
    ): Flow<Resource<Pair<PlaylistBrowse, String?>>>

    /** Stores [sort] on a playlist you own, for every client on the account. False if it failed. */
    suspend fun setPlaylistSort(
        playlistId: String,
        sort: PlaylistSort,
    ): Boolean

    /** Removes (videoId, setVideoId) entries from a playlist you own, in one request. False if it failed. */
    suspend fun removePlaylistItems(
        playlistId: String,
        items: List<Pair<String, String>>,
    ): Boolean

    fun getLibraryPlaylist(): Flow<List<PlaylistsResult>?>

    /** A new, empty playlist on the YouTube account. Its id, or null when YouTube refused. */
    suspend fun createYouTubePlaylist(title: String): String?

    fun getMixedForYou(): Flow<List<PlaylistsResult>?>

    /**
     * Edits a playlist you own. A null field is left as it is; [cover] is a square JPEG/PNG on the
     * phone, kept here whether or not YouTube takes it. Success carries [COVER_REFUSED] or
     * [COVER_NOT_SENT] when it didn't.
     */
    fun editYourYouTubePlaylist(
        playlistId: String,
        title: String?,
        description: String?,
        privacy: String?,
        cover: String?,
    ): Flow<Resource<String>>

    /**
     * Turns collaboration on or off for a YouTube playlist you own.
     * Enabling returns the invite link (switching a PRIVATE playlist to UNLISTED first when
     * [makeUnlisted] is true); disabling returns an empty string. [rotating] asks for another link
     * on a playlist already open and never closes it. Errors carry [COLLAB_REFUSED],
     * [COLLAB_LEFT_UNLISTED] or YouTube's own message.
     */
    suspend fun setPlaylistCollaboration(
        playlistId: String,
        enabled: Boolean,
        makeUnlisted: Boolean = false,
        rotating: Boolean = false,
    ): Resource<String>

    fun deleteYourYouTubePlaylist(playlistId: String): Flow<Resource<String>>

    suspend fun insertYourYouTubePlaylist(yourYouTubePlaylist: YourYouTubePlaylistList)

    /**
     * @param emailPageId = $email_$pageId
     */
    fun getYourYouTubePlaylistList(emailPageId: String): Flow<YourYouTubePlaylistList?>

    suspend fun deleteAllYourYouTubePlaylist()

    /**
     * @return Country Code -> YouTube Music Playlist ID
     */

    companion object {
        const val COLLAB_REFUSED = "collab_refused"
        const val COLLAB_LEFT_UNLISTED = "collab_left_unlisted"
        const val COVER_REFUSED = "cover_refused"
        const val COVER_NOT_SENT = "cover_not_sent"
    }
}