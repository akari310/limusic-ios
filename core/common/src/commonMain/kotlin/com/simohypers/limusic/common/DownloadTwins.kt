package com.simohypers.limusic.common

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Songs downloaded as another YouTube release of the same recording (single, album, deluxe):
 * video id to the downloaded song whose copy it plays. A twin has no download of its own; it is
 * marked downloaded while its copy is. Filled at launch (DownloadFolder.load), before anything reads it.
 */
object DownloadTwins {
    val map = MutableStateFlow<Map<String, String>>(emptyMap())

    /** The id whose copy plays for [id]: its twin's, or its own. */
    fun saved(id: String): String = map.value[id] ?: id
}
