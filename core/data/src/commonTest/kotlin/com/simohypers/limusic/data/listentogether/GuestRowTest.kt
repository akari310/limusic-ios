package com.simohypers.limusic.data.listentogether

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Desktop's `a_guest_row_is_counted_as_the_guest_sees_it`. */
class GuestRowTest {
    // The guest was sent b (playing), c, d: the row that can't cross the wire is not counted.
    private val q = listOf("aaaaaaaaaaa", "bbbbbbbbbbb", "LOCAL:/x.mp3", "ccccccccccc", "ddddddddddd")

    @Test
    fun aGuestRowIsCountedAsTheGuestSeesIt() {
        assertEquals(1, guestRow(q, 1, 0, "bbbbbbbbbbb"))
        assertEquals(3, guestRow(q, 1, 1, "ccccccccccc"))
        assertEquals(4, guestRow(q, 1, 2, null))
        assertNull(guestRow(q, 1, 3, null))
        // A Remove that crossed a reorder: the id wins over the place.
        assertEquals(4, guestRow(q, 1, 1, "ddddddddddd"))
        // Gone from the queue, or only in the history: nothing.
        assertNull(guestRow(q, 1, 1, "zzzzzzzzzzz"))
        assertNull(guestRow(q, 1, 1, "aaaaaaaaaaa"))
    }
}
