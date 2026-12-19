package com.simohypers.limusic.data.mediaservice

import com.simohypers.limusic.domain.data.player.AudioOutput
import com.simohypers.limusic.domain.data.player.GenericMediaItem
import com.simohypers.limusic.domain.data.player.GenericPlaybackParameters
import com.simohypers.limusic.domain.data.player.PlayerConstants
import com.simohypers.limusic.domain.mediaservice.player.MediaPlayerInterface
import com.simohypers.limusic.domain.mediaservice.player.MediaPlayerListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * In-process iOS player state. The queue, indices and listener contract live here; the AVPlayer
 * transport (URL loading, time observer, audio session) attaches to it next.
 */
internal class IosMediaPlayer : MediaPlayerInterface {
    private val items = mutableListOf<GenericMediaItem>()
    private val listeners = mutableListOf<MediaPlayerListener>()
    private var currentIndex = 0
    private var playing = false
    private var positionMs = 0L
    private var durationMs = 0L
    private var bufferedMs = 0L
    private var state = PlayerConstants.STATE_IDLE
    private val outputs = MutableStateFlow<List<AudioOutput>>(emptyList())

    override var playWhenReady: Boolean = false

    override fun play() {
        if (items.isEmpty()) return
        playing = true
        playWhenReady = true
        setState(PlayerConstants.STATE_READY)
        listeners.forEach { it.onIsPlayingChanged(true) }
    }

    override fun pause() {
        playing = false
        playWhenReady = false
        listeners.forEach { it.onIsPlayingChanged(false) }
    }

    override fun stop() {
        playing = false
        playWhenReady = false
        positionMs = 0L
        setState(PlayerConstants.STATE_IDLE)
        listeners.forEach { it.onIsPlayingChanged(false) }
    }

    override fun seekTo(positionMs: Long) {
        this.positionMs = positionMs.coerceAtLeast(0L)
        listeners.forEach { it.onSeeked(this.positionMs) }
    }

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
        if (mediaItemIndex !in items.indices) return
        if (mediaItemIndex != currentIndex) {
            currentIndex = mediaItemIndex
            listeners.forEach { it.onMediaItemTransition(items.getOrNull(currentIndex), PlayerConstants.MEDIA_ITEM_TRANSITION_REASON_SEEK) }
        }
        seekTo(positionMs)
    }

    override fun seekBack() = seekTo((positionMs - SEEK_STEP_MS).coerceAtLeast(0L))

    override fun seekForward() = seekTo(positionMs + SEEK_STEP_MS)

    override fun seekToNext() = skipTo(currentIndex + 1)

    override fun seekToPrevious() {
        if (positionMs > RESTART_THRESHOLD_MS) seekTo(0L) else skipTo(currentIndex - 1)
    }

    override fun seekToPreviousMediaItem() = skipTo(currentIndex - 1)

    private fun skipTo(index: Int) {
        if (index !in items.indices) {
            if (index >= items.size) {
                playing = false
                setState(PlayerConstants.STATE_ENDED)
                listeners.forEach { it.onIsPlayingChanged(false) }
            }
            return
        }
        currentIndex = index
        positionMs = 0L
        listeners.forEach { it.onMediaItemTransition(items[currentIndex], PlayerConstants.MEDIA_ITEM_TRANSITION_REASON_AUTO) }
        listeners.forEach { it.onSeeked(0L) }
    }

    override fun prepare() {
        if (items.isNotEmpty()) setState(PlayerConstants.STATE_READY)
    }

    private fun setState(newState: Int) {
        if (state == newState) return
        state = newState
        listeners.forEach { it.onPlaybackStateChanged(newState) }
    }

    private fun notifyTimeline(reason: String) {
        listeners.forEach { it.onTimelineChanged(items.toList(), reason) }
    }

    override fun setMediaItem(mediaItem: GenericMediaItem) {
        items.clear()
        items.add(mediaItem)
        currentIndex = 0
        positionMs = 0L
        notifyTimeline("setMediaItem")
    }

    override fun addMediaItem(mediaItem: GenericMediaItem) {
        items.add(mediaItem)
        notifyTimeline("addMediaItem")
    }

    override fun addMediaItem(index: Int, mediaItem: GenericMediaItem) {
        items.add(index.coerceIn(0, items.size), mediaItem)
        notifyTimeline("addMediaItem")
    }

    override fun removeMediaItem(index: Int) {
        if (index !in items.indices) return
        items.removeAt(index)
        if (index < currentIndex) currentIndex-- else if (index == currentIndex) currentIndex = currentIndex.coerceAtMost(items.lastIndex.coerceAtLeast(0))
        notifyTimeline("removeMediaItem")
    }

    override fun removeMediaItems(fromIndex: Int, toIndex: Int, onRemoved: (removedIds: List<String>) -> Unit) {
        if (fromIndex !in items.indices || toIndex <= fromIndex) {
            onRemoved(emptyList())
            return
        }
        val end = toIndex.coerceAtMost(items.size)
        val removed = items.subList(fromIndex, end).map { it.mediaId }
        items.subList(fromIndex, end).clear()
        if (currentIndex >= end) currentIndex -= removed.size
        currentIndex = currentIndex.coerceIn(0, items.lastIndex.coerceAtLeast(0))
        notifyTimeline("removeMediaItems")
        onRemoved(removed)
    }

    override fun moveMediaItem(fromIndex: Int, toIndex: Int) {
        if (fromIndex !in items.indices || toIndex !in items.indices || fromIndex == toIndex) return
        val item = items.removeAt(fromIndex)
        items.add(toIndex, item)
        if (currentIndex == fromIndex) currentIndex = toIndex
        notifyTimeline("moveMediaItem")
    }

    override fun clearMediaItems() {
        items.clear()
        currentIndex = 0
        positionMs = 0L
        notifyTimeline("clearMediaItems")
    }

    override fun replaceMediaItem(index: Int, mediaItem: GenericMediaItem) {
        if (index !in items.indices) return
        items[index] = mediaItem
        notifyTimeline("replaceMediaItem")
    }

    override fun getMediaItemAt(index: Int): GenericMediaItem? = items.getOrNull(index)

    override fun getCurrentMediaTimeLine(): List<GenericMediaItem> = items.toList()

    override fun getUnshuffledIndex(shuffledIndex: Int): Int = shuffledIndex

    override val isPlaying: Boolean get() = playing
    override val currentPosition: Long get() = positionMs
    override val duration: Long get() = durationMs
    override val bufferedPosition: Long get() = bufferedMs
    override val bufferedPercentage: Int
        get() = if (durationMs > 0L) ((bufferedMs * 100L) / durationMs).toInt().coerceIn(0, 100) else 0
    override val currentMediaItem: GenericMediaItem? get() = items.getOrNull(currentIndex)
    override val currentMediaItemIndex: Int get() = currentIndex
    override val mediaItemCount: Int get() = items.size
    override val contentPosition: Long get() = positionMs
    override val playbackState: Int get() = state

    override fun hasNextMediaItem(): Boolean = currentIndex + 1 < items.size

    override fun hasPreviousMediaItem(): Boolean = currentIndex > 0

    override var shuffleModeEnabled: Boolean = false
    override var repeatMode: Int = 0
    override var playbackParameters: GenericPlaybackParameters = GenericPlaybackParameters.DEFAULT
    override val audioSessionId: Int = 0
    override var volume: Float = 1f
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
        pause()
        items.clear()
        listeners.clear()
    }

    private companion object {
        const val SEEK_STEP_MS = 10_000L
        const val RESTART_THRESHOLD_MS = 3_000L
    }
}
