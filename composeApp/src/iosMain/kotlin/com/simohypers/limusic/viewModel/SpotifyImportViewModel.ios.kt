package com.simohypers.limusic.viewModel

import com.eygraber.uri.Uri

actual suspend fun pickedFileName(uri: Uri): String? =
    runCatching {
        uri.toString().substringAfterLast('/').substringBefore('?').takeIf { it.isNotEmpty() }
    }.getOrNull()
