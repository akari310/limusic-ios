package com.simohypers.limusic.common

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AudioFilesTest {
    @Test
    fun artistDashTitle() = assertEquals("Daft Punk - One More Time.opus", AudioFiles.name("a", "Daft Punk", "One More Time", "opus", emptyMap()))

    @Test
    fun badCharactersSwapped() = assertEquals("AC_DC - Who_ Me_.m4a", AudioFiles.name("a", "AC/DC", "Who? Me?", "m4a", emptyMap()))

    @Test
    fun clashGetsTheVideoId() {
        val saved = mapOf("a" to "X - Y.opus")
        assertEquals("X - Y [b].opus", AudioFiles.name("b", "X", "Y", "opus", saved))
        // Its own earlier file is no clash.
        assertEquals("X - Y.opus", AudioFiles.name("a", "X", "Y", "opus", saved))
    }

    @Test
    fun noArtist() = assertEquals("Y.opus", AudioFiles.name("a", "", "Y", "opus", emptyMap()))

    @Test
    fun longNamesFit() = assertTrue(AudioFiles.name("a", "歌".repeat(200), "t", "opus", emptyMap()).encodeToByteArray().size <= 210)
}
