package com.simohypers.limusic.kotlinytmusicscraper.extractor

import com.simohypers.limusic.kotlinytmusicscraper.cipher.FaradayCipherEngine
import com.simohypers.limusic.kotlinytmusicscraper.cipher.InnerTubeLogLevel
import com.simohypers.limusic.kotlinytmusicscraper.cipher.InnerTubeLogger
import com.simohypers.limusic.ktorext.getEngine
import com.simohypers.limusic.logger.Logger
import io.ktor.client.HttpClient
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.newSingleThreadContext

private const val TAG = "Extractor"

/**
 * iOS side of the stream chain.
 *
 * Signature and `n` challenges are solved on-device by the shared [FaradayCipherEngine] running
 * YouTube's player script in QuickJS. BotGuard PoTokens and the Android-only PipePipe/NewPipe live
 * extractors have no iOS counterpart yet, so those hooks answer null and the shared YouTube.kt
 * chain falls through to its direct clients (VISIONOS/IOS), which need neither.
 */
@OptIn(ExperimentalCoroutinesApi::class)
actual class Extractor {
    private val jsThread = newSingleThreadContext("QuickJs")

    private val engine by lazy {
        FaradayCipherEngine(
            HttpClient(getEngine()),
            jsThread,
            bridgedLogger,
        )
    }

    actual fun init() = Unit

    actual fun logIn(cookie: String?) = Unit

    actual val cipher: FaradayCipherEngine get() = engine

    actual suspend fun webPoTokens(
        videoId: String,
        visitorData: String,
    ): WebPoTokens? = null

    actual fun webPoTokenRefused() = Unit

    actual fun liveHlsUrl(videoId: String): String? = null

    private val bridgedLogger =
        InnerTubeLogger { event ->
            val message = event.message + event.details.entries.joinToString(prefix = " [", postfix = "]") { "${it.key}=${it.value}" }
            when (event.level) {
                InnerTubeLogLevel.DEBUG -> Logger.d(TAG, message)
                InnerTubeLogLevel.INFO -> Logger.i(TAG, message)
                InnerTubeLogLevel.WARN -> Logger.w(TAG, message)
                InnerTubeLogLevel.ERROR -> Logger.e(TAG, message)
            }
        }
}
