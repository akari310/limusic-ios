package com.simohypers.limusic.ui.screen.player

import com.simohypers.limusic.domain.data.model.browse.album.Track
import com.simohypers.limusic.domain.mediaservice.queue.swappedVersion
import kotlin.test.Test
import kotlin.test.assertEquals

class ArtworkPagerLogicTest {
    private fun song(id: String) =
        Track(
            album = null,
            artists = null,
            duration = null,
            durationSeconds = null,
            isAvailable = true,
            isExplicit = false,
            likeStatus = null,
            thumbnails = null,
            title = id,
            videoId = id,
            videoType = null,
            category = null,
            feedbackTokens = null,
            resultType = null,
        )

    @Test
    fun theSwitchedRowKeepsItsPageWhileTheOtherVersionLoads() {
        val row = song("a").copy(counterpart = song("a-video"))
        val switched = listOf(song("x"), song("y"), row.swappedVersion()!!, song("z"))
        // The queue holds the video, the player still names the song: stay on page 2, not 0.
        assertEquals(2, deriveOrderIndex(switched, "a", playerOrderIndex = 2, previousOrderIndex = 2))
        assertEquals(2, deriveOrderIndex(switched, "a-video", playerOrderIndex = 2, previousOrderIndex = 2))
    }

    @Test
    fun aSwitchKeepsThePageAndAnotherTrackDoesNot() {
        val row = song("a").copy(counterpart = song("a-video").copy(title = "a"))
        val key = artworkPageKey("artwork", listOf(song("x"), row), 1)
        assertEquals(key, artworkPageKey("artwork", listOf(song("x"), row.swappedVersion()!!), 1))
        assertEquals(false, key == artworkPageKey("artwork", listOf(song("x"), song("b")), 1))
    }

    @Test
    fun holdsNeedsAnId() {
        assertEquals(false, song("a").holds(null))
        assertEquals(true, song("a").copy(counterpart = song("b")).holds("b"))
    }
}
