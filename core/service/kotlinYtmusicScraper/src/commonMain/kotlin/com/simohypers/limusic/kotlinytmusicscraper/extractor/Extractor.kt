package com.simohypers.limusic.kotlinytmusicscraper.extractor

import com.simohypers.limusic.kotlinytmusicscraper.cipher.FaradayCipherEngine

expect class Extractor() {
    fun init()

    fun logIn(cookie: String?)

    /** Solves signature and `n` challenges on the device, for the stream chain in YouTube.player. */
    val cipher: FaradayCipherEngine

    /** BotGuard's tokens for WEB_REMIX, or null when they cannot be minted right now. */
    suspend fun webPoTokens(
        videoId: String,
        visitorData: String,
    ): WebPoTokens?

    /** googlevideo refused a stream carrying [webPoTokens]' pot. */
    fun webPoTokenRefused()

    /**
     * The HLS playlist of a video that is broadcasting live right now, or null when no extractor
     * produced one.
     */
    fun liveHlsUrl(videoId: String): String?
}
/** [session] goes in the `/player` body, [video] on the stream URL as `&pot=` (desktop Limusic's pair). */
data class WebPoTokens(
    val session: String,
    val video: String,
)
