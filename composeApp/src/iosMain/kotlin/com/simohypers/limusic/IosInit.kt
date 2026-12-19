@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.simohypers.limusic

import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.request.CachePolicy
import coil3.request.crossfade
import com.simohypers.limusic.common.AppIdentity
import com.simohypers.limusic.data.di.loader.loadAllModules
import com.simohypers.limusic.di.viewModelModule
import com.simohypers.limusic.lastfm.configLastfm
import com.simohypers.limusic.logger.Logger
import com.simohypers.limusic.utils.NetworkFirstInterceptor
import okio.FileSystem
import org.koin.core.context.loadKoinModules
import org.koin.core.context.startKoin
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.UIKit.UIDevice

private var started = false

/** One-time iOS startup: log file, Last.fm credentials, Koin graph, Coil image loader. */
fun initIosApp() {
    if (started) return
    started = true
    val documents =
        (NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, true).firstOrNull() as? String)
            ?: NSHomeDirectory()
    Logger.enableFileLogging("$documents/logs")
    val device = UIDevice.currentDevice
    Logger.i("App", "started ${BuildKonfig.versionName} (${device.systemName} ${device.systemVersion})")
    configLastfm(BuildKonfig.lastfmApiKey, BuildKonfig.lastfmSecret)
    startKoin {
        loadAllModules(
            AppIdentity(
                applicationId = "com.simohypers.limusic",
                versionName = BuildKonfig.versionName,
                platform = "${device.systemName} ${device.systemVersion}",
                isDevBuild = false,
                lyricsServer = "",
            ),
        )
        loadKoinModules(viewModelModule)
    }
    SingletonImageLoader.setSafe { context ->
        lateinit var imageLoader: ImageLoader
        imageLoader =
            ImageLoader
                .Builder(context)
                .components {
                    add(NetworkFirstInterceptor { imageLoader })
                }.diskCachePolicy(CachePolicy.ENABLED)
                .networkCachePolicy(CachePolicy.ENABLED)
                .diskCache(
                    DiskCache
                        .Builder()
                        .directory(FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "image_cache")
                        .maxSizeBytes(512L * 1024 * 1024)
                        .build(),
                ).crossfade(true)
                .build()
        imageLoader
    }
}
