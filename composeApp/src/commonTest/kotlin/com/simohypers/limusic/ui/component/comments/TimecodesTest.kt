package com.simohypers.limusic.ui.component.comments

import kotlin.test.Test
import kotlin.test.assertEquals

/** Desktop's timecode.check.ts cases for splitTimecodes. */
class TimecodesTest {
    private fun links(
        text: String,
        max: Int = 0,
    ) = splitTimecodes(text, max).mapNotNull { s -> s.secs?.let { s.text to it } }

    @Test
    fun timecodesStandingAloneBecomeLinks() {
        assertEquals(listOf("1:23" to 83, "1:02:03" to 3723), links("the drop at 1:23 and again at 1:02:03!"))
        assertEquals(listOf("0:05" to 5), links("(0:05)"))
        assertEquals(listOf("2:10" to 130, "3:45" to 225), links("2:10\n3:45"))
    }

    @Test
    fun whatCannotBeATimeStaysText() {
        for (text in listOf("12:30pm", "v1:23abc", "1.5:30", "10:20:30:40", "1:75", "1:2:03", "ratio 16:9", "a:12")) {
            assertEquals(emptyList(), links(text), text)
        }
    }

    @Test
    fun pastTheEndOfTheTrackIsText() {
        assertEquals(emptyList(), links("lunch at 12:30", max = 180))
        assertEquals(listOf("2:59" to 179), links("2:59", max = 180))
    }

    @Test
    fun theSpansJoinBackToTheText() {
        val text = "at 1:23, then 2:34. 99:99 is not"
        assertEquals(text, splitTimecodes(text).joinToString("") { it.text })
        assertEquals(listOf(null, 83, null, 154, null), splitTimecodes(text).map { it.secs })
    }
}
