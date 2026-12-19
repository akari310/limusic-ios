package com.simohypers.limusic.listentogether

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Desktop's `a_host_runs_guest_controls_only_when_allowed`. */
class GuestControlTest {
    private val t0 = 1_000L

    @Test
    fun aHostRunsGuestControlsOnlyWhenAllowed() {
        val gate = GuestControlGate()
        assertFalse(gate.admit(isHost = true, allowGuests = false, RemoteAction.Pause, t0))
        assertTrue(gate.admit(isHost = true, allowGuests = true, RemoteAction.Pause, t0))
        assertTrue(gate.admit(isHost = true, allowGuests = true, RemoteAction.Seek(1000), t0))
        // Replacing the queue, clearing it and Autoplay stay the host's.
        assertFalse(gate.admit(isHost = true, allowGuests = true, RemoteAction.PlayTrack(TrackInfo(id = "dQw4w9WgXcQ")), t0))
        assertFalse(gate.admit(isHost = true, allowGuests = true, RemoteAction.ClearQueued, t0))
        assertFalse(gate.admit(isHost = true, allowGuests = true, RemoteAction.SetAutoplay(false), t0))
        assertTrue(gate.admit(isHost = true, allowGuests = true, RemoteAction.SetRepeat("one"), t0))
    }

    @Test
    fun aHeldNextIsOneTrackChangePerGap() {
        val gate = GuestControlGate()
        val soon = t0 + GuestControlGate.GUEST_SKIP_GAP_MS / 2
        assertTrue(gate.admit(true, true, RemoteAction.Next, t0))
        assertFalse(gate.admit(true, true, RemoteAction.Next, soon))
        assertFalse(gate.admit(true, true, RemoteAction.PlayIndex(2, "x"), soon))
        assertTrue(gate.admit(true, true, RemoteAction.Pause, soon))
        assertTrue(gate.admit(true, true, RemoteAction.Previous, t0 + GuestControlGate.GUEST_SKIP_GAP_MS))
    }

    @Test
    fun aGuestsOwnPreferenceIsNotTheirsToApply() {
        assertFalse(GuestControlGate().admit(isHost = false, allowGuests = true, RemoteAction.Pause, t0))
    }
}
