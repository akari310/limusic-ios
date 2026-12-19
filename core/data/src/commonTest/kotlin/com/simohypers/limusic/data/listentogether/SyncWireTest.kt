package com.simohypers.limusic.data.listentogether

import com.simohypers.limusic.domain.data.entities.ListenRow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SyncWireTest {
    @Test
    fun aPlayGoesOutAndComesBackAsTheSameRows() {
        val row =
            ListenRow(
                videoId = "dQw4w9WgXcQ",
                playedAt = 1_765_100_123,
                secs = 187,
                title = "Song",
                artistName = listOf("A", "B"),
                artistId = listOf("UCa", ""),
                albumName = "Album",
                albumId = "MPREb_x",
                durationSeconds = 213,
                thumbnails = "https://t",
                videoType = "MUSIC_VIDEO_TYPE_ATV",
            )
        val wire = row.toWire()
        assertEquals(
            """{"played_at":1765100123,"secs":187,"song":{"id":"dQw4w9WgXcQ","title":"Song","artists":[{"name":"A","id":"UCa"},{"name":"B"}],""" +
                """"album":{"name":"Album","id":"MPREb_x"},"duration_s":213,"thumbnail":"https://t","video":false}}""",
            wire.toString(),
        )
        val (listen, song) = wire.toPlay()!!
        assertEquals(Triple("dQw4w9WgXcQ", 1_765_100_123L, 187L), Triple(listen.videoId, listen.playedAt, listen.secs))
        assertEquals(listOf("UCa", ""), song.artistId)
        assertEquals("3:33", song.duration)
        assertEquals("MUSIC_VIDEO_TYPE_ATV", song.videoType)
    }

    @Test
    fun aDesktopLocalFileIsNotAPlay() {
        assertNull(Json.parseToJsonElement("""{"played_at":5,"secs":1,"song":{"id":"","title":"x"}}""").toPlay())
        assertNull(Json.parseToJsonElement("""{"played_at":5,"secs":1,"song":{"id":"LOCAL:/m/a.mp3","title":"x"}}""").toPlay())
    }

    @Test
    fun searchesMergeByLatestAndHonourClearsAndRemovals() {
        val phone =
            SearchState(
                items = listOf(SearchMark("Daft Punk", 300), SearchMark("abba", 100), SearchMark("old", 10)),
                clearedAt = 0,
            )
        val desktop =
            SearchState(
                items = listOf(SearchMark("daft  punk", 200), SearchMark("queen", 250)),
                removed = listOf(SearchMark("abba", 150)),
                clearedAt = 50,
            )
        val merged = phone.merge(desktop)
        // Case and spacing fold into one search, the latest typing wins; abba was removed after it
        // was searched; "old" predates the clear.
        assertEquals(listOf(SearchMark("Daft Punk", 300), SearchMark("queen", 250)), merged.items)
        assertEquals(listOf(SearchMark("abba", 150)), merged.removed)
        assertEquals(50, merged.clearedAt)
        // Merging again changes nothing, so the echo back to the sender writes nothing.
        assertEquals(merged, merged.merge(desktop))
        // Searching it again after the removal brings it back.
        assertEquals(SearchMark("ABBA", 400), merged.merge(SearchState(items = listOf(SearchMark("ABBA", 400)))).items.first())
    }

    @Test
    fun theLookGoesOutAndIsLaidOverWhatIsHere() {
        val phone = Json.parseToJsonElement("""{"theme":"BREEZE","accent":"E11D48","hue":null,"radius":12.0,"fontBody":"DM_SANS","fontFiles":["/f.ttf"]}""").jsonObject
        val wire = phone.toThemeWire(at = 9)
        assertEquals(JsonPrimitive("breeze"), wire["theme"])
        assertEquals(JsonPrimitive("#e11d48"), wire["accent"])
        assertEquals(JsonPrimitive("DM Sans"), wire["font_body"])
        val desktop = Json.parseToJsonElement("""{"kind":"sync_theme","at_ms":10,"theme":"tokyonight","accent":null,"hue":200,"radius_px":null,"font_body":"Comic Sans","font_heading":"Outfit"}""").jsonObject
        val applied: JsonObject = desktop.withTheme(phone)
        assertEquals(JsonPrimitive("TOKYO_NIGHT"), applied["theme"])
        assertEquals("null", applied["accent"].toString())
        assertEquals(JsonPrimitive(200f), applied["hue"])
        // An unknown font keeps the phone's; font files stay.
        assertEquals(JsonPrimitive("DM_SANS"), applied["fontBody"])
        assertEquals(JsonPrimitive("OUTFIT"), applied["fontHeading"])
        assertEquals(phone["fontFiles"], applied["fontFiles"])
    }
}
