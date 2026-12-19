package com.simohypers.limusic.domain.data.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * The videos whose audio plays from HLS segments in this run of the app (#802): every file URL of
 * theirs was cut off before its end, and the stream repository found the HLS audio whole instead.
 * The players read it to build an HLS source and to keep the track out of a gapless join.
 *
 * In memory on purpose, like [LiveStreamRegistry]: the next resolve learns it again, and a network
 * that stops cutting files off clears it.
 */
object HlsAudioFallbacks {
    private val videoIds = MutableStateFlow<Set<String>>(emptySet())

    fun isActive(videoId: String): Boolean = videoId in videoIds.value

    /** Called with every resolved player response. */
    fun record(
        videoId: String,
        active: Boolean,
    ) = videoIds.update { if (active) it + videoId else it - videoId }
}
