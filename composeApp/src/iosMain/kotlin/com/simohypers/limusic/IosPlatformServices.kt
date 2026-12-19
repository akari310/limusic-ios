package com.simohypers.limusic

import com.simohypers.limusic.domain.data.entities.SongEntity
import com.simohypers.limusic.domain.data.model.download.DownloadQueue
import com.simohypers.limusic.domain.mediaservice.handler.DownloadHandler
import com.simohypers.limusic.domain.repository.CacheRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** iOS has no Media3 disk caches yet: sizes read zero and clearing is a no-op. */
internal class IosCacheRepository : CacheRepository {
    override suspend fun getCacheSize(cacheName: String): Long = 0L

    override fun clearCache(cacheName: String) = Unit

    override suspend fun getAllCacheKeys(cacheName: String): List<String> = emptyList()
}

/** No download queue on iOS yet: every requested track is refused so the UI does not pretend it saved. */
internal class IosDownloadHandler : DownloadHandler {
    private val _queue = MutableStateFlow(DownloadQueue())
    override val queue: StateFlow<DownloadQueue> = _queue

    override suspend fun downloadTracks(songs: List<SongEntity>): List<String> = songs.map { it.videoId }

    override fun removeDownload(videoId: String) = Unit

    override suspend fun releaseDownloads(videoIds: List<String>) = Unit

    override fun removeAllDownloads() = Unit

    override fun setPaused(paused: Boolean) {
        _queue.value = _queue.value.copy(paused = paused)
    }

    override fun resumeLeftovers() = Unit
}
