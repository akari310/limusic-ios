package com.simohypers.limusic.kotlinytmusicscraper

import com.simohypers.limusic.kotlinytmusicscraper.models.response.PlayerResponse

/**
 * The audio-only rendition of a recording's HLS master playlist, as (itag, media playlist URL)
 * (#802). VISIONOS lists two: 234, the AAC-LC of itag 140, and 233, HE-AAC at about a third of the
 * bytes, which [low] takes. Any audio rendition beats none, so an unknown group is the last pick
 * rather than a miss. Within a group the DEFAULT=YES one goes first, in case a master ever lists a
 * dub beside the original. Itag 0 for a group that is not a number.
 */
fun hlsAudioRendition(
    master: String,
    low: Boolean,
): Pair<Int, String>? {
    fun attr(
        line: String,
        key: String,
    ): String? {
        val at = line.indexOf("$key=\"").takeIf { it >= 0 } ?: return null
        return line.substring(at + key.length + 2).substringBefore('"')
    }
    val renditions =
        master
            .lineSequence()
            .filter { it.startsWith("#EXT-X-MEDIA:") && "TYPE=AUDIO" in it }
            .mapNotNull { line ->
                val uri = attr(line, "URI") ?: return@mapNotNull null
                Triple(attr(line, "GROUP-ID")?.toIntOrNull() ?: 0, uri, "DEFAULT=YES" in line)
            }.toList()
            // Stable, so the master's own order decides between equals.
            .sortedBy { !it.third }
    val wanted = if (low) listOf(233, 234) else listOf(234, 233)
    val pick = wanted.firstNotNullOfOrNull { itag -> renditions.find { it.first == itag } } ?: renditions.firstOrNull()
    return pick?.let { it.first to it.second }
}

/** The last segment of an HLS media playlist: the one request that tells a whole recording from a cut one. */
fun lastHlsSegment(media: String): String? =
    media
        .lineSequence()
        .map { it.trim() }
        .lastOrNull { it.isNotEmpty() && !it.startsWith("#") }

/**
 * A response [YouTube.player] answered with the HLS audio fallback (#802): no file formats, only
 * the audio rendition's media playlist in hlsManifestUrl. A live broadcast looks the same and is
 * told apart by its videoDetails.
 */
val PlayerResponse.isHlsAudioFallback: Boolean
    get() =
        videoDetails?.isLive != true &&
            streamingData?.hlsManifestUrl != null &&
            streamingData.adaptiveFormats.isEmpty() &&
            streamingData.formats.isNullOrEmpty()
