package com.simohypers.limusic.domain.data.model.lyrics

import kotlin.test.Test
import kotlin.test.assertEquals

class LyricsSourceTest {
    private fun ids(setting: String?) = LyricsSource.encode(LyricsSource.order(setting))

    @Test
    fun orderDropsUnknownIdsAndAddsTheRest() {
        assertEquals("limusic,unison,lyricsplus,lrcred,lrclib,youtube,netease,qq,kugou", ids(null))
        // SimpMusic's and Boidu's ids, from an order saved before they went, are dropped like any unknown one.
        // Limusic, not named yet, goes first; the rest that aren't named go last.
        assertEquals("limusic,lrclib,-unison,lyricsplus,lrcred,youtube,netease,qq,kugou", ids("lrclib, -unison,boidu,simpmusic,lrclib"))
        // Named, it stays where the user put it, on or off.
        assertEquals("lrclib,limusic,unison,lyricsplus,lrcred,youtube,netease,qq,kugou", ids("lrclib,limusic,unison"))
        assertEquals("unison,-limusic,lyricsplus,lrcred,lrclib,youtube,netease,qq,kugou", ids("unison,-limusic"))
    }

    @Test
    fun everySourceOffStaysOffWhenAReleaseAddsOne() {
        assertEquals(
            "-limusic,-unison,-lyricsplus,-lrclib,-youtube,-netease,-qq,-kugou,-lrcred",
            ids("-unison,-boidu,-lyricsplus,-lrclib,-youtube,-simpmusic,-netease,-qq,-kugou"),
        )
    }

    @Test
    fun boiduKeepsItsNameForLyricsMirroredFromIt() {
        assertEquals("Boidu", LyricsSource.nameOf("boidu"))
        assertEquals("Lrc.Red", LyricsSource.nameOf("lrcred"))
        assertEquals(null, LyricsSource.nameOf("community"))
    }
}
