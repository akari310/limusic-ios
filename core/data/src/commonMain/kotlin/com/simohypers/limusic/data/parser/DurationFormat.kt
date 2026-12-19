package com.simohypers.limusic.data.parser

/** `02:05`-style duration label without java.lang.String.format. */
fun formatDurationLabel(totalSeconds: Int): String {
    val s = if (totalSeconds < 0) 0 else totalSeconds
    return "${(s / 60).toString().padStart(2, '0')}:${(s % 60).toString().padStart(2, '0')}"
}
