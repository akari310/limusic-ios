package com.simohypers.limusic.data.mediaservice

import com.simohypers.limusic.domain.data.entities.NewFormatEntity
import com.simohypers.limusic.domain.data.entities.SongEntity
import com.simohypers.limusic.domain.data.model.browse.album.Track
import com.simohypers.limusic.domain.data.player.GenericCastState
import com.simohypers.limusic.domain.data.player.GenericCommandButton
import com.simohypers.limusic.domain.data.player.GenericMediaItem
import com.simohypers.limusic.domain.data.player.PlayerError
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
import com.simohypers.limusic.logger.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * iOS [MediaPlayerHandler]. Queue/state plumbing is live; stream resolution and AVPlayer
 * transport are wired in [loadMediaItem] / [IosMediaPlayer] as the port progresses.
 */
@Suppress("unused")
internal class IosMediaPlayerHandler(
    private val dataStoreManager: DataStoreManager,
    private val songRepository: SongRepository,
    private val streamRepository: StreamRepository,
    private val localPlaylistRepository: LocalPlaylistRepository,
    private val coroutineScope: CoroutineScope,
) : MediaPlayerHandler {
    private val iosPlayer = IosMediaPlayer()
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

    private val listener =
        object : MediaPlayerListener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                updateControl { it.copy(isPlaying = isPlaying) }
            }

            override fun onMediaItemTransition(mediaItem: GenericMediaItem?, reason: Int) {
                _nowPlaying.value = mediaItem
                _currentSongIndex.value = iosPlayer.currentMediaItemIndex
                updateControl {
                    it.copy(
                        isNextAvailable = iosPlayer.hasNextMediaItem(),
                        isPreviousAvailable = iosPlayer.hasPreviousMediaItem(),
                    )
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                _simpleMediaState.value =
                    when (playbackState) {
                        com.simohypers.limusic.domain.data.player.PlayerConstants.STATE_READY ->
                            SimpleMediaState.Ready(iosPlayer.duration)
                        com.simohypers.limusic.domain.data.player.PlayerConstants.STATE_ENDED -> SimpleMediaState.Ended
                        com.simohypers.limusic.domain.data.player.PlayerConstants.STATE_BUFFERING -> SimpleMediaState.Loading(iosPlayer.bufferedPercentage, iosPlayer.duration)
                        else -> SimpleMediaState.Initial
                    }
            }

            override fun onSeeked(positionMs: Long) {
                _simpleMediaState.value = SimpleMediaState.Progress(positionMs)
            }

            override fun onPlayerError(error: PlayerError) {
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
            metadata = com.simohypers.limusic.domain.data.player.GenericMediaMetadata(
                title = track.title,
                artist = track.artists?.joinToString(", ") { it.name },
                albumTitle = track.album?.name,
                artworkUri = track.thumbnails?.lastOrNull()?.url,
            ),
        )

    override suspend fun onPlayerEvent(playerEvent: PlayerEvent) {
        when (playerEvent) {
            PlayerEvent.PlayPause -> if (iosPlayer.isPlaying) iosPlayer.pause() else iosPlayer.play()
            PlayerEvent.Backward -> iosPlayer.seekBack()
            PlayerEvent.Forward -> iosPlayer.seekForward()
            PlayerEvent.Stop -> iosPlayer.stop()
            PlayerEvent.Next -> iosPlayer.seekToNext()
            PlayerEvent.Previous -> iosPlayer.seekToPrevious()
            PlayerEvent.SkipToPrevious -> iosPlayer.seekToPreviousMediaItem()
            PlayerEvent.Shuffle -> setShuffle(if (iosPlayer.shuffleModeEnabled) ShuffleMode.Off else ShuffleMode.On)
            PlayerEvent.Repeat -> {
                val next = when (_controlState.value.repeatState) {
                    RepeatState.None -> RepeatState.All
                    RepeatState.All -> RepeatState.One
                    RepeatState.One -> RepeatState.None
                }
                updateControl { it.copy(repeatState = next) }
            }
            is PlayerEvent.UpdateProgress -> iosPlayer.seekTo((playerEvent.newProgress * iosPlayer.duration).toLong())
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
        iosPlayer.clearMediaItems()
        _nowPlaying.value = null
        _nowPlayingState.value = NowPlayingTrackState.initial()
        _queueData.value = null
        _format.value = null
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

    override fun moveInQueue(from: Int, to: Int) {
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

    override suspend fun playNext(tracks: List<Track>, from: String?) {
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

    override suspend fun addToQueue(tracks: List<Track>, from: String?) {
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

    override fun playRoomQueue(tracks: List<Track>, playWhenReady: Boolean, positionMs: Long) {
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

    override suspend fun <T> loadMediaItem(anyTrack: T, type: String, index: Int?) {
        Logger.d("IosMediaPlayerHandler", "loadMediaItem type=$type index=$index")
        // AVPlayer stream resolution lands here next; until then nothing should pretend to play.
        showToast(ToastType.PlayerError("Playback is not wired on iOS yet"))
    }

    override fun getPlayerDuration(): Long = iosPlayer.duration

    override fun getProgress(): Long = iosPlayer.currentPosition

    override fun startProgressUpdate() = Unit

    override fun stopProgressUpdate() = Unit

    override fun startBufferedUpdate() = Unit

    override fun stopBufferedUpdate() = Unit

    override fun mayBeSaveRecentSong(runBlocking: Boolean) = Unit

    override fun mayBeSavePlaybackState() = Unit

    override fun mayBeRestoreQueue() = Unit

    override suspend fun restoreQueueAndPlay(): Boolean = false

    override fun shouldReleaseOnTaskRemoved(): Boolean = false

    override fun release() {
        iosPlayer.removeListener(listener)
        iosPlayer.release()
    }
}
