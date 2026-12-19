package com.simohypers.limusic.media3.exoplayer

/**
 * Whether the next track joins the playing one on the same player (gapless) instead of getting a
 * player of its own. Crossfade needs a second player unless the move stays inside an album kept
 * continuous; a Listen Together room keeps one player per track. [eligible] carries every other
 * condition (a track loaded and playing, no video, not live, no refused append).
 */
internal fun joinsGaplessly(
    crossfade: Boolean,
    insideAlbum: Boolean,
    suppressed: Boolean,
    eligible: Boolean,
): Boolean = eligible && (!crossfade || insideAlbum) && !suppressed

/**
 * Runs [write], then [placeAgain] only when [joins] answers differently than before it: the next
 * track was placed for the old answer. The same value written again, or a change that leaves the
 * placement as it was, does nothing.
 */
internal inline fun placeAgainOnChange(
    joins: () -> Boolean,
    write: () -> Unit,
    placeAgain: () -> Unit,
) {
    val before = joins()
    write()
    if (joins() != before) placeAgain()
}
