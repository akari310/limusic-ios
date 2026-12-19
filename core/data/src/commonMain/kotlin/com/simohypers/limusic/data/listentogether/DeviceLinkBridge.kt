package com.simohypers.limusic.data.listentogether

import com.simohypers.limusic.common.Config
import com.simohypers.limusic.common.MERGING_DATA_TYPE
import com.simohypers.limusic.domain.data.model.browse.album.Track
import com.simohypers.limusic.domain.data.model.searchResult.songs.Artist
import com.simohypers.limusic.domain.data.model.searchResult.songs.Thumbnail
import com.simohypers.limusic.domain.manager.DataStoreManager
import com.simohypers.limusic.domain.mediaservice.handler.MediaPlayerHandler
import com.simohypers.limusic.domain.mediaservice.handler.PlayerEvent
import com.simohypers.limusic.domain.mediaservice.handler.PlaylistType
import com.simohypers.limusic.domain.mediaservice.handler.QueueData
import com.simohypers.limusic.domain.mediaservice.handler.RepeatState
import com.simohypers.limusic.domain.mediaservice.handler.ShuffleMode
import com.simohypers.limusic.domain.mediaservice.handler.SimpleMediaState
import com.simohypers.limusic.logger.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.simohypers.limusic.listentogether.DeviceLinkSession
import com.simohypers.limusic.listentogether.LinkConnection
import com.simohypers.limusic.listentogether.LinkEvent
import com.simohypers.limusic.listentogether.LinkItem
import com.simohypers.limusic.listentogether.LinkSend
import com.simohypers.limusic.listentogether.LinkState
import com.simohypers.limusic.listentogether.LinkStatus
import com.simohypers.limusic.listentogether.PlaybackActionPayload
import com.simohypers.limusic.listentogether.PlaybackActions
import com.simohypers.limusic.listentogether.RemoteAction
import com.simohypers.limusic.listentogether.TrackInfo
import kotlin.math.abs
import kotlin.time.TimeSource

private const val TAG = "DeviceLinkBridge"

/**
 * A remote's transport and mode controls, through this phone's own paths: what a tap in the app
 * would do. The device link's and a Listen Together guest's. Call on the main thread.
 */
internal suspend fun MediaPlayerHandler.runControl(action: RemoteAction) {
    when (action) {
        // Not the PlayPause toggle: it goes by isPlaying, false while a track buffers, so a pause
        // sent then started the music. The adapter's own play()/pause() keep its play-when-ready
        // state; the progress loop is what the toggle would have started or stopped.
        RemoteAction.Play ->
            if (!player.playWhenReady) {
                player.play()
                startProgressUpdate()
            }
        RemoteAction.Pause ->
            if (player.playWhenReady) {
                player.pause()
                stopProgressUpdate()
            }
        RemoteAction.Next -> onPlayerEvent(PlayerEvent.Next)
        RemoteAction.Previous -> onPlayerEvent(PlayerEvent.Previous)
        is RemoteAction.Seek -> player.seekTo(action.positionMs.coerceAtLeast(0L))
        // The other app's button has two states: on leaves dynamic as it is, off ends both.
        is RemoteAction.SetShuffle ->
            when {
                !action.on -> setShuffle(ShuffleMode.Off)
                !controlState.value.isShuffle -> setShuffle(ShuffleMode.On)
            }
        is RemoteAction.SetRepeat -> {
            val wanted =
                when (action.mode) {
                    "all" -> RepeatState.All
                    "one" -> RepeatState.One
                    else -> RepeatState.None
                }
            // The toggle runs off, all, one: at most two presses reach any of them.
            repeat(2) { if (controlState.value.repeatState != wanted) onPlayerEvent(PlayerEvent.Repeat) }
        }
        else -> Unit
    }
}

/** Repeat as the wire says it. */
internal fun RepeatState.wire(): String =
    when (this) {
        RepeatState.None -> "off"
        RepeatState.All -> "all"
        RepeatState.One -> "one"
    }

