package com.simohypers.limusic.ktorext.encoding

import io.ktor.client.plugins.compression.ContentEncodingConfig
import io.ktor.util.ContentEncoder

expect fun createBrotliEncoder(): ContentEncoder

/** iOS has no brotli codec wired; never advertise `br` there or servers answer in a format we cannot decode. */
expect val isBrotliSupported: Boolean

fun ContentEncodingConfig.brotli(quality: Float? = null) {
    if (isBrotliSupported) {
        customEncoder(createBrotliEncoder(), quality)
    }
}
