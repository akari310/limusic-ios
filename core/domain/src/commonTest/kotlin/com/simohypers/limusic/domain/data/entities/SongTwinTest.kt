package com.simohypers.limusic.domain.data.entities

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SongTwinTest {
    private fun song(
        id: String,
        title: String = "Wake Me Up",
        artists: List<String> = listOf("The Weeknd", "Justice"),
        seconds: Int = 314,
        explicit: Boolean = false,
        type: String = "MUSIC_VIDEO_TYPE_ATV",
    ) = SongEntity(
        videoId = id,
        artistName = artists,
        duration = "",
        durationSeconds = seconds,
        isAvailable = true,
        isExplicit = explicit,
        likeStatus = "",
        title = title,
        videoType = type,
        category = null,
        resultType = null,
    )

    @Test
    fun anotherReleaseIsATwin() {
        assertTrue(song("a").isTwinOf(song("b", title = " wake me up ", artists = listOf("Justice", "the weeknd"), seconds = 316)))
    }

    @Test
    fun differentRecordingsAreNot() {
        val a = song("a")
        assertFalse(a.isTwinOf(song("a")))
        assertFalse(a.isTwinOf(song("b", seconds = 317)))
        assertFalse(a.isTwinOf(song("b", explicit = true)))
        assertFalse(a.isTwinOf(song("b", type = "MUSIC_VIDEO_TYPE_OMV")))
        assertFalse(a.isTwinOf(song("b", title = "Wake Me Up (Live)")))
        assertFalse(a.isTwinOf(song("b", artists = listOf("The Weeknd"))))
        assertFalse(song("a", artists = emptyList()).isTwinOf(song("b", artists = emptyList())))
        assertFalse(song("a", seconds = 0).isTwinOf(song("b", seconds = 0)))
    }
}