/**
 * Where a list from the computer starts once its local files (blank ids, which this phone can't
 * play) are left out: the tapped row's place among the playable ones, or, when the tapped row is
 * a local file, the next playable track after it, as if the list had skipped what it can't play.
 * Null when nothing from the tapped row on is playable: starting a song above it would be one the
 * person didn't ask for.
 */
internal fun playableStart(
    ids: List<String>,
    start: Int?,
): Int? {
    if (ids.isEmpty()) return null
    val from = (start ?: 0).coerceIn(0, ids.lastIndex)
    val at = (from until ids.size).firstOrNull { ids[it].isNotBlank() } ?: return null
    return at - ids.subList(0, at).count { it.isBlank() }
}

/**
 * Joins the device link to the local player, next to [ListenTogetherPlaybackBridge] and apart
 * from it: being linked changes nothing about Listen Together.
 *
 * - Publishes what this phone plays (track changes with up to 50 upcoming tracks, play/pause,
 *   seeks) through the send rule, so it only reaches the room while this phone is the player, or
 *   as a takeover when it starts playing. No volume: the desktop can't control the phone.
 * - Pauses when another device takes over. That pause is not published: the send rule drops it,
 *   because this phone is no longer the player.
 * - Continue here: loads the room's track and queue at the live position, playing.
 *
 * Media3 wants the main thread, so every player read and write below is on [Dispatchers.Main].
 */
