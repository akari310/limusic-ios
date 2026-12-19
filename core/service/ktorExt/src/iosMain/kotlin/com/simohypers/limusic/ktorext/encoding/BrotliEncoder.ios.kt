package com.simohypers.limusic.ktorext.encoding

import io.ktor.util.ContentEncoder
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.ByteWriteChannel
import kotlin.coroutines.CoroutineContext

/** No native Brotli decoder is wired on iOS; [isBrotliSupported] keeps it out of Accept-Encoding. */
private object UnsupportedBrotliEncoder : ContentEncoder {
    override val name: String = "br"

    override fun decode(
        source: ByteReadChannel,
        coroutineContext: CoroutineContext,
    ): ByteReadChannel = throw UnsupportedOperationException("Brotli decoding is not wired on iOS.")

    override fun encode(
        source: ByteReadChannel,
        coroutineContext: CoroutineContext,
    ): ByteReadChannel = throw UnsupportedOperationException("Brotli encoding is not wired on iOS.")

    override fun encode(
        source: ByteWriteChannel,
        coroutineContext: CoroutineContext,
    ): ByteWriteChannel = throw UnsupportedOperationException("Brotli encoding is not wired on iOS.")
}

actual fun createBrotliEncoder(): ContentEncoder = UnsupportedBrotliEncoder

actual val isBrotliSupported: Boolean = false
