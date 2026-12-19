@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlin.experimental.ExperimentalNativeApi::class)

package com.simohypers.limusic

import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.request.CachePolicy
import coil3.request.crossfade
import com.simohypers.limusic.common.AppIdentity
import com.simohypers.limusic.common.Config
import com.simohypers.limusic.data.di.loader.loadAllModules
import com.simohypers.limusic.di.viewModelModule
import com.simohypers.limusic.domain.mediaservice.handler.DownloadHandler
import com.simohypers.limusic.domain.repository.CacheRepository
import com.simohypers.limusic.lastfm.configLastfm
import com.simohypers.limusic.logger.Logger
import com.simohypers.limusic.utils.NetworkFirstInterceptor
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.setUnhandledExceptionHook
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okio.FileSystem
import org.koin.core.context.loadKoinModules
import org.koin.core.context.startKoin
import org.koin.core.qualifier.named
import org.koin.dsl.module
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.UIKit.UIDevice
import platform.posix.fclose
import platform.posix.fflush
import platform.posix.fopen
import platform.posix.fputc
import platform.posix.fputs

private var started = false
private var bootLogDir: String? = null

/** Synchronous append-only trace of native startup stages; survives an abort in the runtime. */
internal fun bootLog(message: String) {
    val dir = bootLogDir ?: return
    val file = fopen("$dir/logs/boot.txt", "a") ?: return
    fputs(message, file)
    fputc(10, file)
    fflush(file)
    fclose(file)
}

private fun installCrashHook() {
    try {
        setUnhandledExceptionHook { throwable ->
            bootLog("UNHANDLED: " + throwable.stackTraceToString())
        }
        bootLog("boot: unhandled hook installed")
    } catch (t: Throwable) {
        bootLog("boot: hook install failed: $t")
    }
}

/** One-time iOS startup: log file, Last.fm credentials, Koin graph, Coil image loader. */
fun initIosApp() {
    if (started) return
    started = true
    val documents =
        (NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, true).firstOrNull() as? String)
            ?: NSHomeDirectory()
    bootLogDir = documents
    Logger.enableFileLogging("$documents/logs")
    installCrashHook()
    bootLog("boot: enter initIosApp")
    val device = UIDevice.currentDevice
    Logger.i("App", "started ${BuildKonfig.versionName} (${device.systemName} ${device.systemVersion})")
    bootLog("stage 1: before configLastfm")
    try {
        configLastfm(BuildKonfig.lastfmApiKey, BuildKonfig.lastfmSecret)
        bootLog("stage 1 ok: configLastfm")
    } catch (t: Throwable) {
        bootLog("stage 1 FAILED configLastfm: " + t.stackTraceToString())
        throw t
    }
    bootLog("stage 2: before startKoin")
    try {
        startKoin {
            // Android gets these from the Media3 service module; iOS runs in-process and has no Media3.
            loadKoinModules(
                module {
                    single<CoroutineScope>(qualifier = named(Config.SERVICE_SCOPE), createdAtStart = true) {
                        CoroutineScope(SupervisorJob() + Dispatchers.Main)
                    }
                    single<CacheRepository> { IosCacheRepository() }
                    single<DownloadHandler> { IosDownloadHandler() }
                },
            )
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
        bootLog("stage 2 ok: startKoin")
    } catch (t: Throwable) {
        bootLog("stage 2 FAILED startKoin: " + t.stackTraceToString())
        throw t
    }
    bootLog("stage 3: before SingletonImageLoader")
    try {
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
        bootLog("stage 3 ok: SingletonImageLoader")
    } catch (t: Throwable) {
        bootLog("stage 3 FAILED SingletonImageLoader: " + t.stackTraceToString())
        throw t
    }
}
