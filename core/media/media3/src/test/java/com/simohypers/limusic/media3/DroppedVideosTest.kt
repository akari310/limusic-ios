package com.simohypers.limusic.media3

import com.simohypers.limusic.common.Connectivity
import com.simohypers.limusic.media3.service.mediasourcefactory.DroppedVideos
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DroppedVideosTest {
    @Test
    fun aDroppedVideoComesBackOnlyOnANewWorkingNetwork() {
        Connectivity.update(1L, validated = true)
        DroppedVideos.drop("a")
        assertTrue("a" in DroppedVideos)
        assertFalse("b" in DroppedVideos)

        // The same network losing and regaining its check is a new chance; so is another network.
        Connectivity.update(1L, validated = false)
        assertTrue("a" in DroppedVideos)
        Connectivity.update(1L, validated = true)
        assertFalse("a" in DroppedVideos)

        DroppedVideos.drop("a")
        Connectivity.update(2L, validated = false)
        assertFalse("a" in DroppedVideos)
    }
}
