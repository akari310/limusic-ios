package com.simohypers.limusic.media3.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

class LoudnessAudioProcessorTest {
    private fun run(
        gain: Float,
        samples: ShortArray,
    ): ShortArray {
        val processor = LoudnessAudioProcessor { gain }
        processor.configure(AudioProcessor.AudioFormat(44_100, 2, C.ENCODING_PCM_16BIT))
        processor.flush()
        val input = ByteBuffer.allocateDirect(samples.size * 2).order(ByteOrder.nativeOrder())
        samples.forEach { input.putShort(it) }
        input.flip()
        processor.queueInput(input)
        val output = processor.output.order(ByteOrder.nativeOrder())
        return ShortArray(output.remaining() / 2) { output.short }
    }

    @Test
    fun gainFollowsLoudnessAndCapsTheLift() {
        assertEquals(1f, loudnessGain(null), 0f)
        assertEquals(1f, loudnessGain(25f), 0f)
        assertEquals(0.5012f, loudnessGain(6f), 0.001f)
        assertEquals(1.4125f, loudnessGain(-3f), 0.001f)
        assertEquals(1.9953f, loudnessGain(-12f), 0.001f)
    }

    @Test
    fun turnsDownAndPassesThrough() {
        assertEquals(listOf<Short>(5000, -5000), run(0.5f, shortArrayOf(10000, -10000)).toList())
        assertEquals(listOf<Short>(12345, -321), run(1f, shortArrayOf(12345, -321)).toList())
    }

    @Test
    fun liftNeverClipsAndLeavesQuietSamplesAlone() {
        assertEquals(listOf<Short>(2000, -2000), run(2f, shortArrayOf(1000, -1000)).toList())
        val loud = ShortArray(4_000) { (if (it % 2 == 0) 30_000 else -30_000).toShort() }
        val out = run(2f, loud)
        assertTrue(out.all { abs(it.toInt()) <= Short.MAX_VALUE })
        // Held near full scale rather than clipped flat at 60000 or squashed far below it.
        assertTrue(out.all { abs(it.toInt()) > 32_000 })
        // Both channels of a frame take the reduction its loudest one needs.
        val (left, right) = run(2f, shortArrayOf(10000, 30000))
        assertEquals(10922f, left.toFloat(), 2f)
        assertEquals(32767f, right.toFloat(), 2f)
    }
}
