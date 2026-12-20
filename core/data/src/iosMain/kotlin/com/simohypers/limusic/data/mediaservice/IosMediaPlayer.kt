@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.simohypers.limusic.data.mediaservice

import com.simohypers.limusic.common.MERGING_DATA_TYPE
import com.simohypers.limusic.data.listentogether.deviceName
import com.simohypers.limusic.domain.data.player.AudioOutput
import com.simohypers.limusic.domain.data.player.AudioOutputKind
import com.simohypers.limusic.domain.data.player.GenericMediaItem
import com.simohypers.limusic.domain.data.player.GenericPlaybackParameters
import com.simohypers.limusic.domain.data.player.PlayerConstants
import com.simohypers.limusic.domain.data.player.PlayerError
import com.simohypers.limusic.domain.mediaservice.player.MediaPlayerInterface
import com.simohypers.limusic.domain.mediaservice.player.MediaPlayerListener
import com.simohypers.limusic.logger.Logger
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVAudioSessionPortAirPlay
import platform.AVFAudio.AVAudioSessionPortBluetoothA2DP
import platform.AVFAudio.AVAudioSessionPortBluetoothHFP
import platform.AVFAudio.AVAudioSessionPortBluetoothLE
import platform.AVFAudio.AVAudioSessionPortBuiltInSpeaker
import platform.AVFAudio.AVAudioSessionPortCarAudio
import platform.AVFAudio.AVAudioSessionPortDescription
import platform.AVFAudio.AVAudioSessionPortHDMI
import platform.AVFAudio.AVAudioSessionPortHeadphones
import platform.AVFAudio.AVAudioSessionPortHeadsetMic
import platform.AVFAudio.AVAudioSessionPortLineOut
import platform.AVFAudio.AVAudioSessionPortUSBAudio
import platform.AVFAudio.AVAudioSessionRouteChangeNotification
import platform.AVFAudio.currentRoute
import platform.AVFAudio.outputs
import platform.AVFAudio.portName
import platform.AVFAudio.portType
import platform.AVFAudio.setActive
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemDidPlayToEndTimeNotification
import platform.AVFoundation.AVPlayerItemFailedToPlayToEndTimeErrorKey
import platform.AVFoundation.AVPlayerItemFailedToPlayToEndTimeNotification
import platform.AVFoundation.AVQueuePlayer
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.currentItem
import platform.AVFoundation.currentTime
import platform.AVFoundation.duration
import platform.AVFoundation.error
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVFoundation.replaceCurrentItemWithPlayerItem
import platform.AVFoundation.seekToTime
import platform.AVFoundation.status
import platform.AVFoundation.timeControlStatus
import platform.AVFoundation.volume
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMakeWithSeconds
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.Foundation.NSError
import platform.darwin.NSObjectProtocol
import kotlin.random.Random

/**
 * iOS [MediaPlayerInterface] backed by AVQueuePlayer. One AVPlayerItem is loaded at a time; the
 * stream URL for the current row is resolved on demand through [resolveUrl] (AAC-in-MP4 on iOS),
 * and the queue bookkeeping (indices, repeat, shuffle, listener contract) stays in this process.
 */
