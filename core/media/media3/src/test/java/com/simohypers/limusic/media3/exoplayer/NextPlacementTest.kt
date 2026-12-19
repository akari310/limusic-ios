package com.simohypers.limusic.media3.exoplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NextPlacementTest {
    /** The adapter's inputs, with the same placement rule and a count of re-placements. */
    private class Adapter(
        var crossfade: Boolean = false,
        var suppressed: Boolean = false,
        var skip: Boolean = false,
        var inAlbum: Boolean = false,
        var eligible: Boolean = true,
    ) {
        var placedAgain = 0
        val joins = { joinsGaplessly(crossfade, skip && inAlbum, suppressed, eligible) }

        fun writeCrossfade(value: Boolean) = placeAgainOnChange(joins, { crossfade = value }) { placedAgain++ }

        fun writeSuppressed(value: Boolean) = placeAgainOnChange(joins, { suppressed = value }) { placedAgain++ }

        fun writeSkip(value: Boolean) = placeAgainOnChange(joins, { skip = value }) { placedAgain++ }
    }

    @Test
    fun turningCrossfadeOnMidSongPlacesTheNextTrackAgainOnItsOwnPlayer() {
        val a = Adapter(crossfade = false)
        assertTrue(a.joins())
        a.writeCrossfade(true)
        assertEquals(1, a.placedAgain)
        assertFalse(a.joins())
    }

    @Test
    fun turningCrossfadeOffMidSongPlacesTheNextTrackAgainOnThePlayingPlayer() {
        val a = Adapter(crossfade = true)
        assertFalse(a.joins())
        a.writeCrossfade(false)
        assertEquals(1, a.placedAgain)
        assertTrue(a.joins())
    }

    @Test
    fun joiningAndLeavingARoomWithCrossfadeOffPlacesTheNextTrackAgainEachTime() {
        val a = Adapter(crossfade = false)
        a.writeSuppressed(true)
        assertEquals(1, a.placedAgain)
        assertFalse(a.joins())
        a.writeSuppressed(false)
        assertEquals(2, a.placedAgain)
        assertTrue(a.joins())
    }

    @Test
    fun joiningAndLeavingARoomWithCrossfadeOnKeepsThePlacement() {
        val a = Adapter(crossfade = true)
        a.writeSuppressed(true)
        a.writeSuppressed(false)
        assertEquals(0, a.placedAgain)
    }

    @Test
    fun togglingCrossfadeInARoomKeepsThePlacement() {
        val a = Adapter(crossfade = false, suppressed = true)
        a.writeCrossfade(true)
        a.writeCrossfade(false)
        assertEquals(0, a.placedAgain)
    }

    @Test
    fun theSameValueWrittenAgainKeepsThePlacement() {
        val a = Adapter(crossfade = true)
        a.writeCrossfade(true)
        a.writeSuppressed(false)
        a.writeSkip(false)
        val b = Adapter(crossfade = false)
        b.writeCrossfade(false)
        assertEquals(0, a.placedAgain)
        assertEquals(0, b.placedAgain)
    }

    @Test
    fun aTrackThatCannotJoinKeepsThePlacementForEveryFlip() {
        val a = Adapter(eligible = false, inAlbum = true)
        a.writeCrossfade(true)
        a.writeCrossfade(false)
        a.writeSuppressed(true)
        a.writeSuppressed(false)
        a.writeCrossfade(true)
        a.writeSkip(true)
        a.writeSkip(false)
        assertEquals(0, a.placedAgain)
        assertFalse(a.joins())
    }

    @Test
    fun insideAContinuousAlbumOnlyTheAlbumSettingMovesTheNextTrack() {
        val a = Adapter(crossfade = false, skip = true, inAlbum = true)
        a.writeCrossfade(true)
        assertEquals(0, a.placedAgain)
        assertTrue(a.joins())
        a.writeSkip(false)
        assertEquals(1, a.placedAgain)
        assertFalse(a.joins())
        a.writeSkip(true)
        assertEquals(2, a.placedAgain)
        assertTrue(a.joins())
    }
}
