package com.simohypers.limusic.data.mediaservice

import com.simohypers.limusic.common.Config
import com.simohypers.limusic.common.MERGING_DATA_TYPE
import com.simohypers.limusic.domain.data.entities.NewFormatEntity
import com.simohypers.limusic.domain.data.entities.SongEntity
import com.simohypers.limusic.domain.data.model.browse.album.Track
import com.simohypers.limusic.domain.data.model.streams.YouTubeWatchEndpoint
import com.simohypers.limusic.domain.data.player.GenericCastState
import com.simohypers.limusic.domain.data.player.GenericCommandButton
import com.simohypers.limusic.domain.data.player.GenericMediaItem
import com.simohypers.limusic.domain.data.player.GenericMediaMetadata
import com.simohypers.limusic.domain.data.player.PlayerConstants
import com.simohypers.limusic.domain.data.player.PlayerError
import com.simohypers.limusic.domain.extension.toSongEntity
import com.simohypers.limusic.domain.manager.DataStoreManager
import com.simohypers.limusic.domain.mediaservice.handler.ControlState
import com.simohypers.limusic.domain.mediaservice.handler.MediaPlayerHandler
import com.simohypers.limusic.domain.mediaservice.handler.NowPlayingTrackState
import com.simohypers.limusic.domain.mediaservice.handler.PlaylistType
import com.simohypers.limusic.domain.mediaservice.handler.PlayerEvent
import com.simohypers.limusic.domain.mediaservice.handler.QueueData
import com.simohypers.limusic.domain.mediaservice.handler.RepeatState
import com.simohypers.limusic.domain.mediaservice.handler.ShuffleMode
import com.simohypers.limusic.domain.mediaservice.handler.SimpleMediaState
import com.simohypers.limusic.domain.mediaservice.handler.SleepTimerState
import com.simohypers.limusic.domain.mediaservice.handler.ToastType
import com.simohypers.limusic.domain.mediaservice.player.MediaPlayerInterface
import com.simohypers.limusic.domain.mediaservice.player.MediaPlayerListener
import com.simohypers.limusic.domain.repository.LocalPlaylistRepository
import com.simohypers.limusic.domain.repository.SongRepository
import com.simohypers.limusic.domain.repository.StreamRepository
import com.simohypers.limusic.domain.utils.toSongEntity
import com.simohypers.limusic.domain.utils.toTrack
import com.simohypers.limusic.logger.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.lastOrNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * iOS [MediaPlayerHandler]. Resolves AAC stream URLs through [streamRepository] and hands them to
 * [IosMediaPlayer] (AVQueuePlayer). Queue/state flows, progress updates and radio fill live here.
 */