class DeviceLinkBridge(
    private val session: DeviceLinkSession,
    private val handler: MediaPlayerHandler,
    private val dataStore: DataStoreManager,
    private val scope: CoroutineScope,
) {
    private var started = false

    private val _handingOver = MutableStateFlow(false)

    /** Continue here is under way: from the click until this phone is the player (or it gives up). */
    val handingOver: StateFlow<Boolean> = _handingOver.asStateFlow()

    fun start() {
        if (started) return
        started = true
        scope.launch { publishTrackChanges() }
        scope.launch { publishPlayPause() }
        scope.launch { publishSeeks() }
        scope.launch { publishQueue() }
        scope.launch { followRoom() }
    }

    private val linked get() = session.state.value.connection == LinkConnection.CONNECTED

    /** Play what the player plays, from where it is now, with its upcoming queue. */
    fun continueHere() {
        val s = session.state.value
        val track = s.currentTrack?.takeIf { it.id.isNotBlank() } ?: return
        if (s.isPlayer) return
        _handingOver.value = true
        scope.launch {
            try {
                handOver(s, track)
            } finally {
                _handingOver.value = false
            }
        }
    }

    private suspend fun handOver(
        s: LinkState,
        track: TrackInfo,
    ) {
        val tracks = (listOf(track) + s.queue.filter { it.id.isNotBlank() && it.id != track.id }).map { it.toTrack() }
        val position = session.positionNow()
        val clicked = TimeSource.Monotonic.markNow()
        Logger.i(TAG, "Continue here: ${track.id} at $position ms, ${tracks.size - 1} upcoming")
        withContext(Dispatchers.Main) {
            // Loaded at the position, not sought to after: the player loads a new track in the
            // background from 0, so a seek right after the load went to the old one and the song
            // started from the top. The same song, still loaded here from before the other device
            // took it, isn't reloaded: that one is sought and resumed.
            val sameSong = handler.player.currentMediaItem?.mediaId == tracks.first().videoId
            handler.playRoomQueue(tracks, playWhenReady = true, positionMs = position)
            if (sameSong) {
                handler.player.seekTo(position)
                handler.player.play()
            }
        }
        // The other device kept playing while the stream started here: catch up with it once
        // audio flows, so the handover lands where the music is.
        val audible = withTimeoutOrNull(HANDOFF_WAIT_MS) { while (!onMain { handler.player.isPlaying }) delay(POLL_MS) } != null
        if (audible && position > 0L) {
            val target = position + clicked.elapsedNow().inWholeMilliseconds
            onMain { if (abs(handler.player.currentPosition - target) > CATCH_UP_MS) handler.player.seekTo(target) }
        }
        // Audible is not yet the player: the takeover goes out with the track change.
        if (audible) withTimeoutOrNull(AUDIBLE_WAIT_MS) { session.state.first { it.isPlayer } }
    }

    /**
     * A new track: published once its audio flows (or after [AUDIBLE_WAIT_MS]), so a takeover
     * pauses the other device only when this phone can be heard. A track loaded paused (a restored
     * queue) goes out as change_track(playing=false), which the send rule drops unless this phone
     * is already the player.
     */
    private suspend fun publishTrackChanges() {
        handler.nowPlaying
            .filterNotNull()
            .distinctUntilChanged { old, new -> old.mediaId == new.mediaId }
            // Latest: a skip while the last track is still starting replaces its publish.
            .collectLatest { item ->
                if (!linked) return@collectLatest
                // Playing this very track, its length known: right after a crossfade or a quick
                // advance the player still reports the last one, and the computer then showed 0:00.
                val audible =
                    withTimeoutOrNull(AUDIBLE_WAIT_MS) {
                        while (!onMain { handler.player.isPlaying && handler.player.currentMediaItem?.mediaId == item.mediaId && handler.player.duration > 0 }) {
                            delay(POLL_MS)
                        }
                    } != null
                val playing = audible || onMain { handler.player.playWhenReady }
                onMain { changeTrack(playing) }?.let { session.publish(it) }
            }
    }

    private suspend fun publishPlayPause() {
        handler.controlState
            .map { it.isPlaying }
            .distinctUntilChanged()
            .collect { isPlaying ->
                if (!linked) return@collect
                val (intent, position) = onMain { handler.player.playWhenReady to handler.player.currentPosition }
                // Buffering reports isPlaying=false while still meaning to play: not a pause.
                if (isPlaying != intent) return@collect
                val p = PlaybackActionPayload(action = if (intent) PlaybackActions.PLAY else PlaybackActions.PAUSE, position = position)
                if (session.publish(p) == LinkSend.TAKEOVER) {
                    onMain { changeTrack(true) }?.let { session.publish(it) }
                }
            }
    }

    /** A position that moved further than the clock explains is a seek (see the LT bridge). */
    private suspend fun publishSeeks() {
        var lastProgress = 0L
        var lastAt = 0L
        handler.simpleMediaState.collect { mediaState ->
            val progress = (mediaState as? SimpleMediaState.Progress)?.progress ?: return@collect
            val now = PROCESS_START.elapsedNow().inWholeMilliseconds
            val previous = lastProgress
            val previousAt = lastAt
            lastProgress = progress
            lastAt = now
            if (!linked || previousAt == 0L) return@collect
            val playing = onMain { handler.player.isPlaying }
            val expected = previous + if (playing) now - previousAt else 0L
            if (abs(progress - expected) < SEEK_DETECT_MS) return@collect
            session.publish(PlaybackActionPayload(action = PlaybackActions.SEEK, position = progress))
        }
    }

    private suspend fun followRoom() {
        session.events.collect { event ->
            when (event) {
                is LinkEvent.HostChanged ->
                    if (event.hostId != session.state.value.selfId) {
                        onMain { if (handler.player.playWhenReady) handler.player.pause() }
                    }
                // Back in the room while playing: say so, or the room keeps what it last heard.
                LinkEvent.Joined -> onMain { if (handler.player.isPlaying) changeTrack(true) else null }?.let { session.publish(it) }
                LinkEvent.Kicked, is LinkEvent.PeerOnline, is LinkEvent.Sync -> Unit
                is LinkEvent.Remote -> withContext(Dispatchers.Main) { apply(event.action) }
            }
        }
    }

    /**
     * This phone's queue for the computer's player view, while this phone plays: on any change to
     * the queue, the playing row, shuffle or repeat, and when it becomes the player. The session
     * sends it only while this phone is the player and only when it changed.
     */
    private suspend fun publishQueue() {
        combine(
            handler.queueData,
            handler.currentSongIndex,
            handler.controlState.map { Triple(it.isShuffle, it.isDynamicShuffle, it.repeatState) }.distinctUntilChanged(),
            dataStore.endlessQueue.distinctUntilChanged(),
            session.state.map { it.isPlayer && it.connection == LinkConnection.CONNECTED }.distinctUntilChanged(),
        ) { _, _, _, _, player -> player }
            .collectLatest { player ->
                if (!player) return@collectLatest
                // A queue change comes as a burst (reorder, autoplay top-up): send where it lands.
                delay(STATUS_SETTLE_MS)
                val autoplay = dataStore.endlessQueue.first() == DataStoreManager.TRUE
                onMain { queueStatus(autoplay) }?.let { session.publishStatus(it) }
            }
    }

    /** The queue around the playing row, as the computer's queue panel shows it. Call on the main thread. */
    private fun queueStatus(autoplay: Boolean): LinkStatus? {
        val data = handler.queueData.value?.data ?: return null
        val items = data.listTracks
        val current = handler.currentOrderIndex()
        if (current !in items.indices) return null
        val start = (current - STATUS_HISTORY).coerceAtLeast(0)
        val end = (current + 1 + STATUS_UPCOMING).coerceAtMost(items.size)
        val control = handler.controlState.value
        return LinkStatus(
            items = items.subList(start, end).map { LinkItem(it.toTrackInfo(), it.queued, it.queuedEnd, it.queuedFrom, it.autoplay, it.suggested) },
            offset = start,
            current = current - start,
            shuffle = control.isShuffle,
            dynamic = control.isDynamicShuffle,
            repeat = control.repeatState.wire(),
            source = data.playlistName,
            autoplay = autoplay,
        )
    }

    /**
     * A control from the computer, through this phone's own paths: what a tap in the app would do.
     * The results go back to the computer like any other change.
     */
    private suspend fun apply(action: RemoteAction) {
        when (action) {
            RemoteAction.Play, RemoteAction.Pause, RemoteAction.Next, RemoteAction.Previous, is RemoteAction.Seek,
            is RemoteAction.SetShuffle, is RemoteAction.SetRepeat,
            -> handler.runControl(action)
            // The phone's volume is the person holding it's: the computer doesn't set it.
            is RemoteAction.SetVolume -> Unit
            is RemoteAction.PlayTrack -> handler.loadMediaItem(action.track.toTrack(), Config.SONG_CLICK)
            is RemoteAction.PlayTracks -> {
                val start = playableStart(action.tracks.map { it.id }, action.start) ?: return
                val tracks = action.tracks.filter { it.id.isNotBlank() }.map { it.toTrack() }
                val first = tracks[start]
                handler.setQueueData(
                    QueueData.Data(
                        listTracks = tracks,
                        firstPlayedTrack = first,
                        playlistId = action.sourceId,
                        playlistName = action.sourceName,
                        playlistType = PlaylistType.PLAYLIST,
                        shuffle = action.shuffle,
                    ),
                )
                handler.loadMediaItem(first, Config.PLAYLIST_CLICK, start.takeIf { action.start != null })
            }
            is RemoteAction.PlayIndex -> row(action.index, action.id)?.let { handler.playMediaItemInMediaSource(it) }
            is RemoteAction.Remove -> row(action.index, action.id)?.let { handler.removeMediaItem(it) }
            is RemoteAction.Move -> handler.moveInQueue(action.from, action.to)
            is RemoteAction.PlayNext -> handler.playNext(action.tracks.map { it.toTrack() }, action.from)
            is RemoteAction.AddToQueue -> handler.addToQueue(action.tracks.map { it.toTrack() }, action.from)
            RemoteAction.ClearQueued -> handler.clearQueued()
            // The handler follows the setting: on tops the queue up, off drops autoplay's rows.
            is RemoteAction.SetAutoplay -> dataStore.setEndlessQueue(action.on)
            RemoteAction.TakeOver -> continueHere()
        }
    }

    /** A queue row the computer named: [index] if it still holds [id], else the row that does. */
    private fun row(
        index: Int,
        id: String,
    ): Int? {
        val items = handler.queueData.value?.data?.listTracks.orEmpty()
        if (items.getOrNull(index)?.videoId == id) return index
        return items.indexOfFirst { it.videoId == id }.takeIf { it >= 0 }
    }

    /** What plays now and up to 50 upcoming tracks. Call on the main thread. */
    private fun changeTrack(playing: Boolean): PlaybackActionPayload? {
        val item = handler.nowPlaying.value ?: return null
        val id = item.mediaId.removePrefix(MERGING_DATA_TYPE.VIDEO)
        if (id.isBlank()) return null
        val tracks = handler.queueData.value?.data?.listTracks.orEmpty()
        val index = handler.currentOrderIndex()
        val upcoming = if (index in tracks.indices) tracks.drop(index + 1).take(MAX_UPCOMING) else emptyList()
        return PlaybackActionPayload(
            action = PlaybackActions.CHANGE_TRACK,
            trackId = id,
            position = handler.player.currentPosition,
            trackInfo =
                TrackInfo(
                    id = id,
                    title = item.metadata.title.orEmpty(),
                    artist = item.metadata.artist.orEmpty(),
                    album = item.metadata.albumTitle.orEmpty(),
                    // The song's own length until the player has parsed it.
                    duration =
                        handler.player.duration.takeIf { it > 0 }
                            ?: ((handler.nowPlayingState.value.songEntity?.durationSeconds ?: 0) * 1000L),
                    thumbnail = item.metadata.artworkUri.orEmpty(),
                ),
            queue = upcoming.map { it.toTrackInfo() },
            playing = playing,
        )
    }

    private suspend fun <T> onMain(block: () -> T): T = withContext(Dispatchers.Main) { block() }

    private fun Track.toTrackInfo(): TrackInfo =
        TrackInfo(
            id = videoId,
            title = title,
            artist = artists?.joinToString(", ") { it.name }.orEmpty(),
            album = album?.name.orEmpty(),
            duration = (durationSeconds?.toLong() ?: 0L) * 1000L,
            thumbnail = thumbnails?.lastOrNull()?.url.orEmpty(),
        )

    private fun TrackInfo.toTrack(): Track =
        Track(
            album = null,
            artists = artist.takeIf { it.isNotBlank() }?.let { listOf(Artist(id = null, name = it)) },
            duration = null,
            durationSeconds = (duration / 1000L).toInt().takeIf { it > 0 },
            isAvailable = true,
            isExplicit = false,
            likeStatus = null,
            thumbnails = thumbnail.takeIf { it.isNotBlank() }?.let { listOf(Thumbnail(height = 544, url = it, width = 544)) },
            title = title,
            videoId = id,
            videoType = null,
            category = null,
            feedbackTokens = null,
            resultType = null,
        )

    private companion object {
        val PROCESS_START = TimeSource.Monotonic.markNow()
        const val MAX_UPCOMING = 50

        /** The queue window the computer gets: 20 back, 100 ahead, as the computer sends its own. */
        const val STATUS_HISTORY = 20
        const val STATUS_UPCOMING = 100
        const val STATUS_SETTLE_MS = 300L
        const val POLL_MS = 100L
        const val AUDIBLE_WAIT_MS = 10_000L
        const val HANDOFF_WAIT_MS = 15_000L

        /** Behind the other device by more than this after a handover: seek to catch up. */
        const val CATCH_UP_MS = 1_000L

        /** The LT bridge's threshold: a jump larger than this is a seek. */
        const val SEEK_DETECT_MS = 2_500L
    }
}
