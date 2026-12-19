package com.simohypers.limusic.kotlinytmusicscraper.extractor

import android.content.Context
import com.simohypers.limusic.kotlinytmusicscraper.cipher.FaradayCipherEngine
import com.simohypers.limusic.logger.Logger
import dev.maxrave.pipepipe.extractor.NewPipe
import dev.maxrave.pipepipe.extractor.ServiceList
import dev.maxrave.pipepipe.extractor.services.youtube.YoutubeApiDecoder
import dev.maxrave.pipepipe.extractor.stream.StreamInfo
import org.koin.mp.KoinPlatform.getKoin
import org.schabi.newpipe.extractor.NewPipe as BraveNewPipe
import org.schabi.newpipe.extractor.ServiceList as BraveServiceList
import org.schabi.newpipe.extractor.stream.StreamInfo as BraveStreamInfo

private const val TAG = "Extractor"
private const val LOCAL_TIER = "local"

actual class Extractor {
    private var newPipeDownloader = NewPipeDownloaderImpl(proxy = null)
    private var braveNewPipeDownloader = BraveNewPipeDownloaderImpl(proxy = null)
    private val faradayDecoder = FaradayJsDecoder()

    actual fun init() {
        NewPipe.init(newPipeDownloader)
        // PipePipe asks returnyoutubedislikeapi.com about every extracted video by default.
        ServiceList.YouTube.setFetchDislike(false)
        BraveNewPipe.init(braveNewPipeDownloader)
        YoutubeApiDecoder.setLocalDecoder(faradayDecoder)
    }

    actual fun logIn(cookie: String?) {
        ServiceList.YouTube.tokens = cookie ?: ""
    }

    actual val cipher: FaradayCipherEngine get() = faradayDecoder.engine

    private val poTokenMinter by lazy { WebPoTokenMinter(getKoin().get<Context>()) }

    actual suspend fun webPoTokens(
        videoId: String,
        visitorData: String,
    ): WebPoTokens? = poTokenMinter.tokens(videoId, visitorData)

    actual fun webPoTokenRefused() = poTokenMinter.refused()

    actual fun liveHlsUrl(videoId: String): String? {
        // Ciphers are only ever solved on the device. PipePipe would otherwise send them to
        // api.pipepipe.dev, which NewPipeDownloaderImpl refuses to reach.
        // Re-registered every time: PipePipe drops the local decoder for good the first time it
        // throws, and the getter is package-private so its state cannot be read from here. Setting
        // it again turns "disabled forever" into "skipped for one track".
        YoutubeApiDecoder.setLocalDecoder(faradayDecoder)
        pipePipeLiveHlsUrl(videoId, LOCAL_TIER)?.let { return it }
        return braveLiveHlsUrl(videoId)
    }

    private fun pipePipeLiveHlsUrl(
        videoId: String,
        tier: String,
    ): String? =
        runCatching {
            StreamInfo.getInfo(ServiceList.YouTube, "https://music.youtube.com/watch?v=$videoId").hlsUrl
        }.onFailure {
            Logger.w(TAG, "PipePipe[$tier] live extraction failed for $videoId: ${it.message}")
        }.getOrNull()
            ?.takeIf { it.isNotEmpty() }
            ?.also {
                ExtractSource.record(videoId, "PipePipe · $tier · live")
                Logger.d(TAG, "live HLS from PipePipe[$tier] for $videoId")
            }

    private fun braveLiveHlsUrl(videoId: String): String? =
        runCatching {
            BraveStreamInfo.getInfo(BraveServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId").hlsUrl
        }.onFailure {
            Logger.w(TAG, "BravePipe live extraction failed for $videoId: ${it.message}")
        }.getOrNull()
            ?.takeIf { it.isNotEmpty() }
            ?.also {
                ExtractSource.record(videoId, "BravePipe · live")
                Logger.d(TAG, "live HLS from BravePipe for $videoId")
            }
}