@Suppress("unused")
internal class IosMediaPlayerHandler(
    private val dataStoreManager: DataStoreManager,
    private val songRepository: SongRepository,
    private val streamRepository: StreamRepository,
    private val localPlaylistRepository: LocalPlaylistRepository,
    private val coroutineScope: CoroutineScope,
) : MediaPlayerHandler {
    private val iosPlayer =
        IosMediaPlayer(
            resolveUrl = { videoId ->
                streamRepository
                    .getStream(
                        dataStoreManager = dataStoreManager,
                        videoId = videoId,
                        isDownloading = false,
                        isVideo = false,
                        preferAac = true,
                    ).lastOrNull()
            },
        )
    override val player: MediaPlayerInterface get() = iosPlayer

    private val _simpleMediaState = MutableStateFlow<SimpleMediaState>(SimpleMediaState.Initial)
    override val simpleMediaState: StateFlow<SimpleMediaState> = _simpleMediaState.asStateFlow()

    private val _nowPlaying = MutableStateFlow<GenericMediaItem?>(null)
    override val nowPlaying: StateFlow<GenericMediaItem?> = _nowPlaying.asStateFlow()

    private val _queueData = MutableStateFlow<QueueData?>(null)
    override val queueData: StateFlow<QueueData?> = _queueData.asStateFlow()

    private val _controlState = MutableStateFlow(
        ControlState(
            isPlaying = false,
            isShuffle = false,
            repeatState = RepeatState.None,
            isLiked = false,
            isNextAvailable = false,
            isPreviousAvailable = false,
            isCrossfading = false,
            volume = 1f,
        ),
    )
    override val controlState: StateFlow<ControlState> = _controlState.asStateFlow()

    private val _nowPlayingState = MutableStateFlow(NowPlayingTrackState.initial())
    override val nowPlayingState: StateFlow<NowPlayingTrackState> = _nowPlayingState.asStateFlow()

    private val _sleepTimerState = MutableStateFlow(SleepTimerState(isDone = true, timeRemaining = 0))
    override val sleepTimerState: StateFlow<SleepTimerState> = _sleepTimerState.asStateFlow()

    private val _format = MutableStateFlow<NewFormatEntity?>(null)
    override val format: StateFlow<NewFormatEntity?> = _format.asStateFlow()

    private val _currentSongIndex = MutableStateFlow(0)
    override val currentSongIndex: StateFlow<Int> = _currentSongIndex.asStateFlow()

    private val _castState = MutableStateFlow(GenericCastState.NOT_CASTING)
    override val castState: StateFlow<GenericCastState> = _castState.asStateFlow()

    override var onUpdateNotification: (List<GenericCommandButton>) -> Unit = {}
    override var pushPlayerError: (PlayerError) -> Unit = {}
    override var showToast: (ToastType) -> Unit = {}
    override var followingRoom: Boolean = false

    /** Tracks appended with Play next / Add to queue, oldest first. */
    private val extraTracks = mutableListOf<Track>()
    private var savedQueueData: QueueData.Data? = null
    private var progressJob: Job? = null

    private val listener =
        object : MediaPlayerListener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                updateControl { it.copy(isPlaying = isPlaying) }
                if (isPlaying) {
                    startProgressUpdate()
                } else {
                    stopProgressUpdate()
                }
            }

            override fun onMediaItemTransition(mediaItem: GenericMediaItem?, reason: Int) {
                _nowPlaying.value = mediaItem
                _currentSongIndex.value = iosPlayer.currentMediaItemIndex
                updateControl {
                    it.copy(
                        isNextAvailable =
                            iosPlayer.hasNextMediaItem() || _controlState.value.repeatState != RepeatState.None,
                        isPreviousAvailable = iosPlayer.hasPreviousMediaItem() || iosPlayer.mediaItemCount > 0,
                    )
                }
                updateNowPlaying(mediaItem)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                _simpleMediaState.value =
                    when (playbackState) {
                        PlayerConstants.STATE_READY -> SimpleMediaState.Ready(iosPlayer.duration)
                        PlayerConstants.STATE_ENDED -> SimpleMediaState.Ended
                        PlayerConstants.STATE_BUFFERING ->
                            SimpleMediaState.Loading(iosPlayer.bufferedPercentage, iosPlayer.duration)
                        else -> SimpleMediaState.Initial
                    }
            }

            override fun onSeeked(positionMs: Long) {
                _simpleMediaState.value = SimpleMediaState.Progress(positionMs)
            }

            override fun onPlayerError(error: PlayerError) {
                Logger.e("IosMediaPlayerHandler", "player error: ${error.message}")
                pushPlayerError(error)
            }

            override fun onVolumeChanged(volume: Float) {
                updateControl { it.copy(volume = volume) }
            }
        }

    init {
        iosPlayer.addListener(listener)
    }

    private inline fun updateControl(crossinline block: (ControlState) -> ControlState) {
        _controlState.value = block(_controlState.value)
    }

    private fun trackToMediaItem(track: Track): GenericMediaItem =
        GenericMediaItem(
            mediaId = track.videoId,
            uri = null,
            metadata =
                GenericMediaMetadata(
                    title = track.title,
                    artist = track.artists?.joinToString(", ") { it.name },
                    albumTitle = track.album?.name,
                    artworkUri = track.thumbnails?.lastOrNull()?.url,
                ),
        )

    private fun updateNowPlaying(mediaItem: GenericMediaItem?) {
        if (mediaItem == null) {
            _nowPlayingState.value = NowPlayingTrackState.initial()
            return
        }
        val videoId = mediaItem.mediaId.removePrefix(MERGING_DATA_TYPE.VIDEO)
        val track = _queueData.value?.data?.listTracks?.firstOrNull { it.videoId == videoId }
        val fallback = track?.toSongEntity() ?: mediaItem.toSongEntity()
        _format.value = null
        _nowPlayingState.value =
            if (_nowPlayingState.value.songEntity?.videoId == videoId) {
                _nowPlayingState.value.copy(mediaItem = mediaItem, track = track, songEntity = fallback)
            } else {
                NowPlayingTrackState(mediaItem = mediaItem, track = track, songEntity = fallback)
            }
        coroutineScope.launch {
            try {
                val stored = songRepository.getSongById(videoId).firstOrNull()
                if (stored != null) {
                    _nowPlayingState.value = _nowPlayingState.value.copy(songEntity = stored)
                    updateControl { it.copy(isLiked = stored.liked) }
                } else if (track != null) {
                    songRepository.insertSong(fallback).firstOrNull()
                }
            } catch (t: Throwable) {
                Logger.w("IosMediaPlayerHandler", "now playing db error: ${t.message}")
            }
        }
    }

    override suspend fun onPlayerEvent(playerEvent: PlayerEvent) {
        when (playerEvent) {
            PlayerEvent.PlayPause -> if (iosPlayer.isPlaying) iosPlayer.pause() else iosPlayer.play()
            PlayerEvent.Backward -> iosPlayer.seekBack()
            PlayerEvent.Forward -> iosPlayer.seekForward()
            PlayerEvent.Stop -> {
                stopProgressUpdate()
                iosPlayer.stop()
                _nowPlayingState.value = NowPlayingTrackState.initial()
            }
            PlayerEvent.Next -> iosPlayer.seekToNext()
            PlayerEvent.Previous -> iosPlayer.seekToPrevious()
            PlayerEvent.SkipToPrevious -> iosPlayer.seekToPreviousMediaItem()
            PlayerEvent.Shuffle -> setShuffle(if (iosPlayer.shuffleModeEnabled) ShuffleMode.Off else ShuffleMode.On)
            PlayerEvent.Repeat -> {
                val next =
                    when (_controlState.value.repeatState) {
                        RepeatState.None -> RepeatState.All
                        RepeatState.All -> RepeatState.One
                        RepeatState.One -> RepeatState.None
                    }
                iosPlayer.repeatMode =
                    when (next) {
                        RepeatState.None -> PlayerConstants.REPEAT_MODE_OFF
                        RepeatState.All -> PlayerConstants.REPEAT_MODE_ALL
                        RepeatState.One -> PlayerConstants.REPEAT_MODE_ONE
                    }
                updateControl {
                    it.copy(
                        repeatState = next,
                        isNextAvailable = iosPlayer.hasNextMediaItem() || next != RepeatState.None,
                    )
                }
            }
            is PlayerEvent.UpdateProgress ->
                iosPlayer.seekTo((playerEvent.newProgress / 100f * iosPlayer.duration).toLong())
            PlayerEvent.ToggleLike -> toggleLike()
            is PlayerEvent.UpdateVolume -> {
                iosPlayer.volume = playerEvent.newVolume
                updateControl { it.copy(volume = playerEvent.newVolume) }
            }
        }
    }

    override fun toggleRadio() = Unit

    override fun switchVersion() = Unit

    override fun learnTwin(row: Track) = Unit

    override fun toggleLike() = like(!_controlState.value.isLiked)

    override fun like(liked: Boolean) = updateControl { it.copy(isLiked = liked) }

    override fun resetSongAndQueue() {
        stopProgressUpdate()
        iosPlayer.clearMediaItems()
        _nowPlaying.value = null
        _nowPlayingState.value = NowPlayingTrackState.initial()
        _queueData.value = null
        _format.value = null
        _currentSongIndex.value = 0
        _simpleMediaState.value = SimpleMediaState.Initial
        extraTracks.clear()
    }

    override fun sleepStart(minutes: Int) {
        _sleepTimerState.value = SleepTimerState(isDone = false, timeRemaining = minutes * 60)
    }

    override fun sleepStop() {
        _sleepTimerState.value = SleepTimerState(isDone = true, timeRemaining = 0)
    }

    override fun removeMediaItem(position: Int) {
        iosPlayer.removeMediaItem(position)
        val data = _queueData.value?.data ?: return
        val list = data.listTracks.toMutableList()
        if (position in list.indices) {
            list.removeAt(position)
            _queueData.value = _queueData.value?.copy(data = data.copy(listTracks = list))
        }
    }

    override fun playMediaItemInMediaSource(index: Int) {
        iosPlayer.seekTo(index, 0L)
    }

    override fun currentOrderIndex(): Int = iosPlayer.currentMediaItemIndex

    override fun moveInQueue(
        from: Int,
        to: Int,
    ) {
        iosPlayer.moveMediaItem(from, to)
        val data = _queueData.value?.data ?: return
        val list = data.listTracks.toMutableList()
        if (from in list.indices && to in list.indices) {
            val track = list.removeAt(from)
            list.add(to, track)
            _queueData.value = _queueData.value?.copy(data = data.copy(listTracks = list))
        }
    }

    override fun resetCrossfade() = updateControl { it.copy(isCrossfading = false) }

    override fun setQueueData(queueData: QueueData.Data) {
        _queueData.value = QueueData(data = queueData)
    }

    override fun getCurrentMediaItem(): GenericMediaItem = iosPlayer.currentMediaItem ?: GenericMediaItem.EMPTY

    override suspend fun moveItemToPlayNext(position: Int) {
        val list = _queueData.value?.data?.listTracks ?: return
        if (position !in list.indices) return
        val current = iosPlayer.currentMediaItemIndex.coerceAtLeast(0)
        val target = (current + 1).coerceAtMost((list.size - 1).coerceAtLeast(0))
        moveInQueue(position, target)
    }

    override suspend fun playNext(
        tracks: List<Track>,
        from: String?,
    ) {
        if (tracks.isEmpty()) return
        extraTracks.addAll(0, tracks)
        val data = _queueData.value?.data
        val insertAt = (iosPlayer.currentMediaItemIndex + 1).coerceAtMost(iosPlayer.mediaItemCount)
        tracks.forEachIndexed { offset, track ->
            iosPlayer.addMediaItem((insertAt + offset).coerceAtMost(iosPlayer.mediaItemCount), trackToMediaItem(track))
        }
        if (data != null) {
            val list = data.listTracks.toMutableList()
            list.addAll(insertAt.coerceAtMost(list.size), tracks)
            _queueData.value = _queueData.value?.copy(data = data.copy(listTracks = list))
        }
    }

    override suspend fun addToQueue(
        tracks: List<Track>,
        from: String?,
    ) {
        if (tracks.isEmpty()) return
        extraTracks.addAll(tracks)
        tracks.forEach { iosPlayer.addMediaItem(trackToMediaItem(it)) }
        val data = _queueData.value?.data
        if (data != null) {
            _queueData.value = _queueData.value?.copy(data = data.copy(listTracks = data.listTracks + tracks))
        }
    }

    override fun clearQueued() {
        extraTracks.clear()
    }

    override fun backToPrevious() {
        val previous = savedQueueData ?: return
        savedQueueData = null
        _queueData.value = QueueData(data = previous)
    }

    override fun setShuffle(mode: ShuffleMode) {
        iosPlayer.shuffleModeEnabled = mode != ShuffleMode.Off
        updateControl { it.copy(isShuffle = iosPlayer.shuffleModeEnabled, isDynamicShuffle = mode == ShuffleMode.Dynamic) }
    }

    override fun playRoomQueue(
        tracks: List<Track>,
        playWhenReady: Boolean,
        positionMs: Long,
    ) {
        _queueData.value =
            QueueData(
                data =
                    QueueData.Data(
                        listTracks = tracks,
                        playlistType = PlaylistType.PLAYLIST,
                        firstPlayedTrack = tracks.firstOrNull(),
                    ),
            )
        iosPlayer.clearMediaItems()
        tracks.forEach { iosPlayer.addMediaItem(trackToMediaItem(it)) }
        iosPlayer.seekTo(0, positionMs)
        iosPlayer.playWhenReady = playWhenReady
        if (playWhenReady) iosPlayer.play()
    }

    override suspend fun <T> loadMediaItem(
        anyTrack: T,
        type: String,
        index: Int?,
    ) {
        val track =
            when (anyTrack) {
                is Track -> anyTrack
                is SongEntity -> anyTrack.toTrack()
                else -> return
            }
        Logger.i("Playback", "loadMediaItem \"${track.title}\" (${track.videoId}), type=$type, index=$index")
        try {
            songRepository.insertSong(track.toSongEntity()).firstOrNull()
            track.durationSeconds?.let { songRepository.updateDurationSeconds(it, track.videoId) }
        } catch (t: Throwable) {
            Logger.w("Playback", "song row update failed: ${t.message}")
        }
        val data = _queueData.value?.data
        val play = type != Config.RECOVER_TRACK_QUEUE
        var list: List<Track> = listOf(track)
        var start = 0
        if (data != null && type in LIST_CLICK_TYPES && data.listTracks.isNotEmpty()) {
            list = data.listTracks
            start =
                index?.takeIf { list.getOrNull(it)?.videoId == track.videoId }
                    ?: list.indexOfFirst { it.videoId == track.videoId }.takeIf { it >= 0 }
                    ?: 0
        }
        val queue =
            (data ?: QueueData.Data(listTracks = list)).copy(
                listTracks = list,
                firstPlayedTrack = list.getOrNull(start) ?: track,
            )
        _queueData.value = QueueData(queueState = QueueData.StateSource.STATE_INITIALIZED, data = queue)
        _currentSongIndex.value = start
        iosPlayer.setQueue(
            items = list.map { trackToMediaItem(it) },
            currentIndex = start,
            startPositionMs = 0L,
            reload = true,
            playWhenReady = play,
        )
        if (list.size <= 1 &&
            (type == Config.SONG_CLICK || type == Config.RADIO_CLICK || queue.playlistType == PlaylistType.RADIO)
        ) {
            fillRadio(track)
        }
    }

    /** Tops up a song's radio queue in the background, the way the Android handler's playSong does. */
    private fun fillRadio(seed: Track) {
        coroutineScope.launch {
            try {
                val page =
                    songRepository
                        .getRadioFromEndpoint(
                            YouTubeWatchEndpoint(
                                videoId = seed.videoId,
                                playlistId = "RDAMVM${seed.videoId}",
                            ),
                        ).lastOrNull()
                        ?.data
                        ?.first
                        ?.filter { it.videoId != seed.videoId }
                        .orEmpty()
                if (page.isEmpty()) return@launch
                val data = _queueData.value?.data ?: return@launch
                if (data.listTracks.none { it.videoId == seed.videoId }) return@launch
                val existing = data.listTracks.mapTo(HashSet()) { it.videoId }
                val fresh = page.filter { it.videoId !in existing }
                if (fresh.isEmpty()) return@launch
                addToQueue(fresh, null)
                Logger.i("Playback", "radio appended ${fresh.size} tracks for ${seed.videoId}")
            } catch (t: Throwable) {
                Logger.w("Playback", "radio fill failed for ${seed.videoId}: ${t.message}")
            }
        }
    }

    override fun getPlayerDuration(): Long = iosPlayer.duration

    override fun getProgress(): Long = iosPlayer.currentPosition

    override fun startProgressUpdate() {
        progressJob?.cancel()
        progressJob =
            coroutineScope.launch {
                var lastLogAt = 0L
                while (isActive) {
                    val pos = iosPlayer.currentPosition
                    _simpleMediaState.value = SimpleMediaState.Progress(pos)
                    if (pos - lastLogAt >= 10_000L) {
                        lastLogAt = pos
                        Logger.i("Playback", "progress: ${pos / 1000}s / ${iosPlayer.duration / 1000}s")
                    }
                    delay(200)
                }
            }
    }

    override fun stopProgressUpdate() {
        progressJob?.cancel()
        progressJob = null
    }

    override fun startBufferedUpdate() = Unit

    override fun stopBufferedUpdate() = Unit

    override fun mayBeSaveRecentSong(runBlocking: Boolean) = Unit

    override fun mayBeSavePlaybackState() = Unit

    override fun mayBeRestoreQueue() = Unit

    override suspend fun restoreQueueAndPlay(): Boolean = false

    override fun shouldReleaseOnTaskRemoved(): Boolean = false

    override fun release() {
        stopProgressUpdate()
        iosPlayer.removeListener(listener)
        iosPlayer.release()
    }

    private companion object {
        val LIST_CLICK_TYPES = setOf(Config.PLAYLIST_CLICK, Config.ALBUM_CLICK, Config.RADIO_CLICK)
    }
}
