package com.simohypers.limusic.expect

actual fun preferredAbi(): String = "arm64-v8a"

actual suspend fun downloadAndInstallApk(
    url: String,
    sha256: String,
    userAgent: String,
    onProgress: (Float) -> Unit,
): String? = "App updates are installed from the IPA, not an APK"
