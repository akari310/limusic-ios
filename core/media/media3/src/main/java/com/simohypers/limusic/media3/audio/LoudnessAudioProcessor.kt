package com.simohypers.limusic.media3.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Most a quiet song is lifted. Desktop lifts at most 3 dB toward its louder -7 LUFS target. */
const val MAX_LOUDNESS_BOOST_DB = 6f

/**
 * Volume stabilization's gain for a song with YouTube's `loudnessDb`, as a linear factor: the song
 * is moved to YouTube's -14 LUFS reference, turned down when louder, lifted by at most
 * [MAX_LOUDNESS_BOOST_DB] when quieter. No value, or one outside ±20 dB, leaves the song as it is.
 */
fun loudnessGain(loudnessDb: Float?): Float {
    if (loudnessDb == null || loudnessDb !in -20f..20f) return 1f
    return 10f.pow(minOf(-loudnessDb, MAX_LOUDNESS_BOOST_DB) / 20f)
}

/**
 * Media3 [AudioProcessor] for Volume stabilization, one per player, so in a crossfade each song
 * keeps its own gain, the way each desktop deck carries its own `volume` filter. Android's
 * LoudnessEnhancer sat on the audio session every player shares, so the incoming song's gain hit
 * the outgoing one, and rebuilding it per song played a moment unstabilized (#79, #95).
 *
 * [gain] is linear and read fresh on every buffer, so the setting and a late loudness value apply
 * mid-song. Above 1 a peak limiter keeps the lifted samples off full scale, as desktop's
 * `alimiter` does: instant attack, so no sample clips, and a short release back to no reduction.
 * PCM 16-bit only, like the other processors in the chain.
 */
@UnstableApi
class LoudnessAudioProcessor(
    private val gain: () -> Float,
) : BaseAudioProcessor() {
    /** Reduction the limiter holds, 1 = none. */
    private var reduction = 1f

    /** Per-frame step of the release back toward 1. */
    private var release = 0f

    private var channelCount = 0

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        channelCount = inputAudioFormat.channelCount
        release = 1f - exp(-1f / (RELEASE_S * inputAudioFormat.sampleRate))
        return inputAudioFormat
    }

    // isActive() is not overridden, as in EqualizerAudioProcessor: active for PCM 16-bit, and a gain
    // of 1 takes the bulk-copy path, since activity is only reconsidered on configure.

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val output = replaceOutputBuffer(remaining)
        val g = gain()

        if (g == 1f) {
            output.put(inputBuffer)
            output.flip()
            return
        }

        inputBuffer.order(ByteOrder.nativeOrder())
        val frameBytes = 2 * channelCount
        while (inputBuffer.remaining() >= frameBytes) {
            var frameGain = g
            if (g > 1f) {
                // One reduction for the whole frame, from its loudest channel: a peak on one side turns
                // both down, so the stereo image doesn't shift.
                val start = inputBuffer.position()
                var peak = 0f
                for (c in 0 until channelCount) peak = max(peak, abs(inputBuffer.getShort(start + 2 * c) * g))
                reduction = min(if (peak > PCM16_MAX) PCM16_MAX / peak else 1f, reduction + (1f - reduction) * release)
                frameGain = g * reduction
            }
            repeat(channelCount) {
                output.putShort((inputBuffer.short * frameGain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
            }
        }
        // Media3 hands over whole frames; this only honours the contract to consume it all.
        while (inputBuffer.hasRemaining()) {
            output.put(inputBuffer.get())
        }

        output.flip()
    }

    override fun onFlush() {
        reduction = 1f
    }

    override fun onReset() {
        reduction = 1f
        release = 0f
        channelCount = 0
    }

    private companion object {
        const val PCM16_MAX = 32767f
        const val RELEASE_S = 0.1f
    }
}