internal class IosMediaPlayer(
    private val resolveUrl: suspend (videoId: String) -> String?,
) : MediaPlayerInterface {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val items = mutableListOf<GenericMediaItem>()
    private val listeners = mutableListOf<MediaPlayerListener>()
    private var currentIndex = 0
    private var playing = false
    private var state = PlayerConstants.STATE_IDLE
    private val outputs = MutableStateFlow<List<AudioOutput>>(emptyList())

    private val avPlayer: AVQueuePlayer = AVQueuePlayer()
    private var loadedMediaId: String? = null
    private var loadedItem: AVPlayerItem? = null
    private var loadingMediaId: String? = null
    private var loadJob: Job? = null
    private var generation = 0
    private var pendingSeekMs = 0L
    private var endObserver: NSObjectProtocol? = null
    private var failObserver: NSObjectProtocol? = null
    private var routeObserver: NSObjectProtocol? = null

    init {
        observeRouteChanges()
        refreshAudioOutputs()
    }

    override var playWhenReady: Boolean = false

    override fun play() {
        val item = items.getOrNull(currentIndex) ?: return
        playWhenReady = true
        if (loadedMediaId == item.mediaId && avPlayer.currentItem != null) {
            startPlaybackIfWanted()
            return
        }
        if (loadingMediaId == item.mediaId) return
        loadCurrentItem(pendingSeekMs, PlayerConstants.MEDIA_ITEM_TRANSITION_REASON_SEEK)
    }

    override fun pause() {
        playWhenReady = false
        avPlayer.pause()
        setPlaying(false)
    }

    override fun stop() {
        playWhenReady = false
        generation++
        loadJob?.cancel()
        loadJob = null
        loadingMediaId = null
        pendingSeekMs = 0L
        detachObservers()
        avPlayer.pause()
        avPlayer.replaceCurrentItemWithPlayerItem(null)
        loadedItem = null
        loadedMediaId = null
        setPlaying(false)
        setState(PlayerConstants.STATE_IDLE)
    }

    override fun seekTo(positionMs: Long) {
        val target = positionMs.coerceAtLeast(0L)
        if (avPlayer.currentItem == null) {
            pendingSeekMs = target
            listeners.forEach { it.onSeeked(target) }
            return
        }
        seekAvPlayer(target)
        listeners.forEach { it.onSeeked(target) }
    }

    override fun seekTo(
        mediaItemIndex: Int,
        positionMs: Long,
    ) {
        if (mediaItemIndex !in items.indices) return
        val target = items[mediaItemIndex]
        val sameRow = mediaItemIndex == currentIndex &&
            (loadedMediaId == target.mediaId || loadingMediaId == target.mediaId)
        if (sameRow) {
            if (loadedMediaId == target.mediaId) seekTo(positionMs) else pendingSeekMs = positionMs.coerceAtLeast(0L)
            return
        }
        currentIndex = mediaItemIndex
        loadCurrentItem(positionMs.coerceAtLeast(0L), PlayerConstants.MEDIA_ITEM_TRANSITION_REASON_SEEK)
    }

    override fun seekBack() = seekTo((currentPosition - SEEK_STEP_MS).coerceAtLeast(0L))

    override fun seekForward() = seekTo(currentPosition + SEEK_STEP_MS)

    override fun seekToNext() = skipTo(currentIndex + 1)

    override fun seekToPrevious() {
        if (currentPosition > RESTART_THRESHOLD_MS) seekTo(0L) else skipTo(currentIndex - 1)
    }

    override fun seekToPreviousMediaItem() = skipTo(currentIndex - 1)

    override fun prepare() {
        if (avPlayer.currentItem != null) setState(PlayerConstants.STATE_READY)
    }

    override fun setQueue(
        items: List<GenericMediaItem>,
        currentIndex: Int,
        startPositionMs: Long,
        reload: Boolean,
        playWhenReady: Boolean?,
    ) {
        this.items.clear()
        this.items.addAll(items)
        this.currentIndex =
            if (this.items.isEmpty()) 0 else currentIndex.coerceIn(0, this.items.size - 1)
        if (playWhenReady != null) this.playWhenReady = playWhenReady
        notifyTimeline("setQueue")
        val item = this.items.getOrNull(this.currentIndex)
        if (item == null) {
            stop()
            return
        }
        if (!reload && loadedMediaId == item.mediaId && avPlayer.currentItem != null) {
            if (startPositionMs > 0L) seekTo(startPositionMs)
            return
        }
        loadCurrentItem(startPositionMs.coerceAtLeast(0L), PlayerConstants.MEDIA_ITEM_TRANSITION_REASON_SEEK)
    }

    private fun loadCurrentItem(
        startPositionMs: Long,
        reason: Int,
    ) {
        val item = items.getOrNull(currentIndex)
        if (item == null) {
            stop()
            return
        }
        val gen = ++generation
        loadJob?.cancel()
        detachObservers()
        loadedItem = null
        loadedMediaId = null
        loadingMediaId = item.mediaId
        pendingSeekMs = startPositionMs.coerceAtLeast(0L)
        setState(PlayerConstants.STATE_BUFFERING)
        listeners.forEach { it.onMediaItemTransition(item, reason) }
        val videoId = item.mediaId.removePrefix(MERGING_DATA_TYPE.VIDEO)
        Logger.i("IosMediaPlayer", "resolving stream for \"${item.metadata.title}\" ($videoId)")
        loadJob =
            scope.launch {
                val url =
                    try {
                        resolveUrl(videoId)
                    } catch (t: Throwable) {
                        Logger.w("IosMediaPlayer", "resolve failed for $videoId: ${t.message}")
                        null
                    }
                if (gen != generation) return@launch
                if (url.isNullOrBlank()) {
                    fail(item, "could not resolve a playable stream URL for $videoId")
                    return@launch
                }
                attach(item, url)
            }
    }

    private fun attach(
        item: GenericMediaItem,
        url: String,
    ) {
        val nsUrl = NSURL.URLWithString(url)
        if (nsUrl == null) {
            fail(item, "invalid stream URL for ${item.mediaId}")
            return
        }
        configureAudioSession()
        detachObservers()
        loadingMediaId = null
        val playerItem = AVPlayerItem(asset = AVURLAsset(uRL = nsUrl, options = null))
        loadedItem = playerItem
        loadedMediaId = item.mediaId
        val center = NSNotificationCenter.defaultCenter
        endObserver =
            center.addObserverForName(
                name = AVPlayerItemDidPlayToEndTimeNotification,
                `object` = playerItem,
                queue = NSOperationQueue.mainQueue,
            ) { _ ->
                if (avPlayer.currentItem == playerItem) handleItemEnded()
            }
        failObserver =
            center.addObserverForName(
                name = AVPlayerItemFailedToPlayToEndTimeNotification,
                `object` = playerItem,
                queue = NSOperationQueue.mainQueue,
            ) { notification ->
                if (avPlayer.currentItem == playerItem) {
                    val err =
                        (notification?.userInfo?.get(AVPlayerItemFailedToPlayToEndTimeErrorKey) as? NSError)
                            ?: playerItem.error
                    fail(item, err?.toString() ?: "AVPlayerItem failed to play to end")
                }
            }
        avPlayer.replaceCurrentItemWithPlayerItem(playerItem)
        avPlayer.volume = volume
        Logger.i(
            "IosMediaPlayer",
            "attached ${item.mediaId}, playWhenReady=$playWhenReady, startAt=${pendingSeekMs}ms",
        )
        setState(PlayerConstants.STATE_READY)
        val startAt = pendingSeekMs
        pendingSeekMs = 0L
        if (startAt > 0L) {
            seekAvPlayer(startAt) { scope.launch { startPlaybackIfWanted() } }
        } else {
            startPlaybackIfWanted()
        }
    }

    private fun startPlaybackIfWanted() {
        if (!playWhenReady) return
        if (avPlayer.currentItem == null) return
        configureAudioSession()
        avPlayer.volume = volume
        avPlayer.play()
        setPlaying(true)
        scheduleProbe()
    }

    private fun scheduleProbe() {
        val gen = generation
        val itemId = loadedMediaId
        scope.launch {
            delay(3_000)
            if (gen != generation || itemId != loadedMediaId || !playing) return@launch
            Logger.i(
                "IosMediaPlayer",
                "probe: position=${currentPosition}ms duration=${duration}ms " +
                    "timeControlStatus=${avPlayer.timeControlStatus} itemStatus=${avPlayer.currentItem?.status}",
            )
        }
    }

    private fun observeRouteChanges() {
        if (routeObserver != null) return
        routeObserver =
            NSNotificationCenter.defaultCenter.addObserverForName(
                name = AVAudioSessionRouteChangeNotification,
                `object` = null,
                queue = NSOperationQueue.mainQueue,
            ) { _ -> refreshAudioOutputs() }
    }

    /**
     * iOS only tells an app where the sound is going right now (`currentRoute`), not the full set of
     * devices the system could pick, so the sheet lists the live route: the built-in speaker named
     * after the phone itself — the same name Device Link advertises — plus whatever headset, DAC,
     * Bluetooth or AirPlay port the system has switched to.
     */
    override fun refreshAudioOutputs() {
        val next =
            try {
                val ports =
                    AVAudioSession.sharedInstance().currentRoute.outputs
                        .filterIsInstance<AVAudioSessionPortDescription>()
                val self = deviceName()
                ports
                    .mapNotNull { port ->
                        val kind = outputKind(port.portType) ?: return@mapNotNull null
                        val name = if (kind == AudioOutputKind.DEVICE_SPEAKER) self else port.portName.takeIf { it.isNotBlank() && it != self }.orEmpty()
                        AudioOutput(
                            id = "ios:${port.portType}:${port.portName}",
                            name = name,
                            kind = kind,
                            isActive = true,
                        )
                    }.distinctBy { it.id }
                    .sortedBy { if (it.kind == AudioOutputKind.DEVICE_SPEAKER) 0 else 1 }
            } catch (t: Throwable) {
                Logger.w("IosMediaPlayer", "audio outputs: ${t.message}")
                emptyList()
            }
        if (next != outputs.value) {
            outputs.value = next
            Logger.i(
                "IosMediaPlayer",
                "audio outputs: " + next.joinToString { "${it.name.ifEmpty { it.kind.name }}(${it.kind})" }.ifEmpty { "none" },
            )
        }
    }

    // Mirrors Android's mapping: call-only ports (receiver, telephony) are left out.
    private fun outputKind(portType: String): AudioOutputKind? =
        when (portType) {
            AVAudioSessionPortBuiltInSpeaker -> AudioOutputKind.DEVICE_SPEAKER
            AVAudioSessionPortHeadphones, AVAudioSessionPortHeadsetMic, AVAudioSessionPortLineOut -> AudioOutputKind.WIRED
            AVAudioSessionPortBluetoothA2DP, AVAudioSessionPortBluetoothHFP, AVAudioSessionPortBluetoothLE -> AudioOutputKind.BLUETOOTH
            AVAudioSessionPortUSBAudio -> AudioOutputKind.USB
            AVAudioSessionPortHDMI -> AudioOutputKind.HDMI
            AVAudioSessionPortAirPlay, AVAudioSessionPortCarAudio -> AudioOutputKind.OTHER
            else -> null
        }

    /**
     * iOS hands wired, Bluetooth, USB and AirPlay routing to the system; the one route the app owns
     * is its own session, so picking the built-in speaker just makes sure the playback session is
     * active (and taking over from Device Link/Cast is done by the sheet before this call).
     */
    override fun selectAudioOutput(id: String?) {
        refreshAudioOutputs()
        val picked = id?.let { wanted -> outputs.value.firstOrNull { it.id == wanted } }
        Logger.i("IosMediaPlayer", "select audio output: ${picked?.let { "${it.name.ifEmpty { it.kind.name }} (${it.kind})" } ?: (id ?: "system")}")
        if (picked?.kind == AudioOutputKind.DEVICE_SPEAKER) configureAudioSession()
    }

    private fun configureAudioSession() {
        try {
            val session = AVAudioSession.sharedInstance()
            session.setCategory(AVAudioSessionCategoryPlayback, error = null)
            session.setActive(true, error = null)
        } catch (t: Throwable) {
            Logger.w("IosMediaPlayer", "audio session: ${t.message}")
        }
    }

    private fun seekAvPlayer(
        targetMs: Long,
        onDone: () -> Unit = {},
    ) {
        val time = CMTimeMakeWithSeconds(targetMs / 1000.0, 600)
        val zero = CMTimeMakeWithSeconds(0.0, 600)
        avPlayer.seekToTime(time, toleranceBefore = zero, toleranceAfter = zero) { _ -> onDone() }
    }

    private fun handleItemEnded() {
        val item = items.getOrNull(currentIndex) ?: return
        Logger.i("IosMediaPlayer", "item ended: ${item.mediaId}, repeatMode=$repeatMode, shuffle=$shuffleModeEnabled")
        if (repeatMode == PlayerConstants.REPEAT_MODE_ONE) {
            seekTo(0L)
            playWhenReady = true
            startPlaybackIfWanted()
            return
        }
        val next = nextIndexForAuto()
        if (next != null) {
            currentIndex = next
            loadCurrentItem(0L, PlayerConstants.MEDIA_ITEM_TRANSITION_REASON_AUTO)
            return
        }
        Logger.i("IosMediaPlayer", "queue ended")
        playWhenReady = false
        avPlayer.pause()
        setPlaying(false)
        setState(PlayerConstants.STATE_ENDED)
    }

    private fun nextIndexForAuto(): Int? {
        if (items.isEmpty()) return null
        if (shuffleModeEnabled && items.size > 1) {
            repeat(8) {
                val candidate = Random.nextInt(items.size)
                if (candidate != currentIndex) return candidate
            }
            return (currentIndex + 1) % items.size
        }
        if (currentIndex + 1 < items.size) return currentIndex + 1
        if (repeatMode == PlayerConstants.REPEAT_MODE_ALL) return 0
        return null
    }

    private fun skipTo(index: Int) {
        if (index !in items.indices) {
            if (index >= items.size) {
                Logger.i("IosMediaPlayer", "no next item (index=$index size=${items.size})")
                playWhenReady = false
                avPlayer.pause()
                setPlaying(false)
                setState(PlayerConstants.STATE_ENDED)
            }
            return
        }
        currentIndex = index
        loadCurrentItem(0L, PlayerConstants.MEDIA_ITEM_TRANSITION_REASON_AUTO)
    }

    private fun fail(
        item: GenericMediaItem,
        message: String,
    ) {
        Logger.e("IosMediaPlayer", "playback error for ${item.mediaId}: $message")
        loadingMediaId = null
        playWhenReady = false
        avPlayer.pause()
        setPlaying(false)
        setState(PlayerConstants.STATE_IDLE)
        listeners.forEach { it.onPlayerError(PlayerError(-1, "IOS_PLAYBACK_ERROR", message)) }
    }

    private fun detachObservers() {
        val center = NSNotificationCenter.defaultCenter
        endObserver?.let { center.removeObserver(it) }
        endObserver = null
        failObserver?.let { center.removeObserver(it) }
        failObserver = null
    }

    private fun setState(newState: Int) {
        if (state == newState) return
        state = newState
        listeners.forEach { it.onPlaybackStateChanged(newState) }
    }

    private fun setPlaying(value: Boolean) {
        if (playing == value) return
        playing = value
        listeners.forEach { it.onIsPlayingChanged(value) }
    }

    private fun notifyTimeline(reason: String) {
        listeners.forEach { it.onTimelineChanged(items.toList(), reason) }
    }

    /** Keeps the transport on the row at [currentIndex] after the queue list itself was edited. */
    private fun syncTransportToQueue(reason: String) {
        notifyTimeline(reason)
        val current = items.getOrNull(currentIndex)
        if (current == null) {
            if (items.isEmpty()) stop()
            return
        }
        if (loadedMediaId == current.mediaId || loadingMediaId == current.mediaId) return
        loadCurrentItem(0L, PlayerConstants.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
    }

    override fun setMediaItem(mediaItem: GenericMediaItem) {
        items.clear()
        items.add(mediaItem)
        currentIndex = 0
        if (playWhenReady) {
            loadCurrentItem(0L, PlayerConstants.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
        } else {
            notifyTimeline("setMediaItem")
        }
    }

    override fun addMediaItem(mediaItem: GenericMediaItem) {
        items.add(mediaItem)
        notifyTimeline("addMediaItem")
    }

    override fun addMediaItem(
        index: Int,
        mediaItem: GenericMediaItem,
    ) {
        items.add(index.coerceIn(0, items.size), mediaItem)
        notifyTimeline("addMediaItem")
    }

    override fun removeMediaItem(index: Int) {
        if (index !in items.indices) return
        items.removeAt(index)
        if (index < currentIndex) currentIndex-- else if (index == currentIndex) currentIndex = currentIndex.coerceAtMost(items.lastIndex.coerceAtLeast(0))
        syncTransportToQueue("removeMediaItem")
    }

    override fun removeMediaItems(
        fromIndex: Int,
        toIndex: Int,
        onRemoved: (removedIds: List<String>) -> Unit,
    ) {
        if (fromIndex !in items.indices || toIndex <= fromIndex) {
            onRemoved(emptyList())
            return
        }
        val end = toIndex.coerceAtMost(items.size)
        val removed = items.subList(fromIndex, end).map { it.mediaId }
        items.subList(fromIndex, end).clear()
        if (currentIndex >= end) currentIndex -= removed.size
        currentIndex = currentIndex.coerceIn(0, items.lastIndex.coerceAtLeast(0))
        syncTransportToQueue("removeMediaItems")
        onRemoved(removed)
    }

    override fun moveMediaItem(
        fromIndex: Int,
        toIndex: Int,
    ) {
        if (fromIndex !in items.indices || toIndex !in items.indices || fromIndex == toIndex) return
        val item = items.removeAt(fromIndex)
        items.add(toIndex, item)
        if (currentIndex == fromIndex) currentIndex = toIndex
        syncTransportToQueue("moveMediaItem")
    }

    override fun clearMediaItems() {
        items.clear()
        currentIndex = 0
        syncTransportToQueue("clearMediaItems")
    }

    override fun replaceMediaItem(
        index: Int,
        mediaItem: GenericMediaItem,
    ) {
        if (index !in items.indices) return
        items[index] = mediaItem
        syncTransportToQueue("replaceMediaItem")
    }

    override fun getMediaItemAt(index: Int): GenericMediaItem? = items.getOrNull(index)

    override fun getCurrentMediaTimeLine(): List<GenericMediaItem> = items.toList()

    override fun getUnshuffledIndex(shuffledIndex: Int): Int = shuffledIndex

    override val isPlaying: Boolean get() = playing

    override val currentPosition: Long
        get() {
            if (avPlayer.currentItem == null) return pendingSeekMs
            val secs = CMTimeGetSeconds(avPlayer.currentTime())
            return if (secs.isFinite() && secs >= 0.0) (secs * 1000.0).toLong() else 0L
        }

    override val duration: Long
        get() {
            val item = avPlayer.currentItem ?: return 0L
            val secs = CMTimeGetSeconds(item.duration)
            return if (secs.isFinite() && secs > 0.0) (secs * 1000.0).toLong() else 0L
        }

    override val bufferedPosition: Long get() = 0L

    override val bufferedPercentage: Int get() = 0

    override val currentMediaItem: GenericMediaItem? get() = items.getOrNull(currentIndex)

    override val currentMediaItemIndex: Int get() = currentIndex

    override val mediaItemCount: Int get() = items.size

    override val contentPosition: Long get() = currentPosition

    override val playbackState: Int get() = state

    override fun hasNextMediaItem(): Boolean = currentIndex + 1 < items.size

    override fun hasPreviousMediaItem(): Boolean = currentIndex > 0

    override var shuffleModeEnabled: Boolean = false

    override var repeatMode: Int = 0

    override var playbackParameters: GenericPlaybackParameters = GenericPlaybackParameters.DEFAULT

    override val audioSessionId: Int = 0

    override var volume: Float = 1f
        set(value) {
            field = value.coerceIn(0f, 1f)
            avPlayer.volume = field
        }

    override var sleepFadeFactor: Float = 1f

    override var crossfadeSuppressed: Boolean = false

    override var albumTrackIds: Set<String> = emptySet()

    override var skipSilenceEnabled: Boolean = false

    override val audioOutputs: StateFlow<List<AudioOutput>> get() = outputs

    override fun addListener(listener: MediaPlayerListener) {
        if (listener !in listeners) listeners.add(listener)
    }

    override fun removeListener(listener: MediaPlayerListener) {
        listeners.remove(listener)
    }

    override fun release() {
        playWhenReady = false
        generation++
        loadJob?.cancel()
        loadJob = null
        routeObserver?.let { NSNotificationCenter.defaultCenter.removeObserver(it) }
        routeObserver = null
        detachObservers()
        avPlayer.pause()
        avPlayer.replaceCurrentItemWithPlayerItem(null)
        items.clear()
        listeners.clear()
        scope.cancel()
    }

    private companion object {
        const val SEEK_STEP_MS = 10_000L
        const val RESTART_THRESHOLD_MS = 3_000L
    }
}
